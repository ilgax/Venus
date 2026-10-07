package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusEffects
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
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
}
