package dev.ilgax.venus.client.ui.render

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/** Curve and axis maths shared by the CPU and GPU graph paths. */
internal object ChartMath {
    /**
     * Slope (dy/dx) at each point of a monotone cubic through ([xs], [ys]). The curve never
     * overshoots a sample and a straight run stays straight, unlike easing each segment on its own,
     * which flattens the line at every sample and turns a steady climb into stairs.
     */
    fun tangents(
        xs: FloatArray,
        ys: FloatArray,
    ): FloatArray {
        val n = ys.size
        if (n < 2) return FloatArray(n)
        val secants = FloatArray(n - 1) { (ys[it + 1] - ys[it]) / (xs[it + 1] - xs[it]).coerceAtLeast(1e-6f) }
        return FloatArray(n) { i ->
            when (i) {
                0 -> secants[0]
                n - 1 -> secants[n - 2]
                else -> {
                    val a = secants[i - 1]
                    val b = secants[i]
                    // Flat at peaks and valleys; the harmonic mean elsewhere keeps each segment monotone.
                    if (a * b <= 0f) 0f else 2f * a * b / (a + b)
                }
            }
        }
    }

    /**
     * Cubic Hermite height at [u] (0..1) between [y0] and [y1], with end slopes [m0] and [m1] given
     * as height change per whole segment. Mirrors `gui_graph.fsh`.
     */
    fun hermite(
        y0: Float,
        y1: Float,
        m0: Float,
        m1: Float,
        u: Float,
    ): Float {
        val u2 = u * u
        val u3 = u2 * u
        return (2 * u3 - 3 * u2 + 1) * y0 + (u3 - 2 * u2 + u) * m0 + (-2 * u3 + 3 * u2) * y1 + (u3 - u2) * m1
    }

    /**
     * Round axis values inside [lo]..[hi], 1, 2, 2.5 or 5 × 10ⁿ apart, aiming for about [target]
     * gaps across the range. Always returns at least one value, plus the step between them.
     */
    fun ticks(
        lo: Double,
        hi: Double,
        target: Int = 3,
        minStep: Double = 0.0,
    ): Pair<List<Double>, Double> {
        val raw = ((hi - lo) / target).takeIf { it > 0 } ?: return listOf(lo) to 1.0
        val magnitude = 10.0.pow(floor(log10(raw)))
        val step = maxOf(listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * magnitude >= raw * (1 - 1e-9) } * magnitude, minStep)
        val values = mutableListOf<Double>()
        var k = ceil(lo / step - 1e-9)
        while (k * step <= hi + step * 1e-9) {
            values += k * step
            k++
        }
        return (values.ifEmpty { listOf((lo + hi) / 2) }) to step
    }

    /** Fewest decimals that print every multiple of [step] exactly (0.25 -> 2, 0.5 -> 1, 20 -> 0). */
    fun decimals(step: Double): Int {
        var d = 0
        while (d < 4) {
            val scaled = step * 10.0.pow(d)
            if (abs(scaled - scaled.roundToLong()) < 1e-6 * scaled.coerceAtLeast(1.0)) break
            d++
        }
        return d
    }
}
