package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CALL
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_ITEM
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_EFFECT
import dev.ilgax.venus.protocol.EVENT_ACTION_GIVE
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KICK
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_ADD
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_CLEAR
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_REMOVE
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_READ
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_SOUND
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELEPORT
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_TITLE
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_IN_LIST
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_PICK_NUMBER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_ADVANCEMENT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_BREAK
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_PLACE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_DEATH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_KILL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_VARIABLE_CHANGE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.EventValues
import dev.ilgax.venus.protocol.MAX_EVENT_CALL_DEPTH
import dev.ilgax.venus.protocol.MAX_EVENT_EACH_PLAYERS
import dev.ilgax.venus.protocol.MAX_EVENT_EFFECT_LEVEL
import dev.ilgax.venus.protocol.MAX_EVENT_EFFECT_SECONDS
import dev.ilgax.venus.protocol.MAX_EVENT_GIVE_COUNT
import dev.ilgax.venus.protocol.MAX_EVENT_WAIT_SECONDS
import dev.ilgax.venus.protocol.MAX_PROFILE_SECONDS
import dev.ilgax.venus.protocol.MIN_PROFILE_SECONDS
import dev.ilgax.venus.protocol.flattenEventActions
import dev.ilgax.venus.protocol.isEventVariable
import dev.ilgax.venus.protocol.splitEventScriptArgs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.IdentityHashMap
import kotlin.math.floor
import kotlin.random.Random

/** The values a test fills in for what only the live server knows. */
data class EventTestSamples(
    val player: String = "Steve",
    val online: String = "3",
    val tps: String = "19.8",
    val message: String = "hello",
    /** Whether [player] is an operator. */
    val isOp: Boolean = false,
    /** Changed samples by tag, e.g. `event.killer`, and [READ_ANSWER]. */
    val values: Map<String, String> = emptyMap(),
) {
    /** The sample of [key], changed or not. */
    fun value(key: String): String = values[key] ?: DEFAULTS[key].orEmpty()

    companion object {
        /** What a read block's command answers. */
        const val READ_ANSWER = "read"

        val DEFAULTS: Map<String, String> =
            mapOf(
                "event.killer" to "Alex",
                "event.cause" to "Steve was slain by Alex",
                "event.target" to "zombie",
                "event.block" to "stone",
                "event.advancement" to "minecraft:story/mine_stone",
                "event.title" to "Stone Age",
                "event.args" to "hello",
                "event.value" to "1",
                "event.old" to "0",
                "event.body" to "name=Alex",
                READ_ANSWER to "20",
                "who.health" to "20",
                "who.max_health" to "20",
                "who.food" to "20",
                "who.level" to "0",
                "who.x" to "0",
                "who.y" to "64",
                "who.z" to "0",
                "who.world" to "overworld",
                "who.gamemode" to "survival",
                "who.item" to "stone",
                "who.item_count" to "1",
                "world.time" to "6000",
                "world.day" to "1",
                "world.weather" to "clear",
                "world.difficulty" to "normal",
            )

        /** The samples beyond the usual ones a test offers to change, as tag and label. */
        fun editable(
            trigger: String?,
            reads: Boolean,
        ): List<Pair<String, String>> {
            val own =
                when (trigger) {
                    EVENT_TRIGGER_PLAYER_DEATH -> listOf("event.killer" to "Killer", "event.cause" to "Cause")
                    EVENT_TRIGGER_PLAYER_KILL -> listOf("event.target" to "Target")
                    EVENT_TRIGGER_BLOCK_BREAK, EVENT_TRIGGER_BLOCK_PLACE -> listOf("event.block" to "Block")
                    EVENT_TRIGGER_ADVANCEMENT -> listOf("event.advancement" to "Id", "event.title" to "Title")
                    EVENT_TRIGGER_COMMAND -> listOf("event.args" to "Args")
                    EVENT_TRIGGER_VARIABLE_CHANGE -> listOf("event.value" to "Value", "event.old" to "Old")
                    EVENT_TRIGGER_WEB_REQUEST -> listOf("event.body" to "Body")
                    else -> emptyList()
                }
            return if (reads) own + (READ_ANSWER to "Answer") else own
        }
    }
}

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
 * Follows a rule's blocks the way the server would, with [samples] for what only it knows and nothing done for
 * real: commands, messages and player blocks are only listed, waits are skipped, and variables and lists live in
 * memory and start empty. Own blocks come from [blocks]. Text and conditions go through [EventValues], and steps
 * are counted as the server counts them. One instance is one run.
 */
class EventTestRun(
    private val samples: EventTestSamples,
    private val rule: String,
    private val time: String,
    private val random: Random,
    private val limits: EventLimits = EventLimits.LEGACY,
    private val blocks: Map<String, EventBlockDef> = emptyMap(),
    private val trigger: EventTrigger? = null,
) {
    /** The blocks being run: the rule's own, or those of an own block called with [inputs]. */
    private class Frame(
        actions: List<EventAction>,
        val name: String? = null,
        val inputs: Map<String, String> = emptyMap(),
    ) {
        val numbers =
            IdentityHashMap<EventAction, Int>().also { map ->
                flattenEventActions(actions).forEachIndexed { index, action -> map[action] = index + 1 }
            }
    }

    private val lines = mutableListOf<EventTestLine>()
    private val counts = mutableMapOf<Int, Int>()
    private val variables = mutableMapOf<String, String>()
    private val lists = mutableMapOf<String, MutableList<String>>()
    private val placeholders = mutableMapOf<String, String>()
    private var player = samples.player
    private var steps = 0
    private var calls = 0

    /** Set by a Stop block or the step cap. */
    private var over = false

    fun run(actions: List<EventAction>): EventTestResult {
        fillTrigger()
        list(actions, 0, Frame(actions))
        if (lines.isEmpty()) line("Nothing: the rule has no actions yet.", 0)
        return EventTestResult(lines, counts)
    }

    /** The details the server sets for the rule's trigger. */
    private fun fillTrigger() {
        val kind = trigger?.kind ?: return

        fun detail(name: String) {
            placeholders["event.$name"] = samples.value("event.$name")
        }

        fun place(
            world: String,
            x: Int,
            y: Int,
            z: Int,
        ) {
            placeholders += mapOf("event.world" to world, "event.x" to "$x", "event.y" to "$y", "event.z" to "$z")
        }
        when (kind) {
            EVENT_TRIGGER_PLAYER_DEATH -> {
                detail("killer")
                detail("cause")
            }
            EVENT_TRIGGER_PLAYER_KILL -> detail("target")
            EVENT_TRIGGER_BLOCK_BREAK, EVENT_TRIGGER_BLOCK_PLACE -> {
                detail("block")
                place("overworld", 0, SAMPLE_Y, 0)
            }
            EVENT_TRIGGER_AREA_ENTER -> {
                val area = trigger.area
                if (area == null) place("overworld", 0, SAMPLE_Y, 0) else place(area.world, area.x1, area.y1, area.z1)
            }
            EVENT_TRIGGER_ADVANCEMENT -> {
                detail("advancement")
                detail("title")
            }
            EVENT_TRIGGER_COMMAND -> {
                val args = samples.value("event.args").trim()
                val words = args.split(SPACES).filter { it.isNotEmpty() }
                placeholders["event.args"] = args
                for (index in 1..COMMAND_ARGS) placeholders["event.arg$index"] = words.getOrElse(index - 1) { "" }
            }
            EVENT_TRIGGER_VARIABLE_CHANGE -> {
                detail("value")
                detail("old")
                variables[key(trigger.text)] = samples.value("event.value")
                if (!trigger.text.startsWith(PLAYER_PREFIX)) player = ""
            }
            EVENT_TRIGGER_WEB_REQUEST -> {
                player = ""
                val body = samples.value("event.body")
                placeholders["event.body"] = body.take(MAX_BODY)
                placeholders += webFields(body)
            }
        }
    }

    /** `{web.…}` from a sample body: the plain values of a JSON object, or of a form such as `a=1&b=2`. */
    private fun webFields(body: String): Map<String, String> {
        val json = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val fields =
            json?.entries?.mapNotNull { (name, value) -> (value as? JsonPrimitive)?.let { name to it.content } }
                ?: body.split('&').filter { '=' in it }.map { it.substringBefore('=') to it.substringAfter('=') }
        return fields.associate { (name, value) -> "web." + name.lowercase().replace(NOT_FIELD, "_") to value }
    }

    private fun line(
        text: String,
        depth: Int,
    ) {
        if (lines.size < MAX_LINES) lines += EventTestLine(text, depth)
        if (lines.size == MAX_LINES) lines += EventTestLine("… and more; the list stops here.", 0)
    }

    /** Counts one of the server's steps; false once the run is over. */
    private fun step(): Boolean {
        if (over) return false
        if (++steps > limits.steps) {
            over = true
            // Added past MAX_LINES too, so a run that was cut off always says so.
            lines += EventTestLine("Stopped after ${limits.steps} blocks: check the repeat blocks.", 0)
        }
        return !over
    }

    private fun list(
        actions: List<EventAction>,
        depth: Int,
        frame: Frame,
    ) {
        for (action in actions) {
            if (!step()) return
            val number = frame.numbers.getValue(action)
            // Only the rule's own blocks are marked in the editor.
            if (frame.name == null) counts[number] = (counts[number] ?: 0) + 1
            when (action.kind) {
                EVENT_ACTION_IF -> branch(action, depth, frame)
                EVENT_ACTION_REPEAT -> repeat(action, depth, frame)
                EVENT_ACTION_EACH_PLAYER -> eachPlayer(action, depth, frame)
                EVENT_ACTION_UNTIL -> until(action, depth, frame)
                EVENT_ACTION_EACH_ITEM -> eachItem(action, depth, frame)
                EVENT_ACTION_CALL -> call(action, depth, frame)
                else -> plain(action, depth, frame)
            }
        }
    }

    private fun where(
        frame: Frame,
        action: EventAction,
    ): String {
        val number = frame.numbers.getValue(action)
        return frame.name?.let { "\"$it\" block $number" } ?: "Block $number"
    }

    /**
     * The number a box holds: [plain], or what [value] gives when it isn't empty, rounded and kept in [range].
     * Null, after saying why, when that isn't a number.
     */
    private fun number(
        frame: Frame,
        action: EventAction,
        depth: Int,
        plain: Int,
        value: String,
        range: IntRange,
    ): Int? {
        if (value.isEmpty()) return plain.coerceIn(range)
        val text = fill(value, frame).trim()
        val read = text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
        if (read == null) {
            line("${where(frame, action)}: \"$text\" isn't a number.", depth)
            return null
        }
        return floor(read + 0.5).coerceIn(range.first.toDouble(), range.last.toDouble()).toInt()
    }

    private fun branch(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ) {
        val condition = action.condition ?: EventCondition()
        val (holds, chance) = judge(condition, frame)
        line("If ${describe(condition)}: ${if (holds) "yes" else "no"}$chance", depth)
        if (holds) {
            list(action.body, depth + 1, frame)
            // The server jumps over an else.
            if (action.otherwise.isNotEmpty()) step()
        } else {
            list(action.otherwise, depth + 1, frame)
        }
    }

    private fun repeat(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ) {
        val times = number(frame, action, depth, action.times, action.timesValue, 1..limits.repeat) ?: return
        line("Repeat $times times", depth)
        var turn = 0
        while (turn < times && !over) {
            turn++
            line("Turn $turn", depth + 1)
            list(action.body, depth + 2, frame)
            step()
        }
    }

    /** Who is online in the test: [EventTestSamples.player] and as many others as the sample count says. */
    private fun online(): List<String> {
        val count = samples.online.trim().toIntOrNull() ?: 0
        return (listOf(samples.player) + OTHER_PLAYERS).distinct().filter { it.isNotBlank() }.take(count.coerceIn(0, MAX_PLAYERS))
    }

    private fun eachPlayer(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ) {
        val names = online().take(MAX_EVENT_EACH_PLAYERS)
        line(if (names.isEmpty()) "For each online player: nobody is online" else "For each online player", depth)
        val previous = player
        for (name in names) {
            if (over) break
            player = name
            line("For $name", depth + 1)
            list(action.body, depth + 2, frame)
            step()
        }
        player = previous
    }

    private fun eachItem(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ) {
        val items = items(action.variable).toList()
        line("For each item of ${action.variable}" + if (items.isEmpty()) ": it is empty" else "", depth)
        val item = placeholders["loop.item"]
        val index = placeholders["loop.index"]
        items.forEachIndexed { at, value ->
            if (over) return@forEachIndexed
            placeholders["loop.item"] = value
            placeholders["loop.index"] = "${at + 1}"
            line("Item ${at + 1}: $value", depth + 1)
            list(action.body, depth + 2, frame)
            step()
        }
        restore("loop.item", item)
        restore("loop.index", index)
    }

    private fun restore(
        name: String,
        value: String?,
    ) {
        if (value == null) placeholders.remove(name) else placeholders[name] = value
    }

    private fun call(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ) {
        val block = blocks[action.block]
        if (block == null) {
            line("${where(frame, action)}: that block of yours no longer exists.", depth)
            return
        }
        if (calls >= MAX_EVENT_CALL_DEPTH) {
            line("${where(frame, action)}: blocks call each other more than $MAX_EVENT_CALL_DEPTH deep.", depth)
            return
        }
        val inputs = block.inputs.associateWith { name -> action.inputs[name]?.let { fill(it, frame) }.orEmpty() }
        val with = inputs.entries.joinToString(", ") { "${it.key}: ${it.value}" }
        line("Do ${block.name}" + if (with.isEmpty()) "" else " ($with)", depth)
        calls++
        list(block.actions, depth + 1, Frame(block.actions, block.name, inputs))
        calls--
    }

    private fun until(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ) {
        val condition = action.condition ?: EventCondition()
        var turns = 0
        // The step the block itself took is the first check.
        while (!over) {
            val (holds, chance) = judge(condition, frame)
            line("Repeat until ${describe(condition)}: ${if (holds) "yes" else "not yet"}$chance", depth)
            if (holds) return
            if (turns >= limits.repeat) {
                line("Stopped after ${limits.repeat} turns", depth)
                return
            }
            turns++
            line("Turn $turns", depth + 1)
            list(action.body, depth + 2, frame)
            step()
            step()
        }
    }

    private fun plain(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ) {
        if (action.kind == EVENT_ACTION_SCRIPT) {
            // Split before filling, as the server does.
            val args = splitEventScriptArgs(action.text).joinToString(", ") { fill(it, frame) }
            line("Run the script ${action.script}" + if (args.isEmpty()) "" else " with $args", depth)
            return
        }
        val text = fill(action.text, frame)
        val said =
            when (action.kind) {
                EVENT_ACTION_COMMAND -> "Run /${text.trim().removePrefix("/")}"
                EVENT_ACTION_BROADCAST -> "Say to everyone: $text"
                EVENT_ACTION_TELL -> "Tell ${fill(action.target, frame).trim()}: $text"
                EVENT_ACTION_WEBHOOK -> "Post to webhook ${action.webhook}: $text"
                EVENT_ACTION_WAIT -> {
                    val seconds = number(frame, action, depth, action.seconds, action.secondsValue, 1..MAX_EVENT_WAIT_SECONDS) ?: return
                    "Wait ${EventsModel.formatSeconds(seconds)}, skipped"
                }
                EVENT_ACTION_PROFILE -> {
                    val range = MIN_PROFILE_SECONDS..MAX_PROFILE_SECONDS
                    val seconds = number(frame, action, depth, action.seconds, action.secondsValue, range) ?: return
                    "Profile the server for ${EventsModel.formatSeconds(seconds)}, skipped"
                }
                EVENT_ACTION_BACKUP -> "Make a backup"
                EVENT_ACTION_SET -> set(action.variable, clean(text))
                EVENT_ACTION_CHANGE -> change(action.variable, text)
                EVENT_ACTION_STOP -> "Stop here"
                EVENT_ACTION_READ -> read(action, text, frame)
                EVENT_ACTION_LIST_ADD -> addItem(action.variable, clean(text))
                EVENT_ACTION_LIST_REMOVE -> removeItem(action.variable, fill(action.amount, frame).trim(), where(frame, action))
                EVENT_ACTION_LIST_CLEAR -> clearList(action.variable)
                EVENT_ACTION_GIVE, EVENT_ACTION_TELEPORT, EVENT_ACTION_TITLE,
                EVENT_ACTION_SOUND, EVENT_ACTION_EFFECT, EVENT_ACTION_KICK,
                -> playerBlock(action, depth, frame) ?: return
                else -> action.kind
            }
        line(said, depth)
        if (action.kind == EVENT_ACTION_STOP) over = true
    }

    private fun read(
        action: EventAction,
        command: String,
        frame: Frame,
    ): String {
        val answer = samples.value(EventTestSamples.READ_ANSWER)
        val ran = "Read /${command.trim().removePrefix("/")}"
        val value =
            if (action.pick == EVENT_PICK_NUMBER) {
                val found =
                    FIRST_NUMBER.find(answer)?.groupValues?.get(1)
                        ?: return "$ran: ${where(frame, action)}: the answer has no number."
                EventValues.formatNumber(found.toDouble())
            } else {
                answer.take(MAX_VALUE)
            }
        return "$ran. ${set(action.variable, value)}"
    }

    /** The line a player block is listed as, or null when it is skipped (after saying why). */
    private fun playerBlock(
        action: EventAction,
        depth: Int,
        frame: Frame,
    ): String? {
        fun problem(message: String): String = "${where(frame, action)}: $message"
        val seconds =
            if (action.kind == EVENT_ACTION_EFFECT) {
                number(frame, action, depth, action.seconds, action.secondsValue, 1..MAX_EVENT_EFFECT_SECONDS) ?: return null
            } else {
                0
            }
        val asked = fill(action.target, frame).trim()
        val names = online()
        val who =
            names.firstOrNull { it.equals(asked, ignoreCase = true) }
                ?: return problem("${asked.ifEmpty { "Nobody" }} isn't online.")
        val text = fill(action.text, frame).trim()

        /** The amount box from 1 to [max], 1 when empty. */
        fun amount(max: Int): Int? =
            if (action.amount.isBlank()) 1 else fill(action.amount, frame).trim().toIntOrNull()?.takeIf { it in 1..max }
        return when (action.kind) {
            EVENT_ACTION_GIVE -> {
                if (!ID.matches(text.substringBefore('['))) return problem("\"$text\" isn't an item.")
                val count = amount(MAX_EVENT_GIVE_COUNT) ?: return problem("Give 1 to $MAX_EVENT_GIVE_COUNT of them.")
                "Give $who $count × $text"
            }
            EVENT_ACTION_TELEPORT -> {
                val parts = text.split(SPACES)
                val to =
                    if (parts.size == 3 && parts.all(COORDINATE::matches)) {
                        parts.joinToString(" ")
                    } else {
                        names.firstOrNull { it.equals(text, ignoreCase = true) }
                            ?: return problem("\"$text\" isn't x y z or an online player.")
                    }
                "Teleport $who to $to"
            }
            EVENT_ACTION_TITLE -> {
                val sub = fill(action.extra, frame).trim()
                "Show $who the title $text" + if (sub.isEmpty()) "" else " / $sub"
            }
            EVENT_ACTION_SOUND -> if (ID.matches(text)) "Play $text to $who" else problem("\"$text\" isn't a sound.")
            EVENT_ACTION_EFFECT -> {
                if (!ID.matches(text)) return problem("\"$text\" isn't an effect.")
                val level = amount(MAX_EVENT_EFFECT_LEVEL) ?: return problem("The level must be 1 to $MAX_EVENT_EFFECT_LEVEL.")
                "Give $who $text level $level for ${EventsModel.formatSeconds(seconds)}"
            }
            else -> "Kick $who" + if (text.isEmpty()) "" else ": $text"
        }
    }

    /** Where [name]'s value or list lives: per-player ones under the current {player}. */
    private fun key(name: String): String = if (name.startsWith(PLAYER_PREFIX)) "$name:${player.lowercase()}" else name

    private fun noPlayer(name: String): Boolean = name.startsWith(PLAYER_PREFIX) && player.isBlank()

    private fun set(
        name: String,
        value: String,
    ): String {
        if (noPlayer(name)) return "$name needs a player"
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
        if (noPlayer(name)) return "$name needs a player"
        variables[key(name)] = next
        return "Add ${amount.trim()} to {$name}: now $next"
    }

    private fun items(name: String): List<String> = lists[key(name)].orEmpty()

    private fun addItem(
        name: String,
        value: String,
    ): String {
        if (noPlayer(name)) return "$name needs a player"
        val items = lists.getOrPut(key(name)) { mutableListOf() }
        if (items.size >= MAX_ITEMS) return "$name is full"
        items += value.take(MAX_VALUE)
        return "Add $value to the list $name"
    }

    private fun removeItem(
        name: String,
        written: String,
        where: String,
    ): String {
        val position = written.toIntOrNull() ?: return "$where: \"$written\" isn't a position."
        if (noPlayer(name)) return "$where: $name needs a player"
        val items = lists[key(name)]
        if (items == null || position !in 1..items.size) return "$where: $name has no item $position."
        items.removeAt(position - 1)
        return "Remove item $position from the list $name"
    }

    private fun clearList(name: String): String {
        if (noPlayer(name)) return "$name needs a player"
        lists.remove(key(name))
        return "Clear the list $name"
    }

    private fun clean(value: String): String = value.filterNot { it.isISOControl() }

    private fun value(
        name: String,
        frame: Frame,
    ): String? {
        placeholders[name]?.let { return it }
        return when (name) {
            "player" -> player
            "message" -> samples.message
            "online" -> samples.online
            "tps" -> samples.tps
            "mspt" -> "12"
            "time" -> time
            "rule" -> rule
            "link" -> "https://spark.lucko.me/example"
            "backup" -> "backup-example.zip"
            else -> {
                val rest = name.substringAfter('.', "")
                when (name.substringBefore('.', "")) {
                    "input" -> frame.inputs[rest]
                    "who" -> if (player.isNotEmpty()) samples.value(name) else null
                    "world" -> samples.value(name).ifEmpty { null }
                    "score" -> if (player.isNotEmpty()) "0" else null
                    else -> if (isEventVariable(name)) variables[key(name)].orEmpty() else null
                }
            }
        }
    }

    private fun fill(
        text: String,
        frame: Frame,
    ): String =
        EventValues.fill(
            text,
            { value(it, frame) },
            { from, to -> random.nextLong(from.toLong(), to.toLong() + 1).toInt() },
            ::listNamed,
        )

    private fun listNamed(name: String): List<String> = if (isEventVariable(name)) items(name) else emptyList()

    /** Whether [condition] holds, and what to add to its line about the chances that were rolled. */
    private fun judge(
        condition: EventCondition,
        frame: Frame,
    ): Pair<Boolean, String> {
        val rolls = mutableListOf<Double>()
        val holds =
            EventValues.holds(
                condition,
                { fill(it, frame) },
                { samples.isOp && it.equals(samples.player, ignoreCase = true) },
                { random.nextDouble(100.0).also(rolls::add) },
                ::listNamed,
            )
        // Tests are judged in order until one decides, so the rolls belong to the first chance tests.
        val chances = (listOf(condition) + condition.more).filter { it.kind == EVENT_CONDITION_CHANCE }
        val notes =
            rolls.zip(chances).joinToString("") { (roll, test) ->
                if (roll < (fill(test.right, frame).trim().toDoubleOrNull() ?: 0.0)) " (chance: came up)" else " (chance: didn't)"
            }
        return holds to notes
    }

    private fun describe(condition: EventCondition): String =
        (listOf(condition) + condition.more).joinToString(" ${condition.join} ") { test ->
            val words =
                when (test.kind) {
                    EVENT_CONDITION_OP -> "${test.left} is an operator"
                    EVENT_CONDITION_CHANCE -> "${test.right}% chance"
                    EVENT_CONDITION_IN_LIST -> "${test.left} is in ${test.right}"
                    else -> "${test.left} ${test.op} ${test.right}"
                }
            if (test.not) "not $words" else words
        }

    private companion object {
        const val PLAYER_PREFIX = "player."
        const val MAX_VALUE = 256
        const val MAX_BODY = 1_000
        const val MAX_ITEMS = 500
        const val MAX_PLAYERS = 10
        const val MAX_LINES = 2_000
        const val COMMAND_ARGS = 9
        const val SAMPLE_Y = 64
        val OTHER_PLAYERS = listOf("Alex", "Sam", "Kai", "Noor", "Mia", "Leo", "Ada", "Omar", "Zoe")
        val SPACES = Regex("\\s+")
        val NOT_FIELD = Regex("[^a-z0-9_]")
        val ID = Regex("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+")
        val COORDINATE = Regex("~|~?-?\\d{1,9}(?:\\.\\d{1,17})?")

        /** The first number standing on its own, without an NBT type suffix such as the f of 20.0f. */
        val FIRST_NUMBER = Regex("(?<![A-Za-z0-9_.])(-?\\d+(?:\\.\\d+)?)(?:[bBsSlLfFdD])?(?![A-Za-z0-9_]|\\.\\d)")
    }
}
