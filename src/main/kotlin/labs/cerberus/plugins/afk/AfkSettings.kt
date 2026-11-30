package labs.cerberus.plugins.afk

import labs.cerberus.ts.configuration.YamlConfiguration

data class AfkSettings(
    val enabled: Boolean = true,
    val channelId: Int = 0,
    val channelName: String = "AFK",
    val createChannel: Boolean = true,
    val idleSeconds: Int = 900,
    val moveAway: Boolean = true,
    val moveOutputMuted: Boolean = false,
    val returnOnActivity: Boolean = true,
    val returnGraceSeconds: Int = 30,
    val checkIntervalSeconds: Int = 10,
    val ignoredChannels: Set<Int> = emptySet(),
    val ignoredGroups: Set<Int> = emptySet(),
    val ignoredUniqueIds: Set<String> = emptySet()
) {
    init {
        require(channelId >= 0) { "channel.id muss mindestens 0 sein." }
        require(channelName.isNotBlank() && channelName.length <= 40) { "channel.name muss 1–40 Zeichen lang sein." }
        require(idleSeconds == 0 || idleSeconds in 60..604800) { "idle-seconds: 0 oder 60–604800 verwenden." }
        require(returnGraceSeconds in 0..3600) { "return-grace-seconds: 0–3600 verwenden." }
        require(checkIntervalSeconds in 5..300) { "check-interval-seconds: 5–300 verwenden." }
        require((ignoredChannels + ignoredGroups).all { it > 0 }) { "Ausnahmen benötigen positive IDs." }
    }
    companion object {
        fun read(config: YamlConfiguration): AfkSettings {
            fun bool(path: String, fallback: Boolean): Boolean = config.get(path)?.let {
                require(it is Boolean) { "$path muss true oder false sein." }; it
            } ?: fallback
            fun integer(path: String, fallback: Int): Int = config.get(path)?.let {
                require(it is Number && it.toString().toIntOrNull() != null) { "$path muss eine ganze Zahl sein." }; it.toInt()
            } ?: fallback
            fun ids(path: String): Set<Int> = (config.get(path)?.let {
                require(it is List<*>) { "$path muss eine Liste sein." }; it
            } ?: emptyList<Any>()).map {
                require(it is Number && it.toString().toIntOrNull() != null) { "$path benötigt ganze IDs." }; it.toInt()
            }.toSet()
            val uids = config.get("ignore.unique-ids")?.let {
                require(it is List<*> && it.all { value -> value is String && value.isNotBlank() }) { "ignore.unique-ids benötigt eine Liste mit UIDs." }
                it.map { value -> value as String }.toSet()
            } ?: emptySet()
            return AfkSettings(bool("enabled", true), integer("channel.id", 0),
                config.getString("channel.name", "AFK")!!, bool("channel.create-if-missing", true),
                integer("idle-seconds", 900), bool("move-when-away", true), bool("move-when-output-muted", false),
                bool("return-on-activity", true), integer("return-grace-seconds", 30), integer("check-interval-seconds", 10),
                ids("ignore.channel-ids"), ids("ignore.server-group-ids"), uids)
        }
    }
}
