package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.state.SessionState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayersPageHistoryTest : UiTestFixture() {
    private val actions = mutableListOf<Triple<String, String, Any?>>()
    private val adds = mutableListOf<Triple<String, String, String?>>()

    private fun page(history: Boolean = true): PlayersPage =
        PlayersPage(
            {},
            {},
            { uuid, action, value ->
                actions += Triple(uuid, action, value)
                "action-${actions.size}"
            },
            { true },
            { _, _, action -> action() },
            { name, list, reason ->
                adds += Triple(name, list, reason)
                "add-${adds.size}"
            },
            { history },
        ).also {
            it.searchField()
            it.layout(Bounds(0, 0, 600, 400))
            SessionState.markActive()
        }

    private fun summary(
        uuid: String,
        name: String,
        online: Boolean = false,
        operator: Boolean = false,
        whitelisted: Boolean = false,
    ) = PlayerSummaryPacket(uuid, name, name, online, operator, whitelisted, false)

    private fun list(): PlayerListPacket =
        PlayerListPacket(
            type = "player_list",
            requestId = "r",
            onlineCount = 1,
            maxPlayers = 20,
            onlinePlayers = listOf(summary("u1", "Alice", online = true)),
            whitelistedPlayers = listOf(summary("u2", "Bob", whitelisted = true)),
            blockedPlayers = emptyList(),
            knownPlayers = listOf(summary("u3", "Carol"), summary("u4", "Dave", operator = true)),
        )

    private fun addButton(): Pair<Double, Double> {
        val inner = Bounds(0, 0, 600, 400).inset(VenusDimensions.CONTENT_PADDING)
        return (inner.right - 5).toDouble() to (inner.y + 10).toDouble()
    }

    @Test
    fun `known offline players are listed and the new filters work`() {
        val page = page()
        SessionState.updatePlayerList(list())
        page.render(graphics, font, 0, 0, 0f)

        assertEquals(listOf("u1", "u2", "u3", "u4"), page.currentUiState().visiblePlayerUuids)
        page.setFilterForTest(PlayersPage.PlayerFilter.OFFLINE)
        assertEquals(listOf("u2", "u3", "u4"), page.currentUiState().visiblePlayerUuids)
        page.setFilterForTest(PlayersPage.PlayerFilter.WHITELIST)
        assertEquals(listOf("u2"), page.currentUiState().visiblePlayerUuids)
        page.setFilterForTest(PlayersPage.PlayerFilter.OPERATORS)
        assertEquals(listOf("u4"), page.currentUiState().visiblePlayerUuids)
    }

    @Test
    fun `add player asks the server and closes when it succeeds`() {
        val page = page()
        SessionState.updatePlayerList(list())
        page.render(graphics, font, 0, 0, 0f)

        val (x, y) = addButton()
        assertTrue(page.mouseClicked(x, y, InputConstants.MOUSE_BUTTON_LEFT))
        assertTrue(page.currentUiState().modalOpen)

        // An empty name is refused before anything is sent.
        assertTrue(page.keyPressed(InputConstants.KEY_RETURN, 0, 0))
        assertTrue(adds.isEmpty())

        page.widgets()[1].let { (it as net.minecraft.client.gui.components.EditBox).value = "Steve" }
        assertTrue(page.keyPressed(InputConstants.KEY_RETURN, 0, 0))
        assertEquals(listOf(Triple<String, String, String?>("Steve", "whitelist", null)), adds)

        SessionState.updatePlayerActionResult(
            PlayerActionResultPacket("player_action_result", "add-1", "x", "add_whitelist", false, "No player named Steve was found."),
        )
        page.render(graphics, font, 0, 0, 0f)
        assertTrue(page.currentUiState().modalOpen)

        assertTrue(page.keyPressed(InputConstants.KEY_RETURN, 0, 0))
        SessionState.updatePlayerActionResult(
            PlayerActionResultPacket("player_action_result", "add-2", "u9", "add_whitelist", true, "Steve whitelisted."),
        )
        page.render(graphics, font, 0, 0, 0f)
        assertFalse(page.currentUiState().modalOpen)
    }

    @Test
    fun `invalid names never reach the server and escape closes the dialog`() {
        val page = page()
        SessionState.updatePlayerList(list())
        page.render(graphics, font, 0, 0, 0f)
        val (x, y) = addButton()
        page.mouseClicked(x, y, InputConstants.MOUSE_BUTTON_LEFT)

        (page.widgets()[1] as net.minecraft.client.gui.components.EditBox).value = "bad name!"
        page.keyPressed(InputConstants.KEY_RETURN, 0, 0)

        assertTrue(adds.isEmpty())
        assertTrue(page.dismissModal())
        assertFalse(page.currentUiState().modalOpen)
        assertFalse(page.dismissModal())
    }

    @Test
    fun `ban opens a dialog and sends the reason as an object`() {
        val page = page()
        SessionState.updatePlayerList(list())
        SessionState.updatePlayerDetail(PlayerDetail("u2", "Bob", "Bob", false, false, true, false))
        page.selectAndNavigate("u2")
        page.render(graphics, font, 0, 0, 0f)

        var y = 60.0
        while (!page.currentUiState().modalOpen && actions.isEmpty() && y < 399) {
            var x = 596.0
            while (!page.currentUiState().modalOpen && actions.isEmpty() && x > 0) {
                page.mouseClicked(x, y, InputConstants.MOUSE_BUTTON_LEFT)
                x -= 8
            }
            y += 4
        }
        assertTrue(page.currentUiState().modalOpen)
        assertTrue(actions.isEmpty())

        (page.widgets()[2] as net.minecraft.client.gui.components.EditBox).value = "griefing"
        assertTrue(page.keyPressed(InputConstants.KEY_RETURN, 0, 0))

        val (uuid, action, value) = actions.single()
        assertEquals("u2", uuid)
        assertEquals("set_blocked", action)
        val body = value as JsonObject
        assertEquals(JsonPrimitive(true), body["banned"])
        assertEquals(JsonPrimitive("griefing"), body["reason"])
        assertNull(body["duration_minutes"])
        assertFalse(page.currentUiState().modalOpen)
    }

    @Test
    fun `without the capability the page behaves as before`() {
        val page = page(history = false)
        SessionState.updatePlayerList(list())
        page.render(graphics, font, 0, 0, 0f)

        val (x, y) = addButton()
        page.mouseClicked(x, y, InputConstants.MOUSE_BUTTON_LEFT)

        assertFalse(page.currentUiState().modalOpen)
        assertTrue(adds.isEmpty())
    }

    @Test
    fun `times read naturally`() {
        val now = 10_000_000_000L
        assertEquals("Just now", PlayerTimes.ago(now, now - 5_000))
        assertEquals("1 minute ago", PlayerTimes.ago(now, now - 61_000))
        assertEquals("3 days ago", PlayerTimes.ago(now, now - 3 * 86_400_000L))
        assertEquals("2 months ago", PlayerTimes.ago(now, now - 65 * 86_400_000L))
        assertEquals("in 2 hours", PlayerTimes.until(now, now + 2 * 3_600_000L + 1000))
        assertEquals("Expired", PlayerTimes.until(now, now - 1))
        assertEquals("12h 40m", PlayerTimes.duration(12 * 3600L + 40 * 60))
        assertEquals("3d 4h", PlayerTimes.duration(3 * 86_400L + 4 * 3600))
        assertEquals("<1m", PlayerTimes.duration(20))
    }
}
