package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.profile.UiTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VenusEffectsTest : UiTestFixture() {
    @AfterTest
    fun resetEffects() = VenusEffects.resetForTest()

    @Test
    fun `effects level persists and controls the expensive drawing`() {
        val dir = createTempDirectory("venus-effects")
        UiRuntime.gameDirectoryProvider = { dir }
        UiRuntime.guiScaleProvider = { 3 }
        VenusEffects.resetForTest()
        VenusEffects.ensureLoaded()
        assertEquals(EffectsLevel.HIGH, VenusEffects.config.preset)
        assertEquals(3, VenusDraw.pixelScale())

        VenusEffects.applyPreset(EffectsLevel.LOW)
        assertEquals(1, VenusDraw.pixelScale())
        assertEquals(0, VenusEffects.shadowLayers)
        assertFalse(VenusEffects.glow)

        // A fresh session reads the saved choice back.
        VenusEffects.resetForTest()
        VenusEffects.ensureLoaded()
        assertEquals(EffectsLevel.LOW, VenusEffects.config.preset)

        // Changing one switch keeps the others and reads as a custom mix.
        VenusEffects.set(VenusEffects.config.copy(shadows = ShadowLevel.FULL))
        assertEquals(4, VenusEffects.shadowLayers)
        assertEquals(1, VenusDraw.pixelScale())
        assertNull(VenusEffects.config.preset)
        assertTrue(dir.resolve("config/venus/ui-settings.json").toFile().exists())

        // Medium corners sit between plain GUI pixels and full screen resolution.
        assertEquals(2, CornerQuality.MEDIUM.pixelScale(3))
        assertEquals(1, CornerQuality.OFF.pixelScale(3))
        assertEquals(CornerQuality.MEDIUM, EffectsConfig.of(EffectsLevel.MEDIUM).corners)
    }

    @Test
    fun `dawn palette lightens the theme and is remembered`() {
        val dir = createTempDirectory("venus-palette")
        UiRuntime.gameDirectoryProvider = { dir }
        VenusEffects.resetForTest()
        UiThemeRuntime.activate(UiTheme())
        assertEquals(UiTheme().window, VenusTheme.WINDOW)

        VenusEffects.setPalette(VenusPalette.DAWN)
        UiThemeRuntime.activate(UiTheme())
        assertEquals(VenusPalette.DAWN_THEME.window, VenusTheme.WINDOW)
        assertEquals(VenusPalette.DAWN_THEME.accent, VenusTheme.ACCENT)
        // Customized accents survive the switch to dawn.
        UiThemeRuntime.activate(UiTheme(accent = 0xFF336699.toInt()))
        assertEquals(0xFF336699.toInt(), VenusTheme.ACCENT)
        assertTrue(UiThemeRuntime.contrastWarnings(VenusPalette.DAWN.resolve(UiTheme())).isEmpty(), "dawn colors stay readable")

        VenusEffects.resetForTest()
        VenusEffects.ensureLoaded()
        assertEquals(VenusPalette.DAWN, VenusEffects.palette)
        VenusEffects.setPalette(VenusPalette.DUSK)
        UiThemeRuntime.reset()
    }

    @Test
    fun `the font choice is remembered`() {
        val dir = createTempDirectory("venus-fonts")
        UiRuntime.gameDirectoryProvider = { dir }
        VenusEffects.resetForTest()
        VenusEffects.ensureLoaded()
        assertTrue(VenusEffects.fonts, "Venus fonts are on by default")

        VenusEffects.setFonts(false)
        VenusEffects.resetForTest()
        VenusEffects.ensureLoaded()
        assertFalse(VenusEffects.fonts)
    }
}
