package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusEffects
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsOverviewPageTest : UiTestFixture() {
    @AfterTest
    fun resetEffects() = VenusEffects.resetForTest()

    @Test
    fun `settings scrolls once the advanced effects outgrow a short window`() {
        val dir = createTempDirectory("venus-settings")
        dev.ilgax.venus.client.ui.core.UiRuntime.gameDirectoryProvider = { dir }
        val page = SettingsOverviewPage({ "My Profile" }, {})
        val viewport = Bounds(0, 0, 400, 340)
        page.layout(viewport)
        page.render(graphics, font, -1, -1, 0f)
        // Collapsed, everything fits: nothing to scroll.
        assertFalse(page.mouseScrolled(10.0, 10.0, 0.0, -1.0) && page.scrolledForTest() > 0)

        // Open Advanced (the toggle sits under the presets in the stacked Effects card).
        assertTrue(
            page.mouseClicked(
                page.advancedToggleForTest().centerX.toDouble(),
                page.advancedToggleForTest().centerY.toDouble(),
                InputConstants.MOUSE_BUTTON_LEFT,
            ),
        )
        assertTrue(page.mouseScrolled(10.0, 10.0, 0.0, -3.0))
        assertTrue(page.scrolledForTest() > 0)
    }

    @Test
    fun `the font picker switches to the Minecraft font and back`() {
        val dir = createTempDirectory("venus-settings-font")
        dev.ilgax.venus.client.ui.core.UiRuntime.gameDirectoryProvider = { dir }
        val page = SettingsOverviewPage({ "My Profile" }, {}, SettingsParts.PROFILE)
        // The default profile module cell: Theme, Font and the Customize button all fit.
        val cell = Bounds(0, 0, 520, 180)
        page.layout(cell)
        page.render(graphics, font, -1, -1, 0f)
        val choices = page.fontChoicesForTest()
        assertEquals(2, choices.size)
        assertEquals(choices[0].y, page.fontChoicesForTest()[1].y)
        assertTrue(page.customizeForTest().bottom <= cell.bottom, "Customize button inside the cell")

        assertTrue(page.mouseClicked(choices[1].centerX.toDouble(), choices[1].centerY.toDouble(), InputConstants.MOUSE_BUTTON_LEFT))
        assertFalse(VenusEffects.fonts)
        assertTrue(page.mouseClicked(choices[0].centerX.toDouble(), choices[0].centerY.toDouble(), InputConstants.MOUSE_BUTTON_LEFT))
        assertTrue(VenusEffects.fonts)
    }

    @Test
    fun `a short profile cell keeps the pickers and the Customize button`() {
        val dir = createTempDirectory("venus-settings-short")
        dev.ilgax.venus.client.ui.core.UiRuntime.gameDirectoryProvider = { dir }
        val page = SettingsOverviewPage({ "My Profile" }, {}, SettingsParts.PROFILE)
        // The stacked layout gives the profile card about 120 GUI units.
        val cell = Bounds(0, 0, 520, 120)
        page.layout(cell)
        page.render(graphics, font, -1, -1, 0f)
        assertTrue(page.customizeForTest().bottom <= cell.bottom, "Customize button inside the cell")
        assertTrue(page.fontChoicesForTest().all { it.bottom <= cell.bottom }, "pickers inside the cell")
        assertTrue(page.customizeForTest().bottom <= page.fontChoicesForTest()[0].y, "button in the header, above the pickers")
    }

    @Test
    fun `the gear beside the Font picker opens the font settings`() {
        val dir = createTempDirectory("venus-settings-gear")
        dev.ilgax.venus.client.ui.core.UiRuntime.gameDirectoryProvider = { dir }
        var opened = 0
        val page = SettingsOverviewPage({ "My Profile" }, {}, SettingsParts.PROFILE, onFontSettings = { opened++ })
        page.layout(Bounds(0, 0, 520, 180))
        page.render(graphics, font, -1, -1, 0f)
        val gear = page.fontGearForTest()
        assertTrue(gear.x >= page.fontChoicesForTest().last().right, "gear sits after the Font picker")
        assertTrue(page.mouseClicked(gear.centerX.toDouble(), gear.centerY.toDouble(), InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(1, opened)
    }
}
