package labs.cerberus.plugins.afk

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.*

class AfkManagerTest {
    private class Time : Clock() {
        var time = 1_000_000L
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = Instant.ofEpochMilli(time)
        override fun millis() = time
    }
    private class Gateway : AfkGateway {
        override var connected = true
        var current = mutableListOf<AfkClient>()
        var target = 9
        var fail = false
        var scans = 0
        val moves = mutableListOf<Pair<Int, Int>>()
        override fun clients(): List<AfkClient> { scans++; return current.toList() }
        override fun channel(settings: AfkSettings) = settings.channelId.takeIf { it > 0 } ?: target
        override fun move(client: AfkClient, target: Int) {
            check(!fail) { "Keine Move-Berechtigung" }
            moves += client.id to target
            val index = current.indexOfFirst { it.key == client.key }
            check(index >= 0)
            current[index] = client.copy(channelId = target)
        }
    }
    private val time = Time()
    private val gateway = Gateway()
    private val manager = AfkManager(gateway, AfkSettings(), time)
    private fun client(id: Int = 1) = AfkClient(id, "uid-$id", 2, "Test $id", idleMillis = 0, away = false, outputMuted = false, groups = setOf(8), session = "100")
    private fun entries() = manager.status()["clients"] as List<*>
    private fun scan() { time.time += 10_000; manager.tick() }

    @Test fun `idle users move after fifteen minutes and return after actual activity`() {
        gateway.current += client().copy(idleMillis = 900_000)
        manager.tick()
        assertEquals(listOf(1 to 9), gateway.moves)
        assertEquals(1, entries().size)
        scan(); assertEquals(1, gateway.moves.size)
        gateway.current[0] = gateway.current[0].copy(idleMillis = 100)
        scan(); assertEquals(1, gateway.moves.size, "Return grace period is respected")
        scan(); assertEquals(listOf(1 to 9, 1 to 2), gateway.moves)
        assertTrue(entries().isEmpty())
    }
    @Test fun `away and optional output mute rules require all enabled causes to clear`() {
        manager.configure(AfkSettings(moveOutputMuted = true))
        gateway.current += client().copy(away = true, outputMuted = true)
        manager.tick()
        time.time += 40_000
        gateway.current[0] = gateway.current[0].copy(away = false)
        manager.tick(); assertEquals(1, gateway.moves.size)
        gateway.current[0] = gateway.current[0].copy(outputMuted = false)
        scan(); assertEquals(1 to 2, gateway.moves.last())
    }
    @Test fun `active clients and a muted microphone alone are not moved`() {
        gateway.current += client()
        manager.tick(); assertTrue(gateway.moves.isEmpty())
    }
    @Test fun `query clients UIDs channels and server groups can be excluded`() {
        manager.configure(AfkSettings(ignoredGroups = setOf(42), ignoredChannels = setOf(3), ignoredUniqueIds = setOf("uid-4")))
        gateway.current += listOf(client(1).copy(query = true), client(2).copy(groups = setOf(42)), client(3).copy(channelId = 3),
            client(4), client(5).copy(groups = null), client(6).copy(uid = ""), client(7).copy(protectedBot = true)).map { it.copy(away = true) }
        manager.tick(); assertTrue(gateway.moves.isEmpty())
    }
    @Test fun `missing idle and status fields do not invent inactivity or activity`() {
        gateway.current += client().copy(idleMillis = null, away = null, outputMuted = null)
        manager.tick(); assertTrue(gateway.moves.isEmpty())
        gateway.current[0] = client().copy(away = true)
        scan(); assertEquals(1, gateway.moves.size)
        gateway.current[0] = gateway.current[0].copy(away = null)
        time.time += 60_000; manager.tick(); assertEquals(1, gateway.moves.size)
    }
    @Test fun `clients already in AFK are never assigned invented return channels`() {
        gateway.current += client().copy(channelId = 9, away = true)
        manager.tick(); assertTrue(entries().isEmpty()); assertTrue(gateway.moves.isEmpty())
        assertContains(manager.back("uid-1", 1), "kein vorheriger")
    }
    @Test fun `manual afk stays until back and back suppresses immediate removal again`() {
        gateway.current += client()
        assertContains(manager.manualAfk("uid-1", 1), "jetzt AFK")
        time.time += 60_000; manager.tick(); assertEquals(1, gateway.moves.size)
        gateway.current[0] = gateway.current[0].copy(away = true)
        assertContains(manager.back("uid-1", 1), "Willkommen zurück")
        scan(); assertEquals(listOf(1 to 9, 1 to 2), gateway.moves)
        time.time += 60_000; manager.tick(); assertEquals(1 to 9, gateway.moves.last())
    }
    @Test fun `manual afk cannot address a reused client ID or excluded session`() {
        gateway.current += client().copy(uid = "different")
        assertFailsWith<IllegalStateException> { manager.manualAfk("uid-1", 1) }
        manager.configure(AfkSettings(ignoredUniqueIds = setOf("different")))
        assertFailsWith<IllegalStateException> { manager.manualAfk("different", 1) }
        assertTrue(gateway.moves.isEmpty())
    }
    @Test fun `manual channel changes are respected and original return is discarded`() {
        gateway.current += client().copy(away = true)
        manager.tick()
        gateway.current[0] = gateway.current[0].copy(channelId = 4)
        scan(); scan(); assertEquals(1, gateway.moves.size); assertTrue(entries().isEmpty())
    }
    @Test fun `quit and reused client IDs never inherit previous sessions`() {
        gateway.current += client().copy(away = true)
        manager.tick(); gateway.current.clear(); scan(); assertTrue(entries().isEmpty())
        gateway.current += client().copy(session = "200", channelId = 9)
        scan(); assertTrue(entries().isEmpty()); assertEquals(1, gateway.moves.size)
    }
    @Test fun `disconnect resets return data and connection can resume scanning`() {
        gateway.current += client().copy(away = true)
        manager.tick(); gateway.connected = false; manager.connectionChanged(); manager.tick()
        assertTrue(entries().isEmpty())
        gateway.connected = true; gateway.current[0] = client().copy(channelId = 9)
        manager.connectionChanged(); manager.tick(); assertTrue(entries().isEmpty())
    }
    @Test fun `failed moves retain return locations and are retried with a cooldown`() {
        gateway.current += client().copy(away = true)
        gateway.fail = true; manager.tick(); assertTrue(entries().isEmpty()); assertNotNull(manager.status()["error"])
        gateway.fail = false; scan(); assertTrue(entries().isEmpty())
        time.time += 60_000; manager.tick(); assertEquals(1, entries().size)
        gateway.current[0] = gateway.current[0].copy(away = false)
        gateway.fail = true; time.time += 60_000; manager.tick(); assertEquals(1, entries().size)
        gateway.fail = false; time.time += 60_000; manager.tick(); assertTrue(entries().isEmpty())
    }
    @Test fun `one failure does not prevent moving other clients`() {
        val moves = mutableListOf<Int>()
        val custom = object : AfkGateway {
            override val connected = true
            override fun clients() = listOf(client(1).copy(away = true), client(2).copy(away = true))
            override fun channel(settings: AfkSettings) = 9
            override fun move(client: AfkClient, target: Int) { check(client.id != 1); moves += client.id }
        }
        AfkManager(custom, AfkSettings(), time).tick()
        assertEquals(listOf(2), moves)
    }
    @Test fun `pause reload channel changes and shutdown do not cause stray moves`() {
        gateway.current += client().copy(away = true)
        manager.tick()
        manager.configure(AfkSettings(enabled = false)); scan(); assertEquals(1, entries().size)
        assertContains(manager.back("uid-1", 1), "Willkommen zurück")
        assertFailsWith<IllegalStateException> { manager.manualAfk("uid-1", 1) }
        manager.configure(AfkSettings(channelId = 12)); time.time += 70_000; manager.tick()
        assertEquals(1 to 12, gateway.moves.last())
        manager.close(); gateway.current[0] = gateway.current[0].copy(away = false)
        time.time += 60_000; manager.tick(); assertEquals(3, gateway.moves.size)
    }
    @Test fun `manual AFK in an automatic AFK session prevents automatic return`() {
        gateway.current += client().copy(away = true)
        manager.tick()
        manager.manualAfk("uid-1",1)
        gateway.current[0] = gateway.current[0].copy(away = false)
        time.time += 60_000; manager.tick()
        assertEquals(1,gateway.moves.size)
        manager.back("uid-1",1)
        assertEquals(1 to 2,gateway.moves.last())
    }
    @Test fun `switching AFK target retains original return channel for a manual session`() {
        gateway.current += client()
        manager.manualAfk("uid-1",1)
        manager.configure(AfkSettings(channelId = 12))
        manager.manualAfk("uid-1",1)
        manager.back("uid-1",1)
        assertEquals(listOf(1 to 9,1 to 12,1 to 2),gateway.moves)
    }
    @Test fun `scan interval avoids frequent query polls`() {
        manager.tick(); repeat(9) { time.time += 1000; manager.tick() }
        assertEquals(1, gateway.scans)
        time.time += 1000; manager.tick(); assertEquals(2, gateway.scans)
    }
}
