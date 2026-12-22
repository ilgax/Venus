package dev.ilgax.venus.client.ui.compose.layout

import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.Dimension
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A small flexbox engine on whole GUI pixels, with no Minecraft dependency.
 *
 * [layout] runs two passes over the tree:
 *  1. measure (bottom-up): every node's content-sized "preferred" size, from its children or,
 *     for a childless node, from [VNode.intrinsicWidth]/[VNode.intrinsicHeight];
 *  2. place (top-down): the parent hands each child its final rectangle after resolving
 *     [Dimension]s, distributing free space (grow) or missing space (shrink) along the main
 *     axis, then justifying and aligning.
 *
 * Both passes skip subtrees that are clean (see [VNode.layoutDirty]) and whose assigned
 * rectangle did not change, so a relayout after a small edit only revisits the edited path.
 * That also holds under a dirty root: a change the nodes can't see, such as another font, does not measure
 * them again, so they have to be built anew (see `ComposePage`).
 *
 * Scroll containers ([dev.ilgax.venus.client.ui.compose.node.NodeStyle.scrollable]) give their
 * children an unbounded main axis, so `Fill` children there are content-sized.
 */
object FlexLayout {
    /** Lays out [root] into the given rectangle; the root's own size rules are ignored. */
    fun layout(
        root: VNode,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        measurer: TextMeasurer,
    ) {
        measure(root, measurer)
        place(root, x, y, max(0, width), max(0, height))
    }

    fun layout(
        root: VNode,
        bounds: Bounds,
        measurer: TextMeasurer,
    ) = layout(root, bounds.x, bounds.y, bounds.width, bounds.height, measurer)

    // ---- Measure ----

    private fun measure(
        node: VNode,
        measurer: TextMeasurer,
    ) {
        if (!node.layoutDirty) return
        val all = node.children
        for (i in all.indices) measure(all[i], measurer)
        val kids = flowChildren(all)
        val s = node.style
        val row = s.direction == Direction.Row
        var contentW: Int
        var contentH: Int
        if (kids.isEmpty()) {
            contentW = node.intrinsicWidth(measurer)
            contentH = node.intrinsicHeight(measurer)
        } else {
            var mainSum = 0
            var crossMax = 0
            for (i in kids.indices) {
                val c = kids[i]
                mainSum += if (row) c.prefWidth else c.prefHeight
                crossMax = max(crossMax, if (row) c.prefHeight else c.prefWidth)
            }
            mainSum += s.gap * (kids.size - 1)
            contentW = if (row) mainSum else crossMax
            contentH = if (row) crossMax else mainSum
        }
        node.prefWidth = sizeOf(s.width, contentW + s.padding.horizontal, s.minWidth, s.maxWidth)
        node.prefHeight = sizeOf(s.height, contentH + s.padding.vertical, s.minHeight, s.maxHeight)
    }

    /** Preferred size along one axis: a fixed size wins, anything else is content-sized. */
    private fun sizeOf(
        dim: Dimension,
        content: Int,
        minSize: Int,
        maxSize: Int,
    ): Int = clampSize(if (dim is Dimension.Fixed) dim.px else content, minSize, maxSize)

    // ---- Place ----

    private fun place(
        node: VNode,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        val old = node.bounds
        if (!node.layoutDirty && old.x == x && old.y == y && old.width == width && old.height == height) return
        node.bounds = Bounds(x, y, width, height)
        if (old.width != width || old.height != height) node.onResize?.invoke(width, height)
        val all = node.children
        val kids = flowChildren(all)
        val s = node.style
        val pad = s.padding
        if (kids.isEmpty()) {
            node.contentHeight = height
            placeAbsolute(all, x, y, width, height)
            node.layoutDirty = false
            return
        }

        val row = s.direction == Direction.Row
        val scroll = s.scrollable && !row
        val innerX = x + pad.left
        val innerY = y + pad.top
        val innerW = max(0, width - pad.horizontal)
        val innerH = max(0, height - pad.vertical)
        val innerMain = if (row) innerW else innerH
        val innerCross = if (row) innerH else innerW
        val n = kids.size

        // Hypothetical main sizes and flex factors.
        val base = DoubleArray(n)
        val grow = DoubleArray(n)
        val minMain = IntArray(n)
        val maxMain = IntArray(n)
        var baseSum = 0.0
        for (i in 0 until n) {
            val c = kids[i]
            val cs = c.style
            val dim: Dimension =
                when {
                    cs.weight > 0f -> Dimension.Fill(cs.weight)
                    row -> cs.width
                    else -> cs.height
                }
            val pref = if (row) c.prefWidth else c.prefHeight
            minMain[i] = if (row) cs.minWidth else cs.minHeight
            maxMain[i] = if (row) cs.maxWidth else cs.maxHeight
            val basis =
                when (dim) {
                    is Dimension.Fixed -> dim.px
                    is Dimension.Wrap -> pref
                    is Dimension.Percent -> if (scroll) pref else (dim.fraction * innerMain).roundToInt()
                    is Dimension.Fill -> if (scroll) pref else 0
                }
            if (dim is Dimension.Fill && !scroll) grow[i] = dim.weight.toDouble()
            // Growing items start from their raw basis (0) so min/max are resolved by [distribute].
            base[i] = if (grow[i] > 0.0) basis.toDouble() else clampSize(basis, minMain[i], maxMain[i]).toDouble()
            baseSum += base[i]
        }
        val gaps = s.gap * (n - 1)

        // Share out free (grow) or missing (shrink) main-axis space.
        val sizes = base.copyOf()
        if (!scroll) {
            val free = innerMain - gaps - baseSum
            if (free > 0.0) {
                distribute(sizes, grow, minMain, maxMain, free)
            } else if (free < 0.0) {
                val shrinkWeights = DoubleArray(n) { kids[it].style.shrink * base[it] }
                distribute(sizes, shrinkWeights, minMain, maxMain, free)
            }
            for (i in 0 until n) sizes[i] = min(max(sizes[i], minMain[i].toDouble()), maxMain[i].toDouble())
        }

        // Whole-pixel sizes whose rounding errors cancel out, so flexed rows still add up.
        val main = IntArray(n)
        var acc = 0.0
        var prev = 0
        var mainTotal = gaps
        for (i in 0 until n) {
            acc += sizes[i]
            val r = acc.roundToInt()
            main[i] = r - prev
            prev = r
            mainTotal += main[i]
        }

        // Natural content extent, exposed for scroll containers; scroll offset is clamped to it.
        var crossTotal = 0
        val cross = IntArray(n)
        for (i in 0 until n) {
            val c = kids[i]
            val cs = c.style
            val align = cs.alignSelf ?: s.alignItems
            val dim = if (row) cs.height else cs.width
            val pref = if (row) c.prefHeight else c.prefWidth
            val minC = if (row) cs.minHeight else cs.minWidth
            val maxC = if (row) cs.maxHeight else cs.maxWidth
            val size =
                when (dim) {
                    is Dimension.Fixed -> dim.px
                    is Dimension.Fill -> innerCross
                    is Dimension.Percent -> (dim.fraction * innerCross).roundToInt()
                    is Dimension.Wrap -> if (align == Align.Stretch) innerCross else pref
                }
            cross[i] = clampSize(size, minC, maxC)
            crossTotal = max(crossTotal, cross[i])
        }
        node.contentHeight = pad.vertical + if (row) crossTotal else mainTotal

        var scrollOffset = 0
        if (scroll) {
            val clamped = node.scrollY.coerceIn(0, max(0, node.contentHeight - height))
            if (clamped != node.scrollY) {
                node.scrollY = clamped
                node.onScrollChange?.invoke(clamped)
            }
            scrollOffset = clamped
        }

        // Justify: where the first child starts and how much extra space sits between children.
        val leftover = if (scroll) 0 else max(0, innerMain - mainTotal)
        var lead = 0.0
        var between = s.gap.toDouble()
        when (s.justify) {
            Justify.Start -> {}
            Justify.Center -> lead = leftover / 2.0
            Justify.End -> lead = leftover.toDouble()
            Justify.SpaceBetween -> if (n > 1) between += leftover / (n - 1.0)
            Justify.SpaceAround -> {
                lead = leftover / (2.0 * n)
                between += leftover / n.toDouble()
            }
        }

        var pos = lead
        for (i in 0 until n) {
            val c = kids[i]
            val align = c.style.alignSelf ?: s.alignItems
            val crossOffset =
                when (align) {
                    Align.Start, Align.Stretch -> 0
                    Align.Center -> (innerCross - cross[i]) / 2
                    Align.End -> innerCross - cross[i]
                }
            val start = pos.roundToInt()
            if (row) {
                place(c, innerX + start, innerY + crossOffset, main[i], cross[i])
            } else {
                place(c, innerX + crossOffset, innerY + start - scrollOffset, cross[i], main[i])
            }
            pos += main[i] + between
        }
        placeAbsolute(all, x, y, width, height)
        node.layoutDirty = false
    }

    /** The children that take part in flex flow: all but the overlay (absolute) ones. */
    private fun flowChildren(all: List<VNode>): List<VNode> = if (all.none { it.style.absolute }) all else all.filter { !it.style.absolute }

    /** Overlay children cover the parent's whole rectangle. */
    private fun placeAbsolute(
        all: List<VNode>,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        for (i in all.indices) if (all[i].style.absolute) place(all[i], x, y, width, height)
    }

    /**
     * CSS-style flexible length resolution: spreads [free] over the items by [weights], and
     * whenever an item would break its min/max it is frozen at that limit and the rest share
     * what remains. Positive [free] grows, negative shrinks. [sizes] holds the starting sizes
     * and receives the result.
     */
    private fun distribute(
        sizes: DoubleArray,
        weights: DoubleArray,
        minSizes: IntArray,
        maxSizes: IntArray,
        free: Double,
    ) {
        val n = sizes.size
        val start = sizes.copyOf()
        val frozen = BooleanArray(n) { weights[it] <= 0.0 }
        var remaining = free
        while (true) {
            var total = 0.0
            for (i in 0 until n) if (!frozen[i]) total += weights[i]
            if (total <= 0.0) return
            var violation = 0.0
            val wanted = DoubleArray(n)
            val target = DoubleArray(n)
            for (i in 0 until n) {
                if (frozen[i]) continue
                val t = start[i] + remaining * weights[i] / total
                wanted[i] = t
                val c = min(max(t, minSizes[i].toDouble()), maxSizes[i].toDouble())
                target[i] = c
                violation += c - t
            }
            var froze = false
            for (i in 0 until n) {
                if (frozen[i]) continue
                val hit = (violation > 0.0 && target[i] > wanted[i]) || (violation < 0.0 && target[i] < wanted[i])
                if (violation == 0.0 || hit) {
                    sizes[i] = target[i]
                    if (violation != 0.0) {
                        frozen[i] = true
                        froze = true
                        remaining -= target[i] - start[i]
                    }
                }
            }
            if (violation == 0.0 || !froze) return
        }
    }

    private fun clampSize(
        value: Int,
        minSize: Int,
        maxSize: Int,
    ): Int = max(0, min(max(value, minSize), maxSize))
}
