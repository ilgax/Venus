package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_EFFECT
import dev.ilgax.venus.protocol.EVENT_ACTION_GIVE
import dev.ilgax.venus.protocol.EVENT_ACTION_KICK
import dev.ilgax.venus.protocol.EVENT_ACTION_SOUND
import dev.ilgax.venus.protocol.EVENT_ACTION_TELEPORT
import dev.ilgax.venus.protocol.EVENT_ACTION_TITLE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.MAX_EVENT_EFFECT_LEVEL
import dev.ilgax.venus.protocol.MAX_EVENT_GIVE_COUNT
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The vanilla commands a player block runs, or why it can't run. */
internal class PlayerBlockResult(
    val commands: List<String> = emptyList(),
    val problem: String? = null,
)

/**
 * Turns a player block (give, teleport, title, sound, effect, kick) into vanilla commands. Every filled in
 * part has its shape checked, so a value can't add arguments, and the player is always the exact name of
 * someone online, so selectors are never accepted.
 */
internal class EventPlayerBlocks(
    /** Fills `{…}` in a text; the second argument rewrites each value before it goes in. */
    private val fill: (String, (String) -> String) -> String,
    private val online: () -> List<String>,
) {
    /** [seconds] is the effect's length, already worked out. */
    fun commands(
        action: EventAction,
        seconds: Int,
    ): PlayerBlockResult {
        val asked = filled(action.target)
        val player = find(asked) ?: return problem("${asked.ifEmpty { "Nobody" }} isn't online.")
        if (!PLAYER_NAME.matches(player)) return problem("$player can't be used in a command.")
        return when (action.kind) {
            EVENT_ACTION_GIVE -> give(action, player)
            EVENT_ACTION_TELEPORT -> teleport(action, player)
            EVENT_ACTION_TITLE -> title(action, player)
            EVENT_ACTION_SOUND -> sound(action, player)
            EVENT_ACTION_EFFECT -> effect(action, player, seconds)
            EVENT_ACTION_KICK -> kick(action, player)
            else -> problem("Unknown action ${action.kind}.")
        }
    }

    private fun filled(text: String): String = fill(text) { it }.trim()

    private fun find(name: String): String? = online().firstOrNull { it.equals(name, ignoreCase = true) }

    private fun problem(message: String) = PlayerBlockResult(problem = message)

    private fun run(vararg commands: String) = PlayerBlockResult(commands.toList())

    /** A whole number in the amount box from 1 to [max], or 1 when the box is empty. */
    private fun amount(
        action: EventAction,
        max: Int,
    ): Int? {
        if (action.amount.isBlank()) return 1
        return filled(action.amount).toIntOrNull()?.takeIf { it in 1..max }
    }

    private fun give(
        action: EventAction,
        player: String,
    ): PlayerBlockResult {
        val raw = action.text.trim()
        // The id and the components are filled apart, so a value can't bring components of its own and
        // can't break out of a quoted string inside them.
        val split = raw.indexOf('[').takeIf { it >= 0 } ?: raw.length
        val id = filled(raw.substring(0, split))
        val components = fill(raw.substring(split)) { escape(it) }.trim()
        if (!ID.matches(id) || (components.isNotEmpty() && !isBracketed(components))) {
            return problem("\"${filled(raw)}\" isn't an item.")
        }
        val count = amount(action, MAX_EVENT_GIVE_COUNT) ?: return problem("Give 1 to $MAX_EVENT_GIVE_COUNT of them.")
        return run("give $player $id$components $count")
    }

    private fun escape(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"").replace("'", "\\'")

    /** Whether [text] is one `[…]` group and nothing after it. */
    private fun isBracketed(text: String): Boolean {
        if (!text.startsWith("[")) return false
        var depth = 0
        var quote: Char? = null
        var escaped = false
        text.forEachIndexed { index, char ->
            when {
                escaped -> escaped = false
                quote != null -> {
                    if (char == '\\') escaped = true
                    if (char == quote) quote = null
                }
                char == '"' || char == '\'' -> quote = char
                char in "[{(" -> depth++
                char in "]})" -> {
                    depth--
                    if (depth == 0) return index == text.lastIndex
                }
            }
        }
        return false
    }

    private fun teleport(
        action: EventAction,
        player: String,
    ): PlayerBlockResult {
        val text = filled(action.text)
        val parts = text.split(SPACES)
        val destination =
            if (parts.size == 3 && parts.all(COORDINATE::matches)) {
                parts.joinToString(" ")
            } else {
                find(text)?.takeIf { PLAYER_NAME.matches(it) } ?: return problem("\"$text\" isn't x y z or an online player.")
            }
        return run("execute as $player at $player run tp @s $destination")
    }

    private fun title(
        action: EventAction,
        player: String,
    ): PlayerBlockResult {
        val title = "title $player title ${component(filled(action.text))}"
        val subtitle = filled(action.extra)
        return if (subtitle.isEmpty()) run(title) else run("title $player subtitle ${component(subtitle)}", title)
    }

    /** A text component, escaped as JSON, with `&` color codes turned into the game's own. */
    private fun component(text: String): String =
        buildJsonObject { put("text", COLOR_CODE.replace(text) { "\u00A7${it.groupValues[1].lowercase()}" }) }.toString()

    private fun sound(
        action: EventAction,
        player: String,
    ): PlayerBlockResult {
        val id = filled(action.text)
        if (!ID.matches(id)) return problem("\"$id\" isn't a sound.")
        return run("execute as $player at $player run playsound $id master @s")
    }

    private fun effect(
        action: EventAction,
        player: String,
        seconds: Int,
    ): PlayerBlockResult {
        val id = filled(action.text)
        if (!ID.matches(id)) return problem("\"$id\" isn't an effect.")
        val level = amount(action, MAX_EVENT_EFFECT_LEVEL) ?: return problem("The level must be 1 to $MAX_EVENT_EFFECT_LEVEL.")
        return run("effect give $player $id $seconds ${level - 1}")
    }

    private fun kick(
        action: EventAction,
        player: String,
    ): PlayerBlockResult {
        // The game expands selectors such as @a inside a reason; a full width @ is not one.
        val reason = filled(action.text).replace('@', '\uFF20')
        return run(if (reason.isEmpty()) "kick $player" else "kick $player $reason")
    }

    private companion object {
        val PLAYER_NAME = Regex("[A-Za-z0-9_.*-]{1,32}")
        val ID = Regex("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+")
        val COORDINATE = Regex("~|~?-?\\d{1,9}(?:\\.\\d{1,17})?")
        val COLOR_CODE = Regex("&([0-9a-fk-orA-FK-OR])")
        val SPACES = Regex("\\s+")
    }
}
