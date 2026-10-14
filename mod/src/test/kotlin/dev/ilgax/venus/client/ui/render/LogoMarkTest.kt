package dev.ilgax.venus.client.ui.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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

    @Test
    fun `the big planet carries cloud belts and nothing else does`() {
        val pixel = 0.25f
        // On a belt's centre line: full belt colour, at that belt's strength.
        LogoMark.BANDS.forEach { band ->
            val shade = LogoMark.planetBands(LogoMark.PLANET_X, LogoMark.PLANET_Y + band.center, pixel)
            assertEquals(band.strength, shade)
        }
        // Between the top two belts the planet shows its own colour.
        assertEquals(0f, LogoMark.planetBands(LogoMark.PLANET_X, LogoMark.PLANET_Y - 5f, pixel))
        // Away from the big planet there are no belts: the small planet and the strokes keep the gradient.
        assertNull(LogoMark.planetBands(LogoMark.MOON_X, LogoMark.MOON_Y, pixel))
        assertNull(LogoMark.planetBands(-40f, 0f, pixel))
    }
}
