package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ConsoleCmdPacket
import dev.ilgax.venus.protocol.ConsoleLogSubscribePacket
import dev.ilgax.venus.protocol.PlayerActionPacket
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendPacketRouterTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "TestPlayer")

    @AfterTest
    fun teardown() {
        unmockkAll()
    }

    @Test
    fun `known command packet types map to backend handlers`() {
        assertEquals(BackendCommandRoute.CONSOLE_CMD, BackendCommandRoute.fromPacketType("console_cmd"))
        assertEquals(BackendCommandRoute.LOG_SUBSCRIBE, BackendCommandRoute.fromPacketType("log_subscribe"))
        assertEquals(BackendCommandRoute.STAT_SUBSCRIBE, BackendCommandRoute.fromPacketType("stat_subscribe"))
        assertEquals(BackendCommandRoute.STAT_GET, BackendCommandRoute.fromPacketType("stat_get"))
        assertEquals(BackendCommandRoute.PLAYER_LIST_GET, BackendCommandRoute.fromPacketType("player_list_get"))
        assertEquals(BackendCommandRoute.PLAYER_DETAIL_GET, BackendCommandRoute.fromPacketType("player_detail_get"))
        assertEquals(BackendCommandRoute.PLAYER_ACTION, BackendCommandRoute.fromPacketType("player_action"))
        assertEquals(BackendCommandRoute.FILE_ROOTS_GET, BackendCommandRoute.fromPacketType("file_roots_get"))
        assertEquals(BackendCommandRoute.FILE_LIST_GET, BackendCommandRoute.fromPacketType("file_list_get"))
        assertEquals(BackendCommandRoute.FILE_ACTION, BackendCommandRoute.fromPacketType("file_action"))
        assertEquals(BackendCommandRoute.FILE_UPLOAD_START, BackendCommandRoute.fromPacketType("file_upload_start"))
        assertEquals(BackendCommandRoute.FILE_DOWNLOAD_START, BackendCommandRoute.fromPacketType("file_download_start"))
    }

    @Test
    fun `unknown command packet type has no backend route`() {
        assertNull(BackendCommandRoute.fromPacketType("file_get"))
    }

    @Test
    fun `handleCommand ignores packet without active session`() {
        val router = createRouter(activeSession = false)

        router.handleCommand(player, """{"type":"console_cmd"}""")

        verify(exactly = 0) { router.console.handle(any(), any()) }
    }

    @Test
    fun `handleCommand routes console command`() {
        val router = createRouter(activeSession = true)
        router.handleCommand(player, """{"type":"console_cmd","command":"list"}""")

        verify { router.console.handle(player, ConsoleCmdPacket("console_cmd", "list")) }
    }

    @Test
    fun `handleCommand routes log subscription`() {
        val router = createRouter(activeSession = true)
        router.handleCommand(player, """{"type":"log_subscribe"}""")

        verify { router.log.handleSubscribe(player, ConsoleLogSubscribePacket("log_subscribe")) }
    }

    @Test
    fun `handleCommand routes player action`() {
        val router = createRouter(activeSession = true)
        router.handleCommand(player, """{"type":"player_action","request_id":"r","uuid":"u","action":"heal"}""")

        verify { router.players.handleAction(player, PlayerActionPacket("player_action", "r", "u", "heal")) }
    }

    @Test
    fun `malformed packet of a known type is answered without reaching the handler`() {
        val router = createRouter(activeSession = true)

        router.handleCommand(player, """{"type":"player_action","request_id":"r"}""")

        verify(exactly = 0) { router.players.handleAction(any(), any()) }
        verify {
            router.platform.sendData(
                player,
                match { it.contains("request_error") && it.contains("invalid_request") && it.contains("\"request_id\":\"r\"") },
            )
        }
    }

    @Test
    fun `handleCommand ignores valid json with invalid type shape`() {
        val router = createRouter(activeSession = true)
        val data = """{"type":{}}"""

        router.handleCommand(player, data)

        verify(exactly = 0) { router.console.handle(any(), any()) }
        verify(exactly = 0) { router.log.handleSubscribe(any(), any()) }
        verify(exactly = 0) { router.players.handleAction(any(), any()) }
    }

    @Test
    fun `inactive session blocks all seven routes`() {
        val router = createRouter(activeSession = false)

        router.handleCommand(player, """{"type":"console_cmd"}""")
        router.handleCommand(player, """{"type":"log_subscribe"}""")
        router.handleCommand(player, """{"type":"stat_subscribe"}""")
        router.handleCommand(player, """{"type":"stat_get"}""")
        router.handleCommand(player, """{"type":"player_list_get"}""")
        router.handleCommand(player, """{"type":"player_detail_get"}""")
        router.handleCommand(player, """{"type":"player_action"}""")

        verify(exactly = 0) { router.console.handle(any(), any()) }
        verify(exactly = 0) { router.log.handleSubscribe(any(), any()) }
        verify(exactly = 0) { router.stats.handleSubscribe(any(), any()) }
        verify(exactly = 0) { router.stats.handleGet(any(), any()) }
        verify(exactly = 0) { router.players.handleListGet(any(), any()) }
        verify(exactly = 0) { router.players.handleDetailGet(any(), any()) }
        verify(exactly = 0) { router.players.handleAction(any(), any()) }
    }

    @Test
    fun `handleCommand handles deeply nested JSON without crashing`() {
        val router = createRouter(activeSession = true)
        val deeplyNested = """{"type":""" + "{\"a:".repeat(500) + "1" + "}".repeat(500) + "}"

        router.handleCommand(player, deeplyNested)

        verify(exactly = 0) { router.console.handle(any(), any()) }
    }

    @Test
    fun `handleCommand handles missing type field`() {
        val router = createRouter(activeSession = true)

        router.handleCommand(player, """{"data":"value"}""")

        verify(exactly = 0) { router.console.handle(any(), any()) }
    }

    @Test
    fun `handleCommand handles non-object JSON`() {
        val router = createRouter(activeSession = true)

        router.handleCommand(player, """"just a string"""")

        verify(exactly = 0) { router.console.handle(any(), any()) }
    }

    @Test
    fun `handleCommand handles unknown packet type gracefully`() {
        val router = createRouter(activeSession = true)

        router.handleCommand(player, """{"type":"file_get"}""")

        verify(exactly = 0) { router.console.handle(any(), any()) }
        verify { router.platform.sendData(player, match { it.contains("request_error") && it.contains("unsupported") }) }
    }

    @Test
    fun `handleCommand answers a handler failure with a server error`() {
        val router = createRouter(activeSession = true)
        val failure = IllegalStateException("boom")
        val logged = mutableListOf<Pair<String, Throwable>>()
        every { router.platform.logger } returns
            object : BackendLogger {
                override fun info(message: String) = Unit

                override fun warning(message: String) = Unit

                override fun warning(
                    message: String,
                    error: Throwable,
                ) {
                    logged += message to error
                }
            }
        every { router.console.handle(any(), any()) } throws failure

        router.handleCommand(player, """{"type":"console_cmd","command":"list","request_id":"r1"}""")

        assertEquals(failure, logged.single().second)
        assertTrue(logged.single().first.contains("console_cmd"))
        verify {
            router.platform.sendData(
                player,
                match { it.contains("request_error") && it.contains("server_error") && it.contains("\"request_id\":\"r1\"") },
            )
        }
    }

    private fun createRouter(activeSession: Boolean): RouterFixture {
        val platform = mockk<BackendPlatform>(relaxed = true)
        val logger = mockk<BackendLogger>(relaxed = true)
        every { platform.logger } returns logger
        val console = mockk<BackendConsoleHandler>(relaxed = true)
        val stats = mockk<BackendStatsHandler>(relaxed = true)
        val log = mockk<BackendLogHandler>(relaxed = true)
        val players = mockk<BackendPlayersHandler>(relaxed = true)
        val sessionManager = mockk<SessionManager>(relaxed = true)
        every { sessionManager.isActive(player.uuid) } returns activeSession
        return RouterFixture(
            platform = platform,
            console = console,
            stats = stats,
            log = log,
            players = players,
            router = BackendPacketRouter(platform, json, console, stats, log, players, mockk(relaxed = true), sessionManager),
        )
    }

    private data class RouterFixture(
        val platform: BackendPlatform,
        val console: BackendConsoleHandler,
        val stats: BackendStatsHandler,
        val log: BackendLogHandler,
        val players: BackendPlayersHandler,
        val router: BackendPacketRouter,
    ) {
        fun handleCommand(
            player: BackendPlayer,
            data: String,
        ) = router.handleCommand(player, data)
    }
}
