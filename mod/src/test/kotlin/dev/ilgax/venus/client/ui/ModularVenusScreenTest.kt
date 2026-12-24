package dev.ilgax.venus.client.ui

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.layout.PanelSize
import dev.ilgax.venus.client.ui.module.UiScreenServices
import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.PanelPlaces
import dev.ilgax.venus.client.ui.profile.UiLayout
import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiProfileController
import dev.ilgax.venus.client.ui.profile.UiProfileStore
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.keybind.PanelKeybind
import dev.ilgax.venus.protocol.PeerProtocol
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.SessionState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.MouseButtonInfo
import org.junit.Test
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModularVenusScreenTest : UiTestFixture() {
    @Test
    fun `factory profile opens responsive non-pausing modular screen`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)

        screen.initializeForJvmTest(500, 320)

        assertTrue(screen.isCompactForTest())
        assertEquals("dashboard", screen.activePageForTest())
        assertFalse(screen.isPauseScreen)

        val second = screen.navigationItemForTest(1)
        val (x, y) = second.centerX.toDouble() to second.centerY.toDouble()
        assertFalse(screen.mouseClicked(UiTestSupport.mouse(x, y, InputConstants.MOUSE_BUTTON_RIGHT), false))
        assertEquals("dashboard", screen.activePageForTest())
        assertTrue(screen.mouseClicked(UiTestSupport.mouse(x, y, InputConstants.MOUSE_BUTTON_LEFT), false))
        // The second item is Activity: it shares the Overview group with the Dashboard.
        assertEquals("activity", screen.activePageForTest())

        assertTrue(screen.keyPressed(UiTestSupport.key(InputConstants.KEY_F6)))
        verify(exactly = 1) { minecraft.gui.setScreen(null) }
    }

    @Test
    fun `the panel has three sizes`() {
        fun open(
            width: Int,
            height: Int = 400,
        ) = ModularVenusScreen(services(), FactoryUiProfile.profile).also { it.initializeForJvmTest(width, height) }

        val wide = open(1280)
        assertFalse(wide.isCompactForTest())
        assertEquals(132, wide.geometryForTest().navigation.width)

        // GUI scale 3 on a 1080p window: icons only, still the normal layout.
        val medium = open(640, 360)
        assertFalse(medium.isCompactForTest())
        assertEquals(PanelSize.ICON_SIDEBAR, medium.geometryForTest().navigation.width)

        // Narrow: the pages sit in a bar across the top.
        val narrow = open(480)
        assertTrue(narrow.isCompactForTest())
        val geometry = narrow.geometryForTest()
        assertEquals(geometry.window.width, geometry.navigation.width)
        assertTrue(geometry.content.y >= geometry.navigation.bottom)
        assertTrue(narrow.navigationItemForTest(11).right <= geometry.navigation.right)
    }

    @Test
    fun `dragging the corner resizes the panel and a double click resets it`() {
        val places = places()
        SessionState.setServerInfo("play.example.org", null)
        val screen = ModularVenusScreen(services(places), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val full = screen.geometryForTest().window

        val grip = screen.gripForTest()
        val left = InputConstants.MOUSE_BUTTON_LEFT
        assertTrue(click(screen, grip.centerX, grip.centerY))
        // The panel is centred, so its right edge at 960 makes it 640 wide: a sidebar of icons.
        assertTrue(screen.mouseDragged(UiTestSupport.mouse(960.0, 600.0, left), 0.0, 0.0))
        assertTrue(screen.mouseReleased(UiTestSupport.mouse(960.0, 600.0, left)))
        val small = screen.geometryForTest().window
        assertTrue(kotlin.math.abs(small.width - 640) <= 2, "$small")
        assertTrue(kotlin.math.abs(small.height - 480) <= 2, "$small")
        assertEquals(PanelSize.ICON_SIDEBAR, screen.geometryForTest().navigation.width)

        // It opens at that size next time, on this server only.
        val again = ModularVenusScreen(services(places), FactoryUiProfile.profile)
        again.initializeForJvmTest(1280, 720)
        assertEquals(small, again.geometryForTest().window)
        SessionState.setServerInfo("other.example.org", null)
        val other = ModularVenusScreen(services(places), FactoryUiProfile.profile)
        other.initializeForJvmTest(1280, 720)
        assertEquals(full, other.geometryForTest().window)

        SessionState.setServerInfo("play.example.org", null)
        val corner = again.gripForTest()
        assertTrue(again.mouseClicked(UiTestSupport.mouse(corner.centerX.toDouble(), corner.centerY.toDouble(), left), true))
        assertEquals(full, again.geometryForTest().window)
        assertNull(places.of("play.example.org")?.width)
    }

    @Test
    fun `the panel reopens on the page it was left on, per server`() {
        val places = places()
        SessionState.setServerInfo("play.example.org", null)
        val screen = ModularVenusScreen(services(places), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val item = screen.navigationItemForTest(1)
        assertTrue(click(screen, item.centerX, item.centerY))

        assertEquals("activity", ModularVenusScreen(services(places), FactoryUiProfile.profile).activePageForTest())
        // Safe mode starts clean, and another server has its own place.
        assertEquals("dashboard", ModularVenusScreen(services(places), FactoryUiProfile.profile, safeMode = true).activePageForTest())
        SessionState.setServerInfo("other.example.org", null)
        assertEquals("dashboard", ModularVenusScreen(services(places), FactoryUiProfile.profile).activePageForTest())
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
    fun `escape leaves a player's profile before it closes the panel`() {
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
        click(screen, online.x + 40, online.y + 10 + font.lineHeight + 6 + 8)
        assertEquals(listOf("Profile"), screen.pathForTest())

        assertTrue(screen.keyPressed(UiTestSupport.key(InputConstants.KEY_ESCAPE)))
        assertNull(screen.selectedPlayerForTest())
        assertEquals(emptyList(), screen.pathForTest())
        verify(exactly = 0) { minecraft.gui.setScreen(null) }

        assertTrue(screen.keyPressed(UiTestSupport.key(InputConstants.KEY_ESCAPE)))
        verify(exactly = 1) { minecraft.gui.setScreen(null) }
    }

    @Test
    fun `ctrl k jumps to what is typed and escape closes only the box`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val ctrlK = UiTestSupport.key(InputConstants.KEY_K, InputConstants.MOD_CONTROL)

        assertTrue(screen.keyPressed(ctrlK))
        assertNotNull(screen.quickJumpForTest())
        screen.extractRenderState(graphics, -1, -1, 0f)
        "cons".forEach { char -> screen.charTyped(mockk<CharacterEvent> { every { codepoint() } returns char.code }) }
        assertEquals("Console", screen.quickJumpForTest()?.chosen()?.label)
        assertTrue(screen.keyPressed(UiTestSupport.key(InputConstants.KEY_RETURN)))
        assertNull(screen.quickJumpForTest())
        assertEquals("console", screen.activePageForTest())

        screen.keyPressed(ctrlK)
        assertTrue(screen.keyPressed(UiTestSupport.key(InputConstants.KEY_ESCAPE)))
        assertNull(screen.quickJumpForTest())
        verify(exactly = 0) { minecraft.gui.setScreen(null) }
    }

    @Test
    fun `the command box makes way for the chat tab and comes back with the live one`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)

        fun jump(to: String) {
            screen.keyPressed(UiTestSupport.key(InputConstants.KEY_K, InputConstants.MOD_CONTROL))
            to.forEach { char -> screen.charTyped(mockk<CharacterEvent> { every { codepoint() } returns char.code }) }
            screen.keyPressed(UiTestSupport.key(InputConstants.KEY_RETURN))
            screen.extractRenderState(graphics, -1, -1, 0f)
        }
        jump("server chat")

        assertEquals("console", screen.activePageForTest())
        assertTrue("console_input" in screen.hiddenModulesForTest())

        val feed = ModularVenusScreen(services(), FactoryUiProfile.profile)
        feed.initializeForJvmTest(1280, 720)
        val card = assertNotNull(feed.moduleBoundsForTest("console_feed"))
        click(feed, card.centerX, card.centerY)
        feed.extractRenderState(graphics, -1, -1, 0f)
        assertFalse("console_input" in feed.hiddenModulesForTest())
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
    fun `a box its page hid takes typing again when clicked`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val console = assertNotNull(screen.moduleBoundsForTest("console_feed"))
        click(screen, console.centerX, console.centerY)
        screen.extractRenderState(graphics, -1, -1, 0f)
        val box = screen.focused as EditBox

        // What a page does to the box of a closed dialog: the screen isn't told.
        box.setFocused(false)
        screen.extractRenderState(graphics, -1, -1, 0f)
        val press = UiTestSupport.mouse(box.x + 2.0, box.y + 2.0, InputConstants.MOUSE_BUTTON_LEFT)
        // The box itself reads this, which a click that only reaches the page's cards doesn't.
        every { press.buttonInfo() } returns MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)
        every { press.hasShiftDown() } returns false
        screen.mouseClicked(press, false)

        assertTrue(screen.focused === box && box.isFocused)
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

    @Test
    fun `closing the panel asks once about a rule draft left on another page`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val events = screen.eventsPageForTest().stateForTest
        events.openEditor(null)
        // Left as it was opened, it closes without a question.
        screen.onClose()
        assertNull(screen.modalForTest())
        verify(exactly = 1) { minecraft.gui.setScreen(null) }

        events.updateName("Weekly")
        assertEquals("dashboard", screen.activePageForTest())
        screen.keyPressed(UiTestSupport.key(InputConstants.KEY_ESCAPE))
        assertEquals("Discard changes to Weekly?", screen.modalForTest()?.title)
        assertEquals("Your changes to Weekly aren't saved. Closing the panel drops them.", screen.modalForTest()?.message)
        // No: the panel and the draft stay, and the next try asks again.
        screen.keyPressed(UiTestSupport.key(InputConstants.KEY_ESCAPE))
        assertNull(screen.modalForTest())
        screen.keyPressed(UiTestSupport.key(InputConstants.KEY_F6))
        assertNotNull(screen.modalForTest())
        assertEquals("Weekly", events.name)
        assertTrue(events.editing)
        verify(exactly = 1) { minecraft.gui.setScreen(null) }

        assertNotNull(screen.modalForTest()).onConfirm()
        verify(exactly = 2) { minecraft.gui.setScreen(null) }
    }

    @Test
    fun `an unsaved file and an unsaved block are covered by one question`() {
        SessionState.openFileEditor(FileEditorState("root", "config/a.yml", "x: 1", "hash"))
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.initializeForJvmTest(1280, 720)
        val files = screen.filesPageForTest().stateForTest
        files.poll()
        files.code.insert("y")

        screen.onClose()
        assertEquals("Discard changes to a.yml?", screen.modalForTest()?.title)
        screen.keyPressed(UiTestSupport.key(InputConstants.KEY_ESCAPE))

        val events = screen.eventsPageForTest().stateForTest
        events.openBlockEditor(null)
        events.addInput()
        screen.onClose()
        val ask = assertNotNull(screen.modalForTest())
        assertEquals("Discard unsaved changes?", ask.title)
        assertEquals("Your changes to config/a.yml and this block aren't saved. Closing the panel drops them.", ask.message)
        verify(exactly = 0) { minecraft.gui.setScreen(null) }
        ask.onConfirm()
        verify(exactly = 1) { minecraft.gui.setScreen(null) }
    }

    /** What Minecraft does with the open-link question: it takes the screen's place and then sets the same one back. */
    private fun followLink(screen: ModularVenusScreen) {
        UiRuntime.linkOpener = { screen.removed() }
        UiRuntime.openLink("https://spark.lucko.me/abc")
        screen.init(1280, 720)
    }

    @Test
    fun `coming back from a link finds the page and its draft as they were`() {
        SessionState.markActive()
        SessionState.setServerProtocol(PeerProtocol(VenusProtocol.VERSION, setOf(VenusProtocol.EVENTS)))
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.init(1280, 720)
        (0..20).first { index ->
            val item = screen.navigationItemForTest(index)
            click(screen, item.centerX, item.centerY)
            screen.activePageForTest() == FactoryUiProfile.EVENTS_PAGE_ID
        }
        val events = screen.eventsPageForTest().stateForTest
        events.openEditor(null)
        events.updateName("Weekly")

        fun render() = screen.extractRenderState(graphics, -1, -1, 0f)

        fun nameBox() = screen.children().filterIsInstance<EditBox>().singleOrNull { it.visible && it.value == events.name }
        render()
        assertNotNull(nameBox(), "before the link")

        followLink(screen)
        render()
        assertEquals(FactoryUiProfile.EVENTS_PAGE_ID, screen.activePageForTest())
        assertTrue(events.editing)
        assertEquals("Weekly", events.name)
        val box = assertNotNull(nameBox(), "the form is on screen again")
        assertTrue(box.x > 0 && box.y > 0)
        // It still answers both ways: typing reaches the draft, and a change reaches the screen.
        box.value = "Typed"
        assertEquals("Typed", events.name)
        events.updateName("Later")
        render()
        assertEquals("Later", box.value)
    }

    @Test
    fun `coming back from a link subscribes to the page's data again`() {
        SessionState.markActive()
        var subscribed = 0
        val screen = ModularVenusScreen(services().copy(subscribeStats = { subscribed++ }), FactoryUiProfile.profile)
        screen.init(1280, 720)
        assertEquals(1, subscribed)
        followLink(screen)
        assertEquals(2, subscribed)
    }

    @Test
    fun `a panel left for a link that never returns is disposed when the next one opens`() {
        val first = ModularVenusScreen(services(), FactoryUiProfile.profile)
        first.init(1280, 720)
        val events = first.eventsPageForTest()
        UiRuntime.linkOpener = { first.removed() }
        UiRuntime.openLink("https://spark.lucko.me/abc")
        assertFalse(events.compose.isDisposedForTest)

        ModularVenusScreen(services(), FactoryUiProfile.profile).init(1280, 720)
        assertTrue(events.compose.isDisposedForTest)
    }

    @Test
    fun `a panel closed any other way is disposed at once, also after a link that did not open`() {
        val screen = ModularVenusScreen(services(), FactoryUiProfile.profile)
        screen.init(1280, 720)
        UiRuntime.linkOpener = { error("no browser") }
        assertFailsWith<IllegalStateException> { UiRuntime.openLink("https://spark.lucko.me/abc") }
        val events = screen.eventsPageForTest()
        screen.removed()
        assertTrue(events.compose.isDisposedForTest)
    }

    private fun click(
        screen: ModularVenusScreen,
        x: Int,
        y: Int,
    ): Boolean = screen.mouseClicked(UiTestSupport.mouse(x.toDouble(), y.toDouble(), InputConstants.MOUSE_BUTTON_LEFT), false)

    private fun places() = PanelPlaces(createTempDirectory("venus-places").resolve(PanelPlaces.FILE_NAME).toFile())

    private fun services(places: PanelPlaces? = null): UiScreenServices =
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
            places = places,
        )
}
