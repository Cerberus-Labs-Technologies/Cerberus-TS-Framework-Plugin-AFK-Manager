package labs.cerberus.plugins.afk

import labs.cerberus.ts.query.QueryCommand
import labs.cerberus.ts.query.command
import labs.cerberus.ts.teamspeak.Client
import labs.cerberus.ts.teamspeak.TeamSpeakServer

/** Keep the policy independent of sockets; tests use the same operations with an in-memory server. */
interface AfkGateway {
    val connected: Boolean
    fun clients(): List<AfkClient>
    fun channel(settings: AfkSettings): Int
    fun move(client: AfkClient, target: Int)
}

data class AfkClient(val id: Int, val uid: String, val channelId: Int, val nickname: String,
    val query: Boolean = false, val idleMillis: Long? = null, val away: Boolean? = null,
    val outputMuted: Boolean? = null, val groups: Set<Int>? = null, val session: String = "", val protectedBot: Boolean = false) {
    val key: String get() = "$id:$uid:$session"
    companion object {
        fun from(client: Client): AfkClient {
            val row = client.properties
            fun flag(name: String): Boolean? = when (row[name]) { "1" -> true; "0" -> false; else -> null }
            return AfkClient(client.id, client.uniqueId.orEmpty(), client.channelId, client.nickname, client.isQueryClient || row["client_type"] != "0",
                row["client_idle_time"]?.toLongOrNull()?.takeIf { it >= 0 }, flag("client_away"), flag("client_output_muted"),
                row["client_servergroups"]?.let { value ->
                    val parts = value.split(',').filter(String::isNotBlank)
                    parts.mapNotNull(String::toIntOrNull).takeIf { it.size == parts.size }?.toSet()
                }, row["client_lastconnected"].orEmpty())
        }
    }
}

class TeamSpeakAfkGateway(private val server: TeamSpeakServer,
    private val protectedClientIds: () -> Set<Int> = { emptySet() }) : AfkGateway {
    override val connected get() = server.isConnected
    override fun clients(): List<AfkClient> {
        val protected = protectedClientIds()
        return server.execute(QueryCommand("clientlist", options = setOf("uid", "times", "away", "voice", "groups")))
            .checked().rows.map(Client::from).map(AfkClient::from).map { it.copy(protectedBot = it.id in protected) }
    }

    override fun channel(settings: AfkSettings): Int {
        val channels = server.channels(refresh = true)
        if (settings.channelId > 0) {
            check(channels.any { it.id == settings.channelId }) { "Konfigurierter AFK-Channel ${settings.channelId} fehlt." }
            return settings.channelId
        }
        val matches = channels.filter { it.name == settings.channelName }
        check(matches.size <= 1) { "Mehrere Channels heißen ${settings.channelName}; channel.id festlegen." }
        matches.singleOrNull()?.let { return it.id }
        check(settings.createChannel) { "AFK-Channel fehlt; channel.id setzen oder Erstellung aktivieren." }
        val id = server.execute(command("channelcreate", "channel_name" to settings.channelName,
            "channel_flag_permanent" to 1)).single().getValue("cid").toInt()
        server.invalidate()
        return id
    }

    override fun move(client: AfkClient, target: Int) {
        // Query IDs are reusable. Validate identity and location immediately before every move.
        check(client.id !in protectedClientIds()) { "Framework-Medienbots werden nicht verschoben." }
        val fresh = server.execute(command("clientinfo", "clid" to client.id)).single()
        check(fresh["client_unique_identifier"] == client.uid && fresh["cid"]?.toIntOrNull() == client.channelId &&
            fresh["client_type"] == "0") { "Client hat inzwischen den Channel oder die Sitzung gewechselt." }
        if (client.session.isNotEmpty()) check(fresh["client_lastconnected"] == client.session) { "Client hat sich neu verbunden." }
        server.move(client.id, target).checked()
        server.invalidate()
    }
}
