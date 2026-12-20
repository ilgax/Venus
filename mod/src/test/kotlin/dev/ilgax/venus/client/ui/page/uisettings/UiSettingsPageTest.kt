package dev.ilgax.venus.client.ui.page.uisettings

import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.isOn
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.switches
import dev.ilgax.venus.client.ui.core.CornerQuality
import dev.ilgax.venus.client.ui.core.EffectsConfig
import dev.ilgax.venus.client.ui.core.EffectsLevel
import dev.ilgax.venus.client.ui.core.ShadowLevel
import dev.ilgax.venus.client.ui.core.TextSize
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.SettingsParts
import dev.ilgax.venus.client.ui.render.font.ConsoleFace
import dev.ilgax.venus.client.ui.render.font.FontFile
import dev.ilgax.venus.client.ui.render.font.UiFace
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UiSettingsPageTest {
    private val made = mutableListOf<UiSettingsHarness>()

    private fun harness(
        parts: SettingsParts = SettingsParts.FULL,
        width: Int = 560,
        height: Int = 420,
    ) = UiSettingsHarness(parts, width, height).also { made += it }

    @AfterTest
    fun tearDown() = made.forEach(UiSettingsHarness::dispose)

    private val themes = listOf("Dusk", "Dawn")
    private val fontChoices = listOf("Venus", "Minecraft")
    private val scales = listOf("Auto", "1", "2", "3", "4")
    private val presets = EffectsLevel.entries.map { it.label }

    // ---- Profile card ----

    @Test
    fun `the profile card shows the name, the readability check and the motion state`() {
        val h = harness()
        assertTrue(h.hasLabel("UI Profile"))
        assertTrue(h.hasText("My Profile"))
        assertTrue(h.hasText("Theme readability looks good"))
        assertTrue(h.hasText("Animations on · 1.0x"))
        assertEquals(VenusTheme.SUCCESS, h.textNode("Theme readability looks good").color)
        assertEquals(1, h.draw().logos.size)
        assertTrue(h.hasButton("Customize UI"))
    }

    @Test
    fun `readability problems turn the line to a warning with a count`() {
        val h = harness()
        h.session.warnings = listOf("Muted text is faint", "Accent is dull", "Danger is dim")
        h.frame()
        assertTrue(h.hasText("Muted text is faint · 2 more"))
        assertEquals(VenusTheme.WARNING, h.textNode("Muted text is faint · 2 more").color)
        h.session.warnings = listOf("Muted text is faint")
        h.frame()
        assertTrue(h.hasText("Muted text is faint"))
    }

    @Test
    fun `reduced motion says so`() {
        val h = harness()
        h.session.motionReduced = true
        h.frame()
        assertTrue(h.hasText("Animations off"))
        assertFalse(h.hasText("Animations on · 1.0x"))
        h.session.motionReduced = false
        h.session.motionScale = 1.5f
        h.frame()
        assertTrue(h.hasText("Animations on · 1.5x"))
    }

    @Test
    fun `the theme picker switches to Dawn and tells the screen to re-apply the theme`() {
        val h = harness()
        h.pick(themes, 1)
        assertEquals(1, h.session.palette)
        assertEquals(1, h.themeChanges)
        h.pick(themes, 0)
        assertEquals(0, h.session.palette)
        assertEquals(2, h.themeChanges)
    }

    @Test
    fun `the font picker switches to the Minecraft font and back`() {
        val h = harness()
        h.pick(fontChoices, 1)
        assertFalse(h.session.fonts)
        h.pick(fontChoices, 0)
        assertTrue(h.session.fonts)
        assertTrue(h.hasGear())
        assertTrue(h.gear().bounds.x >= h.control(fontChoices).bounds.right, "the gear sits after the Font picker")
    }

    @Test
    fun `the scale picker applies Auto or a fixed scale at once`() {
        val h = harness()
        h.pick(scales, 3)
        assertEquals(3, h.session.guiScale)
        assertEquals(1, h.session.scaleReapplied)
        h.pick(scales, 0)
        assertEquals(0, h.session.guiScale)
        assertEquals(2, h.session.scaleReapplied)
    }

    @Test
    fun `dragging over the scales previews each one and letting go applies it`() {
        val h = harness()
        h.draw()
        val segments = SegmentMath.bounds(h.control(scales).bounds, scales.map(FakeMeasurer::width))

        fun at(index: Int) = segments[index].centerX.toDouble() to segments[index].centerY.toDouble()

        h.host.input.mouseClicked(at(1).first, at(1).second, 0)
        assertEquals(1, h.state.scalePreview?.scale)
        h.host.input.mouseDragged(at(3).first, at(3).second)
        h.frame()
        assertEquals(3, h.state.scalePreview?.scale)
        assertEquals("Scale 3 · 640 x 360 · icon sidebar", UiSettingsModel.scaleCaption(h.state.scalePreview!!))
        assertTrue(h.draw().calls.any { "Scale 3 · 640 x 360" in it })
        assertEquals(0, h.session.scaleReapplied, "nothing changes while the button is down")

        h.host.input.mouseReleased(at(3).first, at(3).second, 0)
        assertEquals(3, h.session.guiScale)
        assertEquals(null, h.state.scalePreview)

        // Dragged well off the control, letting go changes nothing.
        h.host.input.mouseClicked(at(1).first, at(1).second, 0)
        h.host.input.mouseDragged(at(1).first, at(1).second + 100)
        h.host.input.mouseReleased(at(1).first, at(1).second + 100, 0)
        assertEquals(3, h.session.guiScale)
    }

    @Test
    fun `Customize opens the editor`() {
        val h = harness()
        h.click("Customize UI")
        assertEquals(1, h.customized)
    }

    // ---- Effects card ----

    @Test
    fun `a preset sets every switch and shows as chosen`() {
        val h = harness()
        h.pick(presets, EffectsLevel.LOW.ordinal)
        assertEquals(EffectsConfig.of(EffectsLevel.LOW), h.session.config)
        assertFalse(h.hasText("Custom"))
        h.pick(presets, EffectsLevel.MEDIUM.ordinal)
        assertEquals(EffectsConfig.of(EffectsLevel.MEDIUM), h.session.config)
        h.pick(presets, EffectsLevel.HIGH.ordinal)
        assertEquals(EffectsConfig(), h.session.config)
    }

    @Test
    fun `switches that match no preset read as custom`() {
        val h = harness()
        assertFalse(h.hasText("Custom"))
        h.session.config = EffectsConfig(glow = false, shadows = ShadowLevel.FULL)
        h.frame()
        assertTrue(h.hasText("Custom"))
    }

    @Test
    fun `text size and reduce effects are one click each`() {
        val h = harness()
        h.pick(TextSize.entries.map { it.label }, TextSize.LARGE.ordinal)
        assertEquals(TextSize.LARGE.ordinal, h.session.textSize)
        assertEquals(
            false,
            h
                .all()
                .switches()
                .first()
                .isOn,
        )
        h.click(h.all().switches().first())
        assertTrue(h.session.reduceEffects)
        assertTrue(
            h
                .all()
                .switches()
                .first()
                .isOn,
        )
    }

    @Test
    fun `Advanced lists the switches and hides them again`() {
        val h = harness()
        assertTrue(h.hasLabel("+ Advanced"))
        assertFalse(h.hasText("GPU shapes"))
        h.clickLabel("+ Advanced")
        assertTrue(h.state.advancedOpen)
        assertTrue(h.hasLabel("- Hide advanced"))
        assertEquals(listOf("GPU shapes", "Shadows", "Glows"), listOf("GPU shapes", "Shadows", "Glows").filter { h.hasText(it) })
        h.clickLabel("- Hide advanced")
        assertFalse(h.state.advancedOpen)
        assertFalse(h.hasText("GPU shapes"))
    }

    @Test
    fun `without the GPU path the corner and graph switches show too`() {
        val h = harness()
        h.session.gpu = GpuSupport(shapes = false, graphs = false)
        h.clickLabel("+ Advanced")
        for (label in EffectSwitch.entries.map { it.label }) assertTrue(h.hasText(label), label)
        h.session.gpu = GpuSupport(shapes = true, graphs = true)
        h.frame()
        assertFalse(h.hasText("Smooth corners"))
        assertFalse(h.hasText("Smooth graphs"))
    }

    @Test
    fun `each Advanced switch changes the config`() {
        // Tall enough that every switch is in view.
        val h = harness(height = 700)
        h.session.gpu = GpuSupport(shapes = false, graphs = false)
        h.frame()
        h.clickLabel("+ Advanced")
        h.pick(CornerQuality.entries.map { it.label }, CornerQuality.OFF.ordinal)
        assertEquals(CornerQuality.OFF, h.session.config.corners)
        h.pick(ShadowLevel.entries.map { it.label }, ShadowLevel.LIGHT.ordinal)
        assertEquals(ShadowLevel.LIGHT, h.session.config.shadows)
        // The others are on/off switches: GPU shapes, Smooth graphs and Glows, top to bottom.
        assertEquals(
            listOf(true, true, true),
            h
                .all()
                .switches()
                .drop(1)
                .map { it.isOn },
        )
        h.click(h.all().switches().drop(1)[0])
        assertFalse(h.session.config.gpuShapes)
        h.click(h.all().switches().drop(1)[1])
        assertFalse(h.session.config.smoothGraphs)
        h.click(h.all().switches().drop(1)[2])
        assertFalse(h.session.config.glow)
        h.click(h.all().switches().drop(1)[2])
        assertTrue(h.session.config.glow)
    }

    @Test
    fun `shadows with the GPU path are on or off`() {
        val h = harness(height = 700)
        h.session.config = EffectsConfig(shadows = ShadowLevel.LIGHT)
        h.frame()
        h.clickLabel("+ Advanced")
        // GPU shapes, Shadows and Glows, top to bottom; any level counts as on.
        assertEquals(
            listOf(true, true, true),
            h
                .all()
                .switches()
                .drop(1)
                .map { it.isOn },
        )
        h.click(h.all().switches().drop(1)[1])
        assertEquals(ShadowLevel.OFF, h.session.config.shadows)
        h.click(h.all().switches().drop(1)[1])
        assertEquals(ShadowLevel.FULL, h.session.config.shadows, "on from off is Full")
    }

    // ---- Parts ----

    @Test
    fun `a whole page that is narrow stacks the effects card under the profile card`() {
        val h = harness(width = 560, height = 340)
        val profile = h.label("UI Profile").bounds
        val effects = h.label("Effects").bounds
        assertTrue(effects.y > profile.y + 150, "stacked")
    }

    @Test
    fun `a wide page puts the effects card beside the profile card`() {
        val h = harness(width = 900, height = 340)
        val profile = h.label("UI Profile").bounds
        val effects = h.label("Effects").bounds
        assertTrue(kotlin.math.abs(effects.y - profile.y) < 8, "side by side")
        assertTrue(effects.x > profile.x + 400, "right of the 420 wide profile card")
    }

    @Test
    fun `the profile part draws only the profile card`() {
        val h = harness(SettingsParts.PROFILE, 520, 240)
        assertTrue(h.hasLabel("UI Profile"))
        assertFalse(h.hasLabel("Effects"))
        assertTrue(h.hasButton("Customize UI"))
        assertTrue(h.button("Customize UI").bounds.bottom <= 240, "Customize inside the cell")
        assertTrue(h.control(scales).bounds.bottom <= h.button("Customize UI").bounds.y, "pickers above the button")
        assertTrue(h.hasText("Theme readability looks good"))
    }

    @Test
    fun `a short profile cell keeps the pickers and moves Customize into the header`() {
        val h = harness(SettingsParts.PROFILE, 520, 120)
        assertFalse(h.hasText("Theme readability looks good"), "no status lines in a compact card")
        assertTrue(h.button("Customize UI").bounds.bottom <= h.control(fontChoices).bounds.y, "button in the header, above the pickers")
        assertTrue(h.control(scales).bounds.bottom <= 120, "pickers inside the cell")
        h.click("Customize UI")
        assertEquals(1, h.customized)
    }

    @Test
    fun `the effects part draws only the effects card and fills its cell`() {
        val h = harness(SettingsParts.EFFECTS, 300, 200)
        assertTrue(h.hasLabel("Effects"))
        assertFalse(h.hasLabel("UI Profile"))
        assertFalse(h.hasButton("Customize UI"))
        h.clickLabel("+ Advanced")
        assertTrue(h.hasText("Glows"))
    }

    @Test
    fun `a short page scrolls when the advanced switches outgrow it`() {
        val h = harness(width = 560, height = 390)
        val before = h.label("+ Advanced").bounds.y
        assertFalse(h.scroll(3) && h.label("+ Advanced").bounds.y != before, "collapsed, everything fits")
        h.clickLabel("+ Advanced")
        val open = h.label("- Hide advanced").bounds.y
        assertTrue(h.scroll(5))
        assertTrue(h.label("- Hide advanced").bounds.y < open, "the page moved up")
    }

    // ---- Font settings ----

    private val uiLabels = UiFace.entries.map { it.label }
    private val consoleLabels = ConsoleFace.entries.map { it.label }

    @Test
    fun `the gear opens the font popup with a row for every face`() {
        val h = harness()
        assertFalse(h.state.fontsOpen)
        h.openFonts()
        assertTrue(h.state.fontsOpen)
        assertTrue(h.hasLabel("Fonts") && h.hasLabel("Interface") && h.hasLabel("Console"))
        for (label in uiLabels + consoleLabels) assertTrue(h.hasText(label), label)
        assertTrue(h.hasText(UiSettingsModel.FONT_NOTE))
        assertEquals(0, h.screenFonts)
        // Interface faces sit left of console faces.
        assertTrue(h.textNode(UiFace.MONA_SANS.label).bounds.right < h.textNode(ConsoleFace.NEON.label).bounds.x)
    }

    @Test
    fun `the face in use says so`() {
        val h = harness()
        h.openFonts()
        assertEquals(2, h.texts().count { it == "In use" }, "the interface face and the console face")
        h.session.uiFont = UiFace.FIGTREE
        h.frame()
        assertEquals(2, h.texts().count { it == "In use" })
    }

    @Test
    fun `picking an interface face uses it, turns Venus fonts on and downloads it`() {
        val h = harness()
        h.session.fonts = false
        h.frame()
        h.openFonts()
        h.click(h.textNode(UiFace.FIGTREE.label).parent!!)
        assertEquals(UiFace.FIGTREE, h.session.uiFont)
        assertTrue(h.session.fonts)
        assertEquals(listOf<FontFile>(UiFace.FIGTREE), h.session.downloads)
        assertTrue(h.state.fontsOpen, "the popup stays open")
    }

    @Test
    fun `picking a console face uses it and downloads it`() {
        val h = harness()
        h.openFonts()
        h.click(h.textNode(ConsoleFace.MINECRAFT.label).parent!!)
        assertEquals(ConsoleFace.MINECRAFT, h.session.consoleFont)
        assertEquals(listOf<FontFile>(ConsoleFace.MINECRAFT), h.session.downloads)
    }

    @Test
    fun `a downloading face shows its progress and a failed one offers a retry`() {
        val h = harness()
        h.session.statuses[ConsoleFace.ARGON] = FaceStatus.Downloading(0.4f)
        h.session.statuses[UiFace.FIGTREE] = FaceStatus.Failed("offline")
        h.openFonts()
        assertTrue(h.hasText("40%"))
        assertTrue(h.hasText("Retry"))
        assertEquals(VenusTheme.DANGER, h.textNode("Retry").color)
        h.session.statuses[ConsoleFace.ARGON] = FaceStatus.Downloading(0.9f)
        h.frame()
        assertTrue(h.hasText("90%"))
        assertFalse(h.hasText("40%"))
        h.session.statuses.clear()
        h.frame()
        assertFalse(h.hasText("90%"))
        assertFalse(h.hasText("Retry"))
    }

    @Test
    fun `Close, Escape and a click outside close the popup but a click inside does not`() {
        val h = harness()
        h.openFonts()
        h.click(h.label("Fonts").parent!!.parent!!)
        assertTrue(h.state.fontsOpen, "a click on the popup's own space leaves it open")
        h.click("Close")
        assertFalse(h.state.fontsOpen)
        h.openFonts()
        assertTrue(h.key(Keys.ESCAPE))
        assertFalse(h.state.fontsOpen)
        assertFalse(h.key(Keys.ESCAPE), "nothing left to dismiss")
        h.openFonts()
        h.host.input.mouseClicked(3.0, 3.0, 0)
        h.frame()
        assertFalse(h.state.fontsOpen)
    }

    @Test
    fun `the popup covers the page so nothing under it reacts`() {
        val h = harness()
        h.openFonts()
        val b = h.button("Customize UI").bounds
        h.host.input.mouseClicked(b.centerX.toDouble(), b.centerY.toDouble(), 0)
        assertEquals(0, h.customized)
    }

    @Test
    fun `a cell too small for the popup has the screen open its own`() {
        val h = harness(SettingsParts.PROFILE, 520, 180)
        h.openFonts()
        assertFalse(h.state.fontsOpen)
        assertEquals(1, h.screenFonts)
    }

    @Test
    fun `snapshot reflects the page`() {
        val h = harness()
        h.pick(themes, 1)
        h.clickLabel("+ Advanced")
        h.openFonts()
        val snap = h.state.snapshot()
        assertEquals(UiSettingsSnapshot(1, true, 0, EffectsConfig(), advancedOpen = true, fontsOpen = true), snap)
        h.state.closeFonts()
        assertFalse(h.state.snapshot().fontsOpen)
    }
}
