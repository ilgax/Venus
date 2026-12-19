package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.ui.DropdownKey
import dev.ilgax.venus.client.ui.compose.ui.LocalMenu
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.compose.ui.SwitchKey

/** Fixed-width font: 6 px per character, 9 px tall lines. */
object FakeMeasurer : TextMeasurer {
    override fun width(text: String): Int = text.length * 6

    override val lineHeight: Int = 9
}

/** Records every drawing call as a readable string. */
open class RecordingCanvas : NodeCanvas {
    val calls = ArrayList<String>()

    override fun width(text: String): Int = FakeMeasurer.width(text)

    override val lineHeight: Int get() = FakeMeasurer.lineHeight

    override fun box(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fill: Int,
        fillEnd: Int,
        border: Int,
        borderWidth: Int,
        glass: Float,
    ) {
        calls += "box $x,$y ${width}x$height"
    }

    override fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    ) {
        calls += "text '$text' $x,$y max=$maxWidth"
    }

    override fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        calls += "push $x,$y ${width}x$height"
    }

    override fun popClip() {
        calls += "pop"
    }
}

/** [content] with [menu] as the dropdown menu of its page, which `ComposePage` provides in the game. */
@Composable
fun WithMenu(
    menu: MenuState,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalMenu provides menu, content)

/** The dropdown saying [label], or null. */
fun Sequence<VNode>.dropdown(label: String): CanvasNode? =
    filterIsInstance<CanvasNode>().firstOrNull { (it.layoutKey as? DropdownKey)?.label == label }

/** Every on/off switch, in tree order. */
fun Sequence<VNode>.switches(): List<CanvasNode> = filterIsInstance<CanvasNode>().filter { it.layoutKey is SwitchKey }.toList()

/** The switch labelled [label]. */
fun Sequence<VNode>.switch(label: String): CanvasNode = switches().first { (it.layoutKey as SwitchKey).label == label }

/** Whether the switch is on. */
val CanvasNode.isOn: Boolean get() = (layoutKey as SwitchKey).on

/** Builds a plain node tree without Compose, for engine tests. */
fun node(
    style: NodeStyle = NodeStyle(),
    vararg kids: VNode,
): BoxNode =
    BoxNode().also { box ->
        box.style = style
        kids.forEachIndexed { i, k -> box.insertChild(i, k) }
    }

fun textNode(
    text: String,
    style: NodeStyle = NodeStyle(),
): TextNode =
    TextNode().also {
        it.text = text
        it.style = style
    }
