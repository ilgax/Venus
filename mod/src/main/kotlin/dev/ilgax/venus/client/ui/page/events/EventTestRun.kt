package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventValues
import dev.ilgax.venus.protocol.MAX_EVENT_REPEAT
import dev.ilgax.venus.protocol.MAX_EVENT_RUN_STEPS
import dev.ilgax.venus.protocol.flattenEventActions
import dev.ilgax.venus.protocol.isEventVariable
import dev.ilgax.venus.protocol.splitEventScriptArgs
import java.util.IdentityHashMap
import kotlin.random.Random

/** The values a test fills in for what only the live server knows. */
data class EventTestSamples(
    val player: String = "Steve",
    val online: String = "3",
    val tps: String = "19.8",
    val message: String = "hello",
    /** Whether [player] is an operator. */
    val isOp: Boolean = false,
)

/** One line of a test's list, [depth] levels of blocks and loop turns in. */
data class EventTestLine(
    val text: String,
    val depth: Int,
)

/** What a test came to: the lines, and how often each block ran, by its number as the editor counts them. */
class EventTestResult(
    val lines: List<EventTestLine>,
    val counts: Map<Int, Int>,
)

/**
 * Follows a rule's blocks the way the server would, with [samples] for the placeholders and nothing done for
 * real: commands, messages and the like are only listed, waits are skipped, and variables live in memory and
 * start empty. Text and conditions go through [EventValues], and steps are counted as the server counts them.
 * One instance is one run.
 */
class EventTestRun(
    private val samples: EventTestSamples,
    private val rule: String,
    private val time: String,
    private val random: Random,
) {
    private val lines = mutableListOf<EventTestLine>()
    private val counts = mutableMapOf<Int, Int>()
    private val variables = mutableMapOf<String, String>()
    private val numbers = IdentityHashMap<EventAction, Int>()
    private var player = samples.player
    private var steps = 0

    /** Set by a Stop block or the step cap. */
    private var over = false

    fun run(actions: List<EventAction>): EventTestResult {
        flattenEventActions(actions).forEachIndexed { index, action -> numbers[action] = index + 1 }
        list(actions, 0)
        if (lines.isEmpty()) line("Nothing: the rule has no actions yet.", 0)
        return EventTestResult(lines, counts)
    }

    private fun line(
        text: String,
        depth: Int,
    ) {
        lines += EventTestLine(text, depth)
    }

    /** Counts one of the server's steps; false once the run is over. */
    private fun step(): Boolean {
        if (over) return false
        if (++steps > MAX_EVENT_RUN_STEPS) {
            over = true
            line("Stopped after $MAX_EVENT_RUN_STEPS blocks: check the repeat blocks.", 0)
        }
        return !over
    }

    private fun list(
        actions: List<EventAction>,
        depth: Int,
    ) {
        for (action in actions) {
            if (!step()) return
            val number = numbers.getValue(action)
            counts[number] = (counts[number] ?: 0) + 1
            when (action.kind) {
                EVENT_ACTION_IF -> branch(action, depth)
                EVENT_ACTION_REPEAT -> repeat(action, depth)
                EVENT_ACTION_EACH_PLAYER -> eachPlayer(action, depth)
                EVENT_ACTION_UNTIL -> until(action, depth)
                else -> plain(action, depth)
            }
        }
    }

    private fun branch(
        action: EventAction,
        depth: Int,
    ) {
        val condition = action.condition ?: EventCondition()
        val (holds, chance) = judge(condition)
        line("If ${describe(condition)}: ${if (holds) "yes" else "no"}$chance", depth)
        if (holds) {
            list(action.body, depth + 1)
            // The server jumps over an else.
            if (action.otherwise.isNotEmpty()) step()
        } else {
            list(action.otherwise, depth + 1)
        }
    }

    private fun repeat(
        action: EventAction,
        depth: Int,
    ) {
        line("Repeat ${action.times} times", depth)
        var turn = 0
        while (turn < action.times && !over) {
            turn++
            line("Turn $turn", depth + 1)
            list(action.body, depth + 2)
            step()
        }
    }

    private fun eachPlayer(
        action: EventAction,
        depth: Int,
    ) {
        val count = samples.online.trim().toIntOrNull() ?: 0
        val names = (listOf(samples.player) + OTHER_PLAYERS).distinct().take(count.coerceIn(0, MAX_PLAYERS))
        line(if (names.isEmpty()) "For each online player: nobody is online" else "For each online player", depth)
        val previous = player
        for (name in names) {
            if (over) break
            player = name
            line("For $name", depth + 1)
            list(action.body, depth + 2)
            step()
        }
        player = previous
    }

    private fun until(
        action: EventAction,
        depth: Int,
    ) {
        val condition = action.condition ?: EventCondition()
        var turns = 0
        // The step the block itself took is the first check.
        while (!over) {
            val (holds, chance) = judge(condition)
            line("Repeat until ${describe(condition)}: ${if (holds) "yes" else "not yet"}$chance", depth)
            if (holds) return
            if (turns >= MAX_EVENT_REPEAT) {
                line("Stopped after $MAX_EVENT_REPEAT turns", depth)
                return
            }
            turns++
            line("Turn $turns", depth + 1)
            list(action.body, depth + 2)
            step()
            step()
        }
    }

    private fun plain(
        action: EventAction,
        depth: Int,
    ) {
        if (action.kind == EVENT_ACTION_SCRIPT) {
            // Split before filling, as the server does.
            val args = splitEventScriptArgs(action.text).joinToString(", ", transform = ::fill)
            line("Run the script ${action.script}" + if (args.isEmpty()) "" else " with $args", depth)
            return
        }
        val text = fill(action.text)
        line(
            when (action.kind) {
                EVENT_ACTION_COMMAND -> "Run /${text.trim().removePrefix("/")}"
                EVENT_ACTION_BROADCAST -> "Say to everyone: $text"
                EVENT_ACTION_TELL -> "Tell ${fill(action.target).trim()}: $text"
                EVENT_ACTION_WEBHOOK -> "Post to webhook ${action.webhook}: $text"
                EVENT_ACTION_WAIT -> "Wait ${EventsModel.formatSeconds(action.seconds)}, skipped"
                EVENT_ACTION_PROFILE -> "Profile the server for ${EventsModel.formatSeconds(action.seconds)}, skipped"
                EVENT_ACTION_BACKUP -> "Make a backup"
                EVENT_ACTION_SET -> set(action.variable, text)
                EVENT_ACTION_CHANGE -> change(action.variable, text)
                EVENT_ACTION_STOP -> "Stop here"
                else -> action.kind
            },
            depth,
        )
        if (action.kind == EVENT_ACTION_STOP) over = true
    }

    /** Where [name]'s value lives: per-player ones under the current {player}. */
    private fun key(name: String): String = if (name.startsWith(PLAYER_PREFIX)) "$name:${player.lowercase()}" else name

    private fun set(
        name: String,
        value: String,
    ): String {
        if (name.startsWith(PLAYER_PREFIX) && player.isBlank()) return "$name needs a player"
        variables[key(name)] = value.take(MAX_VALUE)
        return "Set {$name} to $value"
    }

    private fun change(
        name: String,
        amount: String,
    ): String {
        val by = amount.trim().replace(',', '.').toDoubleOrNull() ?: return "\"$amount\" isn't a number"
        val current =
            variables[key(name)]
                .orEmpty()
                .trim()
                .replace(',', '.')
                .toDoubleOrNull() ?: 0.0
        val next = EventValues.formatNumber(current + by)
        if (name.startsWith(PLAYER_PREFIX) && player.isBlank()) return "$name needs a player"
        variables[key(name)] = next
        return "Add ${amount.trim()} to {$name}: now $next"
    }

    private fun fill(text: String): String =
        EventValues.fill(
            text,
            { name ->
                when (name) {
                    "player" -> player
                    "message" -> samples.message
                    "online" -> samples.online
                    "tps" -> samples.tps
                    "mspt" -> "12"
                    "time" -> time
                    "rule" -> rule
                    "link" -> "https://spark.lucko.me/example"
                    "backup" -> "backup-example.zip"
                    else -> if (isEventVariable(name)) variables[key(name)].orEmpty() else null
                }
            },
            { from, to -> random.nextLong(from.toLong(), to.toLong() + 1).toInt() },
        )

    /** Whether [condition] holds, and what to add to its line about the chances that were rolled. */
    private fun judge(condition: EventCondition): Pair<Boolean, String> {
        val rolls = mutableListOf<Double>()
        val holds =
            EventValues.holds(
                condition,
                ::fill,
                { samples.isOp && it.equals(samples.player, ignoreCase = true) },
                { random.nextDouble(100.0).also(rolls::add) },
            )
        // Tests are judged in order until one decides, so the rolls belong to the first chance tests.
        val chances = (listOf(condition) + condition.more).filter { it.kind == EVENT_CONDITION_CHANCE }
        val notes =
            rolls.zip(chances).joinToString("") { (roll, test) ->
                if (roll < (test.right.trim().toDoubleOrNull() ?: 0.0)) " (chance: came up)" else " (chance: didn't)"
            }
        return holds to notes
    }

    private fun describe(condition: EventCondition): String =
        (listOf(condition) + condition.more).joinToString(" ${condition.join} ") { test ->
            val words =
                when (test.kind) {
                    EVENT_CONDITION_OP -> "${test.left} is an operator"
                    EVENT_CONDITION_CHANCE -> "${test.right}% chance"
                    else -> "${test.left} ${test.op} ${test.right}"
                }
            if (test.not) "not $words" else words
        }

    private companion object {
        const val PLAYER_PREFIX = "player."
        const val MAX_VALUE = 256
        const val MAX_PLAYERS = 10
        val OTHER_PLAYERS = listOf("Alex", "Sam", "Kai", "Noor", "Mia", "Leo", "Ada", "Omar", "Zoe")
    }
}
