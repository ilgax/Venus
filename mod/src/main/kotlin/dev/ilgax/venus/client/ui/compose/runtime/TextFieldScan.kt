package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.core.Bounds

/**
 * Finds the text field nodes in a laid-out tree and decides which of them may show their native
 * widget. A field shows only when it is entirely inside the page area and every clipping or
 * scrolling ancestor, and, while an overlay (dialog) is up, only when it belongs to the overlay.
 * Pure logic over node bounds, so it runs without Minecraft.
 */
object TextFieldScan {
    /** A field node found in the tree, and whether its widget should be visible. */
    class Found(
        val node: TextFieldNode,
        val visible: Boolean,
        /** An overlay is up and the field isn't part of it. */
        val covered: Boolean = false,
    )

    /** The fields in [root] by key (the last one wins when a key repeats), in tree order. */
    fun scan(
        root: VNode,
        area: Bounds,
    ): Map<String, Found> {
        val found = LinkedHashMap<String, Found>()
        walk(root, area, inOverlay = false, overlayOpen = hasOverlay(root), found)
        return found
    }

    private fun hasOverlay(node: VNode): Boolean = node.style.absolute || node.children.any { hasOverlay(it) }

    private fun walk(
        node: VNode,
        clip: Bounds,
        inOverlay: Boolean,
        overlayOpen: Boolean,
        out: MutableMap<String, Found>,
    ) {
        val overlay = inOverlay || node.style.absolute
        if (node is TextFieldNode) {
            val b = node.bounds
            val inside = b.width > 0 && b.height > 0 && b.x >= clip.x && b.y >= clip.y && b.right <= clip.right && b.bottom <= clip.bottom
            val covered = overlayOpen && !overlay
            out[node.key] = Found(node, inside && !covered, covered)
        }
        val next = if (node.style.clip || node.style.scrollable) intersect(clip, node.bounds) else clip
        for (child in node.children) walk(child, next, overlay, overlayOpen, out)
    }

    private fun intersect(
        a: Bounds,
        b: Bounds,
    ): Bounds {
        val x = maxOf(a.x, b.x)
        val y = maxOf(a.y, b.y)
        return Bounds(x, y, (minOf(a.right, b.right) - x).coerceAtLeast(0), (minOf(a.bottom, b.bottom) - y).coerceAtLeast(0))
    }
}
