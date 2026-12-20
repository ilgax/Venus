package dev.ilgax.venus.client.ui.page.events

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_CONDITION_KINDS
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import java.util.IdentityHashMap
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

/**
 * Everything the Compose block editor knows and does, apart from drawing it: the stack of blocks being
 * edited (if and repeat blocks hold blocks of their own), what the server offers on the palette, and
 * dragging a block off the palette, between and out of the stack. A click on a palette block adds it at the
 * end; a block dragged onto the palette or anywhere off the stack is removed.
 *
 * Blocks are plain objects the text boxes write into; [revision] is the Compose state that tells the
 * composables something about them changed, so everything that draws a block reads it. The boxes are
 * pooled: [fieldKey] hands them out in block order (see [EventsFields]), so a box belongs to whichever
 * block is at its position and typing flows into the block that row was composed for.
 *
 * Where a dropped block lands comes from where the last frame drew the stack: the blocks report their
 * gaps while they draw ([reportSlot]), and a drop picks the nearest. The classic `EventBlockEditor` does
 * the same with its own layout. A block lifted off the stack leaves it at once, as it does there, and goes
 * back where it was after a click that didn't move.
 */
class EventBlocksState(
    private val toast: (ToastKind, String, String) -> Unit,
) {
    private class Drag(
        val block: EventBlock,
        /** Where it came from, to put it back after a plain click; null for a block off the palette. */
        val origin: Pair<MutableList<EventBlock>, Int>?,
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

    /** Raised when a block was added at the end, so the stack scrolls to show it. */
    var scrollToEnd by mutableIntStateOf(0)
        private set

    /** Where the stack's viewport was drawn last; a drop outside it removes the block. */
    var canvasBounds: Bounds = Bounds(0, 0, 0, 0)
        private set

    private var drag: Drag? = null
    private var latestSlots = ArrayList<DropSlot>()
    private var earlierSlots: List<DropSlot> = emptyList()
    private var rolled = false
    private val fieldSlots = IdentityHashMap<EventBlock, Int>()
    private var fieldSlotsRevision = -1

    /** The if and repeat blocks folded to one line, by block id. */
    var collapsed by mutableStateOf<Set<Int>>(emptySet())
        private set

    fun isCollapsed(block: EventBlock): Boolean = block.id in collapsed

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
    val full: Boolean get() = count >= MAX_EVENT_BLOCKS

    /** Whether a block is being dragged right now. */
    val dragging: Boolean get() = drag != null

    // ---- Loading and saving ----

    /** Shows [actions] as blocks. */
    fun load(actions: List<EventAction>) {
        collapsed = emptySet()
        roots.clear()
        roots += EventBlocksModel.toBlocks(actions)
        drag = null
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

    /** The name of the pooled box that edits text box [offset] of [block], or null when the pool has no box for it. */
    fun fieldKey(
        block: EventBlock,
        offset: Int,
    ): String? {
        val seen = revision
        if (fieldSlotsRevision != seen) {
            fieldSlotsRevision = seen
            fieldSlots.clear()
            EventBlocksModel.flatten(roots).forEachIndexed { index, b -> fieldSlots[b] = index }
        }
        val slot = fieldSlots[block] ?: return null
        return if (slot < MAX_EVENT_BLOCKS) EventsFields.block(slot * EventBlocksModel.FIELDS_PER_BLOCK + offset) else null
    }

    /** Something in a block changed (a box was typed in, a chip clicked). */
    fun touch() {
        revision++
    }

    // ---- Block edits ----

    /** Removes [block] from [list]. */
    fun remove(
        list: MutableList<EventBlock>,
        block: EventBlock,
    ) {
        list.remove(block)
        touch()
    }

    fun pickWebhook(
        block: EventBlock,
        name: String,
    ) {
        block.webhook = name
        touch()
    }

    fun pickScript(
        block: EventBlock,
        name: String,
    ) {
        block.script = name
        touch()
    }

    fun toggleSpikes(block: EventBlock) {
        block.onlySpikes = !block.onlySpikes
        touch()
    }

    fun toggleElse(block: EventBlock) {
        block.hasElse = !block.hasElse
        touch()
    }

    fun cycleCondition(block: EventBlock) {
        block.conditionKind = EventBlocksModel.next(EVENT_CONDITION_KINDS, block.conditionKind)
        touch()
    }

    fun pickOp(
        block: EventBlock,
        op: String,
    ) {
        block.op = op
        touch()
    }

    // ---- Dragging ----

    /** A press on the palette's [kind]: a new block is under the cursor, unless the rule is full. */
    fun beginPaletteDrag(
        kind: String,
        x: Int,
        y: Int,
    ) {
        if (settleStuckDrag(x, y) || full) return
        drag = Drag(EventBlocksModel.newBlock(kind, webhooks, scripts), null, x, y)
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
        list.removeAt(index)
        drag = Drag(block, list to index, x, y)
        touch()
    }

    /** A drag the release never reached ends with the next press. True when there was one. */
    private fun settleStuckDrag(
        x: Int,
        y: Int,
    ): Boolean {
        if (drag == null) return false
        dragTo(x, y)
        release()
        return true
    }

    /** The pointer moved with the button down. */
    fun dragTo(
        x: Int,
        y: Int,
    ) {
        val current = drag ?: return
        current.x = x
        current.y = y
        if (abs(x - current.startX) + abs(y - current.startY) > EventBlocksModel.DRAG_THRESHOLD) current.moved = true
    }

    /** The button came up: a click puts the block back (or adds a palette block at the end), a drag drops it. */
    fun release() {
        val current = drag ?: return
        if (!current.moved) {
            drag = null
            val origin = current.origin
            if (origin == null) {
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
        val current = drag ?: return
        drag = null
        current.origin?.let { (list, index) -> list.add(index.coerceAtMost(list.size), current.block) }
        touch()
    }

    private fun drop(dragged: Drag) {
        drag = null
        val block = dragged.block
        val slots = latestSlots.filter { !EventBlocksModel.holds(block, it.list) }
        val slot = if (canvasBounds.contains(dragged.x, dragged.y)) EventBlocksModel.bestSlot(slots, dragged.x, dragged.y) else null
        if (slot != null) {
            val problem = EventBlocksModel.placementProblem(count, slot.depth, block)
            if (problem == null) {
                // The slot may belong to a list that changed since it was drawn.
                slot.list.add(slot.index.coerceIn(0, slot.list.size), block)
            } else {
                toast(ToastKind.WARN, "Can't put it there", problem)
                dragged.origin?.let { (list, index) -> list.add(index.coerceAtMost(list.size), block) }
            }
        }
        // Off the stack, a block from the stack is removed and one from the palette just isn't added.
        touch()
    }

    // ---- What drawing needs and reports ----

    /** A frame is about to draw: the gaps the blocks report from now on replace last frame's. */
    fun beginFrame() {
        rolled = false
    }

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
        val drawn = if (rolled) earlierSlots else latestSlots
        return EventBlocksModel.bestSlot(drawn.filter { !EventBlocksModel.holds(dragged.block, it.list) }, dragged.x, dragged.y)
    }

    /** The block to draw under the cursor, or null unless one is being dragged. */
    fun ghost(): DragGhost? {
        val dragged = drag?.takeIf { it.moved } ?: return null
        return DragGhost(dragged.block, dragged.x, dragged.y, dragged.origin != null && !canvasBounds.contains(dragged.x, dragged.y))
    }
}
