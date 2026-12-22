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
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import dev.ilgax.venus.protocol.MAX_EVENT_DEPTH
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
    var conditionKind = EVENT_CONDITION_COMPARE
    var left = ""
    var op = "="
    var right = ""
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
            conditionKind = from.conditionKind
            left = from.left
            op = from.op
            right = from.right
            hasElse = from.hasElse
            body += from.body.map { it.copy(keepIds) }
            otherwise += from.otherwise.map { it.copy(keepIds) }
        }
    }

    private companion object {
        val nextId = AtomicInteger()
    }
}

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
    const val FIELDS_PER_BLOCK = 2
    const val PALETTE_W = 84
    const val PALETTE_NARROW_W = 64
    const val NARROW_W = 300
    const val LINE2_H = 18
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
            EVENT_ACTION_UNTIL to "Until",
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

    /** The label on the chip that cycles an if block's condition. */
    fun conditionLabel(block: EventBlock): String =
        CONDITION_LABELS[block.conditionKind] ?: CONDITION_LABELS.getValue(EVENT_CONDITION_COMPARE)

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
            EVENT_ACTION_IF ->
                when (block.conditionKind) {
                    EVENT_CONDITION_OP -> listOf(FieldBinding({ block.left }, { block.left = it }, "{player}"))
                    EVENT_CONDITION_CHANCE -> listOf(FieldBinding({ block.right }, { block.right = it }, "25"))
                    else ->
                        listOf(
                            FieldBinding({ block.left }, { block.left = it }, "{online}"),
                            FieldBinding({ block.right }, { block.right = it }, "5"),
                        )
                }
            else -> emptyList()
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
            action.condition?.let {
                conditionKind = it.kind
                left = it.left
                op = it.op
                right = it.right
            }
            body += action.body.map(::toBlock)
            otherwise += action.otherwise.map(::toBlock)
            hasElse = action.otherwise.isNotEmpty()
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
                        val condition = EventCondition(block.conditionKind, block.left.trim(), block.op, block.right.trim())
                        val body = convert(block.body)
                        val otherwise = if (block.hasElse) convert(block.otherwise) else emptyList()
                        EventAction(block.kind, condition = condition, body = body, otherwise = otherwise)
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
                EVENT_ACTION_IF -> 300
                else -> 230
            }
        return width < needed
    }

    /** The width of the stack's blocks at [depth] levels in, for an editor area [areaWidth] wide. */
    fun blockWidth(
        areaWidth: Int,
        depth: Int,
    ): Int {
        val palette = if (areaWidth < NARROW_W) PALETTE_NARROW_W else PALETTE_W
        return areaWidth - palette - 6 - STACK_INSET - depth * INDENT
    }

    /** The palette's width for an editor area [areaWidth] wide. */
    fun paletteWidth(areaWidth: Int): Int = if (areaWidth < NARROW_W) PALETTE_NARROW_W else PALETTE_W
}
