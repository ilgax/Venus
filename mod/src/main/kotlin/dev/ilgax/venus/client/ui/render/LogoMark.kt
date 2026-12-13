package dev.ilgax.venus.client.ui.render

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The Venus mark: the path Venus traces across the sky as seen from Earth, which draws five loops
 * every eight years (the "rose of Venus"). The mark keeps that as one bold line with five loops:
 * the curve `z(t) = e^(it) + LOOP·e^(-4it)`, scaled so its widest point sits [RADIUS] from the
 * centre. One loop points right (+x), which turns the mark 18° from upright.
 *
 * Geometry lives in a 120 × 120 unit box centred on the origin, y pointing down (the curve is
 * mirror symmetric about the x axis, so the direction of y doesn't change it). [distance] is the
 * signed distance to the mark, mirrored line for line by `gui_logo.fsh`, so the CPU fallback and
 * the shader draw the same shape as the mod icon (`docs/branding`).
 */
internal object LogoMark {
    const val EXTENT = 60f

    /** Distance from the centre to the tip of each loop. */
    const val RADIUS = 52f

    /** Size of the loops against the main circle. */
    const val LOOP = 0.42f

    /** Half the line's width. */
    const val STROKE = 7f

    /** Straight pieces the curve is drawn with; enough that the chords stay well under a pixel. */
    const val SEGMENTS = 120

    /** The curve at [t] (0..2π), in mark units. */
    fun point(t: Float): Pair<Float, Float> {
        val scale = RADIUS / (1f + LOOP)
        return (cos(t) + LOOP * cos(4f * t)) * scale to (sin(t) - LOOP * sin(4f * t)) * scale
    }

    private val xs = FloatArray(SEGMENTS + 1)
    private val ys = FloatArray(SEGMENTS + 1)

    init {
        for (i in 0..SEGMENTS) {
            val (x, y) = point(2f * PI.toFloat() * i / SEGMENTS)
            xs[i] = x
            ys[i] = y
        }
    }

    /**
     * Signed distance from ([x], [y]) to the mark (negative inside). [drawn] (0..1) is how much of
     * the line exists, from t = 0 along the curve, so the mark can draw itself; the moving tip is
     * round. Nothing drawn is infinitely far away.
     */
    fun distance(
        x: Float,
        y: Float,
        drawn: Float = 1f,
    ): Float {
        val end = drawn.coerceIn(0f, 1f) * SEGMENTS
        val whole = floor(end).toInt()
        var best = Float.MAX_VALUE
        for (i in 0 until whole) {
            best = min(best, segment(x, y, xs[i], ys[i], xs[i + 1], ys[i + 1]))
        }
        val part = end - whole
        if (whole < SEGMENTS && part > 0f) {
            val tipX = xs[whole] + (xs[whole + 1] - xs[whole]) * part
            val tipY = ys[whole] + (ys[whole + 1] - ys[whole]) * part
            best = min(best, segment(x, y, xs[whole], ys[whole], tipX, tipY))
        }
        if (best == Float.MAX_VALUE) return Float.MAX_VALUE
        return best - STROKE
    }

    private fun segment(
        x: Float,
        y: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
    ): Float {
        val dx = bx - ax
        val dy = by - ay
        val length = dx * dx + dy * dy
        val t = if (length <= 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f)
        return hypot(x - (ax + dx * t), y - (ay + dy * t))
    }

    /** Coverage of a pixel [pixel] units wide centred on ([x], [y]), for CPU rasterising. */
    fun coverage(
        x: Float,
        y: Float,
        pixel: Float,
    ): Float = (0.5f - distance(x, y) / max(pixel, 1e-4f)).coerceIn(0f, 1f)
}
