package labs.cerberus.plugins.afk.web

import labs.cerberus.plugins.afk.AFKPlugin
import labs.cerberus.ts.rest.*

@RestController("/status")
class AfkController(private val plugin: AFKPlugin) {
    @RequestMapping(RequestMethod.GET, "")
    fun status() = plugin.manager.status() + mapOf("version" to plugin.description.version)

    @RequestMapping(RequestMethod.POST, "/reload")
    fun reload(): Map<String, Any?> {
        try { plugin.reloadSettings() }
        catch (failure: IllegalArgumentException) { throw RestException(400, failure.message ?: "Ungültige Konfiguration.") }
        return status()
    }
}
