package dev.ilgax.venus.client.ui.compose.node

import dev.ilgax.venus.client.ui.core.Bounds

/**
 * What a [CanvasNode] gets to draw with: the [canvas], the node's [bounds], the [inner] area left
 * after its padding, whether the pointer is [hovered] over it, and where the pointer last was
 * ([pointerX], [pointerY]) while it was. One instance is reused for every draw of a node.
 */
class DrawScope internal constructor() {
    lateinit var canvas: NodeCanvas
        internal set
    var bounds: Bounds = Bounds(0, 0, 0, 0)
        internal set
    var inner: Bounds = Bounds(0, 0, 0, 0)
        internal set
    var hovered: Boolean = false
        internal set

    /** Whether the pointer is over the node or a control inside it, for a list row's wash. */
    val hoveredWithin: Boolean get() = node.hoveredWithin
    internal lateinit var node: VNode
    var pointerX: Int = 0
        internal set
    var pointerY: Int = 0
        internal set

    /** Whether the node holds keyboard focus. */
    var focused: Boolean = false
        internal set
}

/**
 * A node that draws itself with a callback, for controls that are more than a box and some text
 * (buttons, segmented controls, avatars). It can also hold children, so a card is a canvas node
 * that draws its frame and lays out what is inside. The callback runs on every frame, so
 * animations keep state of their own and advance it there.
 */
class CanvasNode : VNode() {
    var onDraw: ((DrawScope) -> Unit)? = null

    /** Draws after the children and the scrollbar, on top of them. */
    var onDrawOver: ((DrawScope) -> Unit)? = null

    /** Content width of a childless node, from the text measurer; null for zero. */
    var measureWidth: ((TextMeasurer) -> Int)? = null

    /** Content height of a childless node; null for zero. */
    var measureHeight: ((TextMeasurer) -> Int)? = null

    /** Anything the measuring depends on (a label, say); a change schedules a relayout. */
    var layoutKey: Any? = null
        set(value) {
            if (field != value) {
                field = value
                markLayoutDirty()
            }
        }

    /** For a node that draws its own text: the whole text while it is cut off, else null. */
    var fullText: ((TextMeasurer, Bounds) -> String?)? = null

    private val scope = DrawScope().also { it.node = this }

    override fun cutText(measurer: TextMeasurer): String? = fullText?.invoke(measurer, bounds)

    override fun intrinsicWidth(measurer: TextMeasurer): Int = measureWidth?.invoke(measurer) ?: 0

    override fun intrinsicHeight(measurer: TextMeasurer): Int = measureHeight?.invoke(measurer) ?: 0

    override fun draw(canvas: NodeCanvas) {
        onDraw?.let { draw -> draw(prepared(canvas)) }
    }

    override fun drawOver(canvas: NodeCanvas) {
        onDrawOver?.let { draw -> draw(prepared(canvas)) }
    }

    private fun prepared(canvas: NodeCanvas): DrawScope {
        val pad = style.padding
        scope.canvas = canvas
        scope.bounds = bounds
        scope.inner = Bounds(bounds.x + pad.left, bounds.y + pad.top, bounds.width - pad.horizontal, bounds.height - pad.vertical)
        scope.hovered = hovered
        scope.focused = focused
        scope.pointerX = pointerX
        scope.pointerY = pointerY
        return scope
    }
}

/**
 * Space for a native text box. Layout treats it like any node; the page that owns the real
 * widget (see `ComposePage`) finds the node by [key], moves the widget onto its bounds and
 * mirrors [value] into it. Typing flows back through [onValueChange].
 */
class TextFieldNode : VNode() {
    init {
        nativeInput = true
    }

    /** Names the page's widget; unique among the fields currently in the tree. */
    var key: String = ""
    var value: String = ""
    var onValueChange: ((String) -> Unit)? = null

    /** The hint shown while empty, instead of the one the box was declared with; null keeps the declared one. */
    var placeholder: String? = null

    /** A search box's result count ("12 found"), shown at its right end while it holds a query. */
    var status: String? = null

    /** Whether what the box holds is wrong; its outline turns red. */
    var error: Boolean = false

    /** Draws the field's frame, set by the page that owns the widget. */
    var painter: (() -> Unit)? = null

    override fun draw(canvas: NodeCanvas) {
        painter?.invoke()
    }
}
