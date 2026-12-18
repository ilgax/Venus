package dev.ilgax.venus.client.ui

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.UiScreenServices
import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.UiLayout
import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiProfileController
import dev.ilgax.venus.client.ui.profile.UiProfileStore
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.keybind.PanelKeybind
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.state.SessionState
import io.mockk.every
import io.mockk.verify
import net.minecraft.client.gui.components.EditBox
import org.junit.Test
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModularVenusScreenTest : UiTestFixture() {
    @Test
    fun `factory profile opens responsive non-pausing modular screen`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)

        screen.initializeForJvmTest(600, 320)

        assertTrue(screen.isCompactForTest())
        assertEquals("dashboard", screen.activePageForTest())
        assertFalse(screen.isPauseScreen)

        assertFalse(screen.mouseClicked(UiTestSupport.mouse(20.0, 86.0, InputConstants.MOUSE_BUTTON_RIGHT), false))
        assertEquals("dashboard", screen.activePageForTest())
        assertTrue(screen.mouseClicked(UiTestSupport.mouse(20.0, 86.0, InputConstants.MOUSE_BUTTON_LEFT), false))
        // The second item is Activity: it shares the Overview group with the Dashboard.
        assertEquals("activity", screen.activePageForTest())

        assertTrue(screen.keyPressed(UiTestSupport.key(InputConstants.KEY_F6)))
        verify(exactly = 1) { minecraft.gui.setScreen(null) }
    }

    @Test
    fun `recovery chord opens protected factory safe mode`() {
        assertTrue(PanelKeybind.matchesRecovery(UiTestSupport.key(InputConstants.KEY_F6, InputConstants.MOD_SHIFT)))

        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile, safeMode = true)
        screen.initializeForJvmTest(1280, 720)

        assertTrue(screen.isSafeModeForTest())
    }

    @Test
    fun `health cards open the profiler`() {
        for (card in listOf("tps", "mspt", "memory")) {
            val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
            screen.initializeForJvmTest(1280, 720)
            val bounds = assertNotNull(screen.moduleBoundsForTest(card), card)
            assertTrue(click(screen, bounds.centerX, bounds.centerY), card)
            assertEquals(FactoryUiProfile.PROFILER_PAGE_ID, screen.activePageForTest(), card)
            assertNull(screen.historyPopupForTest())
        }
    }

    @Test
    fun `without a profiler page metric cards open their history popup`() {
        val screen = ModularVenusScreen(services(), withoutProfiler())
        screen.initializeForJvmTest(1280, 720)
        val memory = assertNotNull(screen.moduleBoundsForTest("memory"))

        assertTrue(click(screen, memory.centerX, memory.centerY))
        val popup = assertNotNull(screen.historyPopupForTest())
        assertEquals("Memory History", popup.title)

        // Clicks inside the popup keep it open; the red X closes it.
        assertTrue(click(screen, popup.bounds.centerX, popup.bounds.centerY))
        assertNotNull(screen.historyPopupForTest())
        val close = popup.closeBounds()
        assertTrue(click(screen, close.centerX, close.centerY))
        assertNull(screen.historyPopupForTest())

        // The tick time card opens the MSPT graph.
        val mspt = assertNotNull(screen.moduleBoundsForTest("mspt"))
        assertTrue(click(screen, mspt.centerX, mspt.centerY))
        assertEquals("MSPT History", screen.historyPopupForTest()?.title)
        assertTrue(click(screen, 2, 2))
        assertNull(screen.historyPopupForTest())

        // Uptime has nothing to open.
        val uptime = assertNotNull(screen.moduleBoundsForTest("uptime"))
        click(screen, uptime.centerX, uptime.centerY)
        assertNull(screen.historyPopupForTest())
    }

    private fun withoutProfiler(): UiProfile {
        val p = FactoryUiProfile.profile

        fun strip(layout: UiLayout) = layout.copy(placements = layout.placements.filter { it.moduleId != "profiler_workflow" })
        return p.copy(normalLayout = strip(p.normalLayout), compactLayout = strip(p.compactLayout))
    }

    @Test
    fun `escape closes the history popup before the panel`() {
        val screen = ModularVenusScreen(services(), withoutProfiler())
        screen.initializeForJvmTest(1280, 720)
        val memory = assertNotNull(screen.moduleBoundsForTest("memory"))
        click(screen, memory.centerX, memory.centerY)

        assertTrue(screen.keyPressed(UiTestSupport.key(InputConstants.KEY_ESCAPE)))
        assertNull(screen.historyPopupForTest())
        verify(exactly = 0) { minecraft.gui.setScreen(null) }
    }

    @Test
    fun `players card opens the players page`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val players = assertNotNull(screen.moduleBoundsForTest("players_metric"))

        assertTrue(click(screen, players.centerX, players.centerY))
        assertEquals("players", screen.activePageForTest())
        assertNull(screen.selectedPlayerForTest())
    }

    @Test
    fun `clicking an online player opens their profile`() {
        SessionState.updatePlayerList(
            PlayerListPacket(
                type = "player_list",
                requestId = "list",
                onlineCount = 1,
                maxPlayers = 20,
                onlinePlayers = listOf(PlayerSummaryPacket("uuid-1", "Alex", "Alex", true, false, false, false)),
                whitelistedPlayers = emptyList(),
                blockedPlayers = emptyList(),
            ),
        )
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        screen.extractRenderState(graphics, -1, -1, 0f)
        val online = assertNotNull(screen.moduleBoundsForTest("online"))

        // First row sits under the card's padding and title.
        assertTrue(click(screen, online.x + 40, online.y + 10 + font.lineHeight + 6 + 8))
        assertEquals("players", screen.activePageForTest())
        assertEquals("uuid-1", screen.selectedPlayerForTest())
    }

    @Test
    fun `live console card opens the console page`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val console = assertNotNull(screen.moduleBoundsForTest("console_feed"))

        assertTrue(click(screen, console.centerX, console.centerY))
        assertEquals("console", screen.activePageForTest())
    }

    @Test
    fun `console input receives keyboard focus so typing reaches it`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val console = assertNotNull(screen.moduleBoundsForTest("console_feed"))
        click(screen, console.centerX, console.centerY)

        screen.extractRenderState(graphics, -1, -1, 0f)

        val focused = screen.focused
        assertTrue(focused is EditBox && focused.isFocused)
    }

    @Test
    fun `console page is built from a log card and a command box card`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val feed = assertNotNull(screen.moduleBoundsForTest("console_feed"))
        click(screen, feed.centerX, feed.centerY)
        screen.extractRenderState(graphics, -1, -1, 0f)

        val log = assertNotNull(screen.moduleBoundsForTest("console_log"))
        val input = assertNotNull(screen.moduleBoundsForTest("console_input"))
        assertTrue(input.y >= log.bottom, "command box sits under the log")
        assertTrue(screen.focused is EditBox, "the command box takes typing")
    }

    @Test
    fun `rounded shapes stay inside their bounds at higher GUI scales`() {
        UiRuntime.guiScaleProvider = { 3 }
        val fills = mutableListOf<IntArray>()
        every { graphics.fill(any<Int>(), any(), any(), any(), any()) } answers {
            fills += intArrayOf(firstArg(), secondArg(), thirdArg(), arg(3))
        }

        VenusDraw.roundRect(graphics, 10, 20, 40, 16, 0xFFFFFFFF.toInt(), 6)
        VenusDraw.roundOutline(graphics, 10, 20, 40, 16, 0xFFFFFFFF.toInt(), 6)

        // Drawn in screen pixels (x3) inside the 40x16 GUI box, with finer corner rows than GUI pixels allow.
        assertTrue(fills.size > 2 * 6 * 2)
        assertTrue(fills.all { it[0] >= 30 && it[2] <= 150 && it[1] >= 60 && it[3] <= 108 })
    }

    @Test
    fun `segments stay inside a control too narrow for their labels`() {
        val bounds = Bounds(100, 10, font.width("OffMediumFull") + 20, 20)

        val segments = VenusControls.segmentBounds(font, bounds, listOf("Off", "Medium", "Full"))

        assertEquals(bounds.x + 2, segments.first().x)
        assertEquals(bounds.right - 2, segments.last().right)
        segments.zipWithNext().forEach { (a, b) -> assertEquals(a.right, b.x) }
    }

    @Test
    fun `active transfers card hides while nothing is transferring`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)

        assertTrue("transfers" in screen.hiddenModulesForTest())
    }

    private fun click(
        screen: ModularVenusScreen,
        x: Int,
        y: Int,
    ): Boolean = screen.mouseClicked(UiTestSupport.mouse(x.toDouble(), y.toDouble(), InputConstants.MOUSE_BUTTON_LEFT), false)

    private fun services(): UiScreenServices =
        UiScreenServices(
            sendConsoleCommand = {},
            subscribeLogs = {},
            requestPlayerList = {},
            requestPlayerDetail = {},
            sendPlayerAction = { _, _, _ -> "player-action" },
            subscribeStats = {},
            requestFileRoots = { "roots" },
            requestFileList = { _, _, _, _ -> "list" },
            sendFileAction = { _, _, _, _, _ -> "file-action" },
            uploadFile = { _, _, _, _ -> "upload" },
            downloadFile = { _, _, _, _ -> "download" },
            openFileEditor = { _, _ -> "open" },
            saveEditedFile = { _, _, _, _, _ -> "save" },
            cancelFileTransfer = {},
            profiles = UiProfileController(UiProfileStore(createTempDirectory("venus-ui-screen").toFile())),
        )
}
