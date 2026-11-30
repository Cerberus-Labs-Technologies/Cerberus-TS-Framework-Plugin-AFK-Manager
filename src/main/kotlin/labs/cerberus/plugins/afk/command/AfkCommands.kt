package labs.cerberus.plugins.afk.command

import labs.cerberus.plugins.afk.AfkManager
import labs.cerberus.ts.command.ClientCommandSender
import labs.cerberus.ts.command.Command
import labs.cerberus.ts.command.CommandExecutor
import labs.cerberus.ts.command.CommandSender

class AfkCommands(private val manager: AfkManager, private val reload: () -> Unit) : CommandExecutor {
    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        if (args.isNotEmpty()) return false
        try {
            when (command.name) {
                "afk", "back" -> {
                    if (sender !is ClientCommandSender) {
                        sender.sendMessage("Diesen Befehl kannst du nur als TeamSpeak-Client verwenden.")
                    } else sender.sendMessage(if (command.name == "afk") manager.manualAfk(sender.uniqueId, sender.clientId)
                        else manager.back(sender.uniqueId, sender.clientId))
                }
                "afkstatus" -> {
                    val status = manager.status()
                    sender.sendMessage("AFK-Manager: ${if (status["enabled"] == true) "aktiv" else "pausiert"}; " +
                        "TeamSpeak: ${if (status["connected"] == true) "verbunden" else "getrennt"}; " +
                        "Channel: ${status["channelId"] ?: "noch nicht aufgelöst"}; AFK: ${(status["clients"] as List<*>).size}.")
                    status["error"]?.let { sender.sendMessage("Hinweis: $it") }
                }
                "afkreload" -> { reload(); sender.sendMessage("AFK-Konfiguration neu geladen.") }
                else -> return false
            }
        } catch (failure: Exception) {
            sender.sendMessage("AFK-Aktion fehlgeschlagen: ${failure.message ?: failure.javaClass.simpleName}")
        }
        return true
    }
}
