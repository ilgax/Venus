package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeNode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.Dimension
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.Insets
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.SpacerNode
import dev.ilgax.venus.client.ui.compose.node.TextAlign
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.runtime.VenusApplier
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme

/**
 * A flex container; [direction] picks the main axis. Children are not overlaid: stack order is
 * the flex order. [Row] and [Column] are the usual entry points.
 */
@Composable
fun Box(
    mod: Mod = Mod,
    direction: Direction = Direction.Column,
    gap: Int = 0,
    justify: Justify = Justify.Start,
    align: Align = Align.Start,
    content: @Composable () -> Unit = {},
) {
    val style = mod.spec.toStyle(NodeStyle(direction = direction, gap = gap, justify = justify, alignItems = align))
    ComposeNode<BoxNode, VenusApplier>(
        factory = ::BoxNode,
        update = {
            set(style) { this.style = it }
            set(mod.spec) { it.applyTo(this) }
        },
        content = content,
    )
}

/** Children left to right. */
@Composable
fun Row(
    mod: Mod = Mod,
    gap: Int = 0,
    justify: Justify = Justify.Start,
    align: Align = Align.Start,
    content: @Composable () -> Unit,
) = Box(mod, Direction.Row, gap, justify, align, content)

/** Children top to bottom. */
@Composable
fun Column(
    mod: Mod = Mod,
    gap: Int = 0,
    justify: Justify = Justify.Start,
    align: Align = Align.Start,
    content: @Composable () -> Unit,
) = Box(mod, Direction.Column, gap, justify, align, content)

/** One line of text, truncated with an ellipsis when it does not fit. */
@Composable
fun Text(
    text: String,
    mod: Mod = Mod,
    color: Int = VenusTheme.TEXT,
    align: TextAlign = TextAlign.Start,
) {
    val style = mod.spec.toStyle(NodeStyle())
    ComposeNode<TextNode, VenusApplier>(
        factory = ::TextNode,
        update = {
            set(style) { this.style = it }
            set(mod.spec) { it.applyTo(this) }
            set(text) { this.text = it }
            set(color) { this.color = it }
            set(align) { this.align = it }
        },
    )
}

/** Empty space; size it with `mod`. */
@Composable
fun Spacer(mod: Mod = Mod) {
    val style = mod.spec.toStyle(NodeStyle())
    ComposeNode<SpacerNode, VenusApplier>(
        factory = ::SpacerNode,
        update = {
            set(style) { this.style = it }
            set(mod.spec) { it.applyTo(this) }
        },
    )
}

/**
 * A vertical scroll container: children keep their full height and the mouse wheel moves them
 * under the clipped viewport. The offset lives in `remember`, so it survives recomposition and
 * the node clamps it when the content shrinks. [scrollStep] is the pixels one wheel notch moves
 * (0 for the default) and [scrollbar] turns the scrollbar off. Raising [scrollToEnd] above what it was
 * when the column came up scrolls to the end once (to show something just added).
 */
@Composable
fun ScrollColumn(
    mod: Mod = Mod,
    gap: Int = 0,
    align: Align = Align.Start,
    scrollStep: Int = 0,
    scrollbar: Boolean = true,
    scrollToEnd: Int = 0,
    content: @Composable () -> Unit,
) {
    var scroll by remember { mutableIntStateOf(0) }
    var seenEnd by remember { mutableIntStateOf(scrollToEnd) }
    if (scrollToEnd > seenEnd) {
        // Past any real offset: layout clamps it to the end and reports the clamped value back.
        scroll = Int.MAX_VALUE
        seenEnd = scrollToEnd
    }
    val style =
        mod.spec.toStyle(
            NodeStyle(direction = Direction.Column, gap = gap, alignItems = align, scrollable = true),
        )
    ComposeNode<BoxNode, VenusApplier>(
        factory = ::BoxNode,
        update = {
            set(style) { this.style = it }
            set(mod.spec) { it.applyTo(this) }
            set(scrollStep) { this.scrollStep = it }
            set(scrollbar) { this.showScrollbar = it }
            set(scroll) { this.scrollY = it }
            set(Unit) { this.onScrollChange = { value -> scroll = value } }
        },
        content = content,
    )
}

/**
 * A node that draws itself: [onDraw] runs every frame with the canvas and the node's bounds, so a
 * control can reuse the Venus drawing helpers or animate. [measureWidth] and [measureHeight] give
 * the content size when `mod` does not fix it; [layoutKey] names whatever they depend on so a
 * change relays the tree out. [content] is laid out like a [Box], which makes cards. [onDrawOver]
 * paints after the children, on top of them (a dragged block's ghost).
 */
@Composable
fun Canvas(
    mod: Mod = Mod,
    layoutKey: Any? = null,
    measureWidth: ((TextMeasurer) -> Int)? = null,
    measureHeight: ((TextMeasurer) -> Int)? = null,
    direction: Direction = Direction.Column,
    gap: Int = 0,
    justify: Justify = Justify.Start,
    align: Align = Align.Start,
    onDraw: (DrawScope) -> Unit,
    onDrawOver: ((DrawScope) -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    val style = mod.spec.toStyle(NodeStyle(direction = direction, gap = gap, justify = justify, alignItems = align))
    ComposeNode<CanvasNode, VenusApplier>(
        factory = ::CanvasNode,
        update = {
            set(style) { this.style = it }
            set(mod.spec) { it.applyTo(this) }
            set(layoutKey) { this.layoutKey = it }
            set(measureWidth) { this.measureWidth = it }
            set(measureHeight) { this.measureHeight = it }
            set(onDraw) { this.onDraw = it }
            set(onDrawOver) { this.onDrawOver = it }
        },
        content = content,
    )
}

/**
 * Room for a native text box. The page that owns the box (`ComposePage`, given a field named [key])
 * lays it over this node, shows [value] in it and reports typing through [onValueChange]. The
 * height is a Venus input's unless `mod` sets one; give it a width. A [placeholder] replaces the one the
 * box was declared with, for boxes that serve different rows over time.
 */
@Composable
fun TextField(
    key: String,
    value: String,
    onValueChange: (String) -> Unit,
    mod: Mod = Mod,
    placeholder: String? = null,
    /** For a search box: how many results the query found, as a word or two ("12 found"). */
    status: String? = null,
    /** Outlines the box in red: what it holds can't be saved. */
    error: Boolean = false,
) {
    val spec = if (mod.spec.height == Dimension.Wrap) mod.spec.copy(height = Dimension.Fixed(VenusDimensions.INPUT_HEIGHT)) else mod.spec
    val style = spec.toStyle(NodeStyle())
    ComposeNode<TextFieldNode, VenusApplier>(
        factory = ::TextFieldNode,
        update = {
            set(style) { this.style = it }
            set(spec) { it.applyTo(this) }
            set(key) { this.key = it }
            set(value) { this.value = it }
            set(onValueChange) { this.onValueChange = it }
            set(placeholder) { this.placeholder = it }
            set(status) { this.status = it }
            set(error) { this.error = it }
        },
    )
}

/**
 * A page-local dialog layer: a scrim over the whole page with [content] centered on it, sitting
 * above everything declared before it. The scrim takes clicks, hover and the wheel, so nothing
 * underneath reacts while it is open; leave it out of the composition to close the dialog.
 * [onKey], if given, sees every key while the overlay is up (return true to consume), so a
 * dialog can handle Escape and Enter. A click on the scrim, or on [content] that handles none of its
 * own, runs [onClick] (nothing by default). Text boxes outside the overlay are hidden by their page.
 */
@Composable
fun Overlay(
    onKey: ((key: Int, modifiers: Int) -> Boolean)? = null,
    onClick: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val style =
        NodeStyle(
            direction = Direction.Column,
            justify = Justify.Center,
            alignItems = Align.Center,
            padding = Insets.symmetric(horizontal = OVERLAY_MARGIN),
            absolute = true,
        )
    val base =
        Mod
            .background(VenusTheme.MODAL_SCRIM, radius = 0)
            .clickable { onClick() }
            .onScroll { true }
            .onHover { }
    val spec = (if (onKey != null) base.onKey(global = true, onKey) else base).spec
    ComposeNode<BoxNode, VenusApplier>(
        factory = ::BoxNode,
        update = {
            set(style) { this.style = it }
            set(spec) { it.applyTo(this) }
        },
        content = content,
    )
}

/** Space kept free at each side of the page around a dialog. */
private const val OVERLAY_MARGIN = Space.SM
