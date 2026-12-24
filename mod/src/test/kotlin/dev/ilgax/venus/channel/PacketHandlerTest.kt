package dev.ilgax.venus.channel

import dev.ilgax.venus.protocol.AddonInfoGetPacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.CmdResponsePacket
import dev.ilgax.venus.protocol.ConsoleLogPacket
import dev.ilgax.venus.protocol.ErrorPacket
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventBlocksGetPacket
import dev.ilgax.venus.protocol.EventBlocksPacket
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerDetailPacket
import dev.ilgax.venus.protocol.PlayerListGetPacket
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.protocol.ReadyPacket
import dev.ilgax.venus.protocol.RequestErrorPacket
import dev.ilgax.venus.protocol.StatSubscribePacket
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.state.AddonState
import dev.ilgax.venus.state.EventState
import dev.ilgax.venus.state.SessionState
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PacketHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }

    @AfterTest
    fun resetState() {
        SessionState.reset()
    }

    @Test
    fun `own blocks arrive in pages, asked for one after another`() {
        val sent = mutableListOf<String>()
        val handler = PacketHandler(json, sent::add) {}
        SessionState.markActive()
        EventState.beginBlocks("b1")
        val page = EventBlocksPacket("event_blocks", "b1", 0, 2, listOf(EventBlockDef("a", "A")), 1)

        handler.handleData(json.encodeToString(EventBlocksPacket.serializer(), page))

        val next = json.decodeFromString(EventBlocksGetPacket.serializer(), sent.single())
        assertEquals(EventBlocksGetPacket("event_blocks_get", "b1", 1), next)
        EventState.reset()
    }

    @Test
    fun `ready activates session and sends shared subscription packet`() {
        val sent = mutableListOf<String>()
        var successToasts = 0
        val handler = PacketHandler(json, sent::add, {}, { successToasts++ })
        SessionState.markExpectingReady()

        handler.handleReady(json.encodeToString(ReadyPacket.serializer(), ReadyPacket("ready")))

        assertTrue(SessionState.sessionActive)
        assertEquals(1, successToasts)
        assertEquals(2, sent.size)
        val subscription = json.decodeFromString(StatSubscribePacket.serializer(), sent.first())
        assertEquals("stat_subscribe", subscription.type)
        assertEquals(1, subscription.intervalSeconds)
        assertEquals(listOf("tps", "ram", "mspt", "uptime", "players", "server", "cpu"), subscription.stats)
    }

    @Test
    fun `ready asks whether the server runs plugins or mods before any page is opened`() {
        val sent = mutableListOf<String>()
        val handler = PacketHandler(json, sent::add) {}
        SessionState.markExpectingReady()
        handler.handleReady(json.encodeToString(ReadyPacket.serializer(), ReadyPacket("ready")))
        val asked = json.decodeFromString(AddonInfoGetPacket.serializer(), sent.last())
        assertEquals("addon_info_get", asked.type)

        val info = AddonInfoPacket("addon_info", asked.requestId, "mod", listOf("fabric"), "1.21.1", true)
        handler.handleData(json.encodeToString(AddonInfoPacket.serializer(), info))

        assertEquals("mod", AddonState.info?.kind)
        AddonState.reset()
    }

    @Test
    fun `data packets update stats and command response history`() {
        val handler = PacketHandler(json, {}) {}
        SessionState.markActive()
        val stats =
            StatsPacket(
                type = "stats",
                tps = 19.9,
                mspt = 23.4,
                uptime = 30,
                cpuLoad = 12.3,
                onlinePlayers = 10,
                maxPlayers = 20,
                serverName = "Paper",
                minecraftVersion = "1.21.1",
            )
        val response = CmdResponsePacket(type = "cmd_response", command = "say hi", lines = listOf("hi"))
        val consoleLog = ConsoleLogPacket(type = "console_log", lines = listOf("[INFO]: started"))

        handler.handleData(json.encodeToString(StatsPacket.serializer(), stats))
        handler.handleData(json.encodeToString(ConsoleLogPacket.serializer(), consoleLog))
        handler.handleData(json.encodeToString(CmdResponsePacket.serializer(), response))

        assertEquals(stats, SessionState.latestStats)
        assertEquals(listOf("[INFO]: started", "> say hi", "hi"), SessionState.consoleLines)
    }

    @Test
    fun `player list and detail packets update player state`() {
        val handler = PacketHandler(json, {}) {}
        SessionState.markActive()
        val playerList =
            PlayerListPacket(
                type = "player_list",
                requestId = "list-request",
                onlineCount = 1,
                maxPlayers = 20,
                onlinePlayers =
                    listOf(
                        PlayerSummaryPacket(
                            uuid = "1",
                            name = "Alice",
                            displayName = "Alice",
                            online = true,
                            operator = false,
                            whitelisted = true,
                            blocked = false,
                        ),
                    ),
                whitelistedPlayers = emptyList(),
                blockedPlayers = emptyList(),
            )
        val playerDetail =
            PlayerDetailPacket(
                type = "player_detail",
                player =
                    PlayerDetail(
                        uuid = "1",
                        name = "Alice",
                        displayName = "Alice",
                        online = true,
                        operator = false,
                        whitelisted = true,
                        blocked = false,
                        gameMode = "survival",
                    ),
            )

        SessionState.beginPlayerListRequest("list-request")
        handler.handleData(json.encodeToString(PlayerListPacket.serializer(), playerList))
        handler.handleData(json.encodeToString(PlayerDetailPacket.serializer(), playerDetail))
        handler.handleData(
            json.encodeToString(
                PlayerActionResultPacket(
                    type = "player_action_result",
                    requestId = "req-1",
                    uuid = "1",
                    action = "heal",
                    success = true,
                    message = "Player healed.",
                ),
            ),
        )

        assertEquals(playerList, SessionState.latestPlayerList)
        assertEquals(playerDetail.player, SessionState.latestPlayerDetail)
        assertEquals("heal", SessionState.latestPlayerActionResult?.action)
    }

    @Test
    fun `V36 player list handler requests the next cursor and merges the response`() {
        val sent = mutableListOf<String>()
        val handler = PacketHandler(json, sent::add)
        val first = PlayerSummaryPacket("1", "One", "One", true, false, false, false)
        val second = PlayerSummaryPacket("2", "Two", "Two", true, false, false, false)
        SessionState.markActive()
        SessionState.beginPlayerListRequest("list-request")

        handler.handleData(
            json.encodeToString(
                PlayerListPacket("player_list", "list-request", 2, 20, listOf(first), emptyList(), emptyList(), null, "next"),
            ),
        )
        val continuation = json.decodeFromString<PlayerListGetPacket>(sent.single())
        handler.handleData(
            json.encodeToString(
                PlayerListPacket("player_list", "list-request", 2, 20, listOf(second), emptyList(), emptyList(), "next"),
            ),
        )

        assertEquals("list-request", continuation.requestId)
        assertEquals("next", continuation.cursor)
        assertEquals(listOf("1", "2"), SessionState.latestPlayerList?.onlinePlayers?.map { it.uuid })
    }

    @Test
    fun `invalid and unexpected ready packets do not activate session or subscribe`() {
        val sent = mutableListOf<String>()
        var successToasts = 0
        val handler = PacketHandler(json, sent::add, {}, { successToasts++ })
        SessionState.markExpectingReady()

        handler.handleReady("""{"type":"stats"}""")
        handler.handleReady("""{"type":""")

        assertFalse(SessionState.sessionActive)
        assertTrue(sent.isEmpty())
        assertEquals(0, successToasts)
    }

    @Test
    fun `ready is ignored when not expecting handshake completion`() {
        val sent = mutableListOf<String>()
        var successToasts = 0
        val handler = PacketHandler(json, sent::add, {}, { successToasts++ })

        handler.handleReady(json.encodeToString(ReadyPacket.serializer(), ReadyPacket("ready")))

        assertFalse(SessionState.sessionActive)
        assertTrue(sent.isEmpty())
        assertEquals(0, successToasts)
    }

    @Test
    fun `invalid and unknown data packets do not mutate state`() {
        val handler = PacketHandler(json, {}) {}
        val stats = StatsPacket(type = "stats", tps = 20.0)
        val response = CmdResponsePacket(type = "cmd_response", command = "say hi", lines = listOf("hi"))
        SessionState.updateStats(stats)
        SessionState.addCommandResponse(response)
        SessionState.markActive()

        handler.handleData("""{"type":"unknown","value":1}""")
        handler.handleData("""{"type":""")
        handler.handleData("""{"type":"stats","tps":"bad"}""")
        handler.handleData("""{"type":"cmd_response","command":"say hi"}""")

        assertEquals(stats, SessionState.latestStats)
        assertEquals(listOf("> say hi", "hi"), SessionState.consoleLines)
    }

    @Test
    fun `error packet shows auth failure toast without activating session`() {
        val failures = mutableListOf<String>()
        val handler = PacketHandler(json, {}, {}, {}, failures::add)

        handler.handleError(json.encodeToString(ErrorPacket.serializer(), ErrorPacket("error", "auth_denied")))

        assertEquals(listOf("Server denied access."), failures)
        assertFalse(SessionState.sessionActive)
    }

    @Test
    fun `file roots packet updates file state`() {
        val handler = PacketHandler(json, {}) {}
        SessionState.markActive()
        val roots = FileRootsPacket("file_roots", "request", listOf(FileRootPacket("config", "Config", true)))

        handler.handleData(json.encodeToString(FileRootsPacket.serializer(), roots))

        assertEquals(roots, SessionState.latestFileRoots)
    }

    @Test
    fun `auth error clears expecting ready state`() {
        val sent = mutableListOf<String>()
        val handler = PacketHandler(json, sent::add, {}, {}, {})
        SessionState.markExpectingReady()

        handler.handleError(json.encodeToString(ErrorPacket.serializer(), ErrorPacket("error", "auth_denied")))
        handler.handleReady(json.encodeToString(ReadyPacket.serializer(), ReadyPacket("ready")))

        assertFalse(SessionState.sessionActive)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `invalid error packet does not show auth failure toast`() {
        val failures = mutableListOf<String>()
        val handler = PacketHandler(json, {}, {}, {}, failures::add)

        handler.handleError("""{"type":"ready"}""")
        handler.handleError("""{"type":"""")

        assertTrue(failures.isEmpty())
    }

    @Test
    fun `unknown data packet does not create session state`() {
        val handler = PacketHandler(json, {}) {}

        handler.handleData("""{"type":"unknown"}""")

        assertFalse(SessionState.sessionActive)
        assertNull(SessionState.latestStats)
        assertTrue(SessionState.consoleLines.isEmpty())
    }

    @Test
    fun `data packets before active session do not mutate state`() {
        val handler = PacketHandler(json, {}) {}

        handler.handleData(json.encodeToString(StatsPacket.serializer(), StatsPacket(type = "stats", tps = 20.0)))

        assertNull(SessionState.latestStats)
        assertTrue(SessionState.consoleLines.isEmpty())
    }

    @Test
    fun `malformed routed packet types are logged without state mutation`() {
        val logs = mutableListOf<String>()
        val handler = PacketHandler(json, {}, logs::add)
        SessionState.markActive()

        listOf(
            "console_log",
            "player_action_result",
            "player_list",
            "player_detail",
            "file_roots",
            "file_list",
            "file_action_result",
            "file_transfer_ready",
        ).forEach { type -> handler.handleData("""{"type":"$type"}""") }

        listOf(
            "invalid console_log packet",
            "invalid player_action_result packet",
            "invalid player_list packet",
            "invalid player_detail packet",
            "invalid file_roots packet",
            "invalid file_list packet",
            "invalid file_action_result packet",
            "invalid file_transfer_ready packet",
        ).forEach { expected -> assertTrue(logs.any { expected in it }) }
        assertNull(SessionState.latestPlayerDetail)
        assertNull(SessionState.latestFileRoots)
    }

    @Test
    fun `known and generic auth errors map to user messages`() {
        val failures = mutableListOf<String>()
        val handler = PacketHandler(json, {}, {}, {}, failures::add)

        listOf("auth_timeout", "auth_max_users", "auth_invalid_response", "auth_revoked", "custom_error").forEach { reason ->
            handler.handleError(json.encodeToString(ErrorPacket.serializer(), ErrorPacket("error", reason)))
        }

        assertEquals(
            listOf(
                "Server approval timed out.",
                "This server has no room for another Venus key (max_users). Ask an admin to revoke one or raise the limit.",
                "Server rejected auth response.",
                "Your access was revoked on the server.",
                "Custom error",
            ),
            failures,
        )
    }

    @Test
    fun `request errors release whatever is waiting on the request`() {
        val handler = PacketHandler(json, {}) {}
        SessionState.markActive()

        fun sendError(
            type: String,
            id: String?,
            reason: String = "server_error",
        ) = handler.handleData(
            json.encodeToString(RequestErrorPacket.serializer(), RequestErrorPacket("request_error", type, id, reason, "Nope.")),
        )

        SessionState.beginPlayerListRequest("list")
        sendError("player_list_get", "list", "stale_cursor")
        assertEquals("Nope.", SessionState.playerListError)

        sendError("player_detail_get", null, "not_found")
        assertEquals("Nope.", SessionState.playerDetailError)

        sendError("player_action", "action")
        assertEquals("action", SessionState.latestPlayerActionResult?.requestId)
        assertFalse(SessionState.latestPlayerActionResult!!.success)

        sendError("file_list_get", "files", "invalid_request")
        assertEquals("files", SessionState.latestFileActionResult?.requestId)
        assertEquals("invalid_request", SessionState.latestFileActionResult?.code)

        sendError("console_cmd", null)
        assertTrue(SessionState.consoleLines.last().contains("Nope."))
    }

    @Test
    fun `a refusal is kept for the panel until a session starts`() {
        val handler = PacketHandler(json = Json { ignoreUnknownKeys = true }, sendCommand = {}, log = {})

        handler.handleError("""{"type":"error","reason":"auth_max_users"}""")
        assertEquals("This server's key list is full. Ask a server admin.", SessionState.signInError)

        SessionState.markActive()
        assertNull(SessionState.signInError)
        SessionState.reset()
    }
}
