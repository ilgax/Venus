package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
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
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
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
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_IN_LIST
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_CONTROL_KINDS
import dev.ilgax.venus.protocol.EVENT_EXTRA_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_JOIN_AND
import dev.ilgax.venus.protocol.EVENT_LOGIC_KINDS
import dev.ilgax.venus.protocol.EVENT_PICK_ALL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_ADVANCEMENT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_BREAK
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_PLACE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_MSPT_ABOVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYERS_REACH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_DEATH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_KILL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_LEAVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EVENT_TRIGGER_VARIABLE_CHANGE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventValues
import dev.ilgax.venus.protocol.hasEventTag
import dev.ilgax.venus.protocol.isEventInputName
import dev.ilgax.venus.protocol.isEventVariable
import dev.ilgax.venus.protocol.usesEventExtras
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

    /** Give blocks: how many. Effect blocks: the level. List remove blocks: the position. */
    var amount = ""

    /** Title blocks: the subtitle. */
    var extra = ""

    /** Read blocks: what to keep of the answer. */
    var pick = EVENT_PICK_ALL

    /** Call blocks: the id of the own block to run. */
    var call = ""

    /** Call blocks: what each input is set to, also ones the block no longer has. */
    val inputs = LinkedHashMap<String, String>()

    /** The action a block of a kind this client doesn't know was made from, which it is saved as again. */
    var source: EventAction? = null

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

    /** What the block holds as typed, ids aside, so that two stacks can be compared. A hidden else counts for nothing. */
    fun content(): List<Any?> =
        listOf(
            listOf(kind, text, webhook, seconds, onlySpikes, script, target, variable, times, amount, extra, pick, call, source),
            inputs.filterValues { it.isNotEmpty() },
            conditions.map { listOf(it.kind, it.left, it.op, it.right, it.not) },
            join.takeIf { conditions.size > 1 },
            body.map { it.content() },
            if (hasElse) otherwise.map { it.content() } else null,
        )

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
            amount = from.amount
            extra = from.extra
            pick = from.pick
            call = from.call
            inputs.putAll(from.inputs)
            source = from.source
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

/**
 * One text box of a block: how it reads and writes the block, and its hint. The blocks that lay their
 * boxes out on lines of their own name each with [caption]; [width] is the box's width, 0 to fill the line.
 */
class FieldBinding(
    val get: () -> String,
    val set: (String) -> Unit,
    val placeholder: String,
    val caption: String = "",
    val width: Int = 0,
)

/** One group of value blocks on the palette, under [title]; [tail] are the values that come after the maths. */
data class ValueGroup(
    val title: String,
    val items: List<ValueItem>,
    val tail: List<ValueItem> = emptyList(),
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
    /** The boxes of one test of a condition; test `n` has its boxes from `n * BASE_FIELDS`. */
    const val BASE_FIELDS = 2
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
            EVENT_ACTION_GIVE to "Give",
            EVENT_ACTION_TELEPORT to "Teleport",
            EVENT_ACTION_TITLE to "Title",
            EVENT_ACTION_SOUND to "Sound",
            EVENT_ACTION_EFFECT to "Effect",
            EVENT_ACTION_KICK to "Kick",
            EVENT_ACTION_READ to "Read command",
            EVENT_ACTION_LIST_ADD to "Add to list",
            EVENT_ACTION_LIST_REMOVE to "Remove item",
            EVENT_ACTION_LIST_CLEAR to "Clear list",
            EVENT_ACTION_EACH_ITEM to "For each item",
            EVENT_ACTION_CALL to "My block",
        )

    /** The palette's groups, in order, with the kinds each one offers. */
    val PALETTE_GROUPS: List<Pair<String, List<String>>> =
        listOf(
            "Do" to listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_BROADCAST, EVENT_ACTION_TELL, EVENT_ACTION_WEBHOOK),
            "Player" to
                listOf(
                    EVENT_ACTION_GIVE,
                    EVENT_ACTION_TELEPORT,
                    EVENT_ACTION_TITLE,
                    EVENT_ACTION_SOUND,
                    EVENT_ACTION_EFFECT,
                    EVENT_ACTION_KICK,
                ),
            "Server" to listOf(EVENT_ACTION_WAIT, EVENT_ACTION_BACKUP, EVENT_ACTION_PROFILE, EVENT_ACTION_SCRIPT),
            "Control" to
                listOf(EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL, EVENT_ACTION_STOP),
            "Variables" to listOf(EVENT_ACTION_SET, EVENT_ACTION_CHANGE, EVENT_ACTION_READ),
            "Lists" to listOf(EVENT_ACTION_LIST_ADD, EVENT_ACTION_LIST_REMOVE, EVENT_ACTION_LIST_CLEAR, EVENT_ACTION_EACH_ITEM),
        )

    /** The palette's group of own blocks. */
    const val MY_BLOCKS = "My blocks"

    val CONDITION_LABELS: Map<String, String> =
        mapOf(
            EVENT_CONDITION_COMPARE to "compare",
            EVENT_CONDITION_OP to "is op",
            EVENT_CONDITION_CHANCE to "chance",
            EVENT_CONDITION_IN_LIST to "in list",
        )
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
            .filter { it.kind == EVENT_ACTION_SET || it.kind == EVENT_ACTION_CHANGE || it.kind == EVENT_ACTION_READ }
            .map { it.variable.trim() }
            .filter(::isEventVariable)
            .distinct()
            .map { ValueItem(it, "{$it}") }

    /** The lists the rule's list blocks and "in list" tests name, in the order they first appear. */
    fun listNames(blocks: List<EventBlock>): List<String> =
        flatten(blocks)
            .flatMap { block ->
                when {
                    block.kind in LIST_KINDS -> listOf(block.variable)
                    hasCondition(block.kind) -> block.conditions.filter { it.kind == EVENT_CONDITION_IN_LIST }.map { it.right }
                    else -> emptyList()
                }
            }.map { it.trim() }
            .filter(::isEventVariable)
            .distinct()

    /** The values a trigger of [kind] sets; [text] is its filter, command, variable or hook name. */
    fun triggerItems(
        kind: String,
        text: String,
    ): List<ValueItem> {
        val player = ValueItem("Player", "{player}")

        fun detail(
            label: String,
            name: String,
        ) = ValueItem(label, "{event.$name}")
        val place = listOf(detail("X", "x"), detail("Y", "y"), detail("Z", "z"), detail("World", "world"))
        return when (kind) {
            EVENT_TRIGGER_PLAYER_JOIN, EVENT_TRIGGER_PLAYER_LEAVE -> listOf(player)
            EVENT_TRIGGER_CHAT -> listOf(player, ValueItem("Message", "{message}"))
            EVENT_TRIGGER_PLAYER_DEATH -> listOf(player, detail("Killer", "killer"), detail("Cause", "cause"))
            EVENT_TRIGGER_PLAYER_KILL -> listOf(player, detail("Target", "target"))
            EVENT_TRIGGER_BLOCK_BREAK, EVENT_TRIGGER_BLOCK_PLACE -> listOf(player, detail("Block", "block")) + place
            EVENT_TRIGGER_AREA_ENTER -> listOf(player) + place
            EVENT_TRIGGER_ADVANCEMENT -> listOf(player, detail("Advancement", "advancement"), detail("Title", "title"))
            EVENT_TRIGGER_COMMAND -> listOf(player, detail("Args", "args")) + (1..COMMAND_ARG_CHIPS).map { detail("Arg $it", "arg$it") }
            EVENT_TRIGGER_VARIABLE_CHANGE ->
                listOfNotNull(player.takeIf { text.startsWith("player.") }, detail("Value", "value"), detail("Old", "old"))
            EVENT_TRIGGER_WEB_REQUEST -> listOf(detail("Body", "body"), ValueItem("Web field", "{web.name}"))
            EVENT_TRIGGER_TPS_BELOW -> listOf(ValueItem("TPS", "{tps}"))
            EVENT_TRIGGER_MSPT_ABOVE -> listOf(ValueItem("MSPT", "{mspt}"))
            EVENT_TRIGGER_PLAYERS_REACH -> listOf(ValueItem("Online", "{online}"))
            else -> listOf(ValueItem("Time", "{time}"))
        }
    }

    /**
     * The value blocks of the palette. Without event [extras] there is one group, as older servers have it.
     * With them the trigger's own values come first ([trigger] is null while an own block is edited, which has
     * [inputs] instead), then the general ones, what the game says, and the lists the rule uses.
     */
    fun valueGroups(
        extras: Boolean,
        trigger: String?,
        triggerText: String,
        inputs: List<String>,
        blocks: List<EventBlock>,
    ): List<ValueGroup> {
        val variables = variableValues(blocks)
        if (!extras) return listOf(ValueGroup("Values", VALUES, variables))
        val own = trigger?.let { triggerItems(it, triggerText) }.orEmpty()
        val given = own.mapTo(HashSet()) { it.tag }
        // A chat's message only exists for chat rules; an own block may be called from one.
        val general = VALUES.filterNot { it.tag in given || (it.tag == "{message}" && trigger != null) }
        val loop =
            if (flatten(blocks).any { it.kind == EVENT_ACTION_EACH_ITEM }) {
                listOf(ValueItem("Loop item", "{loop.item}"), ValueItem("Loop index", "{loop.index}"))
            } else {
                emptyList()
            }
        val lists =
            listNames(blocks).flatMap {
                listOf(
                    ValueItem("count $it", "{count($it)}"),
                    ValueItem("$it item", "{item($it, 1)}"),
                    ValueItem("random $it", "{pick($it)}"),
                    ValueItem("all $it", "{all($it)}"),
                )
            }
        return listOf(
            ValueGroup("Trigger", own),
            ValueGroup("Inputs", inputs.filter(::isEventInputName).map { ValueItem(it, "{input.$it}") }),
            ValueGroup("Values", general, variables + loop),
            ValueGroup("Player info", WHO_VALUES),
            ValueGroup("World", WORLD_VALUES),
            ValueGroup("Lists", lists),
        ).filter { it.items.isNotEmpty() || it.tail.isNotEmpty() }
    }

    /** Whether text box [offset] of [block] holds a number, which a value replaces rather than follows. */
    fun isNumberBox(
        block: EventBlock,
        offset: Int,
    ): Boolean =
        when (block.kind) {
            EVENT_ACTION_WAIT, EVENT_ACTION_PROFILE, EVENT_ACTION_REPEAT, EVENT_ACTION_LIST_REMOVE -> offset == 0
            EVENT_ACTION_GIVE -> offset == 2
            EVENT_ACTION_EFFECT -> offset == 2 || offset == 3
            EVENT_ACTION_IF, EVENT_ACTION_UNTIL -> block.conditions.getOrNull(offset / BASE_FIELDS)?.kind == EVENT_CONDITION_CHANCE
            else -> false
        }

    /** [item] dropped into a number box holding [text]: a plain value takes the place of a plain number. */
    fun insertNumber(
        text: String,
        item: ValueItem,
    ): String = if (item.wrap == null && text.trim().toDoubleOrNull() != null) item.tag else insertValue(text, item)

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

    /**
     * Why text box [offset] of [block] takes no value blocks, or null when it does. Number boxes take them
     * only on servers with event [extras].
     */
    fun valueRefusal(
        block: EventBlock,
        offset: Int,
        extras: Boolean = false,
    ): String? {
        val variable = "This box takes a variable name"
        val list = "This box takes a list name"
        return when {
            block.kind == EVENT_ACTION_SET || block.kind == EVENT_ACTION_CHANGE -> variable.takeIf { offset == 0 }
            block.kind == EVENT_ACTION_READ -> variable.takeIf { offset == 1 }
            block.kind == EVENT_ACTION_LIST_ADD || block.kind == EVENT_ACTION_LIST_REMOVE -> list.takeIf { offset == 1 }
            block.kind == EVENT_ACTION_LIST_CLEAR || block.kind == EVENT_ACTION_EACH_ITEM -> list
            !extras && isNumberBox(block, offset) -> "This box takes a plain number"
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

    /** Whether any of [blocks], or what they hold, needs a server with event extras. */
    fun needsExtras(blocks: List<EventBlock>): Boolean =
        everything(blocks).any { it.kind in EVENT_EXTRA_ACTION_KINDS } ||
            toActions(blocks).actions?.let { usesEventExtras(it) } == true

    /** What a block of [kind] is called; the kind itself for one this client doesn't know. */
    fun label(kind: String): String = LABELS[kind] ?: kind

    /** The colour of a block of [kind]: actions blue, server things purple, control amber, variables red. */
    fun colorOf(kind: String): Int =
        when (kind) {
            EVENT_ACTION_WAIT, EVENT_ACTION_BACKUP, EVENT_ACTION_PROFILE, EVENT_ACTION_SCRIPT -> VenusTheme.BLOCK_SERVER
            EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL, EVENT_ACTION_STOP,
            EVENT_ACTION_EACH_ITEM,
            -> VenusTheme.BLOCK_CONTROL
            EVENT_ACTION_SET, EVENT_ACTION_CHANGE, EVENT_ACTION_READ,
            EVENT_ACTION_LIST_ADD, EVENT_ACTION_LIST_REMOVE, EVENT_ACTION_LIST_CLEAR,
            -> VenusTheme.BLOCK_VARIABLE
            EVENT_ACTION_CALL -> VenusTheme.ACCENT_2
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
                EVENT_ACTION_GIVE -> amount = "1"
                EVENT_ACTION_EFFECT -> {
                    seconds = "30"
                    amount = "1"
                }
                EVENT_ACTION_LIST_REMOVE -> amount = "1"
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

    /** The text boxes [block] has, in order; a call block has one for each of [inputNames]. */
    fun bindings(
        block: EventBlock,
        inputNames: List<String> = block.inputs.keys.toList(),
    ): List<FieldBinding> =
        when (block.kind) {
            EVENT_ACTION_CALL ->
                inputNames.map { name ->
                    FieldBinding({ block.inputs[name].orEmpty() }, { block.inputs[name] = it }, "value or {…}", name)
                }
            EVENT_ACTION_GIVE ->
                listOf(
                    who(block),
                    FieldBinding({ block.text }, { block.text = it }, "bread", "item"),
                    FieldBinding({ block.amount }, { block.amount = it }, "1", "count", NUMBER_W),
                )
            EVENT_ACTION_TELEPORT ->
                listOf(who(block), FieldBinding({ block.text }, { block.text = it }, "x y z or a player", "to"))
            EVENT_ACTION_TITLE ->
                listOf(
                    who(block),
                    FieldBinding({ block.text }, { block.text = it }, "&6Welcome!", "title"),
                    FieldBinding({ block.extra }, { block.extra = it }, "Smaller line", "sub"),
                )
            EVENT_ACTION_SOUND ->
                listOf(who(block), FieldBinding({ block.text }, { block.text = it }, "entity.player.levelup", "sound"))
            EVENT_ACTION_EFFECT ->
                listOf(
                    who(block),
                    FieldBinding({ block.text }, { block.text = it }, "speed", "effect"),
                    FieldBinding({ block.amount }, { block.amount = it }, "1", "level", NUMBER_W),
                    FieldBinding({ block.seconds }, { block.seconds = it }, "30", "seconds", NUMBER_W),
                )
            EVENT_ACTION_KICK -> listOf(who(block), FieldBinding({ block.text }, { block.text = it }, "Reason", "why"))
            EVENT_ACTION_READ ->
                listOf(
                    FieldBinding({ block.text }, { block.text = it }, "data get entity {player} Health", "run"),
                    FieldBinding({ block.variable }, { block.variable = it }, "answer", "into"),
                )
            EVENT_ACTION_LIST_ADD ->
                listOf(
                    FieldBinding({ block.text }, { block.text = it }, "{player}", "add"),
                    FieldBinding({ block.variable }, { block.variable = it }, "rewards", "to"),
                )
            EVENT_ACTION_LIST_REMOVE ->
                listOf(
                    FieldBinding({ block.amount }, { block.amount = it }, "1", "item", NUMBER_W),
                    FieldBinding({ block.variable }, { block.variable = it }, "rewards", "from"),
                )
            EVENT_ACTION_LIST_CLEAR, EVENT_ACTION_EACH_ITEM ->
                listOf(FieldBinding({ block.variable }, { block.variable = it }, "rewards", "list"))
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

    private fun who(block: EventBlock) = FieldBinding({ block.target }, { block.target = it }, "{player}", "who")

    /** Whether [block] lays its boxes out on captioned lines under its name. */
    fun hasLines(kind: String): Boolean = kind in EVENT_EXTRA_ACTION_KINDS

    /**
     * The boxes of a block of those kinds, by offset, packed into the lines a block [width] wide has room for.
     */
    fun fieldLines(
        bindings: List<FieldBinding>,
        width: Int,
    ): List<List<Int>> {
        val lines = mutableListOf<MutableList<Int>>()
        var room = 0
        bindings.forEachIndexed { offset, binding ->
            val needs = binding.caption.length * CHAR_W + (if (binding.width > 0) binding.width else MIN_LINE_FIELD_W) + LINE_PART_PAD
            if (lines.isEmpty() || needs > room) {
                lines += mutableListOf<Int>()
                room = width - LINE_INSET
            }
            lines.last() += offset
            room -= needs
        }
        return lines
    }

    /**
     * The text box at [offset] of [block], or null. A condition's test `n` has its boxes from
     * `n * BASE_FIELDS`, whatever the tests before it need.
     */
    fun binding(
        block: EventBlock,
        offset: Int,
        inputNames: List<String> = block.inputs.keys.toList(),
    ): FieldBinding? =
        if (hasCondition(block.kind)) {
            block.conditions.getOrNull(offset / BASE_FIELDS)?.let { testBindings(it).getOrNull(offset % BASE_FIELDS) }
        } else {
            bindings(block, inputNames).getOrNull(offset)
        }

    private fun testBindings(test: ConditionDraft): List<FieldBinding> =
        when (test.kind) {
            EVENT_CONDITION_OP -> listOf(FieldBinding({ test.left }, { test.left = it }, "{player}"))
            EVENT_CONDITION_CHANCE -> listOf(FieldBinding({ test.right }, { test.right = it }, "25"))
            EVENT_CONDITION_IN_LIST ->
                listOf(
                    FieldBinding({ test.left }, { test.left = it }, "{player}"),
                    FieldBinding({ test.right }, { test.right = it }, "rewards"),
                )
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
            seconds = action.secondsValue.ifEmpty { if (action.seconds > 0) action.seconds.toString() else "" }
            onlySpikes = action.onlySpikes
            script = action.script
            if (action.target.isNotEmpty()) target = action.target
            variable = action.variable
            if (action.timesValue.isNotEmpty()) {
                times = action.timesValue
            } else if (action.times > 0) {
                times = action.times.toString()
            }
            amount = action.amount
            extra = action.extra
            pick = action.pick
            call = action.block
            inputs.putAll(action.inputs)
            if (action.kind !in EVENT_ACTION_KINDS && action.kind !in EVENT_EXTRA_ACTION_KINDS) source = action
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

        // A plain number goes in the number field; a text with a tag in the value field, filled when the block runs.
        fun amountOf(
            at: Int,
            value: String,
            what: String,
        ): Pair<Int, String> = if (hasEventTag(value)) 0 to value.trim() else (whole(at, value, what) ?: 0) to ""

        fun convert(list: List<EventBlock>): List<EventAction> =
            list.map { block ->
                number++
                val at = number
                when (block.kind) {
                    EVENT_ACTION_WAIT, EVENT_ACTION_PROFILE -> {
                        val what = if (block.kind == EVENT_ACTION_WAIT) "a wait" else "a profile"
                        val (seconds, value) = amountOf(at, block.seconds, what)
                        EventAction(
                            block.kind,
                            seconds = seconds,
                            onlySpikes = block.kind == EVENT_ACTION_PROFILE && block.onlySpikes,
                            secondsValue = value,
                        )
                    }
                    EVENT_ACTION_BACKUP, EVENT_ACTION_STOP -> EventAction(block.kind)
                    EVENT_ACTION_WEBHOOK -> EventAction(block.kind, block.text.trim(), block.webhook)
                    EVENT_ACTION_SCRIPT -> EventAction(block.kind, block.text.trim(), script = block.script)
                    EVENT_ACTION_TELL -> EventAction(block.kind, block.text.trim(), target = block.target.trim())
                    EVENT_ACTION_SET, EVENT_ACTION_CHANGE -> EventAction(block.kind, block.text.trim(), variable = block.variable.trim())
                    EVENT_ACTION_REPEAT -> {
                        val (times, value) = amountOf(at, block.times, "a repeat")
                        EventAction(block.kind, times = times, body = convert(block.body), timesValue = value)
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
                    EVENT_ACTION_GIVE ->
                        EventAction(block.kind, block.text.trim(), target = block.target.trim(), amount = block.amount.trim())
                    EVENT_ACTION_TELEPORT, EVENT_ACTION_SOUND, EVENT_ACTION_KICK ->
                        EventAction(block.kind, block.text.trim(), target = block.target.trim())
                    EVENT_ACTION_TITLE ->
                        EventAction(block.kind, block.text.trim(), target = block.target.trim(), extra = block.extra.trim())
                    EVENT_ACTION_EFFECT -> {
                        val (seconds, value) = amountOf(at, block.seconds, "an effect")
                        EventAction(
                            block.kind,
                            block.text.trim(),
                            seconds = seconds,
                            target = block.target.trim(),
                            secondsValue = value,
                            amount = block.amount.trim(),
                        )
                    }
                    EVENT_ACTION_READ ->
                        EventAction(block.kind, block.text.trim(), variable = block.variable.trim(), pick = block.pick)
                    EVENT_ACTION_LIST_ADD -> EventAction(block.kind, block.text.trim(), variable = block.variable.trim())
                    EVENT_ACTION_LIST_REMOVE ->
                        EventAction(block.kind, variable = block.variable.trim(), amount = block.amount.trim())
                    EVENT_ACTION_LIST_CLEAR -> EventAction(block.kind, variable = block.variable.trim())
                    EVENT_ACTION_EACH_ITEM -> EventAction(block.kind, variable = block.variable.trim(), body = convert(block.body))
                    EVENT_ACTION_CALL -> EventAction(block.kind, block = block.call, inputs = LinkedHashMap(block.inputs))
                    else -> block.source ?: EventAction(block.kind, block.text.trim())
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
        limits: EventLimits = EventLimits.LEGACY,
        what: String = "A rule",
    ): String? {
        val count = existing + flatten(listOf(moved)).size
        return when {
            count > limits.blocks -> "$what can have at most ${limits.blocks} blocks."
            depth + depthOf(moved) > limits.depth -> "Blocks can be nested at most ${limits.depth} deep."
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
        if (hasLines(block.kind)) return false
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
        inputNames: List<String> = block.inputs.keys.toList(),
    ): Int {
        if (hasLines(block.kind)) return ROW_H + fieldLines(bindings(block, inputNames), width).size * LINE_H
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

    private const val CHAR_W = 6
    private const val MIN_LINE_FIELD_W = 64
    private const val LINE_PART_PAD = 8
    private const val LINE_INSET = 12
    private const val COMMAND_ARG_CHIPS = 3
    private val LIST_KINDS =
        setOf(EVENT_ACTION_LIST_ADD, EVENT_ACTION_LIST_REMOVE, EVENT_ACTION_LIST_CLEAR, EVENT_ACTION_EACH_ITEM)

    /** What the game says about {player}. */
    private val WHO_VALUES =
        listOf(
            "Health" to "health",
            "Max health" to "max_health",
            "Food" to "food",
            "Level" to "level",
            "Pos X" to "x",
            "Pos Y" to "y",
            "Pos Z" to "z",
            "In world" to "world",
            "Game mode" to "gamemode",
            "Item held" to "item",
            "Item count" to "item_count",
        ).map { (label, key) -> ValueItem(label, "{who.$key}") } + ValueItem("Score", "{score.objective}")

    private val WORLD_VALUES =
        listOf("Day time" to "time", "Day" to "day", "Weather" to "weather", "Difficulty" to "difficulty")
            .map { (label, key) -> ValueItem(label, "{world.$key}") }

    /** The palette's width for an editor area [areaWidth] wide. */
    fun paletteWidth(areaWidth: Int): Int = if (areaWidth < NARROW_W) PALETTE_NARROW_W else PALETTE_W
}
