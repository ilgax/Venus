package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeNode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.SpacerNode
import dev.ilgax.venus.client.ui.compose.node.TextAlign
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.runtime.VenusApplier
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
 * the node clamps it when the content shrinks.
 */
@Composable
fun ScrollColumn(
    mod: Mod = Mod,
    gap: Int = 0,
    align: Align = Align.Start,
    content: @Composable () -> Unit,
) {
    var scroll by remember { mutableIntStateOf(0) }
    val style =
        mod.spec.toStyle(
            NodeStyle(direction = Direction.Column, gap = gap, alignItems = align, scrollable = true),
        )
    ComposeNode<BoxNode, VenusApplier>(
        factory = ::BoxNode,
        update = {
            set(style) { this.style = it }
            set(mod.spec) { it.applyTo(this) }
            set(scroll) { this.scrollY = it }
            set(Unit) { this.onScrollChange = { value -> scroll = value } }
        },
        content = content,
    )
}
