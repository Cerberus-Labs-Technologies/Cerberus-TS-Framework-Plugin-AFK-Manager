package labs.cerberus.plugins.afk

import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean

/** All policy/mutation calls are serialized; event handlers only mark a reset and never perform Query I/O. */
class AfkManager(private val gateway: AfkGateway, settings: AfkSettings,
    private val clock: Clock = Clock.systemUTC(), private val warn: (String) -> Unit = {}) : AutoCloseable {
    private data class Entry(val client: AfkClient, val target: Int, val reason: String, val manual: Boolean, val since: Long)
    private var settings = settings
    private val tracked = linkedMapOf<String, Entry>()
    private val cooldown = mutableMapOf<String, Long>()
    private val suppressed = mutableMapOf<String, Long>()
    private val resetRequested = AtomicBoolean()
    @Volatile private var closed = false
    private var lastCheck: Long? = null
    private var nextCheck = 0L
    private var target: Int? = null
    private var error: String? = null
    private var observed = emptyList<AfkClient>()

    fun connectionChanged() { resetRequested.set(true) }
    private fun applyReset() {
        if (resetRequested.getAndSet(false)) {
            tracked.clear(); cooldown.clear(); suppressed.clear(); observed = emptyList()
            target = null; lastCheck = null; nextCheck = 0; error = null
        }
    }
    @Synchronized fun configure(value: AfkSettings) {
        check(!closed)
        // Keep return locations across reloads, even when the operator changes the AFK target.
        settings = value; target = null; nextCheck = 0; error = null; cooldown.clear()
    }
    private fun excluded(client: AfkClient): Boolean = client.query || client.protectedBot || client.uid.isBlank() || client.channelId <= 0 ||
        client.uid in settings.ignoredUniqueIds || client.channelId in settings.ignoredChannels ||
        (settings.ignoredGroups.isNotEmpty() && (client.groups == null || client.groups.any { it in settings.ignoredGroups }))
    private fun reason(client: AfkClient): String? = when {
        settings.moveAway && client.away == true -> "Abwesend"
        settings.moveOutputMuted && client.outputMuted == true -> "Ton deaktiviert"
        settings.idleSeconds > 0 && client.idleMillis != null && client.idleMillis >= settings.idleSeconds * 1000L -> "Inaktiv"
        else -> null
    }
    private fun active(client: AfkClient): Boolean =
        (!settings.moveAway || client.away == false) && (!settings.moveOutputMuted || client.outputMuted == false) &&
        (settings.idleSeconds == 0 || client.idleMillis != null && client.idleMillis < settings.idleSeconds * 1000L)

    @Synchronized fun tick(force: Boolean = false) {
        if (closed) return
        applyReset()
        if (!gateway.connected) { target = null; return }
        val now = clock.millis()
        if (!force && now < nextCheck) return
        nextCheck = now + settings.checkIntervalSeconds * 1000L
        if (!settings.enabled) return
        try {
            // Resolve the channel every scan so deleted targets are detected and names are not guessed.
            target = gateway.channel(settings)
            val clients = gateway.clients()
            observed = clients.filterNot { it.query }
            val keys = clients.map { it.key }.toSet()
            tracked.keys.retainAll(keys); cooldown.keys.retainAll(keys); suppressed.keys.retainAll(keys)
            var failed = false
            for (client in clients) {
                if (closed || resetRequested.get() || !gateway.connected) break
                val entry = tracked[client.key]
                if (entry != null && client.channelId != entry.target) {
                    tracked.remove(client.key)
                    // A manual move wins. Give that user time before considering them again.
                    suppressed[client.key] = now + 60_000
                    continue
                }
                if (excluded(client) || (cooldown[client.key] ?: 0) > now || (suppressed[client.key] ?: 0) > now) continue
                try {
                    if (entry != null) {
                        if (!entry.manual && settings.returnOnActivity && now - entry.since >= settings.returnGraceSeconds * 1000L && active(client)) {
                            gateway.move(client, entry.client.channelId)
                            tracked.remove(client.key)
                        }
                    } else if (client.channelId != target) {
                        val reason = reason(client) ?: continue
                        gateway.move(client, target!!)
                        tracked[client.key] = Entry(client, target!!, reason, false, now)
                    }
                    cooldown.remove(client.key)
                } catch (failure: Exception) {
                    failed = true; cooldown[client.key] = now + 60_000
                    report("Aktion für ${client.nickname} fehlgeschlagen: ${failure.message ?: failure.javaClass.simpleName}")
                }
            }
            lastCheck = now
            if (!failed && cooldown.values.none { it > now }) error = null
        } catch (failure: Exception) {
            target = null
            report(failure.message ?: failure.javaClass.simpleName)
        }
    }
    private fun report(message: String) {
        if (error != message) warn(message)
        error = message
    }

    @Synchronized fun manualAfk(uid: String, clientId: Int): String {
        applyReset(); check(!closed && gateway.connected) { "TeamSpeak ist nicht verbunden." }
        check(settings.enabled) { "Der AFK-Manager ist in der Konfiguration pausiert." }
        val client = gateway.clients().singleOrNull { it.id == clientId && it.uid == uid && !it.query }
            ?: error("Deine Sitzung ist nicht mehr verbunden.")
        check(!excluded(client)) { "Für dich oder diesen Channel ist eine AFK-Ausnahme konfiguriert." }
        val destination = gateway.channel(settings).also { target = it }
        if (client.channelId == destination) {
            tracked[client.key]?.let { tracked[client.key] = it.copy(manual = true, reason = "Manuell") }
            return "Du bist bereits im AFK-Channel."
        }
        gateway.move(client, destination)
        val original = tracked[client.key]?.takeIf { it.target == client.channelId }?.client ?: client
        tracked[client.key] = Entry(original, destination, "Manuell", true, clock.millis())
        cooldown.remove(client.key); suppressed.remove(client.key)
        return "Du bist jetzt AFK. Mit !back kehrst du zurück."
    }

    @Synchronized fun back(uid: String, clientId: Int): String {
        applyReset(); check(!closed && gateway.connected) { "TeamSpeak ist nicht verbunden." }
        val client = gateway.clients().singleOrNull { it.id == clientId && it.uid == uid && !it.query }
            ?: error("Deine Sitzung ist nicht mehr verbunden.")
        val entry = tracked[client.key] ?: return "Für deine Sitzung ist kein vorheriger Channel gespeichert."
        if (client.channelId != entry.target) {
            tracked.remove(client.key); return "Du hast den AFK-Channel bereits verlassen."
        }
        gateway.move(client, entry.client.channelId)
        tracked.remove(client.key); cooldown.remove(client.key)
        suppressed[client.key] = clock.millis() + 60_000
        return "Willkommen zurück! Du bist wieder in deinem vorherigen Channel."
    }

    @Synchronized fun status(): Map<String, Any?> {
        applyReset()
        return mapOf(
            "enabled" to (!closed && settings.enabled), "connected" to gateway.connected,
            "channelId" to target, "channelName" to settings.channelName, "lastCheck" to lastCheck, "error" to error,
            "settings" to mapOf("idleSeconds" to settings.idleSeconds, "moveAway" to settings.moveAway,
                "moveOutputMuted" to settings.moveOutputMuted, "returnOnActivity" to settings.returnOnActivity,
                "checkIntervalSeconds" to settings.checkIntervalSeconds),
            "onlineClients" to observed.size,
            "clients" to tracked.values.map { entry -> mapOf("nickname" to (observed.firstOrNull { it.key == entry.client.key }?.nickname ?: entry.client.nickname),
                "clientId" to entry.client.id, "previousChannelId" to entry.client.channelId,
                "afkChannelId" to entry.target, "reason" to entry.reason, "since" to entry.since) }
        )
    }
    override fun close() {
        closed = true // Stop the current scan before waiting for its in-flight Query command.
        synchronized(this) { tracked.clear(); cooldown.clear(); suppressed.clear(); observed = emptyList() }
    }
}
