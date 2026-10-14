package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.render.VenusDraw
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MotionTest {
    @After
    fun resetMotion() {
        Motion.configure(animationsEnabled = true, animationScale = 1f)
    }

    @Test
    fun `easing curves pin their endpoints and clamp input`() {
        val curves = listOf(Ease::linear, Ease::outCubic, Ease::inOutCubic, Ease::outQuint, Ease::outBack, Ease::outSine)
        curves.forEach { curve ->
            assertEquals(0f, curve(0f), 1e-4f)
            assertEquals(1f, curve(1f), 1e-4f)
            assertEquals(curve(1f), curve(2f), 1e-4f)
        }
        assertTrue(Ease.outCubic(0.5f) > 0.5f)
        assertEquals(0.5f, Ease.inOutCubic(0.5f), 1e-4f)
    }

    @Test
    fun `smooth follower converges and snaps when motion is reduced`() {
        val smooth = Smooth()
        smooth.snap(0f)
        smooth.target = 100f
        val first = smooth.tick(16f)
        assertTrue(first > 0f && first < 100f)
        repeat(200) { smooth.tick(16f) }
        assertEquals(100f, smooth.value)
        assertTrue(smooth.settled)

        Motion.configure(animationsEnabled = false, animationScale = 1f)
        smooth.target = 10f
        assertEquals(10f, smooth.tick(16f))
    }

    @Test
    fun `spring overshoots a little, settles, and is frame-rate independent`() {
        fun run(frameMs: Float): Pair<Float, Spring> {
            val spring = Spring(stiffness = 380f, damping = 30f)
            spring.snap(0f)
            spring.target = 100f
            var peak = 0f
            repeat((1000 / frameMs).toInt()) { peak = maxOf(peak, spring.tick(frameMs)) }
            return peak to spring
        }
        val (peak60, spring60) = run(16.667f)
        val (peak144, _) = run(6.944f)
        // A small, quick overshoot, not a wobble.
        assertTrue(peak60 > 100f && peak60 < 106f, "peak $peak60")
        assertEquals(peak60, peak144, 0.5f)
        assertEquals(100f, spring60.value)
        assertTrue(spring60.settled)

        Motion.configure(animationsEnabled = false, animationScale = 1f)
        spring60.target = 10f
        assertEquals(10f, spring60.tick(16f))
    }

    @Test
    fun `reduced motion zeroes durations and freezes ambient loops`() {
        Motion.configure(animationsEnabled = true, animationScale = 2f)
        assertEquals(200f, Motion.duration(100f))
        Motion.configure(animationsEnabled = false, animationScale = 1f)
        assertTrue(Motion.reduced)
        assertEquals(0f, Motion.duration(100f))
        assertEquals(1f, Motion.pulse(1000f))
        assertEquals(0f, Motion.phase(1000f))
    }

    @Test
    fun `rounded corners inset outer rows and leave the body square`() {
        assertEquals(0, VenusDraw.cornerInset(0, 0))
        assertTrue(VenusDraw.cornerInset(6, 0) > VenusDraw.cornerInset(6, 3))
        assertEquals(0, VenusDraw.cornerInset(6, 6))
        for (row in 1 until 6) assertTrue(VenusDraw.cornerInset(6, row) <= VenusDraw.cornerInset(6, row - 1))
    }

    @Test
    fun `alpha helpers scale and interpolate every channel`() {
        assertEquals(0x80FFFFFF.toInt(), VenusDraw.withAlpha(0xFFFFFFFF.toInt(), 128 / 255f))
        assertEquals(0x00123456, VenusDraw.withAlpha(0xFF123456.toInt(), 0f))
        assertEquals(0x80808080.toInt(), VenusDraw.blendArgb(0x00000000, 0xFFFFFFFF.toInt(), 0.5f))
    }
}
