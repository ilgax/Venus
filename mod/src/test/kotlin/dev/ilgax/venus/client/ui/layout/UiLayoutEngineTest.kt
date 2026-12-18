package dev.ilgax.venus.client.ui.layout

import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.NavigationPlacement
import dev.ilgax.venus.client.ui.profile.UiLayoutMode
import dev.ilgax.venus.client.ui.profile.UiShell
import dev.ilgax.venus.client.ui.profile.UiTheme
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UiLayoutEngineTest {
    @Test
    fun `shell reserves navigation on every supported side`() {
        NavigationPlacement.entries.forEach { placement ->
            val geometry = UiLayoutEngine.shell(1000, 700, UiShell(navigationPlacement = placement), UiTheme(), false)

            assertTrue(geometry.window.contains(geometry.content.x, geometry.content.y))
            assertTrue(geometry.navigation.width > 0)
            assertTrue(geometry.navigation.height > 0)
        }
    }

    @Test
    fun `window buttons keep their corner when the top bar is hidden`() {
        fun overlaps(
            a: Bounds,
            b: Bounds,
        ) = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom

        for (showTopBar in listOf(true, false)) {
            NavigationPlacement.entries.forEach { placement ->
                val shell = UiShell(navigationPlacement = placement, showTopBar = showTopBar)
                val geometry = UiLayoutEngine.shell(1000, 700, shell, UiTheme(), false, chromeWidth = 40, chromeHeight = 33)
                val chrome = geometry.chrome
                val case = "$placement, top bar $showTopBar"

                assertEquals(geometry.window.right, chrome.right, case)
                assertEquals(geometry.window.y, chrome.y, case)
                assertTrue(chrome.width >= 40 && chrome.height >= 24, case)
                // Pages never cover the buttons, and navigation items start clear of them.
                assertTrue(!overlaps(chrome, geometry.content), case)
                val navItems =
                    with(geometry.navigation) { Bounds(x, y + geometry.navigationLead, width, height - geometry.navigationLead) }
                assertTrue(!overlaps(chrome, navItems), case)
            }
        }
    }

    @Test
    fun `normal factory dashboard maps all visible modules to grid bounds`() {
        val content = Bounds(100, 50, 840, 600)
        val profile = FactoryUiProfile.profile

        val geometry =
            UiLayoutEngine.modules(
                content,
                profile.normalLayout,
                "dashboard",
                UiLayoutMode.NORMAL,
                gap = 8,
                rowHeight = 22,
            )

        assertEquals(9, geometry.modules.size)
        assertTrue(geometry.modules.values.all { it.x >= content.x && it.right <= content.right })
    }
}
