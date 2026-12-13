package dev.ilgax.venus.client.ui.render

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LogoMarkTest {
    @Test
    fun `the line runs through every point of the curve`() {
        for (i in 0 until 50) {
            val (x, y) = LogoMark.point(2f * PI.toFloat() * i / 50)
            assertTrue(LogoMark.distance(x, y) < -LogoMark.STROKE * 0.9f, "t = $i/50")
        }
    }

    @Test
    fun `one loop points right and the mark fits its box`() {
        val (x, y) = LogoMark.point(0f)
        assertEquals(LogoMark.RADIUS, x, 1e-3f)
        assertEquals(0f, y, 1e-3f)
        assertTrue(LogoMark.RADIUS + LogoMark.STROKE <= LogoMark.EXTENT)
        assertTrue(LogoMark.distance(-55f, -55f) > 0f)
        assertTrue(LogoMark.distance(55f, 55f) > 0f)
    }

    @Test
    fun `the centre and the gaps between the loops stay empty`() {
        assertTrue(LogoMark.distance(0f, 0f) > 0f, "centre")
        // Halfway between two loops, just outside the main circle.
        for (k in 0 until 5) {
            val a = 2f * PI.toFloat() * (k + 0.5f) / 5f
            assertTrue(LogoMark.distance(cos(a) * 50f, sin(a) * 50f) > 0f, "gap $k")
        }
    }

    @Test
    fun `the mark has five-fold symmetry`() {
        val a = 2f * PI.toFloat() / 5f
        listOf(10f to 30f, -20f to 35f, 40f to -5f).forEach { (x, y) ->
            val r = hypot(x, y)
            val turned = Math.atan2(y.toDouble(), x.toDouble()).toFloat() + a
            assertEquals(LogoMark.distance(x, y), LogoMark.distance(r * cos(turned), r * sin(turned)), 0.15f)
        }
    }

    @Test
    fun `a partly drawn mark has its start but not the rest of the curve`() {
        val (startX, startY) = LogoMark.point(0.1f * 2f * PI.toFloat())
        val (endX, endY) = LogoMark.point(0.9f * 2f * PI.toFloat())
        assertTrue(LogoMark.distance(startX, startY, drawn = 0.5f) < 0f, "start drawn")
        assertTrue(LogoMark.distance(endX, endY, drawn = 0.5f) > 0f, "end still empty")
        assertTrue(LogoMark.distance(endX, endY, drawn = 1f) < 0f, "end drawn once complete")
        assertTrue(LogoMark.distance(startX, startY, drawn = 0f) > 0f, "nothing drawn at zero")
    }
}
