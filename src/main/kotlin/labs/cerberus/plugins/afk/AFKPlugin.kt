package labs.cerberus.plugins.afk

import labs.cerberus.plugins.afk.command.AfkCommands
import labs.cerberus.plugins.afk.listener.ConnectionListener
import labs.cerberus.plugins.afk.web.AfkController
import labs.cerberus.ts.plugin.JavaPlugin
import labs.cerberus.ts.music.MusicService
import labs.cerberus.ts.web.WebPage

class AFKPlugin : JavaPlugin() {
    lateinit var manager: AfkManager
        private set

    override fun onEnable() {
        saveDefaultConfig()
        val media = getService(MusicService::class.java)
        val gateway = TeamSpeakAfkGateway(server.teamSpeak) {
            media.list().filter { it.connected }.map { it.clientId }.toSet() +
                media.video.list().filter { it.connected }.map { it.clientId }
        }
        manager = own(AfkManager(gateway, AfkSettings.read(config), warn = logger::warning))
        val commands = AfkCommands(manager, ::reloadSettings)
        for (name in listOf("afk", "back", "afkstatus", "afkreload")) getCommand(name)!!.setExecutor(commands)
        server.pluginManager.registerEvents(ConnectionListener(manager), this)
        // Independent polling: away/idle updates are not reliably pushed by ServerQuery.
        // The manager enforces the configured scan interval; the worker itself wakes once a second.
        server.scheduler.runTaskTimerAsynchronously(this, Runnable { manager.tick() }, 20, 20)
        if (server.web.isAvailable) {
            server.web.registerController(AfkController(this))
            server.web.registerPage(WebPage("status", "AFK-Manager", "AFK-Regeln und verschobene Clients.", "index.js", "style.css"),
                mapOf("index.js" to "web/index.js", "style.css" to "web/style.css"))
        }
        logger.info("AFK-Manager ${description.version} aktiviert.")
    }

    @Synchronized fun reloadSettings() {
        // Parse and validate first; invalid configuration leaves the running rules untouched.
        reloadConfig()
        manager.configure(AfkSettings.read(config))
    }

    override fun onDisable() {
        if (::manager.isInitialized) manager.close()
        logger.info("AFK-Manager deaktiviert.")
    }
}
