package dev.ilgax.venus.platform

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.scores.ScoreHolder
import java.math.BigDecimal
import java.math.RoundingMode

private const val TICKS_PER_DAY = 24_000L
private const val DECIMALS = 2

/** [id] without the "minecraft:" namespace; other namespaces are kept. */
internal fun shortId(id: String): String = id.removePrefix("minecraft:")

/** [value] as rules read it: no trailing zeros and at most two decimals. */
internal fun plainNumber(value: Double): String =
    BigDecimal
        .valueOf(value)
        .setScale(DECIMALS, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()

internal fun ServerLevel.worldId(): String = shortId(dimension().identifier().toString())

/** The {who.[key]} of [player]. */
internal fun fabricPlayerValue(
    player: ServerPlayer,
    key: String,
): String? =
    when (key) {
        "health" -> plainNumber(player.health.toDouble())
        "max_health" -> plainNumber(player.maxHealth.toDouble())
        "food" -> player.foodData.foodLevel.toString()
        "level" -> player.experienceLevel.toString()
        "x" -> player.blockPosition().x.toString()
        "y" -> player.blockPosition().y.toString()
        "z" -> player.blockPosition().z.toString()
        "world" -> player.level().worldId()
        "gamemode" ->
            player.gameMode.gameModeForPlayer.name
                .lowercase()
        "item" -> shortId(BuiltInRegistries.ITEM.getKey(player.mainHandItem.item).toString())
        "item_count" -> player.mainHandItem.count.toString()
        else -> null
    }

/**
 * The clock {world.time} and {world.day} read in [level]: its own, or the overworld's when it has no day
 * cycle, like the Nether and the End.
 */
private fun dayClockTime(level: ServerLevel): Long {
    val type = level.dimensionType()
    return if (type.defaultClock().isPresent && !type.hasFixedTime()) level.defaultClockTime else level.overworldClockTime
}

/** The {world.[key]} of [level]. */
internal fun fabricWorldValue(
    level: ServerLevel,
    key: String,
): String? =
    when (key) {
        "time" -> Math.floorMod(dayClockTime(level), TICKS_PER_DAY).toString()
        "day" -> Math.floorDiv(dayClockTime(level), TICKS_PER_DAY).toString()
        "weather" ->
            when {
                !level.weatherData.isRaining -> "clear"
                level.weatherData.isThundering -> "thunder"
                else -> "rain"
            }
        "difficulty" -> level.difficulty.name.lowercase()
        else -> null
    }

internal fun fabricScore(
    server: MinecraftServer,
    player: String,
    objective: String,
): String? {
    val scoreboard = server.scoreboard
    val found = scoreboard.getObjective(objective) ?: return null
    return scoreboard.getPlayerScoreInfo(ScoreHolder.forNameOnly(player), found)?.value()?.toString()
}
