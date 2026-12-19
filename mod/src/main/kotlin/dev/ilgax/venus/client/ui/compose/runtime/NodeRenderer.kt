package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.core.Bounds

/**
 * Paints a laid-out node tree through a [NodeCanvas], parents before children (children on
 * top), clipping children of nodes that clip or scroll. Children of a clipping node that lie
 * entirely outside it (a long list scrolled far away) are skipped; ones that merely poke out are
 * drawn and the canvas scissor discards what falls outside. A scroll container that has somewhere
 * to scroll also gets a scrollbar. A node's own [VNode.drawOver] comes after its children and scrollbar.
 */
object NodeRenderer {
    fun draw(
        node: VNode,
        canvas: NodeCanvas,
        focusColor: Int = DEFAULT_FOCUS_COLOR,
    ) {
        if (!node.shown) return
        node.draw(canvas)
        val b = node.bounds
        val clip = node.style.clip || node.style.scrollable
        if (clip) canvas.pushClip(b.x, b.y, b.width, b.height)
        val kids = node.children
        for (i in kids.indices) {
            val kid = kids[i]
            // Rows scrolled far out of a clipping parent cost nothing: skip them (with slack for glows).
            if (clip && !kid.style.absolute && !overlaps(kid.bounds, b)) continue
            draw(kid, canvas, focusColor)
        }
        if (clip) canvas.popClip()
        if (node.style.scrollable && node.showScrollbar && node.maxScrollY > 0) {
            canvas.scrollbar(b.x, b.y, b.width, b.height, node.scrollY, node.contentHeight)
        }
        node.drawOver(canvas)
        if (node.focused && !node.ownFocusRing) {
            canvas.box(b.x, b.y, b.width, b.height, node.cornerRadius, 0, 0, focusColor, 1)
        }
    }

    /** How far past a clip a node may reach (shadows, outlines) and still be drawn. */
    private const val CULL_SLACK = 12

    private fun overlaps(
        node: Bounds,
        clip: Bounds,
    ): Boolean =
        node.right > clip.x - CULL_SLACK &&
            node.x < clip.right + CULL_SLACK &&
            node.bottom > clip.y - CULL_SLACK &&
            node.y < clip.bottom + CULL_SLACK

    /** Champagne gold, the Venus accent; pages pass the live theme colour instead. */
    const val DEFAULT_FOCUS_COLOR = 0xFFF2C27F.toInt()
}
