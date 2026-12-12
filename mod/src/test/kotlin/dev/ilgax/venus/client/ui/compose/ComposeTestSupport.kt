package dev.ilgax.venus.client.ui.compose

import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode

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
