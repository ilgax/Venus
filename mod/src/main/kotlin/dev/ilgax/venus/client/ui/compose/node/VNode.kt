package dev.ilgax.venus.client.ui.compose.node

import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusTheme
import java.util.concurrent.atomic.AtomicInteger

/**
 * One node of the Venus UI tree that Compose builds and the flex layout positions.
 *
 * A node holds three kinds of state: tree links ([parent], [children]), layout input
 * ([style]) and output ([bounds], [contentHeight]), and input handlers. Anything that can change
 * the size or position of the tree calls [markLayoutDirty], which flags this node and every
 * ancestor, so the host knows a relayout is needed by looking at the root alone.
 *
 * Nodes are only touched on the render thread.
 */
abstract class VNode {
    /** Stable identity, used by focus tracking. */
    val id: Int = nextId.incrementAndGet()

    var parent: VNode? = null
        private set

    private val childList = ArrayList<VNode>()

    /** Children in draw order (the last one is drawn on top). */
    val children: List<VNode> get() = childList

    /** Layout rules for this node. Replacing it with an unequal value schedules a relayout. */
    var style: NodeStyle = NodeStyle()
        set(value) {
            if (field != value) {
                field = value
                markLayoutDirty()
            }
        }

    /** Absolute GUI-pixel rectangle assigned by the last layout pass (already scroll-shifted). */
    var bounds: Bounds = Bounds(0, 0, 0, 0)
        internal set

    /** True while this node or a descendant changed since the last layout pass. */
    var layoutDirty: Boolean = true
        internal set

    /** Preferred (content-sized) outer size, cached by the measure pass. */
    internal var prefWidth: Int = 0
    internal var prefHeight: Int = 0

    /** Vertical scroll offset in pixels; only used when [NodeStyle.scrollable]. Clamped by layout. */
    var scrollY: Int = 0
        set(value) {
            if (field != value) {
                field = value
                markLayoutDirty()
            }
        }

    /** Full height of the children including padding, as of the last layout. */
    var contentHeight: Int = 0
        internal set

    /** How far this node can scroll: content that does not fit in its bounds. */
    val maxScrollY: Int get() = (contentHeight - bounds.height).coerceAtLeast(0)

    // ---- Input ----

    /** Mouse button pressed on this node (fires together with [onPress]). */
    var onClick: ((button: Int) -> Unit)? = null

    /** Mouse button pressed on this node; [onRelease] follows wherever the pointer is let go. */
    var onPress: ((button: Int) -> Unit)? = null
    var onRelease: ((button: Int) -> Unit)? = null

    /** The pointer entered (true) or left (false) this node, being the deepest hover target. */
    var onHoverChange: ((hovered: Boolean) -> Unit)? = null

    /** Mouse button pressed on this node, with the pointer's absolute position (for controls with parts). */
    var onPointer: ((x: Int, y: Int, button: Int) -> Unit)? = null

    /**
     * A key went down while this node, or a descendant, has focus, or (when [keyGlobal]) with no focused
     * node taking it. Arguments are the GLFW key code and modifier bits; return true when consumed.
     */
    var onKey: ((key: Int, modifiers: Int) -> Boolean)? = null

    /** Let [onKey] see keys even when this node is not focused; the topmost such node asks first. */
    var keyGlobal: Boolean = false

    /**
     * A character was typed while this node, or a descendant, has focus; the argument is the Unicode
     * code point. Return true when consumed.
     */
    var onChar: ((codepoint: Int) -> Boolean)? = null

    /** Mouse button pressed on this node, with the pointer position and the modifier bits held (see `Keys`). */
    var onMouseDown: ((x: Int, y: Int, button: Int, modifiers: Int) -> Unit)? = null

    /** The pointer moved to an absolute position while the button pressed on this node is still down. */
    var onDrag: ((x: Int, y: Int) -> Unit)? = null

    /** The node draws its own focus indication, so the renderer adds no outline. */
    var ownFocusRing: Boolean = false

    /** Wheel movement over this node (positive = up); return true when consumed. */
    var onScroll: ((dy: Double) -> Boolean)? = null

    /** Pixels a wheel notch scrolls this container; 0 uses the dispatcher's default. */
    var scrollStep: Int = 0

    /** Draw a scrollbar while this container has somewhere to scroll. */
    var showScrollbar: Boolean = true

    /** A scroll container's offset changed through wheel input or clamping, so state can follow. */
    var onScrollChange: ((scrollY: Int) -> Unit)? = null

    /**
     * The layout gave this node a new size. Runs during layout, so it may only write state that
     * the host settles afterwards (a lazy list learning how tall its viewport is).
     */
    var onResize: ((width: Int, height: Int) -> Unit)? = null

    /** Fill colour used instead of the normal one while hovered; 0 for no hover effect. */
    var hoverColor: Int = 0

    /** Takes part in Tab cycling and can hold keyboard focus. */
    var focusable: Boolean = false

    /** Wants hover tracking even without a handler, for nodes that draw their own hover look. */
    var hoverable: Boolean = false

    /** Lines shown in a tooltip once the pointer has rested on this node for a moment; null for none. */
    var tooltip: List<String>? = null

    /**
     * Input here belongs to a native widget laid over the node (a text box), so clicks are left
     * unhandled and reach the widget through the screen.
     */
    var nativeInput: Boolean = false

    /** A right-click on this node or anything in it, with the pointer's absolute position: opens its menu. */
    var onContext: ((x: Int, y: Int) -> Unit)? = null

    /** A page's bottom action or save bar: toasts stack above it. */
    var keepClear: Boolean = false

    /** A list row whose [reveal] nodes show only while the pointer or keyboard focus is somewhere in it. */
    var revealScope: Boolean = false

    /**
     * Draws this node and its children only while the [revealScope] around it has the pointer or focus, or
     * while this returns true. Its room stays reserved, so nothing moves. Null always draws it.
     */
    var reveal: (() -> Boolean)? = null

    var hovered: Boolean = false
        internal set

    /** Last pointer position seen while this node was the hover target. */
    var pointerX: Int = 0
        internal set
    var pointerY: Int = 0
        internal set

    var focused: Boolean = false
        internal set

    /** Whether the pointer is on this node or on a node inside it that reacts to hover. */
    val hoveredWithin: Boolean get() = hovered || childList.any { it.hoveredWithin }

    /** Whether this node or a node inside it holds keyboard focus. */
    val focusedWithin: Boolean get() = focused || childList.any { it.focusedWithin }

    /** Whether the renderer draws this node now (see [reveal]). */
    val shown: Boolean
        get() {
            val keep = reveal ?: return true
            val row = generateSequence(parent) { it.parent }.firstOrNull { it.revealScope } ?: return true
            return row.hoveredWithin || row.focusedWithin || keep()
        }

    internal val wantsHover: Boolean get() = onHoverChange != null || hoverColor != 0 || hoverable
    internal val wantsPointer: Boolean get() = onClick != null || onPress != null || onPointer != null || onMouseDown != null

    // ---- Tree editing ----

    fun insertChild(
        index: Int,
        child: VNode,
    ) {
        check(child.parent == null) { "Node ${child.id} already has a parent" }
        childList.add(index, child)
        child.parent = this
        markLayoutDirty()
    }

    fun removeChildren(
        index: Int,
        count: Int,
    ) {
        for (i in index until index + count) childList[i].parent = null
        childList.subList(index, index + count).clear()
        markLayoutDirty()
    }

    fun moveChildren(
        from: Int,
        to: Int,
        count: Int,
    ) {
        // Same semantics as Compose's Applier.move: `to` indexes the list before the removal.
        val moved = ArrayList(childList.subList(from, from + count))
        childList.subList(from, from + count).clear()
        childList.addAll(if (from > to) to else to - count, moved)
        markLayoutDirty()
    }

    fun clearChildren() {
        if (childList.isNotEmpty()) removeChildren(0, childList.size)
    }

    /**
     * Flags this node and its ancestors for relayout. Stops at the first already-dirty ancestor,
     * which is sound because a dirty node always has dirty ancestors.
     */
    fun markLayoutDirty() {
        var node: VNode? = this
        while (node != null && !node.layoutDirty) {
            node.layoutDirty = true
            node = node.parent
        }
    }

    /** Topmost ancestor (this node when detached). */
    fun root(): VNode {
        var node = this
        while (true) node = node.parent ?: return node
    }

    // ---- Layout and drawing hooks ----

    /** Content width of a childless node, excluding padding. Containers are sized from children. */
    open fun intrinsicWidth(measurer: TextMeasurer): Int = 0

    /** Content height of a childless node, excluding padding. */
    open fun intrinsicHeight(measurer: TextMeasurer): Int = 0

    /** The whole text this node shows while it is cut off for lack of room, else null. */
    open fun cutText(measurer: TextMeasurer): String? = null

    /** Corner radius used for the focus outline. */
    open val cornerRadius: Int get() = 0

    /** Draws this node's own visuals at [bounds]; children are drawn by the renderer. */
    open fun draw(canvas: NodeCanvas) {}

    /** Draws on top of the children and the scrollbar (a fade or a badge over a list). */
    open fun drawOver(canvas: NodeCanvas) {}

    private companion object {
        val nextId = AtomicInteger()
    }
}

/** The invisible top of a tree; its bounds are the area the host lays out into. */
class RootNode : VNode()

/**
 * A container with an optional rounded background, gradient, border and glass sheen.
 * Colours are ARGB ints; alpha 0 means "not drawn".
 */
class BoxNode : VNode() {
    var background: Int = 0

    /** Bottom colour of a vertical gradient starting at [background]; alpha 0 keeps it solid. */
    var gradientEnd: Int = 0
    var borderColor: Int = 0
    var borderWidth: Int = 1
    override var cornerRadius: Int = 0
    var glass: Float = 0f

    override fun draw(canvas: NodeCanvas) {
        val fill = if (hovered && hoverColor != 0) hoverColor else background
        val end = if (hovered && hoverColor != 0 || gradientEnd ushr 24 == 0) fill else gradientEnd
        if (fill ushr 24 == 0 && borderColor ushr 24 == 0) return
        val b = bounds
        canvas.box(b.x, b.y, b.width, b.height, cornerRadius, fill, end, borderColor, borderWidth, glass)
    }
}

/**
 * A single line of text, truncated with an ellipsis when its box is narrower than the text.
 * Size comes from the injected [TextMeasurer], so layout never touches a font directly.
 */
class TextNode : VNode() {
    var text: String = ""
        set(value) {
            if (field != value) {
                field = value
                markLayoutDirty()
            }
        }
    var color: Int = VenusTheme.TEXT
    var align: TextAlign = TextAlign.Start

    override fun intrinsicWidth(measurer: TextMeasurer): Int = measurer.width(text)

    override fun cutText(measurer: TextMeasurer): String? = text.takeIf { measurer.width(it) > bounds.width - style.padding.horizontal }

    override fun intrinsicHeight(measurer: TextMeasurer): Int = measurer.lineHeight

    override fun draw(canvas: NodeCanvas) {
        if (text.isEmpty()) return
        val b = bounds
        val pad = style.padding
        val innerWidth = (b.width - pad.horizontal).coerceAtLeast(0)
        val innerHeight = (b.height - pad.vertical).coerceAtLeast(0)
        val shown = minOf(canvas.width(text), innerWidth)
        val x =
            b.x + pad.left +
                when (align) {
                    TextAlign.Start -> 0
                    TextAlign.Center -> (innerWidth - shown) / 2
                    TextAlign.End -> innerWidth - shown
                }
        val y = b.y + pad.top + (innerHeight - canvas.lineHeight) / 2
        canvas.text(text, x, y, color, innerWidth)
    }
}

/** Empty space; give it a size with the modifier chain. */
class SpacerNode : VNode()
