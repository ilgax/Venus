package dev.ilgax.venus.client.ui.render

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The Venus mark, "dawn and dusk": a horizon with one arm rising above it and one sinking below,
 * a large planet up in the sky and a small one under the horizon. Venus is both the morning and
 * the evening star; the mark shows the one planet at both ends of the day.
 *
 * Geometry lives in a 120 × 120 unit box centred on the origin, y pointing down. [distance] is
 * the signed distance to the mark, mirrored line for line by `gui_logo.fsh`, so the CPU fallback,
 * the mod icon and the shader draw the same shape.
 */
internal object LogoMark {
    const val EXTENT = 60f
    const val STROKE = 5f
    const val ARM = 5f
    const val ARC_RADIUS = 40f
    const val BAR = 52f
    const val ARM_END = 52f
    const val PLANET_X = 30f
    const val PLANET_Y = -27f
    const val PLANET_R = 16f
    const val MOON_X = -30f
    const val MOON_Y = 27f
    const val MOON_R = 8f

    /**
     * Signed distance from ([x], [y]) to the mark (negative inside). [rise] (0..1) lifts the
     * planet into place and sinks the small one, for the panel's open animation.
     */
    fun distance(
        x: Float,
        y: Float,
        rise: Float = 1f,
    ): Float {
        val lift = 1f - rise.coerceIn(0f, 1f)
        val bar = segment(x, y, -BAR, 0f, BAR, 0f) - STROKE
        val top = arm(x, y) - STROKE
        // The lower arm is the upper one turned half a turn.
        val bottom = arm(-x, -y) - STROKE
        val planet = hypot(x - PLANET_X, y - (PLANET_Y + lift * 10f)) - PLANET_R
        val moon = hypot(x - MOON_X, y - (MOON_Y + lift * 6f)) - MOON_R
        return min(min(bar, min(top, bottom)), min(planet, moon))
    }

    /** The upper arm: down from the top, then a quarter circle sweeping left onto the horizon. */
    private fun arm(
        x: Float,
        y: Float,
    ): Float {
        val straight = segment(x, y, ARM, -ARM_END, ARM, -ARC_RADIUS)
        val cx = ARM - ARC_RADIUS
        val cy = -ARC_RADIUS
        val arc =
            if (x >= cx && y >= cy) {
                abs(hypot(x - cx, y - cy) - ARC_RADIUS)
            } else {
                min(hypot(x - ARM, y + ARC_RADIUS), hypot(x - cx, y))
            }
        return min(straight, arc)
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
        val t = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
        return hypot(x - (ax + dx * t), y - (ay + dy * t))
    }

    /** Gradient position (0 = gold at the top-left, 1 = rose at the bottom-right). */
    fun gradient(
        x: Float,
        y: Float,
    ): Float = ((x + y) / (4f * EXTENT) + 0.5f).coerceIn(0f, 1f)

    /** Coverage of a pixel [pixel] units wide centred on ([x], [y]), for CPU rasterising. */
    fun coverage(
        x: Float,
        y: Float,
        pixel: Float,
    ): Float = (0.5f - distance(x, y) / max(pixel, 1e-4f)).coerceIn(0f, 1f)
}
