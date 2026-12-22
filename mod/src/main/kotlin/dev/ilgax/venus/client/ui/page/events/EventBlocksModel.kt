package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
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
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_CONTROL_KINDS
import dev.ilgax.venus.protocol.EVENT_JOIN_AND
import dev.ilgax.venus.protocol.EVENT_LOGIC_KINDS
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventValues
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import dev.ilgax.venus.protocol.MAX_EVENT_CONDITIONS
import dev.ilgax.venus.protocol.MAX_EVENT_DEPTH
import dev.ilgax.venus.protocol.isEventVariable
import java.util.concurrent.atomic.AtomicInteger

/**
 * One block of the block editor: an action being edited. The editors' text boxes write straight into
 * its fields. If and repeat blocks hold more blocks in [body] (and [otherwise], used while [hasElse]).
 */
class EventBlock(
    var kind: String,
    /** Names the block for as long as the editor lives, whichever list it sits in. */
    val id: Int = nextId.incrementAndGet(),
) {
    var text = ""
    var webhook = ""
    var seconds = ""
    var onlySpikes = false
    var script = ""
    var target = "{player}"
    var variable = ""
    var times = "3"

    /** The tests of an if or repeat-until block, the first always there; [join] is how they combine. */
    val conditions = mutableListOf(ConditionDraft())
    var join = EVENT_JOIN_AND

    /** The first test's parts. */
    var conditionKind by conditions[0]::kind
    var left by conditions[0]::left
    var op by conditions[0]::op
    var right by conditions[0]::right
    var hasElse = false
    val body = mutableListOf<EventBlock>()
    val otherwise = mutableListOf<EventBlock>()

    /** Whether the block holds other blocks. */
    val control: Boolean get() = kind in EVENT_CONTROL_KINDS

    /** A deep copy, a hidden else included; with [keepIds] it stands for the same blocks, otherwise for new ones. */
    fun copy(keepIds: Boolean = false): EventBlock {
        val from = this
        val to = if (keepIds) EventBlock(kind, id) else EventBlock(kind)
        return to.apply {
            text = from.text
            webhook = from.webhook
            seconds = from.seconds
            onlySpikes = from.onlySpikes
            script = from.script
            target = from.target
            variable = from.variable
            times = from.times
            // The first draft stays the one the first test's properties point at.
            conditions[0].take(from.conditions[0])
            conditions += from.conditions.drop(1).map { ConditionDraft().apply { take(it) } }
            join = from.join
            hasElse = from.hasElse
            body += from.body.map { it.copy(keepIds) }
            otherwise += from.otherwise.map { it.copy(keepIds) }
        }
    }

    private companion object {
        val nextId = AtomicInteger()
    }
}

/** One test of a condition being edited. */
class ConditionDraft {
    var kind = EVENT_CONDITION_COMPARE
    var left = ""
    var op = "="
    var right = ""
    var not = false

    fun take(from: ConditionDraft) {
        kind = from.kind
        left = from.left
        op = from.op
        right = from.right
        not = from.not
    }
}

/**
 * A value block of the palette, which drops into a text box: [tag] is what it writes, or, for maths,
 * [wrap] is the operator (or "round") put around the box's last tag.
 */
data class ValueItem(
    val label: String,
    val tag: String = "",
    val wrap: String? = null,
)

/** One text box of a block: how it reads and writes the block, and its hint. */
class FieldBinding(
    val get: () -> String,
    val set: (String) -> Unit,
    val placeholder: String,
)

/** A gap a dragged block can drop into, at [x] and [y] on screen. */
interface DropPoint {
    val x: Int
    val y: Int
}

/** What [EventBlocksModel.toActions] made of the blocks: the actions, or what to tell the user is wrong. */
class BlocksResult(
    val actions: List<EventAction>?,
    val problem: String?,
)

/**
 * The block editor's decisions that need no screen: what each block kind is called and coloured, the
 * palette, which text boxes a block has, turning blocks into actions and back, how a drop is placed
 * and whether it is allowed. Both the classic and the Compose block editor use it, so they stay in step.
 */
object EventBlocksModel {
    /** The boxes every block may have; the tests after a condition's first use the rest of [FIELDS_PER_BLOCK]. */
    const val BASE_FIELDS = 2
    const val FIELDS_PER_BLOCK = BASE_FIELDS * MAX_EVENT_CONDITIONS
    private const val ROUND = "round"
    const val PALETTE_W = 84
    const val PALETTE_NARROW_W = 64
    const val NARROW_W = 300

    /** Narrower condition blocks give each test two lines. */
    const val TEST_WRAP_W = 260
    const val LINE2_H = 18

    /** A further line in a block's header: a test after the first. */
    val LINE_H: Int get() = maxOf(LINE2_H, FIELD_H + 2)
    const val PALETTE_ITEM_H = 15
    const val PALETTE_TITLE_H = 13
    val ROW_H: Int get() = 22 + VenusDimensions.GROW
    val FIELD_H: Int get() = 16 + VenusDimensions.GROW
    const val ELSE_H = 14
    const val FOOT_H = 7
    const val HAT_BUMP_H = 6
    const val HAT_PAD = Space.SM
    const val EMPTY_H = 12
    const val INDENT = 14
    const val GAP = Space.XXS
    const val SMALL = 12
    const val NUMBER_W = 40
    const val DRAG_THRESHOLD = 3
    const val SLOT_TOLERANCE = 6
    const val SCROLL_STEP = 18
    const val STACK_PAD = Space.SM

    /** Room the stack's drawing keeps beside the blocks: its padding and the scrollbar. */
    const val STACK_INSET = Space.MD

    val LABELS: Map<String, String> =
        mapOf(
            EVENT_ACTION_COMMAND to "Command",
            EVENT_ACTION_BROADCAST to "Broadcast",
            EVENT_ACTION_TELL to "Tell",
            EVENT_ACTION_WEBHOOK to "Webhook",
            EVENT_ACTION_WAIT to "Wait",
            EVENT_ACTION_BACKUP to "Backup",
            EVENT_ACTION_PROFILE to "Profile",
            EVENT_ACTION_SCRIPT to "Script",
            EVENT_ACTION_IF to "If",
            EVENT_ACTION_REPEAT to "Repeat",
            EVENT_ACTION_EACH_PLAYER to "Each player",
            EVENT_ACTION_UNTIL to "Repeat until",
            EVENT_ACTION_STOP to "Stop",
            EVENT_ACTION_SET to "Set",
            EVENT_ACTION_CHANGE to "Change",
        )

    /** The palette's groups, in order, with the kinds each one offers. */
    val PALETTE_GROUPS: List<Pair<String, List<String>>> =
        listOf(
            "Do" to listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_BROADCAST, EVENT_ACTION_TELL, EVENT_ACTION_WEBHOOK),
            "Server" to listOf(EVENT_ACTION_WAIT, EVENT_ACTION_BACKUP, EVENT_ACTION_PROFILE, EVENT_ACTION_SCRIPT),
            "Control" to
                listOf(EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL, EVENT_ACTION_STOP),
            "Variables" to listOf(EVENT_ACTION_SET, EVENT_ACTION_CHANGE),
        )

    val CONDITION_LABELS: Map<String, String> =
        mapOf(EVENT_CONDITION_COMPARE to "compare", EVENT_CONDITION_OP to "is op", EVENT_CONDITION_CHANCE to "chance")
    val OP_LABELS: Map<String, String> = mapOf("contains" to "has", "!=" to "≠", ">=" to "≥", "<=" to "≤")

    /** The value blocks every rule has, the maths ones last but for Round. */
    val VALUES: List<ValueItem> =
        listOf(
            ValueItem("Player", "{player}"),
            ValueItem("Message", "{message}"),
            ValueItem("Online", "{online}"),
            ValueItem("TPS", "{tps}"),
            ValueItem("MSPT", "{mspt}"),
            ValueItem("Time", "{time}"),
            ValueItem("Random", "{random(1, 10)}"),
            ValueItem("+", wrap = "+"),
            ValueItem("−", wrap = "-"),
            ValueItem("×", wrap = "*"),
            ValueItem("÷", wrap = "/"),
            ValueItem("Round", wrap = ROUND),
        )

    /** A value block for each variable the rule's Set and Change blocks name, in the order they first appear. */
    fun variableValues(blocks: List<EventBlock>): List<ValueItem> =
        flatten(blocks)
            .filter { it.kind == EVENT_ACTION_SET || it.kind == EVENT_ACTION_CHANGE }
            .map { it.variable.trim() }
            .filter(::isEventVariable)
            .distinct()
            .map { ValueItem(it, "{$it}") }

    /**
     * [text] with [item] dropped into it. A plain value goes at the end, after a space unless the text is empty
     * or ends in one. Maths and Round work on the tag the text ends with, or start from 0 without one.
     */
    fun insertValue(
        text: String,
        item: ValueItem,
    ): String {
        val wrap = item.wrap ?: return append(text, item.tag)
        val open = text.lastIndexOf('{')
        val inside = if (open >= 0 && text.endsWith("}")) text.substring(open + 1, text.length - 1) else null
        if (inside == null || '}' in inside) return append(text, wrapped("0", wrap))
        return text.substring(0, open) + wrapped(inside, wrap)
    }

    private fun wrapped(
        inside: String,
        wrap: String,
    ): String = if (wrap == ROUND) "{round($inside)}" else "{$inside $wrap 1}"

    private fun append(
        text: String,
        tag: String,
    ): String = if (text.isEmpty() || text.endsWith(" ")) text + tag else "$text $tag"

    /** Why text box [offset] of [block] takes no value blocks, or null when it does. */
    fun valueRefusal(
        block: EventBlock,
        offset: Int,
    ): String? {
        val number = "This box takes a plain number"
        return when (block.kind) {
            EVENT_ACTION_WAIT, EVENT_ACTION_PROFILE, EVENT_ACTION_REPEAT -> number
            EVENT_ACTION_SET, EVENT_ACTION_CHANGE -> if (offset == 0) "This box takes a variable name" else null
            EVENT_ACTION_IF, EVENT_ACTION_UNTIL ->
                if (block.conditions.getOrNull(offset / BASE_FIELDS)?.kind == EVENT_CONDITION_CHANCE) number else null
            else -> null
        }
    }

    /** Whether a block of [kind] has a condition. */
    fun hasCondition(kind: String): Boolean = kind == EVENT_ACTION_IF || kind == EVENT_ACTION_UNTIL

    /** Whether any of [blocks], or what they hold, needs a server with event logic. */
    fun needsLogic(blocks: List<EventBlock>): Boolean =
        everything(blocks).any { block ->
            val tests = if (hasCondition(block.kind)) block.conditions else emptyList()
            block.kind in EVENT_LOGIC_KINDS ||
                tests.size > 1 ||
                tests.any { it.not } ||
                (listOf(block.text, block.target) + tests.flatMap { listOf(it.left, it.right) }).any(EventValues::hasExpression)
        }

    /** What a block of [kind] is called; the kind itself for one this client doesn't know. */
    fun label(kind: String): String = LABELS[kind] ?: kind

    /** The colour of a block of [kind]: actions blue, server things purple, control amber, variables red. */
    fun colorOf(kind: String): Int =
        when (kind) {
            EVENT_ACTION_WAIT, EVENT_ACTION_BACKUP, EVENT_ACTION_PROFILE, EVENT_ACTION_SCRIPT -> VenusTheme.BLOCK_SERVER
            EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL, EVENT_ACTION_STOP ->
                VenusTheme.BLOCK_CONTROL
            EVENT_ACTION_SET, EVENT_ACTION_CHANGE -> VenusTheme.BLOCK_VARIABLE
            else -> VenusTheme.BLOCK_ACTION
        }

    /** The palette's groups with only the kinds in [kinds]; groups left empty are dropped. */
    fun paletteGroups(kinds: List<String>): List<Pair<String, List<String>>> =
        PALETTE_GROUPS.map { (title, group) -> title to group.filter { it in kinds } }.filter { it.second.isNotEmpty() }

    /** The label on the chip that cycles a test's kind, the condition's first test unless [index] says. */
    fun conditionLabel(
        block: EventBlock,
        index: Int = 0,
    ): String = CONDITION_LABELS[block.conditions[index].kind] ?: CONDITION_LABELS.getValue(EVENT_CONDITION_COMPARE)

    /** What a comparison is called in its menu. */
    fun opLabel(op: String): String = OP_LABELS[op] ?: op

    /** The next value after [current] in [values], wrapping; [current] itself when there are none. */
    fun <T> next(
        values: List<T>,
        current: T,
    ): T {
        if (values.isEmpty()) return current
        val index = values.indexOf(current)
        return values[(index + 1).mod(values.size)]
    }

    /** A block fresh off the palette, with the defaults its kind starts with. */
    fun newBlock(
        kind: String,
        webhooks: List<String>,
        scripts: List<String>,
    ): EventBlock =
        EventBlock(kind).apply {
            when (kind) {
                EVENT_ACTION_WAIT -> seconds = "60"
                EVENT_ACTION_PROFILE -> seconds = "60"
                EVENT_ACTION_WEBHOOK -> webhook = webhooks.firstOrNull().orEmpty()
                EVENT_ACTION_SCRIPT -> script = scripts.firstOrNull().orEmpty()
                EVENT_ACTION_CHANGE -> text = "1"
                EVENT_ACTION_IF -> {
                    left = "{online}"
                    op = ">"
                    right = "5"
                }
                EVENT_ACTION_UNTIL -> {
                    left = "{coins}"
                    op = ">="
                    right = "10"
                }
            }
        }

    // ---- Text boxes ----

    /** The text boxes [block] has, in order, at most [FIELDS_PER_BLOCK]. */
    fun bindings(block: EventBlock): List<FieldBinding> =
        when (block.kind) {
            EVENT_ACTION_COMMAND -> listOf(FieldBinding({ block.text }, { block.text = it }, "Command, e.g. give {player} bread"))
            EVENT_ACTION_BROADCAST -> listOf(FieldBinding({ block.text }, { block.text = it }, "Message, e.g. &eRestart in 5 minutes"))
            EVENT_ACTION_WEBHOOK -> listOf(FieldBinding({ block.text }, { block.text = it }, "Message, e.g. {player} joined"))
            EVENT_ACTION_TELL ->
                listOf(
                    FieldBinding({ block.target }, { block.target = it }, "{player}"),
                    FieldBinding({ block.text }, { block.text = it }, "Message, e.g. &aWelcome!"),
                )
            EVENT_ACTION_WAIT -> listOf(FieldBinding({ block.seconds }, { block.seconds = it }, "60"))
            EVENT_ACTION_PROFILE -> listOf(FieldBinding({ block.seconds }, { block.seconds = it }, "60"))
            EVENT_ACTION_SCRIPT -> listOf(FieldBinding({ block.text }, { block.text = it }, "Arguments, e.g. {player}"))
            EVENT_ACTION_REPEAT -> listOf(FieldBinding({ block.times }, { block.times = it }, "3"))
            EVENT_ACTION_SET ->
                listOf(
                    FieldBinding({ block.variable }, { block.variable = it }, "coins"),
                    FieldBinding({ block.text }, { block.text = it }, "Value, e.g. 0"),
                )
            EVENT_ACTION_CHANGE ->
                listOf(
                    FieldBinding({ block.variable }, { block.variable = it }, "player.coins"),
                    FieldBinding({ block.text }, { block.text = it }, "1"),
                )
            EVENT_ACTION_IF, EVENT_ACTION_UNTIL -> block.conditions.flatMap(::testBindings)
            else -> emptyList()
        }

    /**
     * The text box at [offset] of [block], or null. A condition's test `n` has its boxes from
     * `n * BASE_FIELDS`, whatever the tests before it need.
     */
    fun binding(
        block: EventBlock,
        offset: Int,
    ): FieldBinding? =
        if (hasCondition(block.kind)) {
            block.conditions.getOrNull(offset / BASE_FIELDS)?.let { testBindings(it).getOrNull(offset % BASE_FIELDS) }
        } else {
            bindings(block).getOrNull(offset)
        }

    private fun testBindings(test: ConditionDraft): List<FieldBinding> =
        when (test.kind) {
            EVENT_CONDITION_OP -> listOf(FieldBinding({ test.left }, { test.left = it }, "{player}"))
            EVENT_CONDITION_CHANCE -> listOf(FieldBinding({ test.right }, { test.right = it }, "25"))
            else ->
                listOf(
                    FieldBinding({ test.left }, { test.left = it }, "{online}"),
                    FieldBinding({ test.right }, { test.right = it }, "5"),
                )
        }

    // ---- Blocks and actions ----

    /** The blocks for [actions], nested like them. */
    fun toBlocks(actions: List<EventAction>): List<EventBlock> = actions.map(::toBlock)

    private fun toBlock(action: EventAction): EventBlock =
        EventBlock(action.kind).apply {
            text = action.text
            webhook = action.webhook
            seconds = if (action.seconds > 0) action.seconds.toString() else ""
            onlySpikes = action.onlySpikes
            script = action.script
            if (action.target.isNotEmpty()) target = action.target
            variable = action.variable
            if (action.times > 0) times = action.times.toString()
            action.condition?.let { condition ->
                conditions[0].take(draft(condition))
                conditions += condition.more.map(::draft)
                join = condition.join
            }
            body += action.body.map(::toBlock)
            otherwise += action.otherwise.map(::toBlock)
            hasElse = action.otherwise.isNotEmpty()
        }

    private fun draft(condition: EventCondition): ConditionDraft =
        ConditionDraft().apply {
            kind = condition.kind
            left = condition.left
            op = condition.op
            right = condition.right
            not = condition.not
        }

    /** The condition [block]'s tests make. */
    fun condition(block: EventBlock): EventCondition {
        val tests = block.conditions.map { EventCondition(it.kind, it.left.trim(), it.op, it.right.trim(), it.not) }
        val more = tests.drop(1)
        return tests.first().copy(join = if (more.isEmpty()) EVENT_JOIN_AND else block.join, more = more)
    }

    /** The blocks as actions, or the first thing wrong (a number that doesn't read) worded for a toast. */
    fun toActions(blocks: List<EventBlock>): BlocksResult {
        var number = 0
        var problem: String? = null

        fun whole(
            at: Int,
            value: String,
            what: String,
        ): Int? {
            val parsed = value.trim().toIntOrNull()
            if (parsed == null && problem == null) problem = "Block $at: $what needs a whole number."
            return parsed
        }

        fun convert(list: List<EventBlock>): List<EventAction> =
            list.map { block ->
                number++
                val at = number
                when (block.kind) {
                    EVENT_ACTION_WAIT, EVENT_ACTION_PROFILE -> {
                        val seconds = whole(at, block.seconds, if (block.kind == EVENT_ACTION_WAIT) "a wait" else "a profile") ?: 0
                        EventAction(block.kind, seconds = seconds, onlySpikes = block.kind == EVENT_ACTION_PROFILE && block.onlySpikes)
                    }
                    EVENT_ACTION_BACKUP, EVENT_ACTION_STOP -> EventAction(block.kind)
                    EVENT_ACTION_WEBHOOK -> EventAction(block.kind, block.text.trim(), block.webhook)
                    EVENT_ACTION_SCRIPT -> EventAction(block.kind, block.text.trim(), script = block.script)
                    EVENT_ACTION_TELL -> EventAction(block.kind, block.text.trim(), target = block.target.trim())
                    EVENT_ACTION_SET, EVENT_ACTION_CHANGE -> EventAction(block.kind, block.text.trim(), variable = block.variable.trim())
                    EVENT_ACTION_REPEAT -> {
                        val times = whole(at, block.times, "a repeat") ?: 0
                        EventAction(block.kind, times = times, body = convert(block.body))
                    }
                    EVENT_ACTION_IF -> {
                        val condition = condition(block)
                        val body = convert(block.body)
                        val otherwise = if (block.hasElse) convert(block.otherwise) else emptyList()
                        EventAction(block.kind, condition = condition, body = body, otherwise = otherwise)
                    }
                    EVENT_ACTION_EACH_PLAYER -> EventAction(block.kind, body = convert(block.body))
                    EVENT_ACTION_UNTIL -> {
                        val condition = condition(block)
                        EventAction(block.kind, condition = condition, body = convert(block.body))
                    }
                    else -> EventAction(block.kind, block.text.trim())
                }
            }
        val actions = convert(blocks)
        return if (problem != null) BlocksResult(null, problem) else BlocksResult(actions, null)
    }

    /** Every block of [blocks], depth first, as the editor numbers them; an else's blocks count only while it shows. */
    fun flatten(blocks: List<EventBlock>): List<EventBlock> =
        blocks.flatMap { listOf(it) + flatten(it.body) + if (it.hasElse) flatten(it.otherwise) else emptyList() }

    /** Every block of [blocks] and all they hold, a hidden else included. */
    fun everything(blocks: List<EventBlock>): List<EventBlock> = blocks.flatMap { listOf(it) + everything(it.body + it.otherwise) }

    /** How many if / repeat levels [block] adds, counting itself. */
    fun depthOf(block: EventBlock): Int =
        if (block.control) {
            1 + maxOf(block.body.maxOfOrNull(::depthOf) ?: 0, if (block.hasElse) block.otherwise.maxOfOrNull(::depthOf) ?: 0 else 0)
        } else {
            0
        }

    /** Whether [list] is inside [block]: its body or else, or one nested deeper. */
    fun holds(
        block: EventBlock,
        list: List<EventBlock>,
    ): Boolean =
        block.body === list || block.otherwise === list || block.body.any { holds(it, list) } || block.otherwise.any { holds(it, list) }

    /**
     * Why [moved] can't go into a list [depth] levels deep when [existing] blocks are already in the rule
     * (not counting [moved] itself), or null when it can.
     */
    fun placementProblem(
        existing: Int,
        depth: Int,
        moved: EventBlock,
    ): String? {
        val count = existing + flatten(listOf(moved)).size
        return when {
            count > MAX_EVENT_BLOCKS -> "A rule can have at most $MAX_EVENT_BLOCKS blocks."
            depth + depthOf(moved) > MAX_EVENT_DEPTH -> "Blocks can be nested at most $MAX_EVENT_DEPTH deep."
            else -> null
        }
    }

    /** The gap nearest [y]; among gaps at about the same height, the one whose indent fits [x]. */
    fun <T : DropPoint> bestSlot(
        slots: List<T>,
        x: Int,
        y: Int,
    ): T? {
        val nearest = slots.minOfOrNull { kotlin.math.abs(it.y - y) } ?: return null
        val close = slots.filter { kotlin.math.abs(it.y - y) <= nearest + SLOT_TOLERANCE }
        return close.filter { it.x <= x + 8 }.maxByOrNull { it.x } ?: close.minByOrNull { it.x }
    }

    /** Whether a block of [block]'s kind is too narrow at [width] to keep its fields beside its name. */
    fun twoLines(
        block: EventBlock,
        width: Int,
    ): Boolean {
        val needed =
            when (block.kind) {
                EVENT_ACTION_BACKUP, EVENT_ACTION_STOP -> return false
                EVENT_ACTION_WAIT, EVENT_ACTION_REPEAT -> 130
                EVENT_ACTION_COMMAND, EVENT_ACTION_BROADCAST -> 170
                EVENT_ACTION_EACH_PLAYER -> 300
                EVENT_ACTION_IF -> 350
                EVENT_ACTION_UNTIL -> 390
                else -> 230
            }
        return width < needed
    }

    /** Whether [block] is a condition too narrow at [width] to keep a test on one line. */
    fun testsWrap(
        block: EventBlock,
        width: Int,
    ): Boolean = hasCondition(block.kind) && width < TEST_WRAP_W

    /** How tall [block]'s own row is at [width]: its name, then the lines of fields and tests under it. */
    fun rowHeight(
        block: EventBlock,
        width: Int,
    ): Int {
        if (testsWrap(block, width)) return ROW_H + block.conditions.size * 2 * LINE_H
        val fields = if (twoLines(block, width)) LINE2_H else 0
        val tests = if (hasCondition(block.kind)) (block.conditions.size - 1) * LINE_H else 0
        return ROW_H + fields + tests
    }

    /**
     * The width of the stack's blocks at [depth] levels in, for an editor area [areaWidth] wide; [palette] is
     * false for the test's stack, which has none.
     */
    fun blockWidth(
        areaWidth: Int,
        depth: Int,
        palette: Boolean = true,
    ): Int {
        val beside = if (palette) paletteWidth(areaWidth) + 6 else 0
        return areaWidth - beside - STACK_INSET - depth * INDENT
    }

    /** The palette's width for an editor area [areaWidth] wide. */
    fun paletteWidth(areaWidth: Int): Int = if (areaWidth < NARROW_W) PALETTE_NARROW_W else PALETTE_W
}
