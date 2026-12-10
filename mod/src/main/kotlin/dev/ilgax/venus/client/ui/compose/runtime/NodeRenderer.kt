package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.VNode

/**
 * Paints a laid-out node tree through a [NodeCanvas], parents before children (children on
 * top), clipping children of nodes that clip or scroll. Nodes entirely outside an active clip
 * are still visited; the canvas scissor discards what falls outside.
 */
object NodeRenderer {
    fun draw(
        node: VNode,
        canvas: NodeCanvas,
        focusColor: Int = DEFAULT_FOCUS_COLOR,
    ) {
        node.draw(canvas)
        val b = node.bounds
        val clip = node.style.clip || node.style.scrollable
        if (clip) canvas.pushClip(b.x, b.y, b.width, b.height)
        val kids = node.children
        for (i in kids.indices) draw(kids[i], canvas, focusColor)
        if (clip) canvas.popClip()
        if (node.focused) {
            canvas.box(b.x, b.y, b.width, b.height, node.cornerRadius, 0, 0, focusColor, 1)
        }
    }

    /** Champagne gold, the Venus accent; pages pass the live theme colour instead. */
    const val DEFAULT_FOCUS_COLOR = 0xFFF2C27F.toInt()
}
