package dev.ilgax.venus.client.ui.page.players

import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldScan
import dev.ilgax.venus.client.ui.core.Bounds
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayersPageTest {
    private val h = PlayersHarness()

    @AfterTest
    fun tearDown() = h.dispose()

    // ---- List ----

    @Test
    fun `list shows every known player and filters by tab and search`() {
        assertEquals(5, h.rows().size)
        assertEquals(listOf("u1", "u2", "u3", "u4", "u5"), h.state.snapshot().visiblePlayerUuids)

        h.state.selectFilter(PlayerFilter.ONLINE)
        h.frame()
        assertEquals(2, h.rows().size)

        h.type("search", "ali")
        assertEquals("ali", h.state.query)
        assertEquals(1, h.rows().size)

        h.type("search", "zzz")
        assertTrue(h.rows().isEmpty())
        assertEquals("No players match \"zzz\"", PlayersModel.emptyListText(h.state.visiblePlayers, null, h.state.query))
    }

    @Test
    fun `without history there are four filters and no add button`() {
        val plain = PlayersHarness(history = false)
        assertFalse(plain.hasButton("Add player"))
        assertEquals(listOf("All", "Online", "Offline", "Banned"), plain.state.filters.map { it.label })
        assertTrue(h.hasButton("Add player"))
        assertEquals(6, h.state.filters.size)
        plain.dispose()
    }

    @Test
    fun `compact windows shorten the add button`() {
        val narrow = PlayersHarness(width = 320)
        assertTrue(narrow.hasButton("Add"))
        assertFalse(narrow.hasButton("Add player"))
        narrow.dispose()
    }

    @Test
    fun `history filter falls back to all when history goes away`() {
        h.state.selectFilter(PlayerFilter.OPERATORS)
        assertEquals(listOf("u5"), h.state.snapshot().visiblePlayerUuids)
        h.historyOn = false
        h.frame()
        assertEquals(PlayerFilter.ALL, h.state.activeFilter)
        assertEquals(
            5,
            h.state
                .snapshot()
                .visiblePlayerUuids.size,
        )
    }

    @Test
    fun `list requests once when the session is live`() {
        h.session.active = false
        val state = h.state
        state.onEnter()
        assertEquals(0, h.listRequests)
        h.session.active = true
        h.frame()
        state.onEnter()
        state.onEnter()
        assertEquals(1, h.listRequests)
        assertTrue(state.requestedList)
    }

    @Test
    fun `a page already open asks for the list as soon as the session is live`() {
        h.session.active = false
        h.frame()
        val before = h.listRequests
        h.session.active = true
        h.frame()
        h.frame()
        assertEquals(before + 1, h.listRequests)
    }

    @Test
    fun `losing the session keeps the last list on screen`() {
        h.session.active = false
        h.frame()
        assertTrue(h.rows().isNotEmpty())
    }

    @Test
    fun `list error shows instead of rows`() {
        h.session.playerList = null
        h.session.playerListError = "Could not load"
        h.frame()
        assertTrue(h.rows().isEmpty())
        assertEquals("Could not load", h.state.playerListError)
    }

    @Test
    fun `clicking a row opens the profile and asks for details`() {
        h.session.playerDetailError = "stale"
        h.frame()
        assertTrue(h.click(h.rows()[1]))
        assertEquals("u2", h.state.selectedUuid)
        assertEquals(listOf("u2"), h.detailRequests)
        assertEquals(1, h.session.detailErrorsCleared)
        assertTrue(h.hasButton("Back"))
        assertNull(h.field("search"))
    }

    @Test
    fun `offline rows say when the player was last here, and older servers just say offline`() {
        val known = summary("u5", "Erin").copy(lastSeen = h.now - 3 * 3_600_000 - 60_000)
        h.session.playerList = playerList().copy(knownPlayers = listOf(known))
        h.frame()
        assertTrue("Last seen 3 hours ago" in h.texts())
        assertTrue("Offline" in h.texts())
        assertTrue("Online" in h.texts())
        assertEquals("Last seen just now", PlayersModel.statusText(false, h.now, h.now))
        assertEquals("1970-01-01 00:01", PlayersModel.lastSeenExact(false, 60_000, java.time.ZoneOffset.UTC))
        assertNull(PlayersModel.lastSeenExact(true, 60_000))
        assertNull(PlayersModel.lastSeenExact(false, null))
    }

    // ---- Right-click menu ----

    @Test
    fun `a row's menu offers the profile's actions and copying`() {
        assertEquals(
            listOf(
                "Open profile",
                "Heal",
                "Feed",
                "Teleport",
                "Kick",
                "Whitelist",
                "Op",
                "Ban",
                "Copy name",
                "Copy UUID",
            ),
            h.openMenu(0),
        )
        h.menu.close()
        assertEquals(listOf("Open profile", "Whitelist", "Op", "Unban", "Copy name", "Copy UUID"), h.openMenu(3))
        h.menu.close()
        h.chooseInMenu(1, "Open profile")
        assertEquals("u2", h.state.selectedUuid)
    }

    @Test
    fun `an action from the menu says how it went and loads the list again`() {
        h.chooseInMenu(1, "Kick")
        assertEquals(Triple("u2", "kick", null), h.actions.single())
        assertNull(h.state.selectedUuid)
        // Only looking and copying are left until the server answers.
        assertEquals(listOf("Open profile", "Copy name", "Copy UUID"), h.openMenu(0))
        h.menu.close()
        h.session.actionResult = actionResult("action-1", message = "Bob was kicked.")
        h.frame()
        assertEquals("Bob was kicked.", h.state.notice)
        assertEquals(1, h.listRequests)
    }

    @Test
    fun `a ban from the menu opens the dialog for that player`() {
        h.chooseInMenu(1, "Ban")
        assertEquals("Ban Bob", h.state.dialogTitle())
        assertTrue(h.actions.isEmpty())
        h.press(Keys.ENTER)
        assertEquals("u2", h.actions.single().first)
        assertEquals("set_blocked", h.actions.single().second)
        assertNull(h.state.dialog)
    }

    // ---- Profile ----

    @Test
    fun `profile shows tiles and actions and back returns to the list`() {
        h.openAlice()
        assertEquals("Alice", h.state.openDetail()?.name)
        for (label in listOf("Heal", "Feed", "Teleport", "Kick", "Unwhitelist", "Op", "Ban")) assertTrue(h.hasButton(label), label)
        assertTrue(h.click(h.button("Back")))
        assertNull(h.state.selectedUuid)
        assertEquals(5, h.rows().size)
    }

    @Test
    fun `profile waits for matching details`() {
        h.session.playerDetail = null
        h.state.select("u1")
        h.frame()
        assertFalse(h.hasButton("Heal"))
        h.session.playerDetailError = "Not found"
        h.frame()
        assertEquals("Not found", h.state.playerDetailError)
        h.session.playerDetail = h.detail()
        h.frame()
        assertTrue(h.hasButton("Heal"))
    }

    @Test
    fun `action sends once and pending clears on the matching result only`() {
        h.openAlice()
        assertTrue(h.click(h.button("Heal")))
        assertEquals(Triple("u1", "heal", null), h.actions.single())
        assertEquals("heal", h.state.pendingAction)
        assertEquals("action-1", h.state.pendingRequestId)
        // The pending button reads "..." and other actions are dead until the answer.
        assertTrue(h.hasButton("..."))
        h.click(h.button("Feed"))
        assertEquals(1, h.actions.size)

        h.session.actionResult = actionResult("other")
        h.frame()
        assertEquals("action-1", h.state.pendingRequestId)
        h.session.actionResult = actionResult("action-1")
        h.frame()
        assertNull(h.state.pendingAction)
        assertNull(h.state.pendingRequestId)
        assertTrue(h.hasButton("Heal"))
    }

    @Test
    fun `toggles send the opposite value`() {
        h.openAlice()
        h.click(h.button("Unwhitelist"))
        assertEquals(Triple("u1", "set_whitelisted", false), h.actions.single())
    }

    @Test
    fun `kick happens at once`() {
        h.openAlice()
        h.click(h.button("Kick"))
        assertTrue(h.confirms.isEmpty())
        assertEquals("kick", h.actions.single().second)
    }

    @Test
    fun `without history a ban asks first and there is no kick or op`() {
        val plain = PlayersHarness(history = false)
        var run: (() -> Unit)? = null
        plain.confirmHook = { run = it }
        plain.openAlice()
        assertFalse(plain.hasButton("Kick"))
        assertFalse(plain.hasButton("Op"))
        plain.click(plain.button("Ban"))
        assertEquals(listOf("Ban Alice?"), plain.confirms)
        assertTrue(plain.actions.isEmpty())
        run!!.invoke()
        assertEquals(Triple("u1", "set_blocked", true), plain.actions.single())
        plain.dispose()
    }

    @Test
    fun `a blank request id means nothing to wait for`() {
        val state = h.state
        h.openAlice()
        // The harness always answers with an id, so check the guard through a second state.
        val quiet =
            PlayersState(h.session, {}, {}, { _, _, _ -> "" }, { _, _, a -> a() }, { _, _, _ -> "" }, { true }, clock = { h.now })
        quiet.select("u1")
        quiet.runAction(PlayerAction("heal", "Heal"))
        assertNull(quiet.pendingRequestId)
        assertNull(quiet.pendingAction)
        assertNotNull(state.openDetail())
    }

    // ---- Ban dialog ----

    @Test
    fun `ban opens the dialog and sends reason and length as an object`() {
        h.openAlice()
        h.click(h.button("Ban"))
        assertEquals(PlayersDialog.BAN, h.state.dialog)
        assertTrue(h.actions.isEmpty())
        assertEquals("Ban Alice", h.state.dialogTitle())
        assertNotNull(h.field("reason"))
        assertNull(h.field("name"))

        h.type("reason", "griefing")
        h.state.chooseBanDuration(3)
        assertTrue(h.press(Keys.ENTER))

        val (uuid, action, value) = h.actions.single()
        assertEquals("u1", uuid)
        assertEquals("set_blocked", action)
        val body = value as JsonObject
        assertEquals(JsonPrimitive(true), body["banned"])
        assertEquals(JsonPrimitive("griefing"), body["reason"])
        assertEquals(JsonPrimitive(10_080L), body["duration_minutes"])
        assertNull(h.state.dialog)
        assertEquals("set_blocked", h.state.pendingAction)
    }

    @Test
    fun `ban dialog buttons work and escape cancels`() {
        h.openAlice()
        h.click(h.button("Ban"))
        assertTrue(h.press(Keys.ESCAPE))
        assertNull(h.state.dialog)
        assertTrue(h.actions.isEmpty())

        h.click(h.button("Ban"))
        h.click(h.button("Cancel"))
        assertNull(h.state.dialog)

        h.click(h.button("Ban"))
        // The dialog's confirm button is the last "Ban" button in the tree (the action row's comes first).
        val confirm =
            h.all().filterIsInstance<dev.ilgax.venus.client.ui.compose.node.CanvasNode>().last {
                (it.layoutKey as? Pair<*, *>)?.first ==
                    "Ban"
            }
        h.click(confirm)
        assertEquals("set_blocked", h.actions.single().second)
    }

    // ---- Add player dialog ----

    @Test
    fun `add dialog validates then asks the server and closes on success`() {
        h.click(h.button("Add player"))
        assertEquals(PlayersDialog.ADD, h.state.dialog)
        assertNotNull(h.field("name"))
        assertNull(h.field("reason"))

        // Empty and invalid names never reach the server.
        assertTrue(h.press(Keys.ENTER))
        assertEquals("Enter a player name.", h.state.dialogError)
        h.type("name", "bad name!")
        h.press(Keys.ENTER)
        assertEquals("That isn't a valid player name.", h.state.dialogError)
        assertTrue(h.adds.isEmpty())

        h.type("name", "Steve")
        h.press(Keys.KEYPAD_ENTER)
        assertEquals(listOf(Triple<String, String, String?>("Steve", "whitelist", null)), h.adds)
        assertTrue(h.state.addPending)
        // A second Enter while waiting sends nothing more.
        h.press(Keys.ENTER)
        assertEquals(1, h.adds.size)

        h.session.actionResult = actionResult("add-1", success = false, message = "No player named Steve was found.")
        h.frame()
        assertEquals(PlayersDialog.ADD, h.state.dialog)
        assertEquals("No player named Steve was found.", h.state.dialogError)
        assertFalse(h.state.addPending)

        h.press(Keys.ENTER)
        h.session.actionResult = actionResult("add-2", message = "Steve whitelisted.")
        h.frame()
        assertNull(h.state.dialog)
        assertEquals("Steve whitelisted.", h.state.notice)
        assertEquals("", h.state.nameInput)
    }

    @Test
    fun `notice disappears after five seconds`() {
        h.click(h.button("Add player"))
        h.type("name", "Steve")
        h.press(Keys.ENTER)
        h.session.actionResult = actionResult("add-1", message = "Steve whitelisted.")
        h.frame()
        assertEquals("Steve whitelisted.", h.state.notice)
        h.now += PlayersModel.NOTICE_MS - 1
        h.frame()
        assertEquals("Steve whitelisted.", h.state.notice)
        h.now += 1
        h.frame()
        assertNull(h.state.notice)
    }

    @Test
    fun `adding to the ban list asks for a reason and sends it`() {
        h.click(h.button("Add player"))
        h.state.chooseAddList(1)
        h.frame()
        assertNotNull(h.field("reason"))
        h.type("name", "Steve")
        h.type("reason", "x-ray")
        h.press(Keys.ENTER)
        assertEquals(Triple<String, String, String?>("Steve", "ban", "x-ray"), h.adds.single())
    }

    @Test
    fun `dialog blocks the page underneath`() {
        h.click(h.button("Add player"))
        val row = h.rows()[0]
        assertTrue(h.click(row))
        assertNull(h.state.selectedUuid)
        assertTrue(h.detailRequests.isEmpty())
        // Hover and wheel are swallowed too.
        h.host.input.mouseMoved(row.bounds.centerX, row.bounds.centerY)
        assertFalse(row.hovered)
        assertTrue(h.host.input.mouseScrolled(row.bounds.centerX, row.bounds.centerY, -1.0))
    }

    @Test
    fun `only the dialog's text boxes may show while it is open`() {
        val area = Bounds(0, 0, 600, 400)
        val before = TextFieldScan.scan(h.host.root, area)
        assertTrue(before.getValue("search").visible)

        h.click(h.button("Add player"))
        val during = TextFieldScan.scan(h.host.root, area)
        assertFalse(during.getValue("search").visible)
        assertTrue(during.getValue("name").visible)

        h.press(Keys.ESCAPE)
        val after = TextFieldScan.scan(h.host.root, area)
        assertTrue(after.getValue("search").visible)
        assertNull(after["name"])
    }

    @Test
    fun `text boxes sit on their nodes`() {
        val search = h.field("search")!!
        assertEquals(22, search.bounds.height)
        assertTrue(search.bounds.width in 80..260)
        assertEquals(14, search.bounds.x)
    }

    @Test
    fun `typing flows through state and back into the node`() {
        h.type("search", "bo")
        assertEquals("bo", h.field("search")!!.value)
    }

    @Test
    fun `dialog stays centered inside the page`() {
        h.click(h.button("Add player"))
        val name = h.field("name")!!
        assertTrue(name.bounds.x > 100 && name.bounds.right < 500)
        assertTrue(name.bounds.y > 0 && name.bounds.bottom < 400)
    }

    @Test
    fun `profile times keep moving while it is open`() {
        h.openAlice(h.detail(online = false).copy(lastSeen = h.now - 30_000))
        val first = h.texts()
        h.now += 120_000
        h.frame()
        assertTrue(h.texts() != first)
    }

    @Test
    fun `compact profile uses two tile columns and wraps actions`() {
        val narrow = PlayersHarness(width = 320, height = 400)
        narrow.openAlice()
        val heal = narrow.button("Heal")
        val feed = narrow.button("Feed")
        assertTrue(heal.bounds.y == feed.bounds.y || feed.bounds.y > heal.bounds.y)
        narrow.dispose()
    }

    @Test
    fun `the header sits above the first row with Op over the chips at GUI scale 3`() {
        for ((width, height) in listOf(572 to 303, 411 to 186)) {
            val page = PlayersHarness(width = width, height = height)
            val name = page.button("Name ▲").bounds
            assertTrue(
                name.centerY <
                    page
                        .rows()
                        .first()
                        .bounds.y,
            )
            val chip =
                page
                    .all()
                    .filterIsInstance<CanvasNode>()
                    .first { it.layoutKey == "OP" }
                    .bounds
            val op = page.button("Op").bounds
            assertEquals(chip.x to chip.right, op.x to op.right)
            page.dispose()
        }
    }
}
