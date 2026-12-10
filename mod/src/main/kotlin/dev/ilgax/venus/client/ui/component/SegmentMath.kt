package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.Bounds

/**
 * Where the segments of a segmented control sit: pure arithmetic over text widths, shared by
 * [VenusControls] and the Compose control so they split a width the same way.
 */
object SegmentMath {
    /** The segment rectangles inside [bounds] for labels whose text is [textWidths] pixels wide. */
    fun bounds(
        bounds: Bounds,
        textWidths: List<Int>,
    ): List<Bounds> {
        if (textWidths.isEmpty()) return emptyList()
        val count = textWidths.size
        val available = (bounds.width - 4).coerceAtLeast(count)
        // Shrink the per-label padding when the labels don't fit, so segments never spill out of the control.
        val padding = ((available - textWidths.sum()) / count).coerceIn(2, 16)
        val widths = textWidths.map { it + padding }
        val extra = ((available - widths.sum()) / count).coerceAtLeast(0)
        var x = bounds.x + 2
        val right = bounds.x + 2 + available
        return widths.mapIndexed { i, w ->
            // The last segment ends exactly at the control's inner edge, absorbing rounding.
            val width = if (i == count - 1) right - x else (w + extra).coerceAtMost(right - x)
            val b = Bounds(x, bounds.y + 2, width.coerceAtLeast(0), bounds.height - 4)
            x += width
            b
        }
    }

    /** The natural width of a control with labels [textWidths] wide: 16 px of padding each plus the frame. */
    fun width(textWidths: List<Int>): Int = textWidths.sumOf { it + 16 } + 4
}
