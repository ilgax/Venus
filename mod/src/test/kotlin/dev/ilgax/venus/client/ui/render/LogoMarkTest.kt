package dev.ilgax.venus.client.ui.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LogoMarkTest {
    @Test
    fun `the horizon, both arms and both planets are filled`() {
        assertTrue(LogoMark.distance(-40f, 0f) < 0f, "horizon")
        assertTrue(LogoMark.distance(LogoMark.ARM, -48f) < 0f, "upper arm")
        assertTrue(LogoMark.distance(-LogoMark.ARM, 48f) < 0f, "lower arm")
        assertTrue(LogoMark.distance(LogoMark.PLANET_X, LogoMark.PLANET_Y) < 0f, "planet")
        assertTrue(LogoMark.distance(LogoMark.MOON_X, LogoMark.MOON_Y) < 0f, "small planet")
    }

    @Test
    fun `the planets float clear of the strokes and the corners stay empty`() {
        // Between the planet and the horizon, and between the planet and the upper arm.
        assertTrue(LogoMark.distance(LogoMark.PLANET_X, -8f) > 0f)
        assertTrue(LogoMark.distance(12f, LogoMark.PLANET_Y) > 0f)
        assertTrue(LogoMark.distance(-55f, -55f) > 0f)
        assertTrue(LogoMark.distance(55f, 55f) > 0f)
    }

    @Test
    fun `rising moves the planets into place`() {
        assertTrue(
            LogoMark.distance(LogoMark.PLANET_X, LogoMark.PLANET_Y + 10f, rise = 0f) <
                LogoMark.distance(LogoMark.PLANET_X, LogoMark.PLANET_Y + 10f, rise = 1f),
        )
    }

    @Test
    fun `the gradient runs gold at the top-left to rose at the bottom-right`() {
        assertEquals(0f, LogoMark.gradient(-60f, -60f))
        assertEquals(0.5f, LogoMark.gradient(0f, 0f))
        assertEquals(1f, LogoMark.gradient(60f, 60f))
    }
}
