package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.render.VenusDraw
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        assertEquals(EffectsLevel.HIGH, VenusEffects.level)
        assertEquals(3, VenusDraw.pixelScale())

        VenusEffects.set(EffectsLevel.LOW)
        assertEquals(1, VenusDraw.pixelScale())
        assertEquals(0, VenusEffects.shadowLayers)
        assertFalse(VenusEffects.glow)

        // A fresh session reads the saved choice back.
        VenusEffects.resetForTest()
        VenusEffects.ensureLoaded()
        assertEquals(EffectsLevel.LOW, VenusEffects.level)
        assertTrue(dir.resolve("config/venus/ui-settings.json").toFile().exists())
    }
}
