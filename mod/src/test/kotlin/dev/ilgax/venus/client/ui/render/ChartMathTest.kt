package dev.ilgax.venus.client.ui.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChartMathTest {
    private fun curve(ys: FloatArray): List<Float> {
        val xs = FloatArray(ys.size) { it.toFloat() }
        val slopes = ChartMath.tangents(xs, ys)
        return (0 until ys.size - 1).flatMap { i ->
            (0..8).map { k -> ChartMath.hermite(ys[i], ys[i + 1], slopes[i], slopes[i + 1], k / 8f) }
        }
    }

    @Test
    fun `a steady climb stays a straight line`() {
        // The old per-segment smoothstep flattened at every sample, turning this into stairs.
        val ys = FloatArray(6) { 100f - 7f * it }
        val points = curve(ys)
        points.forEachIndexed { i, y ->
            val segment = i / 9
            val expected = ys[segment] - 7f * (i % 9) / 8f
            assertEquals(expected, y, 1e-3f)
        }
    }

    @Test
    fun `the curve never overshoots its samples`() {
        // A memory sawtooth: slow climb, sudden drop.
        val ys = floatArrayOf(80f, 70f, 60f, 50f, 40f, 95f, 90f, 85f)
        val points = curve(ys)
        assertTrue(points.all { it in 40f..95f }, "$points")
        for (i in 0 until ys.size - 1) {
            val lo = minOf(ys[i], ys[i + 1])
            val hi = maxOf(ys[i], ys[i + 1])
            points.subList(i * 9, i * 9 + 9).forEach { assertTrue(it in lo - 1e-3f..hi + 1e-3f, "segment $i: $it") }
        }
    }

    @Test
    fun `ticks land on round values inside the range`() {
        // The memory graph from the bug report: 0.405..0.665 GB used to be labelled 0.7 / 0.5 / 0.4.
        val (values, step) = ChartMath.ticks(0.405, 0.665)
        assertEquals(0.1, step, 1e-9)
        assertEquals(listOf(0.5, 0.6), values.map { Math.round(it * 10) / 10.0 })
        assertEquals(1, ChartMath.decimals(step))
        assertEquals(2, ChartMath.decimals(0.25))
        assertEquals(0, ChartMath.decimals(20.0))
        // Whole-number metrics never get fractional steps.
        assertEquals(1.0, ChartMath.ticks(3.0, 4.0, minStep = 1.0).second)
    }
}
