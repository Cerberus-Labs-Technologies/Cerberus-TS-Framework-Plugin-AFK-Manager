package labs.cerberus.plugins.afk

import labs.cerberus.ts.event.EventBus
import labs.cerberus.ts.query.*
import labs.cerberus.ts.teamspeak.Client
import labs.cerberus.ts.teamspeak.TeamSpeakServer
import kotlin.test.*

class AfkGatewayTest {
    private class Connection : QueryConnection {
        override val supportsNotifications = false
        override var isOpen = true
        val commands = mutableListOf<QueryCommand>()
        var channels = listOf(mapOf("cid" to "9", "pid" to "0", "channel_name" to "AFK"))
        var info = mapOf("cid" to "2", "client_unique_identifier" to "uid", "client_type" to "0", "client_lastconnected" to "100")
        override fun execute(command: QueryCommand): QueryResponse {
            commands += command
            val rows = when(command.name) {
                "version" -> listOf(mapOf("version" to "6.0"))
                "whoami" -> listOf(mapOf("client_id" to "99", "virtualserver_id" to "1"))
                "channellist" -> channels
                "channelcreate" -> listOf(mapOf("cid" to "12"))
                "clientinfo" -> listOf(info)
                "clientlist" -> listOf(mapOf("clid" to "1", "cid" to "2", "client_unique_identifier" to "uid", "client_nickname" to "Test",
                    "client_type" to "0", "client_idle_time" to "900000", "client_away" to "0", "client_output_muted" to "1", "client_servergroups" to "6,8"))
                else -> emptyList()
            }
            return QueryResponse(rows, QueryError(0, "ok"))
        }
        override fun onNotification(listener: (QueryNotification) -> Unit) = AutoCloseable {}
        override fun onDisconnect(listener: (Throwable?) -> Unit) = AutoCloseable {}
        override fun close() { isOpen = false }
    }
    private fun withGateway(action: (TeamSpeakAfkGateway, Connection) -> Unit) {
        val connection = Connection()
        TeamSpeakServer(ConnectionConfig(password = "test"), EventBus()) { connection }.use { server ->
            server.connect(); action(TeamSpeakAfkGateway(server), connection)
        }
    }
    @Test fun `one client list obtains all AFK flags and millisecond idle times`() = withGateway { gateway, connection ->
        val client = gateway.clients().single()
        assertEquals(900000L, client.idleMillis); assertEquals(false, client.away)
        assertEquals(true, client.outputMuted); assertEquals(setOf(6,8), client.groups)
        assertEquals(setOf("uid", "times", "away", "voice", "groups"), connection.commands.last().options)
    }
    @Test fun `channel is reused without altering any server structure`() = withGateway { gateway, connection ->
        assertEquals(9, gateway.channel(AfkSettings()))
        assertFalse(connection.commands.any { it.name == "channelcreate" })
        assertFailsWith<IllegalStateException> { gateway.channel(AfkSettings(channelId = 42)) }
        connection.channels = connection.channels + mapOf("cid" to "10", "channel_name" to "AFK")
        assertFailsWith<IllegalStateException> { gateway.channel(AfkSettings()) }
    }
    @Test fun `missing channel is created permanent only when permitted by config`() = withGateway { gateway, connection ->
        connection.channels = emptyList()
        assertFailsWith<IllegalStateException> { gateway.channel(AfkSettings(createChannel = false)) }
        assertEquals(12, gateway.channel(AfkSettings()))
        assertEquals(mapOf("channel_name" to "AFK", "channel_flag_permanent" to "1"), connection.commands.last().parameters)
    }
    @Test fun `fresh identity location and session must match before clientmove`() = withGateway { gateway, connection ->
        val client = AfkClient(1,"uid",2,"Test",session="100")
        gateway.move(client,9)
        assertEquals("clientmove", connection.commands.last().name)
        for (change in listOf("cid" to "4", "client_unique_identifier" to "reused", "client_type" to "1", "client_lastconnected" to "200")) {
            val saved = connection.info; connection.info = saved + change
            val count = connection.commands.count { it.name == "clientmove" }
            assertFailsWith<IllegalStateException> { gateway.move(client,9) }
            assertEquals(count, connection.commands.count { it.name == "clientmove" })
            connection.info = saved
        }
    }
    @Test fun `framework media clients are marked and cannot be moved even after ID reuse`() {
        val connection = Connection()
        val protected = mutableSetOf<Int>()
        TeamSpeakServer(ConnectionConfig(password = "test"), EventBus()) { connection }.use { server ->
            server.connect()
            val gateway = TeamSpeakAfkGateway(server) { protected.toSet() }
            val client = gateway.clients().single()
            assertFalse(client.protectedBot)
            protected += 1
            assertTrue(gateway.clients().single().protectedBot)
            assertFailsWith<IllegalStateException> { gateway.move(client,9) }
            assertFalse(connection.commands.any { it.name == "clientmove" })
        }
    }
    @Test fun `malformed or missing flags remain unknown`() {
        val client = AfkClient.from(Client.from(mapOf("clid" to "1", "cid" to "2", "client_nickname" to "Test", "client_away" to "invalid", "client_idle_time" to "-3", "client_servergroups" to "6,invalid")))
        assertNull(client.away); assertNull(client.idleMillis); assertNull(client.groups); assertNull(client.outputMuted)
    }
}
