package dev.ilgax.venus.client.ui.page.events

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_ACTION_CALL
import dev.ilgax.venus.protocol.EVENT_CONDITION_IN_LIST
import dev.ilgax.venus.protocol.EVENT_CONDITION_KINDS
import dev.ilgax.venus.protocol.EVENT_JOINS
import dev.ilgax.venus.protocol.EVENT_PICKS
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.MAX_EVENT_TEXT_LENGTH
import kotlin.math.abs

/** A gap a dragged block can drop into: [list] at [index], as the last frame drew it at [x], [y]. */
class DropSlot(
    val list: MutableList<EventBlock>,
    val index: Int,
    override val x: Int,
    override val y: Int,
    val depth: Int,
) : DropPoint

/** The block under the cursor, for the editor to draw. */
class DragGhost(
    val block: EventBlock,
    val x: Int,
    val y: Int,
    /** Whether letting go here would remove a block that came from the stack. */
    val removing: Boolean,
)

/** A value block under the cursor, for the editor to draw. */
class ValueGhost(
    val item: ValueItem,
    val x: Int,
    val y: Int,
)

/** A text box of a block, where the last frame drew it. */
private class ValueBox(
    val block: EventBlock,
    val offset: Int,
    val bounds: Bounds,
)

/** The most steps [EventBlocksState.undo] can go back. */
private const val MAX_UNDO = 100

/** Typing in one box counts as one step until it pauses this long. */
private const val TYPING_PAUSE_MS = 1_500L

/** The blocks last copied; it lasts as long as the game runs, so they can be pasted into another rule. */
object EventClipboard {
    var blocks: List<EventBlock> by mutableStateOf(emptyList(), referentialEqualityPolicy())
}

/** Which palette groups are folded away; it lasts as long as the game runs. */
object EventPaletteFolds {
    var folded: Set<String> by mutableStateOf(emptySet())
        private set

    fun toggle(title: String) {
        folded = if (title in folded) folded - title else folded + title
    }

    fun openAll() {
        folded = emptySet()
    }
}

/**
 * Everything the Compose block editor knows and does, apart from drawing it: the stack of blocks being
 * edited (if and repeat blocks hold blocks of their own), what the server offers on the palette, and
 * dragging a block off the palette, between and out of the stack. A click on a palette block adds it at the
 * end; a block dragged onto the palette or anywhere off the stack is removed.
 *
 * Blocks are plain objects the text boxes write into; [revision] is the Compose state that tells the
 * composables something about them changed, so everything that draws a block reads it. [fieldKey] names
 * each text box after its block, so the page's pool keeps a box with its block while blocks move around.
 *
 * Where a dropped block lands comes from where the last frame drew the stack: the blocks report their
 * gaps while they draw ([reportSlot]), and a drop picks the nearest. The classic `EventBlockEditor` does
 * the same with its own layout. A block lifted off the stack leaves it at once, as it does there, and goes
 * back where it was after a click that didn't move.
 *
 * Every change pushes a copy of the whole stack first, which [undo] and [redo] go back and forth between.
 */
class EventBlocksState(
    private val toast: (ToastKind, String, String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Drag(
        val block: EventBlock,
        /** Where it came from, to put it back after a plain click; null for a block off the palette. */
        val origin: Pair<MutableList<EventBlock>, Int>?,
        val startX: Int,
        val startY: Int,
        /** The stack before the block was lifted off it; null for a block off the palette. */
        val before: List<EventBlock>? = null,
    ) {
        var x = startX
        var y = startY
        var moved = false
    }

    private class ValueDrag(
        val item: ValueItem,
        val startX: Int,
        val startY: Int,
    ) {
        var x = startX
        var y = startY
        var moved = false
    }

    /** The top level blocks. Edit them through this class, which tells the composables. */
    val roots: MutableList<EventBlock> = mutableListOf()

    /** Bumped whenever a block or the stack changes. */
    var revision by mutableIntStateOf(0)
        private set

    /** The kinds the palette offers, set by the page from what the server supports. */
    var kinds: List<String> by mutableStateOf(emptyList())
    var webhooks: List<String> by mutableStateOf(emptyList())
    var scripts: List<String> by mutableStateOf(emptyList())

    /** Whether the server knows not/and/or, maths and the loops that came with them; set by the page. */
    var logic by mutableStateOf(false)

    /** Whether the server has event extras: more blocks, own blocks, lists and values in number boxes. */
    var extras by mutableStateOf(false)

    /** What the server allows. */
    var limits by mutableStateOf(EventLimits.LEGACY)

    /** The server's own blocks by id, or null until they are loaded. */
    var ownBlocks by mutableStateOf<Map<String, EventBlockDef>?>(null)

    /** The rule's trigger and what its box holds; null while an own block is edited, which has [defineInputs]. */
    var trigger by mutableStateOf<String?>(null)
    var triggerText by mutableStateOf("")
    var defineInputs by mutableStateOf<List<String>>(emptyList())

    /** What the palette's search box holds. */
    var search by mutableStateOf("")

    /**
     * While a test shows: how often each block ran in it, by block id. The stack is then only to look at.
     * Null while editing.
     */
    var testMarks by mutableStateOf<Map<Int, Int>?>(null)

    /** Whether the stack is only to look at. */
    val readOnly: Boolean get() = testMarks != null

    /** Raised when a block was added at the end, so the stack scrolls to show it. */
    var scrollToEnd by mutableIntStateOf(0)
        private set

    /** Where the stack's viewport was drawn last; a drop outside it removes the block. */
    var canvasBounds: Bounds = Bounds(0, 0, 0, 0)
        private set

    private var drag: Drag? = null
    private var valueDrag: ValueDrag? = null
    private var latestBoxes = ArrayList<ValueBox>()
    private var boxesRolled = false

    /** The block text box that last had focus, by block id and offset. */
    private var lastBox: Pair<Int, Int>? = null

    /** The drop target worked out for this frame; every block asks for it while drawing. */
    private var target: DropSlot? = null
    private var targetKnown = false
    private var latestSlots = ArrayList<DropSlot>()
    private var earlierSlots: List<DropSlot> = emptyList()
    private var rolled = false
    private val undoStack = ArrayDeque<List<EventBlock>>()
    private val redoStack = ArrayDeque<List<EventBlock>>()

    /** The block and box being typed in, while its edits still count as one step. */
    private var typing: Pair<Int, Int>? = null
    private var typedAt = 0L

    /** Whether a text box has keyboard focus, so Ctrl+Z is its own; set by the page. */
    var fieldFocused: () -> Boolean = { false }

    /** The name of the text box with keyboard focus, or null; set by the page. */
    var focusedField: () -> String? = { null }

    /** The if and repeat blocks folded to one line, by block id. */
    var collapsed by mutableStateOf<Set<Int>>(emptySet())
        private set

    fun isCollapsed(block: EventBlock): Boolean = !readOnly && block.id in collapsed

    /** Folds an if or repeat block to one line, or opens it again. */
    fun toggleCollapsed(block: EventBlock) {
        collapsed = if (block.id in collapsed) collapsed - block.id else collapsed + block.id
    }

    /** The if and repeat blocks anywhere in the rule. */
    private fun controls(): List<EventBlock> = EventBlocksModel.flatten(roots).filter { it.control }

    /** Whether the rule has a block that can fold. */
    val canFold: Boolean get() = controls().isNotEmpty()

    /** Whether every block that can fold is folded. */
    val allFolded: Boolean get() = controls().let { it.isNotEmpty() && it.all { block -> block.id in collapsed } }

    /**
     * Fits the rule in view: folds every if and repeat to one line, or opens them all again when they
     * already are.
     */
    fun toggleFit() {
        collapsed = if (allFolded) emptySet() else controls().mapTo(HashSet()) { it.id }
    }

    /** How many blocks the rule has, nested ones included. */
    val count: Int get() = EventBlocksModel.flatten(roots).size

    /** Reads [revision]; a composable that draws blocks calls it so it recomposes when one changes. */
    fun observe() {
        revision
    }

    /** Whether the rule has all the blocks it may. */
    val full: Boolean get() = count >= limits.blocks

    /** Whether a block is being dragged right now. */
    val dragging: Boolean get() = drag != null || valueDrag != null

    // ---- Loading and saving ----

    /** Shows [actions] as blocks. */
    fun load(actions: List<EventAction>) {
        collapsed = emptySet()
        roots.clear()
        roots += EventBlocksModel.toBlocks(actions)
        drag = null
        valueDrag = null
        lastBox = null
        testMarks = null
        search = ""
        undoStack.clear()
        redoStack.clear()
        typing = null
        touch()
    }

    /** The blocks as actions as far as they read, without a toast; null when a number doesn't read. */
    fun previewActions(): List<EventAction>? = EventBlocksModel.toActions(roots).actions

    /** The blocks as actions, or null (after a toast) when a number doesn't read. */
    fun toActions(): List<EventAction>? {
        val result = EventBlocksModel.toActions(roots)
        result.problem?.let { toast(ToastKind.WARN, "Can't save yet", it) }
        return result.actions
    }

    // ---- Text boxes ----

    /** The name of the field that edits text box [offset] of [block]. */
    fun fieldKey(
        block: EventBlock,
        offset: Int,
    ): String = EventsFields.block(block.id, offset)

    /** The names of a call block's inputs: the block's own, or what the call sets when the block is gone. */
    fun inputNames(block: EventBlock): List<String> = ownBlocks?.get(block.call)?.inputs ?: block.inputs.keys.toList()

    /** Text box [offset] of [block], or null. */
    fun binding(
        block: EventBlock,
        offset: Int,
    ): FieldBinding? = EventBlocksModel.binding(block, offset, inputNames(block))

    /** What [block] is called: a call by its own block's name. */
    fun labelOf(block: EventBlock): String {
        if (block.kind != EVENT_ACTION_CALL) return EventBlocksModel.label(block.kind)
        val own = ownBlocks ?: return EventBlocksModel.label(block.kind)
        return own[block.call]?.name ?: "Deleted block"
    }

    /** Whether [block] calls an own block that isn't there any more. */
    fun missing(block: EventBlock): Boolean = block.kind == EVENT_ACTION_CALL && ownBlocks?.containsKey(block.call) == false

    fun pickValueKind(block: EventBlock) {
        record()
        block.pick = EventBlocksModel.next(EVENT_PICKS, block.pick)
        touch()
    }

    /** Something in a block changed (a box was typed in, a chip clicked). */
    fun touch() {
        revision++
    }

    /**
     * Writes [value] into text box [offset] of [block]. Edits to one box less than [TYPING_PAUSE_MS] apart are
     * one step to undo.
     */
    fun typed(
        block: EventBlock,
        offset: Int,
        value: String,
    ) {
        val binding = binding(block, offset) ?: return
        // A box also reports the text it is given, which is no edit.
        if (binding.get() == value) return
        val box = block.id to offset
        val now = clock()
        if (box != typing || now - typedAt > TYPING_PAUSE_MS) record()
        typing = box
        typedAt = now
        binding.set(value)
        touch()
    }

    // ---- Undo and redo ----

    val canUndo: Boolean get() = undoStack.isNotEmpty()

    val canRedo: Boolean get() = redoStack.isNotEmpty()

    private fun stackCopy(): List<EventBlock> = roots.map { it.copy(keepIds = true) }

    /** Call before changing a block or the stack: keeps [before] to undo to and forgets what could be redone. */
    private fun record(before: List<EventBlock> = stackCopy()) {
        undoStack.addLast(before)
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        typing = null
    }

    /** Takes back the latest change. */
    fun undo() = step(undoStack, redoStack)

    /** Makes the change [undo] took back again. */
    fun redo() = step(redoStack, undoStack)

    private fun step(
        from: ArrayDeque<List<EventBlock>>,
        to: ArrayDeque<List<EventBlock>>,
    ) {
        if (dragging) return
        val next = from.removeLastOrNull() ?: return
        to.addLast(stackCopy())
        roots.clear()
        roots += next
        typing = null
        collapsed = collapsed intersect EventBlocksModel.everything(roots).mapTo(HashSet()) { it.id }
        touch()
    }

    /** Ctrl+Z undoes, Ctrl+Y and Ctrl+Shift+Z redo, unless a text box has focus. True when the key was taken. */
    fun onKey(
        key: Int,
        modifiers: Int,
    ): Boolean {
        if (modifiers and (Keys.MOD_CONTROL or Keys.MOD_SUPER) == 0 || fieldFocused() || readOnly) return false
        val shift = modifiers and Keys.MOD_SHIFT != 0
        when {
            key == Keys.Z && !shift -> undo()
            key == Keys.Y || key == Keys.Z -> redo()
            else -> return false
        }
        return true
    }

    // ---- Block edits ----

    /** Removes [block] from [list]. */
    fun remove(
        list: MutableList<EventBlock>,
        block: EventBlock,
    ) {
        if (block !in list) return
        record()
        list.remove(block)
        touch()
    }

    fun pickWebhook(
        block: EventBlock,
        name: String,
    ) {
        if (block.webhook == name) return
        record()
        block.webhook = name
        touch()
    }

    fun pickScript(
        block: EventBlock,
        name: String,
    ) {
        if (block.script == name) return
        record()
        block.script = name
        touch()
    }

    fun toggleSpikes(block: EventBlock) {
        record()
        block.onlySpikes = !block.onlySpikes
        touch()
    }

    fun toggleElse(block: EventBlock) {
        record()
        block.hasElse = !block.hasElse
        touch()
    }

    fun cycleCondition(
        block: EventBlock,
        index: Int = 0,
    ) {
        val test = block.conditions.getOrNull(index) ?: return
        record()
        val kinds = if (extras) EVENT_CONDITION_KINDS + EVENT_CONDITION_IN_LIST else EVENT_CONDITION_KINDS
        test.kind = EventBlocksModel.next(kinds, test.kind)
        touch()
    }

    fun pickOp(
        block: EventBlock,
        op: String,
        index: Int = 0,
    ) {
        val test = block.conditions.getOrNull(index) ?: return
        if (test.op == op) return
        record()
        test.op = op
        touch()
    }

    /** Turns a test around, or back. */
    fun toggleNot(
        block: EventBlock,
        index: Int,
    ) {
        val test = block.conditions.getOrNull(index) ?: return
        record()
        test.not = !test.not
        touch()
    }

    /** Adds a test, joined to the others by [join], which then counts for all of them. */
    fun addTest(
        block: EventBlock,
        join: String,
    ) {
        if (block.conditions.size >= limits.tests) return
        record()
        block.join = join
        block.conditions +=
            ConditionDraft().apply {
                left = "{online}"
                op = ">"
                right = "5"
            }
        touch()
    }

    /** Removes a test after the first. */
    fun removeTest(
        block: EventBlock,
        index: Int,
    ) {
        if (index !in 1 until block.conditions.size) return
        record()
        block.conditions.removeAt(index)
        touch()
    }

    /** Flips between "and" and "or" for the whole condition. */
    fun toggleJoin(block: EventBlock) {
        record()
        block.join = EventBlocksModel.next(EVENT_JOINS, block.join)
        touch()
    }

    // ---- Duplicate, copy, paste ----

    /** Puts a copy of [block] right after it in [list]. */
    fun duplicate(
        list: MutableList<EventBlock>,
        block: EventBlock,
    ) {
        val index = list.indexOf(block)
        if (index >= 0) insert(list, index + 1, listOf(block.copy()), "Can't duplicate")
    }

    /** Puts a copy of [block] and what it holds on the clipboard. */
    fun copy(block: EventBlock) {
        EventClipboard.blocks = listOf(block.copy())
        touch()
    }

    val canPaste: Boolean get() = EventClipboard.blocks.isNotEmpty()

    /** Pastes the clipboard after [after] in [list], or at the end of the top level. */
    fun paste(
        list: MutableList<EventBlock> = roots,
        after: EventBlock? = null,
    ) {
        val blocks = EventClipboard.blocks.map { it.copy() }
        if (blocks.isEmpty()) return
        val missing =
            EventBlocksModel
                .everything(blocks)
                .map { it.kind }
                .filter { it !in kinds }
                .distinct()
        if (missing.isNotEmpty()) {
            val names = missing.joinToString(", ", transform = EventBlocksModel::label)
            toast(ToastKind.WARN, "Can't paste here", "This server doesn't offer these blocks: $names.")
            return
        }
        if (!logic && EventBlocksModel.needsLogic(blocks)) {
            toast(
                ToastKind.WARN,
                "Can't paste here",
                "This server's Venus is too old for not, and/or or maths; update Venus on the server.",
            )
            return
        }
        if (!extras && EventBlocksModel.needsExtras(blocks)) {
            toast(ToastKind.WARN, "Can't paste here", "This server's Venus is too old for these blocks; update Venus on the server.")
            return
        }
        val index = if (after == null) list.size else list.indexOf(after) + 1
        if (insert(list, index, blocks, "Can't paste here") && after == null) scrollToEnd++
    }

    /** What the stack is part of, for messages. */
    private val container: String get() = if (trigger == null) "A block of your own" else "A rule"

    /** Adds [blocks] to [list] at [index] if the rule has room for them there, otherwise says why under [title]. */
    private fun insert(
        list: MutableList<EventBlock>,
        index: Int,
        blocks: List<EventBlock>,
        title: String,
    ): Boolean {
        val depth = depthOfList(list, roots, 0) ?: return false
        var existing = count
        for (block in blocks) {
            val problem = EventBlocksModel.placementProblem(existing, depth, block, limits, container)
            if (problem != null) {
                toast(ToastKind.WARN, title, problem)
                return false
            }
            existing += EventBlocksModel.flatten(listOf(block)).size
        }
        record()
        list.addAll(index.coerceIn(0, list.size), blocks)
        touch()
        return true
    }

    /** How many levels in [list] is, looking from [from] at [depth]; null when it isn't in the rule. */
    private fun depthOfList(
        list: List<EventBlock>,
        from: List<EventBlock>,
        depth: Int,
    ): Int? {
        if (from === list) return depth
        return from.firstNotNullOfOrNull { depthOfList(list, it.body, depth + 1) ?: depthOfList(list, it.otherwise, depth + 1) }
    }

    // ---- Dragging ----

    /** A press on the palette's [kind]: a new block is under the cursor, unless the rule is full. */
    fun beginPaletteDrag(
        kind: String,
        x: Int,
        y: Int,
        /** For a call block, the own block it runs. */
        call: String = "",
    ) {
        if (settleStuckDrag(x, y) || full) return
        val block = EventBlocksModel.newBlock(kind, webhooks, scripts)
        block.call = call
        drag = Drag(block, null, x, y)
        targetKnown = false
    }

    /** A press on a value block: it is under the cursor. */
    fun beginValueDrag(
        item: ValueItem,
        x: Int,
        y: Int,
    ) {
        if (settleStuckDrag(x, y)) return
        valueDrag = ValueDrag(item, x, y)
    }

    /** A press on the name of [block], which sits in [list]: lifts it off the stack. */
    fun beginBlockDrag(
        block: EventBlock,
        list: MutableList<EventBlock>,
        x: Int,
        y: Int,
    ) {
        if (settleStuckDrag(x, y)) return
        val index = list.indexOf(block)
        if (index < 0) return
        val before = stackCopy()
        list.removeAt(index)
        drag = Drag(block, list to index, x, y, before)
        targetKnown = false
        touch()
    }

    /** A drag the release never reached ends with the next press. True when there was one. */
    private fun settleStuckDrag(
        x: Int,
        y: Int,
    ): Boolean {
        if (!dragging) return false
        dragTo(x, y)
        release()
        return true
    }

    /** The pointer moved with the button down. */
    fun dragTo(
        x: Int,
        y: Int,
    ) {
        valueDrag?.let {
            it.x = x
            it.y = y
            if (abs(x - it.startX) + abs(y - it.startY) > EventBlocksModel.DRAG_THRESHOLD) it.moved = true
        }
        val current = drag ?: return
        targetKnown = false
        current.x = x
        current.y = y
        if (abs(x - current.startX) + abs(y - current.startY) > EventBlocksModel.DRAG_THRESHOLD) current.moved = true
    }

    /** The button came up: a click puts the block back (or adds a palette block at the end), a drag drops it. */
    fun release() {
        valueDrag?.let {
            valueDrag = null
            releaseValue(it)
            return
        }
        val current = drag ?: return
        if (!current.moved) {
            drag = null
            val origin = current.origin
            if (origin == null) {
                record()
                roots += current.block
                scrollToEnd++
            } else {
                origin.first.add(origin.second.coerceAtMost(origin.first.size), current.block)
            }
            touch()
            return
        }
        drop(current)
    }

    /** Puts a block being dragged back where it came from (the page was left in the middle of a drag). */
    fun cancelDrag() {
        valueDrag = null
        val current = drag ?: return
        drag = null
        current.origin?.let { (list, index) -> list.add(index.coerceAtMost(list.size), current.block) }
        touch()
    }

    /** A click puts the value into the box that last had focus; a drag into the box it is let go over. */
    private fun releaseValue(dragged: ValueDrag) {
        if (!dragged.moved) {
            val box = lastBox
            val block = box?.let { (id, _) -> EventBlocksModel.flatten(roots).firstOrNull { it.id == id } }
            if (block == null || binding(block, box.second) == null) {
                toast(ToastKind.WARN, "Nowhere to put it", "Drag it onto a text box")
                return
            }
            insertValue(block, box.second, dragged.item)
            return
        }
        if (!canvasBounds.contains(dragged.x, dragged.y)) return
        val box = latestBoxes.lastOrNull { it.bounds.contains(dragged.x, dragged.y) } ?: return
        insertValue(box.block, box.offset, dragged.item)
    }

    /** Writes [item] into text box [offset] of [block] as one step, or says why it can't. */
    fun insertValue(
        block: EventBlock,
        offset: Int,
        item: ValueItem,
    ) {
        val refusal = EventBlocksModel.valueRefusal(block, offset, extras)
        if (refusal != null) {
            toast(ToastKind.WARN, "Can't drop it there", refusal)
            return
        }
        val binding = binding(block, offset) ?: return
        val text =
            if (EventBlocksModel.isNumberBox(block, offset)) {
                EventBlocksModel.insertNumber(binding.get(), item)
            } else {
                EventBlocksModel.insertValue(binding.get(), item)
            }
        if (text.length > MAX_EVENT_TEXT_LENGTH) {
            toast(ToastKind.WARN, "Can't add it", "A box holds at most $MAX_EVENT_TEXT_LENGTH characters.")
            return
        }
        record()
        binding.set(text)
        touch()
    }

    private fun drop(dragged: Drag) {
        drag = null
        val block = dragged.block
        val slots = latestSlots.filter { !EventBlocksModel.holds(block, it.list) }
        val slot = if (canvasBounds.contains(dragged.x, dragged.y)) EventBlocksModel.bestSlot(slots, dragged.x, dragged.y) else null
        if (slot != null) {
            val problem = EventBlocksModel.placementProblem(count, slot.depth, block, limits, container)
            if (problem == null) {
                // The slot may belong to a list that changed since it was drawn.
                val index = slot.index.coerceIn(0, slot.list.size)
                val origin = dragged.origin
                // Dropped back where it came from, nothing changed.
                if (origin == null || origin.first !== slot.list || origin.second != index) record(dragged.before ?: stackCopy())
                slot.list.add(index, block)
            } else {
                toast(ToastKind.WARN, "Can't put it there", problem)
                dragged.origin?.let { (list, index) -> list.add(index.coerceAtMost(list.size), block) }
            }
        }
        if (slot == null) dragged.before?.let(::record)
        // Off the stack, a block from the stack is removed and one from the palette just isn't added.
        touch()
    }

    // ---- What drawing needs and reports ----

    /** A frame is about to draw: the gaps the blocks report from now on replace last frame's. */
    fun beginFrame() {
        targetKnown = false
        rolled = false
        boxesRolled = false
        if (!dragging) noteFocus()
    }

    /** Remembers which block's text box has focus, for a click on a value block. */
    private fun noteFocus() {
        val key = focusedField() ?: return
        EventsFields.blockBox(key)?.let { lastBox = it }
    }

    /** A block's text box reports, while drawing, where it is. */
    fun reportBox(
        block: EventBlock,
        offset: Int,
        bounds: Bounds,
    ) {
        if (!boxesRolled) {
            latestBoxes = ArrayList()
            boxesRolled = true
        }
        latestBoxes += ValueBox(block, offset, bounds)
    }

    /** Whether a value being dragged would drop into text box [offset] of [block], drawn at [bounds]. */
    fun takesValue(
        block: EventBlock,
        offset: Int,
        bounds: Bounds,
    ): Boolean {
        val dragged = valueDrag?.takeIf { it.moved } ?: return false
        return canvasBounds.contains(dragged.x, dragged.y) &&
            bounds.contains(dragged.x, dragged.y) &&
            EventBlocksModel.valueRefusal(block, offset, extras) == null
    }

    /** The value block to draw under the cursor, or null unless one is being dragged. */
    fun valueGhost(): ValueGhost? = valueDrag?.takeIf { it.moved }?.let { ValueGhost(it.item, it.x, it.y) }

    /** A block (or the end of a list) reports, while drawing, that a drop into [list] at [index] would show at [x], [y]. */
    fun reportSlot(
        list: MutableList<EventBlock>,
        index: Int,
        x: Int,
        y: Int,
        depth: Int,
    ) {
        if (!rolled) {
            earlierSlots = latestSlots
            latestSlots = ArrayList()
            rolled = true
        }
        latestSlots += DropSlot(list, index, x, y, depth)
    }

    /** The stack's viewport, as drawn. */
    fun reportCanvas(bounds: Bounds) {
        canvasBounds = bounds
    }

    /** The gap a drop at the pointer would use, for the drop indicator; null unless a block is being dragged over the stack. */
    fun dropTarget(): DropSlot? {
        val dragged = drag?.takeIf { it.moved } ?: return null
        if (!canvasBounds.contains(dragged.x, dragged.y)) return null
        if (targetKnown) return target
        val drawn = if (rolled) earlierSlots else latestSlots
        target = EventBlocksModel.bestSlot(drawn.filter { !EventBlocksModel.holds(dragged.block, it.list) }, dragged.x, dragged.y)
        targetKnown = true
        return target
    }

    /** The block to draw under the cursor, or null unless one is being dragged. */
    fun ghost(): DragGhost? {
        val dragged = drag?.takeIf { it.moved } ?: return null
        return DragGhost(dragged.block, dragged.x, dragged.y, dragged.origin != null && !canvasBounds.contains(dragged.x, dragged.y))
    }
}
