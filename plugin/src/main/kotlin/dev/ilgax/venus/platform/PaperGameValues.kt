package dev.ilgax.venus.platform

import io.papermc.paper.world.WorldClocks
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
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

/**
 * [command], a vanilla command the events engine built, with "minecraft:" in front of it and of each command
 * after `execute … run`, so no plugin's command of the same name is run instead. Only `execute` with `as` and
 * `at` is walked, so a "run" inside a title or a kick reason is left alone.
 */
internal fun vanillaCommand(command: String): String {
    val words = command.split(' ').toMutableList()
    var index = 0
    while (index < words.size) {
        val name = words[index]
        words[index] = "minecraft:$name"
        if (name != "execute") break
        var next = index + 1
        while (next < words.size && words[next] != "run") next += if (words[next] == "as" || words[next] == "at") 2 else 1
        index = next + 1
    }
    return words.joinToString(" ")
}

internal fun World.worldId(): String = shortId(key.toString())

/** The {who.[key]} of [player]. */
internal fun paperPlayerValue(
    player: Player,
    key: String,
): String? =
    when (key) {
        "health" -> plainNumber(player.health)
        "max_health" -> player.getAttribute(Attribute.MAX_HEALTH)?.value?.let(::plainNumber)
        "food" -> player.foodLevel.toString()
        "level" -> player.level.toString()
        "x" -> player.location.blockX.toString()
        "y" -> player.location.blockY.toString()
        "z" -> player.location.blockZ.toString()
        "world" -> player.world.worldId()
        "gamemode" -> player.gameMode.name.lowercase()
        "item" ->
            shortId(
                player.inventory.itemInMainHand.type.key
                    .toString(),
            )
        "item_count" ->
            player.inventory.itemInMainHand
                .let { if (it.type.isAir) 0 else it.amount }
                .toString()
        else -> null
    }

/**
 * The clock {world.time} and {world.day} read in [world]: its own, or the overworld's when it has no day
 * cycle, like the Nether and the End.
 */
private fun dayClockTime(world: World): Long =
    if (world.defaultClock != null && !world.isFixedTime) world.fullTime else world.getFullTime(WorldClocks.OVERWORLD)

/** The {world.[key]} of [world]. */
internal fun paperWorldValue(
    world: World,
    key: String,
): String? =
    when (key) {
        "time" -> Math.floorMod(dayClockTime(world), TICKS_PER_DAY).toString()
        "day" -> Math.floorDiv(dayClockTime(world), TICKS_PER_DAY).toString()
        "weather" ->
            when {
                !world.hasStorm() -> "clear"
                world.isThundering -> "thunder"
                else -> "rain"
            }
        "difficulty" -> world.difficulty.name.lowercase()
        else -> null
    }
