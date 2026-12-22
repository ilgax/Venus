package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EventArea
import dev.ilgax.venus.protocol.EventRule
import kotlin.math.floor

/** Who is inside which area rule's box, so the rule fires only when someone walks in. Server thread only. */
internal class EventAreas {
    private class Watched(
        val area: EventArea,
    ) {
        /** By lower-case player name. */
        val inside = mutableMapOf<String, Boolean>()
    }

    private val watched = mutableMapOf<String, Watched>()

    /**
     * Compares [positions] with the last look and returns who walked into which of [rules]. A player seen for
     * the first time is only noted.
     */
    fun update(
        rules: List<EventRule>,
        positions: List<EventPlayerPosition>,
    ): List<Pair<EventRule, EventPlayerPosition>> {
        watched.keys.retainAll(rules.mapTo(mutableSetOf()) { it.id })
        val entered = mutableListOf<Pair<EventRule, EventPlayerPosition>>()
        val present = positions.mapTo(mutableSetOf()) { it.name.lowercase() }
        rules.forEach { rule ->
            val area = rule.trigger.area ?: return@forEach
            val state = watched[rule.id]?.takeIf { it.area == area } ?: Watched(area).also { watched[rule.id] = it }
            state.inside.keys.retainAll(present)
            positions.forEach { position ->
                val now = contains(area, position)
                if (state.inside.put(position.name.lowercase(), now) == false && now) entered += rule to position
            }
        }
        return entered
    }

    fun forget(player: String) {
        watched.values.forEach { it.inside.remove(player.lowercase()) }
    }

    fun clear() = watched.clear()

    private fun contains(
        area: EventArea,
        position: EventPlayerPosition,
    ): Boolean =
        position.world.removePrefix("minecraft:").equals(area.world.removePrefix("minecraft:"), ignoreCase = true) &&
            within(position.x, area.x1, area.x2) &&
            within(position.y, area.y1, area.y2) &&
            within(position.z, area.z1, area.z2)

    /** Whether the block holding [value] is between the two corners, both included. */
    private fun within(
        value: Double,
        a: Int,
        b: Int,
    ): Boolean = floor(value).toInt() in minOf(a, b)..maxOf(a, b)
}
