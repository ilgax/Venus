package dev.ilgax.venus.client.ui.page.uisettings

import dev.ilgax.venus.client.ui.core.CornerQuality
import dev.ilgax.venus.client.ui.core.EffectsConfig
import dev.ilgax.venus.client.ui.core.ShadowLevel
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.SettingsParts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UiSettingsModelTest {
    private val gpuOn = GpuSupport(shapes = true, graphs = true)
    private val gpuOff = GpuSupport(shapes = false, graphs = false)

    // ---- Advanced switches ----

    @Test
    fun `corner and graph switches hide while the GPU draws everything`() {
        val withGpu = EffectSwitch.entries.filter { it.shown(gpuOn) }
        assertEquals(listOf(EffectSwitch.GPU_SHAPES, EffectSwitch.SHADOWS, EffectSwitch.GLOWS), withGpu)
        assertEquals(EffectSwitch.entries, EffectSwitch.entries.filter { it.shown(gpuOff) })
        // Graphs can be unavailable while shapes are not.
        val shapesOnly = GpuSupport(shapes = true, graphs = false)
        assertTrue(EffectSwitch.GRAPHS.shown(shapesOnly))
        assertFalse(EffectSwitch.CORNERS.shown(shapesOnly))
    }

    @Test
    fun `plain switches are off or on`() {
        val config = EffectsConfig(gpuShapes = false, smoothGraphs = true, glow = false)
        assertEquals(listOf("Off", "On"), EffectSwitch.GPU_SHAPES.options(gpuOn))
        assertEquals(0, EffectSwitch.GPU_SHAPES.selected(config, gpuOn))
        assertEquals(1, EffectSwitch.GRAPHS.selected(config, gpuOn))
        assertEquals(0, EffectSwitch.GLOWS.selected(config, gpuOn))
        assertTrue(EffectSwitch.GPU_SHAPES.apply(config, 1, gpuOn).gpuShapes)
        assertFalse(EffectSwitch.GRAPHS.apply(config, 0, gpuOn).smoothGraphs)
        assertTrue(EffectSwitch.GLOWS.apply(config, 1, gpuOn).glow)
    }

    @Test
    fun `corners offer every quality`() {
        assertEquals(CornerQuality.entries.map { it.label }, EffectSwitch.CORNERS.options(gpuOff))
        val config = EffectsConfig(corners = CornerQuality.MEDIUM)
        assertEquals(CornerQuality.MEDIUM.ordinal, EffectSwitch.CORNERS.selected(config, gpuOff))
        assertEquals(CornerQuality.OFF, EffectSwitch.CORNERS.apply(config, 0, gpuOff).corners)
    }

    @Test
    fun `shadows offer every level without the GPU and on or off with it`() {
        assertEquals(ShadowLevel.entries.map { it.label }, EffectSwitch.SHADOWS.options(gpuOff))
        assertEquals(listOf("Off", "On"), EffectSwitch.SHADOWS.options(gpuOn))
        val light = EffectsConfig(shadows = ShadowLevel.LIGHT)
        assertEquals(ShadowLevel.LIGHT.ordinal, EffectSwitch.SHADOWS.selected(light, gpuOff))
        assertEquals(1, EffectSwitch.SHADOWS.selected(light, gpuOn))
        assertEquals(0, EffectSwitch.SHADOWS.selected(EffectsConfig(shadows = ShadowLevel.OFF), gpuOn))
        assertEquals(ShadowLevel.FULL, EffectSwitch.SHADOWS.apply(light, 2, gpuOff).shadows)
        assertEquals(ShadowLevel.OFF, EffectSwitch.SHADOWS.apply(light, 0, gpuOn).shadows)
        // Turning shadows on with the GPU keeps a level that was already on, or restores Full.
        assertEquals(ShadowLevel.LIGHT, EffectSwitch.SHADOWS.apply(light, 1, gpuOn).shadows)
        assertEquals(ShadowLevel.FULL, EffectSwitch.SHADOWS.apply(EffectsConfig(shadows = ShadowLevel.OFF), 1, gpuOn).shadows)
    }

    // ---- Status lines ----

    @Test
    fun `readability says good, the worst problem, or the worst and a count`() {
        assertEquals(SettingsLine("Theme readability looks good", VenusTheme.SUCCESS), UiSettingsModel.readability(emptyList()))
        assertEquals(SettingsLine("Muted text is faint", VenusTheme.WARNING), UiSettingsModel.readability(listOf("Muted text is faint")))
        assertEquals("A · 2 more", UiSettingsModel.readability(listOf("A", "B", "C")).text)
    }

    @Test
    fun `motion says whether animations run and how fast`() {
        assertEquals(SettingsLine("Animations on · 1.5x", VenusTheme.ACCENT), UiSettingsModel.motion(false, 1.5f))
        assertEquals(SettingsLine("Animations off", VenusTheme.TEXT_DISABLED), UiSettingsModel.motion(true, 1.5f))
    }

    @Test
    fun `the scale picker starts with Auto`() {
        assertEquals(listOf("Auto", "1", "2", "3", "4"), UiSettingsModel.scaleChoices(listOf(1, 2, 3, 4)))
    }

    // ---- Layout ----

    @Test
    fun `a whole page keeps a margin and a cell fills its area`() {
        assertEquals(12, UiSettingsModel.inset(SettingsParts.FULL))
        assertEquals(0, UiSettingsModel.inset(SettingsParts.PROFILE))
        assertEquals(0, UiSettingsModel.inset(SettingsParts.EFFECTS))
        assertEquals(420, UiSettingsModel.profileWidth(SettingsParts.FULL, 536))
        assertEquals(300, UiSettingsModel.profileWidth(SettingsParts.FULL, 300))
        assertEquals(520, UiSettingsModel.profileWidth(SettingsParts.PROFILE, 520))
    }

    @Test
    fun `a short area makes the profile card compact`() {
        val full = UiSettingsModel.profileHeight(compact = false)
        assertTrue(UiSettingsModel.profileHeight(compact = true) < full)
        assertFalse(UiSettingsModel.compact(full))
        assertTrue(UiSettingsModel.compact(full - 1))
        assertEquals(full, UiSettingsModel.profileCardHeight(SettingsParts.PROFILE, full - 10, compact = false))
        assertEquals(full + 40, UiSettingsModel.profileCardHeight(SettingsParts.PROFILE, full + 40, compact = false))
        assertEquals(full - 10, UiSettingsModel.profileCardHeight(SettingsParts.FULL, full - 10, compact = false))
        assertEquals(full, UiSettingsModel.profileCardHeight(SettingsParts.FULL, full + 40, compact = false))
    }

    @Test
    fun `the effects card goes beside the profile card only when there is room`() {
        assertTrue(UiSettingsModel.effectsBeside(SettingsParts.FULL, 800, 420))
        assertFalse(UiSettingsModel.effectsBeside(SettingsParts.FULL, 536, 420))
        assertFalse(UiSettingsModel.effectsBeside(SettingsParts.PROFILE, 800, 420))
        assertEquals(360, UiSettingsModel.effectsWidth(beside = true, areaWidth = 900, cardWidth = 420))
        assertEquals(300, UiSettingsModel.effectsWidth(beside = true, areaWidth = 732, cardWidth = 420))
        assertEquals(420, UiSettingsModel.effectsWidth(beside = false, areaWidth = 536, cardWidth = 420))
    }

    @Test
    fun `opening Advanced grows the effects card by its switches`() {
        val closed = UiSettingsModel.effectsHeight(open = false, shown = 3)
        val open = UiSettingsModel.effectsHeight(open = true, shown = 3)
        assertEquals(closed + 8 + 3 * UiSettingsModel.SWITCH_STEP - UiSettingsModel.ROW_GAP, open)
        assertTrue(UiSettingsModel.effectsHeight(open = true, shown = 5) > UiSettingsModel.effectsHeight(open = true, shown = 3))
        assertEquals(500, UiSettingsModel.effectsCardHeight(SettingsParts.EFFECTS, 500, open = false, shown = 3))
        assertEquals(closed, UiSettingsModel.effectsCardHeight(SettingsParts.FULL, 500, open = false, shown = 3))
    }

    @Test
    fun `the pickers leave room for the label and the gear`() {
        assertEquals(140, UiSettingsModel.pickerWidth(420))
        assertEquals(200 - 24 - 48 - 4 - 22, UiSettingsModel.pickerWidth(200))
        assertEquals(110, UiSettingsModel.customizeWidth(420, compact = true))
        assertEquals(60, UiSettingsModel.customizeWidth(180, compact = true))
        assertEquals(150, UiSettingsModel.customizeWidth(420, compact = false))
        assertEquals(104, UiSettingsModel.customizeWidth(128, compact = false))
        assertEquals(150, UiSettingsModel.switchWidth(420))
        assertEquals(100, UiSettingsModel.switchWidth(200))
    }

    // ---- Font settings ----

    @Test
    fun `the font popup fits a page with room for it`() {
        assertTrue(UiSettingsModel.fontPopupFits(560, 340, rows = 6))
        assertFalse(UiSettingsModel.fontPopupFits(280, 340, rows = 6))
        assertFalse(UiSettingsModel.fontPopupFits(560, 120, rows = 6))
        assertEquals(420, UiSettingsModel.fontPopupWidth(900))
        assertEquals(304, UiSettingsModel.fontPopupWidth(320))
    }

    @Test
    fun `a face's row says how it stands`() {
        assertEquals("In use", UiSettingsModel.faceStatusText(FaceStatus.Ready, selected = true))
        assertEquals("", UiSettingsModel.faceStatusText(FaceStatus.Ready, selected = false))
        assertEquals("", UiSettingsModel.faceStatusText(FaceStatus.Missing, selected = false))
        assertEquals("40%", UiSettingsModel.faceStatusText(FaceStatus.Downloading(0.4f), selected = true))
        assertEquals("Retry", UiSettingsModel.faceStatusText(FaceStatus.Failed("offline"), selected = false))
        assertEquals(VenusTheme.DANGER, UiSettingsModel.faceStatusColor(FaceStatus.Failed("offline")))
        assertEquals(VenusTheme.ACCENT, UiSettingsModel.faceStatusColor(FaceStatus.Downloading(0.4f)))
        assertEquals(VenusTheme.ACCENT, UiSettingsModel.faceStatusColor(FaceStatus.Missing))
        assertEquals(VenusTheme.TEXT_MUTED, UiSettingsModel.faceStatusColor(FaceStatus.Ready))
    }

    @Test
    fun `reduce motion and glow overrides only the glows row`() {
        assertEquals(listOf(EffectSwitch.GLOWS), EffectSwitch.entries.filter { it.overridden(true) })
        assertEquals(emptyList(), EffectSwitch.entries.filter { it.overridden(false) })
    }
}
