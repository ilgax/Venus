package dev.ilgax.venus.client.ui.page.players

import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayersModelTest {
    private fun summary(
        uuid: String,
        name: String,
        online: Boolean = false,
        operator: Boolean = false,
        whitelisted: Boolean = false,
        blocked: Boolean = false,
    ) = PlayerSummaryPacket(uuid, name, name, online, operator, whitelisted, blocked)

    private fun list(): PlayerListPacket =
        PlayerListPacket(
            type = "player_list",
            requestId = "r",
            onlineCount = 1,
            maxPlayers = 20,
            onlinePlayers = listOf(summary("u1", "Alice", online = true)),
            whitelistedPlayers = listOf(summary("u1", "Alice", online = true), summary("u2", "Bob", whitelisted = true)),
            blockedPlayers = listOf(summary("u5", "Eve", blocked = true)),
            knownPlayers = listOf(summary("u3", "Carol"), summary("u4", "Dave", operator = true)),
        )

    private fun detail(
        online: Boolean = false,
        blocked: Boolean = false,
        operator: Boolean = false,
        whitelisted: Boolean = false,
    ) = PlayerDetail("u1", "Alice", "Alice", online, operator, whitelisted, blocked)

    @Test
    fun `players are merged once and filtered`() {
        val l = list()
        assertEquals(listOf("u1", "u2", "u5", "u3", "u4"), PlayersModel.allPlayers(l).map { it.uuid })
        assertEquals(listOf("u1"), PlayersModel.visiblePlayers(l, PlayerFilter.ONLINE, "").map { it.uuid })
        assertEquals(listOf("u2", "u5", "u3", "u4"), PlayersModel.visiblePlayers(l, PlayerFilter.OFFLINE, "").map { it.uuid })
        assertEquals(listOf("u2"), PlayersModel.visiblePlayers(l, PlayerFilter.WHITELIST, "").map { it.uuid })
        assertEquals(listOf("u4"), PlayersModel.visiblePlayers(l, PlayerFilter.OPERATORS, "").map { it.uuid })
        assertEquals(listOf("u5"), PlayersModel.visiblePlayers(l, PlayerFilter.BANNED, "").map { it.uuid })
        assertEquals(emptyList(), PlayersModel.visiblePlayers(null, PlayerFilter.ALL, ""))
    }

    @Test
    fun `search ignores case and surrounding spaces`() {
        assertEquals(listOf("u3"), PlayersModel.visiblePlayers(list(), PlayerFilter.ALL, "  CAR ").map { it.uuid })
        assertEquals(emptyList(), PlayersModel.visiblePlayers(list(), PlayerFilter.ONLINE, "bob"))
    }

    @Test
    fun `history filters need history`() {
        assertEquals(listOf("All", "Online", "Offline", "Banned"), PlayersModel.filters(false).map { it.label })
        assertEquals(6, PlayersModel.filters(true).size)
    }

    @Test
    fun `empty text explains why`() {
        val some = PlayersModel.allPlayers(list())
        assertNull(PlayersModel.emptyListText(some, null, ""))
        assertEquals("No players here yet", PlayersModel.emptyListText(emptyList(), null, " "))
        assertEquals("No players match \"zed\"", PlayersModel.emptyListText(emptyList(), null, "zed"))
        assertEquals("Offline", PlayersModel.emptyListText(emptyList(), "Offline", "zed"))
    }

    @Test
    fun `summary is found in any list`() {
        assertEquals("Eve", PlayersModel.findSummary(list(), "u5")?.name)
        assertEquals("Dave", PlayersModel.findSummary(list(), "u4")?.name)
        assertNull(PlayersModel.findSummary(list(), "nope"))
        assertNull(PlayersModel.findSummary(null, "u1"))
    }

    @Test
    fun `offline profile has basic tiles and history tiles only with history`() {
        val d = detail(blocked = true).copy(gameMode = "survival")
        val basic = PlayersModel.detailTiles(d, historySupported = false, now = 0)
        assertEquals(listOf("Game Mode", "Whitelisted", "Banned"), basic.map { it.label })
        assertEquals("Survival", basic[0].value)

        val now = 10_000_000_000L
        val rich =
            d.copy(
                firstSeen = now - 3 * 86_400_000L,
                lastSeen = now - 2 * 3_600_000L,
                playtimeSeconds = 12 * 3600L + 40 * 60,
                pastNames = listOf("Al", "Ally"),
                banReason = null,
                banSource = "Console",
                banCreated = now - 60_000L * 5,
                banExpires = now + 2 * 3_600_000L + 1000,
            )
        val tiles = PlayersModel.detailTiles(rich, historySupported = true, now = now).associate { it.label to it.value }
        assertEquals("No", tiles["Operator"])
        assertEquals("3 days ago", tiles["First Seen"])
        assertEquals("2 hours ago", tiles["Last Seen"])
        assertEquals("12h 40m", tiles["Playtime"])
        assertEquals("Al, Ally", tiles["Past Names"])
        assertEquals("None given", tiles["Ban Reason"])
        assertEquals("Console", tiles["Banned By"])
        assertEquals("in 2 hours", tiles["Ban Expires"])
    }

    @Test
    fun `online profile has meters and position`() {
        val d =
            detail(online = true).copy(
                health = 10.0,
                maxHealth = 20.0,
                foodLevel = 5,
                level = 3,
                world = "nether",
                x = 1.9,
                y = 64.0,
                z = -2.5,
                firstSeen = 1L,
            )
        val tiles = PlayersModel.detailTiles(d, historySupported = true, now = 100_000L)
        val byLabel = tiles.associateBy { it.label }
        assertEquals("10.0 / 20.0", byLabel.getValue("Health").value)
        assertEquals(0.5f, byLabel.getValue("Health").meter)
        assertEquals(TileMeter.HEALTH, byLabel.getValue("Health").meterKind)
        assertEquals(0.25f, byLabel.getValue("Food").meter)
        assertEquals(TileMeter.FOOD, byLabel.getValue("Food").meterKind)
        assertEquals("1, 64, -2", byLabel.getValue("Position").value)
        assertEquals("Now", byLabel.getValue("Last Seen").value)
        assertNull(byLabel.getValue("Game Mode").meter)
    }

    @Test
    fun `actions depend on state and history`() {
        assertEquals(listOf("set_whitelisted", "set_blocked"), PlayersModel.availableActions(detail(), false).map { it.id })
        val online = PlayersModel.availableActions(detail(online = true, operator = true, blocked = true, whitelisted = true), true)
        assertEquals(
            listOf("heal", "feed", "teleport_admin_to_player", "kick", "set_whitelisted", "set_operator", "set_blocked"),
            online.map { it.id },
        )
        assertEquals(listOf("Heal", "Feed", "Teleport", "Kick", "Unwhitelist", "Deop", "Unban"), online.map { it.label })
        assertTrue(online.single { it.id == "kick" }.danger)
        assertFalse(online.single { it.id == "heal" }.danger)
    }

    @Test
    fun `toggle actions flip the current state`() {
        val d = detail(whitelisted = true, operator = false, blocked = false)
        assertEquals(false, PlayersModel.actionValue("set_whitelisted", d))
        assertEquals(true, PlayersModel.actionValue("set_operator", d))
        assertEquals(true, PlayersModel.actionValue("set_blocked", d))
        assertNull(PlayersModel.actionValue("heal", d))
    }

    @Test
    fun `routes ask first for bans and kicks`() {
        assertEquals(ActionRoute.BAN_DIALOG, PlayersModel.route("set_blocked", true, historySupported = true))
        assertEquals(ActionRoute.CONFIRM_BAN, PlayersModel.route("set_blocked", true, historySupported = false))
        assertEquals(ActionRoute.SEND, PlayersModel.route("set_blocked", false, historySupported = true))
        assertEquals(ActionRoute.CONFIRM_KICK, PlayersModel.route("kick", null, historySupported = true))
        assertEquals(ActionRoute.SEND, PlayersModel.route("heal", null, historySupported = true))
    }

    @Test
    fun `add check validates names and keeps the reason for bans only`() {
        assertEquals("Enter a player name.", assertIs<AddCheck.Invalid>(PlayersModel.checkAdd("  ", 0, "")).message)
        assertEquals("That isn't a valid player name.", assertIs<AddCheck.Invalid>(PlayersModel.checkAdd("bad name!", 0, "")).message)
        assertIs<AddCheck.Invalid>(PlayersModel.checkAdd("x".repeat(33), 0, ""))
        assertEquals(AddCheck.Ready("Steve_1", "whitelist", null), PlayersModel.checkAdd(" Steve_1 ", 0, "ignored"))
        assertEquals(AddCheck.Ready("Steve", "ban", "grief"), PlayersModel.checkAdd("Steve", 1, " grief "))
        assertEquals(AddCheck.Ready("Steve", "ban", null), PlayersModel.checkAdd("Steve", 1, "  "))
        assertEquals(AddCheck.Ready("Steve", "operator", null), PlayersModel.checkAdd("Steve", 2, "x"))
    }

    @Test
    fun `reason shows for ban dialog and the ban list`() {
        assertTrue(PlayersModel.showsReason(true, 0))
        assertTrue(PlayersModel.showsReason(false, 1))
        assertFalse(PlayersModel.showsReason(false, 0))
    }

    @Test
    fun `ban value carries reason and length`() {
        val plain = PlayersModel.banValue("", 0)
        assertEquals(JsonPrimitive(true), plain["banned"])
        assertNull(plain["reason"])
        assertNull(plain["duration_minutes"])
        val full = PlayersModel.banValue(" griefing ", 3)
        assertEquals(JsonPrimitive("griefing"), full["reason"])
        assertEquals(JsonPrimitive(10_080L), full["duration_minutes"])
    }

    @Test
    fun `notice lasts five seconds`() {
        val notice = PlayersNotice()
        assertNull(notice.current(0))
        notice.show("Steve whitelisted.", now = 1_000)
        assertEquals("Steve whitelisted.", notice.current(1_000 + PlayersModel.NOTICE_MS - 1))
        assertNull(notice.current(1_000 + PlayersModel.NOTICE_MS))
    }
}
