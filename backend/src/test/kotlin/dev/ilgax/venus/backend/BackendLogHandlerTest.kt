package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ConsoleLogPacket
import dev.ilgax.venus.protocol.ConsoleLogSubscribePacket
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackendLogHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `subscribed active player receives queued lines`() {
        val fixture = fixture()
        fixture.subscribe(fixture.first)
        fixture.handler.queueFormattedLine("line one")
        fixture.handler.queueFormattedLine("line two")

        fixture.handler.flush()

        assertEquals(listOf("line one", "line two"), fixture.packetsFor(fixture.first).single().lines)
    }

    @Test
    fun `suppressed marker hides one line only from its owner`() {
        val fixture = fixture(twoPlayers = true)
        fixture.subscribe(fixture.first)
        fixture.subscribe(fixture.second)
        fixture.handler.suppressNextFor(fixture.first.uuid, "venus-marker")
        fixture.handler.queueFormattedLine("command venus-marker")

        fixture.handler.flush()

        assertTrue(fixture.packetsFor(fixture.first).isEmpty())
        assertEquals(listOf("command venus-marker"), fixture.packetsFor(fixture.second).single().lines)
    }

    @Test
    fun `inactive subscriber is removed during flush`() {
        val fixture = fixture(active = false)
        fixture.subscribe(fixture.first)
        fixture.handler.queueFormattedLine("first")
        fixture.handler.flush()
        every { fixture.sessions.isActive(fixture.first.uuid) } returns true
        fixture.handler.queueFormattedLine("second")

        fixture.handler.flush()

        assertTrue(fixture.packetsFor(fixture.first).isEmpty())
    }

    @Test
    fun `queue keeps latest thousand lines and flushes fifty at a time`() {
        val fixture = fixture()
        fixture.subscribe(fixture.first)
        repeat(1005) { fixture.handler.queueFormattedLine("line-$it") }

        fixture.handler.flush()

        val lines = fixture.packetsFor(fixture.first).single().lines
        assertEquals(50, lines.size)
        assertEquals("[Venus] 5 console lines were skipped because they came in too fast.", lines.first())
        assertEquals("line-5", lines[1])
        assertEquals("line-53", lines.last())
    }

    @Test
    fun `skipped lines are reported once`() {
        val fixture = fixture()
        fixture.subscribe(fixture.first)
        repeat(1002) { fixture.handler.queueFormattedLine("line-$it") }

        repeat(2) { fixture.handler.flush() }

        val lines = fixture.packetsFor(fixture.first).flatMap { it.lines }
        assertEquals(1, lines.count { it.contains("were skipped") })
    }

    @Test
    fun `long lines are split across packets that fit the size limit`() {
        val fixture = fixture()
        fixture.subscribe(fixture.first)
        repeat(20) { fixture.handler.queueFormattedLine("$it-" + "x".repeat(2_000)) }
        fixture.handler.queueFormattedLine("y".repeat(100_000))

        repeat(5) { fixture.handler.flush() }

        val packets = fixture.sent.filter { it.first == fixture.first.uuid }.map { it.second }
        assertTrue(packets.size > 1)
        assertTrue(packets.all { it.toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE })
        val lines = fixture.packetsFor(fixture.first).flatMap { it.lines }
        assertEquals(21, lines.size)
        assertEquals((0 until 20).map { "$it-" + "x".repeat(2_000) }, lines.take(20))
        assertTrue(lines.last().length < 100_000)
    }

    @Test
    fun `multi-line messages become separate lines with the prefix on the first`() {
        val fixture = fixture()

        val lines = fixture.handler.formatLines("Server", "hello\nC:\\Users\tworld\u001B[0m\n", instant = Instant.EPOCH)

        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("[Server] hello"))
        assertEquals("C:\\Users    world", lines[1])
        assertTrue(lines.none { line -> line.any { it.code < 0x20 } })
    }

    @Test
    fun `stack traces follow the message`() {
        val fixture = fixture()

        val lines = fixture.handler.formatLines("Server", "Could not pass event", IllegalStateException("boom"), Instant.EPOCH)

        assertTrue(lines[0].endsWith("Could not pass event"))
        assertEquals("java.lang.IllegalStateException: boom", lines[1])
        assertTrue(lines[2].startsWith("    at "))
    }

    @Test
    fun `very long events are capped`() {
        val fixture = fixture()

        val lines = fixture.handler.formatLines("Server", (1..500).joinToString("\n"), instant = Instant.EPOCH)

        assertEquals(201, lines.size)
        assertEquals("... 300 more lines", lines.last())
    }

    private fun fixture(
        active: Boolean = true,
        twoPlayers: Boolean = false,
    ): LogFixture {
        val platform = mockk<BackendPlatform>(relaxed = true)
        val sessions = mockk<SessionManager>(relaxed = true)
        val first = BackendPlayer(UUID.randomUUID(), "First")
        val second = BackendPlayer(UUID.randomUUID(), "Second")
        val sent = mutableListOf<Pair<UUID, String>>()
        every { platform.player(first.uuid) } returns first
        every { platform.player(second.uuid) } returns second.takeIf { twoPlayers }
        every { sessions.isActive(any()) } returns active
        every { platform.sendData(any(), any()) } answers {
            sent += firstArg<BackendPlayer>().uuid to secondArg()
        }
        return LogFixture(BackendLogHandler(platform, json, sessions), platform, sessions, first, second, sent)
    }

    private inner class LogFixture(
        val handler: BackendLogHandler,
        val platform: BackendPlatform,
        val sessions: SessionManager,
        val first: BackendPlayer,
        val second: BackendPlayer,
        val sent: MutableList<Pair<UUID, String>>,
    ) {
        fun subscribe(player: BackendPlayer) {
            handler.handleSubscribe(player, ConsoleLogSubscribePacket("log_subscribe"))
        }

        fun packetsFor(player: BackendPlayer): List<ConsoleLogPacket> =
            sent
                .filter { it.first == player.uuid }
                .map { json.decodeFromString(ConsoleLogPacket.serializer(), it.second) }
    }
}
