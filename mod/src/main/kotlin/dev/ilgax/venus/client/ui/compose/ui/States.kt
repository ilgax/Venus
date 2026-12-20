package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme

/*
 * Loading and empty states. A page shows a skeleton while it waits for content whose shape it
 * already knows (a list, a form, a detail card), so nothing jumps when the data lands, and a
 * spinner while it waits for something it can't predict. An empty page says what is missing and
 * offers the one button that fixes it.
 */

/** The tooltip of a button that waits its turn while another request of the page is out. */
const val WAIT_REASON = "Wait for the current request to finish"

/** How long one breath of a skeleton takes. */
private const val SKELETON_PULSE_MS = 1400f

/** Bar widths, as fractions of a row, so placeholder rows look like text of different lengths. */
private val SKELETON_WIDTHS = floatArrayOf(0.62f, 0.48f, 0.7f, 0.4f, 0.56f, 0.66f, 0.44f)

/** The colour of a skeleton bar this frame: a faint wash of the text colour that breathes slowly. */
private fun skeletonColor(): Int = Colors.withAlpha(VenusTheme.TEXT, 0.05f + 0.05f * Motion.pulse(SKELETON_PULSE_MS))

/**
 * Placeholder rows in the shape of a list that is still loading: one soft bar per [rowHeight]
 * of height, each led by a small square when [leading] (where real rows have an icon or a head).
 */
@Composable
fun SkeletonList(
    rowHeight: Int,
    mod: Mod = Mod,
    leading: Boolean = true,
) {
    Canvas(
        mod = mod,
        layoutKey = "skeleton",
        onDraw = { scope ->
            val b = scope.bounds
            val color = skeletonColor()
            val bar = (rowHeight / 3).coerceIn(4, 8)
            val rows = (b.height / rowHeight).coerceAtLeast(1)
            for (i in 0 until rows) {
                val top = b.y + i * rowHeight
                var x = b.x + Space.SM
                if (leading) {
                    val square = (rowHeight - Space.SM).coerceAtLeast(bar)
                    scope.canvas.box(x, top + (rowHeight - square) / 2, square, square, VenusTheme.RADIUS, color)
                    x += square + Space.SM
                }
                val room = b.right - Space.SM - x
                val w = (room * SKELETON_WIDTHS[i % SKELETON_WIDTHS.size]).toInt()
                if (w > 0) scope.canvas.box(x, top + (rowHeight - bar) / 2, w, bar, bar / 2, color)
            }
        },
    )
}

/** Placeholder label-and-field pairs in the shape of a settings form that is still loading. */
@Composable
fun SkeletonForm(
    mod: Mod = Mod,
    fieldHeight: Int = FIELD_HEIGHT,
) {
    Canvas(
        mod = mod,
        layoutKey = "skeleton",
        onDraw = { scope ->
            val b = scope.bounds
            val color = skeletonColor()
            val label = LABEL_BAR
            val step = label + Space.XS + fieldHeight + Space.MD
            val rows = (b.height / step).coerceAtLeast(1)
            for (i in 0 until rows) {
                val top = b.y + i * step
                val labelW = (b.width * SKELETON_WIDTHS[i % SKELETON_WIDTHS.size] * 0.4f).toInt().coerceAtLeast(label * 4)
                scope.canvas.box(b.x, top, labelW, label, label / 2, color)
                scope.canvas.box(b.x, top + label + Space.XS, b.width, fieldHeight, VenusTheme.RADIUS, color)
            }
        },
    )
}

private const val LABEL_BAR = 6
private val FIELD_HEIGHT: Int get() = 20 + VenusDimensions.GROW

/** A spinner centred in its space, with an optional [message] under it, for waits whose result has no known shape. */
@Composable
fun Spinner(
    message: String? = null,
    mod: Mod = Mod,
) {
    Canvas(
        mod = mod,
        layoutKey = "spinner" to message,
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val block = NodeCanvas.SPINNER_SIZE + if (message != null) Space.SM + canvas.lineHeight else 0
            val top = b.y + (b.height - block) / 2
            canvas.spinner(b.x + b.width / 2, top + NodeCanvas.SPINNER_SIZE / 2, VenusTheme.TEXT_MUTED)
            if (message != null) {
                val text = message
                val x = b.x + ((b.width - canvas.width(text)) / 2).coerceAtLeast(0)
                canvas.text(text, x, top + NodeCanvas.SPINNER_SIZE + Space.SM, VenusTheme.TEXT_MUTED, b.width)
            }
        },
    )
}
