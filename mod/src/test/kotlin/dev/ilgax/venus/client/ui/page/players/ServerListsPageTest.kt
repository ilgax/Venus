package dev.ilgax.venus.client.ui.page.players

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.switches
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.module.ServerListServices
import dev.ilgax.venus.protocol.LIST_OPERATORS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.ServerListEntry
import dev.ilgax.venus.protocol.ServerListPacket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerListsPageTest {
    private class Session : ServerListsSession {
        override var active = true
        override var supported = true
        override var list: ServerListPacket? = null
        override var failure: Pair<String, String>? = null
        override var actionResult: PlayerActionResultPacket? = null
    }

    private val session = Session()
    private val players = PlayersHarness()
    private val requests = mutableListOf<Pair<String, Int>>()
    private val toggles = mutableListOf<Boolean>()
    private val ipBans = mutableListOf<Pair<String, Boolean>>()
    private val adds = mutableListOf<List<Any?>>()
    private val actions = mutableListOf<Triple<String, String, Any?>>()
    private val confirms = mutableListOf<Pair<String, () -> Unit>>()
    private val undos = mutableListOf<Pair<String, () -> Unit>>()
    private var now = 10_000_000_000L
    private var nanos = 0L

    private val state =
        ServerListsState(
            session = session,
            services =
                ServerListServices(
                    request = { list, _, _, _, offset ->
                        requests += list to offset
                        "list-${requests.size}"
                    },
                    setWhitelist = {
                        toggles += it
                        "toggle-${toggles.size}"
                    },
                    ipBan = { ip, banned, _, _ ->
                        ipBans += ip to banned
                        "ip-${ipBans.size}"
                    },
                    add = { name, list, reason, minutes ->
                        adds += listOf(name, list, reason, minutes)
                        "add-${adds.size}"
                    },
                ),
            sendPlayerAction = { uuid, action, value ->
                actions += Triple(uuid, action, value)
                "action-${actions.size}"
            },
            confirm = { title, _, action -> confirms += title to action },
            undo = { message, undo -> undos += message to undo },
            clock = { now },
        )
    private val menu = MenuState()
    private val host = ComposeHost(FakeMeasurer)

    @AfterTest
    fun tearDown() {
        host.dispose()
        players.dispose()
    }

    private fun show(width: Int = 600) {
        host.setContent { WithMenu(menu) { PlayersTabs(players.state, state, width) } }
        host.setBounds(Bounds(0, 0, width, 360))
        frame()
    }

    private fun frame() {
        players.state.poll()
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    private fun all(): List<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out
    }

    private fun texts() = all().filterIsInstance<TextNode>().map { it.text }

    private fun entry(
        name: String,
        self: Boolean = false,
        level: Int? = null,
    ) = ServerListEntry("id-$name", name, level = level, self = self)

    private fun answer(
        entries: List<ServerListEntry>,
        list: String = LIST_WHITELIST,
        total: Int = entries.size,
        revision: String = "a",
        offset: Int = 0,
        on: Boolean = false,
        listed: Boolean = true,
    ) {
        session.list =
            ServerListPacket(
                "server_list",
                "list-${requests.size}",
                list,
                entries,
                total,
                offset,
                revision,
                whitelistOn = on,
                viewerListed = listed,
                viewerName = "Admin",
                viewerIp = "203.0.113.9",
                defaultOpLevel = 3,
            )
        frame()
    }

    private fun open(
        tab: PlayersTab,
        entries: List<ServerListEntry>,
        list: String = LIST_WHITELIST,
        on: Boolean = false,
        listed: Boolean = true,
    ) {
        state.selectTab(tab)
        frame()
        answer(entries, list, on = on, listed = listed)
    }

    private fun result(
        id: String,
        success: Boolean = true,
        message: String = "ok",
    ) {
        session.actionResult = PlayerActionResultPacket("player_action_result", id, "", "x", success, message)
        frame()
    }

    @Test
    fun `the tabs show over the player list and a list tab draws its entries`() {
        show()
        assertTrue(all().filterIsInstance<CanvasNode>().any { it.layoutKey == PlayersTab.entries.map { tab -> tab.label } })
        assertTrue(requests.isEmpty())

        open(PlayersTab.WHITELIST, listOf(entry("Alice"), entry("Bob", self = true)))

        assertEquals(LIST_WHITELIST to 0, requests.single())
        assertTrue("Alice" in texts())
        assertTrue("Bob (you)" in texts())
        assertEquals(1, all().asSequence().switches().size)
        assertTrue(all().filterIsInstance<TextFieldNode>().any { it.key == ServerListFields.SEARCH })
    }

    @Test
    fun `a dialog dims the whole page, the tabs too`() {
        show()

        fun dim() = all().single { it.style.absolute }.bounds

        players.state.openDialog(PlayersDialog.ADD)
        frame()
        assertEquals(host.root.bounds, dim())
        players.state.closeDialog()

        open(PlayersTab.WHITELIST, listOf(entry("Alice")))
        state.openDialog()
        frame()
        assertEquals(host.root.bounds, dim())
    }

    @Test
    fun `an older server says it needs a newer Venus`() {
        session.supported = false
        show(300)
        state.selectTab(PlayersTab.BANS)
        frame()

        assertTrue(requests.isEmpty())
        assertTrue(all().filterIsInstance<TextFieldNode>().isEmpty())
    }

    @Test
    fun `the list is asked for again and an unchanged one is left alone`() {
        open(PlayersTab.WHITELIST, listOf(entry("Alice")))
        val shown = state.entries

        now += ServerListsState.REFRESH_MS
        frame()
        assertEquals(2, requests.size)
        answer(listOf(entry("Alice")))
        assertTrue(shown === state.entries)

        now += ServerListsState.REFRESH_MS
        frame()
        answer(listOf(entry("Alice"), entry("Carol")), revision = "b")
        assertEquals(listOf("Alice", "Carol"), state.entries.map { it.name })
    }

    @Test
    fun `scrolling to the end loads the next page and a change in between starts over`() {
        state.selectTab(PlayersTab.WHITELIST)
        frame()
        answer(listOf(entry("a"), entry("b")), total = 4)
        state.reachedEnd()
        frame()
        assertEquals(LIST_WHITELIST to 2, requests.last())
        answer(listOf(entry("c"), entry("d")), total = 4, offset = 2)
        assertEquals(listOf("a", "b", "c", "d"), state.entries.map { it.name })

        now += ServerListsState.REFRESH_MS
        frame()
        answer(listOf(entry("a"), entry("b")), total = 4, revision = "b")
        assertEquals(LIST_WHITELIST to 2, requests.last())
        answer(listOf(entry("c")), total = 3, revision = "c", offset = 2)
        assertEquals(LIST_WHITELIST to 0, requests.last())
        assertEquals(4, state.entries.size)
    }

    @Test
    fun `removing someone offers undo and removing yourself asks first`() {
        open(PlayersTab.WHITELIST, listOf(entry("Alice"), entry("Admin", self = true)))

        state.remove(listOf(state.entries[0]))
        assertEquals(Triple<String, String, Any?>("id-Alice", "set_whitelisted", false), actions.single())
        result("action-1", message = "Player removed from whitelist.")
        undos.single().second()
        assertEquals(Triple<String, String, Any?>("id-Alice", "set_whitelisted", true), actions.last())

        actions.clear()
        state.remove(listOf(state.entries[1]))
        assertTrue(actions.isEmpty())
        assertEquals("Remove your whitelist entry?", confirms.single().first)
        confirms.single().second()
        assertEquals(1, actions.size)
    }

    @Test
    fun `an operator with another level is asked about and gets no undo`() {
        open(PlayersTab.OPERATORS, listOf(entry("Alice", level = 4), entry("Bob", level = 3)), LIST_OPERATORS)

        state.remove(listOf(state.entries[0]))
        assertEquals("Deop Alice?", confirms.single().first)
        confirms.single().second()
        result("action-1")
        assertTrue(undos.isEmpty())

        state.remove(listOf(state.entries[1]))
        result("action-2")
        assertEquals(1, undos.size)
    }

    @Test
    fun `turning the whitelist on while not on it asks first`() {
        open(PlayersTab.WHITELIST, emptyList(), listed = false)

        state.setWhitelist(true)
        assertTrue(toggles.isEmpty())
        assertEquals("Turn the whitelist on?", confirms.single().first)
        confirms.single().second()
        assertEquals(listOf(true), toggles)
        assertTrue(state.togglePending)
        result("toggle-1")
        assertFalse(state.togglePending)
    }

    @Test
    fun `picked rows are removed together`() {
        open(PlayersTab.WHITELIST, listOf(entry("Alice"), entry("Bob"), entry("Carol")))
        state.pick(state.entries[0], dev.ilgax.venus.client.ui.compose.runtime.Keys.MOD_CONTROL)
        state.pick(state.entries[1], dev.ilgax.venus.client.ui.compose.runtime.Keys.MOD_CONTROL)

        state.remove(state.pickedEntries())

        assertEquals(listOf("id-Alice", "id-Bob"), actions.map { it.first })
        assertTrue(state.picked.isEmpty)
        undos.single().second()
        assertEquals(4, actions.size)
    }

    @Test
    fun `the add dialog checks what is typed and asks before banning yourself`() {
        open(PlayersTab.BANS, emptyList(), "bans")
        state.openDialog()
        state.updateTarget("not a name")
        state.submitDialog()
        assertTrue(adds.isEmpty())
        assertEquals("That isn't a valid player name.", state.dialogError)

        state.updateTarget("admin")
        state.chooseDuration(1)
        state.submitDialog()
        assertTrue(adds.isEmpty())
        assertEquals("Ban yourself?", confirms.single().first)
        confirms.single().second()
        assertEquals(listOf<Any?>("admin", "ban", null, 60L), adds.single())
        result("add-1")
        assertFalse(state.dialogOpen)

        state.selectBanKind(1)
        frame()
        state.openDialog()
        state.updateTarget("10.0.0.300")
        state.submitDialog()
        assertTrue(ipBans.isEmpty())
        state.updateTarget("10.0.0.3")
        state.submitDialog()
        assertEquals("10.0.0.3" to true, ipBans.single())
    }
}
