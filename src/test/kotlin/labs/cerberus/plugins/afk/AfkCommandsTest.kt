package labs.cerberus.plugins.afk

import labs.cerberus.plugins.afk.command.AfkCommands
import labs.cerberus.ts.command.Command
import labs.cerberus.ts.command.CommandSender
import kotlin.test.*

class AfkCommandsTest {
    private class Sender : CommandSender {
        override val name = "CONSOLE"
        val messages = mutableListOf<String>()
        override fun sendMessage(message: String) { messages += message }
        override fun hasPermission(permission: String) = true
    }
    private val gateway = object : AfkGateway {
        override val connected = true
        override fun clients() = emptyList<AfkClient>()
        override fun channel(settings: AfkSettings) = 9
        override fun move(client: AfkClient, target: Int) = error("No move expected")
    }
    @Test fun `status and reload work from console while personal commands require a client`() {
        val sender = Sender(); var reloads = 0
        val commands = AfkCommands(AfkManager(gateway,AfkSettings())) { reloads++ }
        for (name in listOf("afkstatus","afkreload","afk","back")) {
            assertTrue(commands.onCommand(sender,Command(name,"","",emptyList(),null),name,emptyArray()))
        }
        assertEquals(1,reloads)
        assertContains(sender.messages.first(),"AFK-Manager: aktiv")
        assertEquals(2,sender.messages.count { "nur als TeamSpeak-Client" in it })
    }
    @Test fun `invalid arguments show usage and failed reload is explained`() {
        val sender = Sender()
        val commands = AfkCommands(AfkManager(gateway,AfkSettings())) { error("Ungültige Konfiguration") }
        val command = Command("afkreload","","",emptyList(),null)
        assertFalse(commands.onCommand(sender,command,"afkreload",arrayOf("extra")))
        assertTrue(sender.messages.isEmpty())
        assertTrue(commands.onCommand(sender,command,"afkreload",emptyArray()))
        assertContains(sender.messages.single(),"Ungültige Konfiguration")
    }
}
