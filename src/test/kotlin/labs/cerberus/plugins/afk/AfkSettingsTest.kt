package labs.cerberus.plugins.afk

import labs.cerberus.ts.configuration.YamlConfiguration
import java.nio.file.Path
import kotlin.test.*

class AfkSettingsTest {
    private fun config() = YamlConfiguration.loadConfiguration(Path.of("build/nonexistent-test-config.yml"))
    @Test fun `defaults produce a working fifteen minute policy`() {
        assertEquals(AfkSettings(), AfkSettings.read(config()))
    }
    @Test fun `typed lists and rules are applied`() {
        val config = config()
        config.set("ignore.server-group-ids", listOf(6, 9)); config.set("ignore.channel-ids", listOf(3))
        config.set("ignore.unique-ids", listOf("music-bot")); config.set("idle-seconds", 0)
        config.set("move-when-output-muted", true); config.set("channel.id", 42)
        val settings = AfkSettings.read(config)
        assertEquals(setOf(6,9), settings.ignoredGroups); assertEquals(setOf(3), settings.ignoredChannels)
        assertEquals(setOf("music-bot"), settings.ignoredUniqueIds); assertEquals(0, settings.idleSeconds)
        assertTrue(settings.moveOutputMuted); assertEquals(42, settings.channelId)
    }
    @Test fun `invalid values never silently fall back to defaults`() {
        for ((path, value) in listOf("idle-seconds" to -1, "check-interval-seconds" to 0, "enabled" to "false",
            "channel.id" to 1.5, "ignore.server-group-ids" to listOf("6"), "ignore.channel-ids" to listOf(0),
            "ignore.unique-ids" to listOf(3), "channel.name" to "")) {
            val config = config(); config.set(path, value)
            assertFailsWith<IllegalArgumentException>(path) { AfkSettings.read(config) }
        }
    }
}
