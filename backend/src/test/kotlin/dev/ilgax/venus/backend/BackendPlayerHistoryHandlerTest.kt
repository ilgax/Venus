package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerAddPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerDetailGetPacket
import dev.ilgax.venus.protocol.PlayerDetailPacket
import dev.ilgax.venus.protocol.PlayerListGetPacket
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendPlayerHistoryHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val admin = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = ArrayDeque<String>()
    private val players = mockk<BackendPlayers>()
    private val platform = mockk<BackendPlatform>(relaxed = true)
    private var now = 5_000_000L
    private val history =
        PlayerHistoryStore(createTempDirectory("venus-handler").resolve("players.json"), mockk(relaxed = true), { now }, 3_600_000L)

    init {
        every { platform.players() } returns players
        every { platform.sendData(admin, any()) } answers { sent.addLast(secondArg()) }
        every { platform.scheduler.runLater(any(), any()) } answers {
            secondArg<() -> Unit>().invoke()
            BackendTask { }
        }
    }

    private fun handler() = BackendPlayersHandler(platform, json, history = history, clock = { now }, lookups = { it.run() })

    private fun summary(
        name: String,
        online: Boolean = false,
        operator: Boolean = false,
    ) = PlayerSummaryPacket(UUID.randomUUID().toString(), name, name, online, operator, false, false)

    private fun snapshot(
        online: List<PlayerSummaryPacket> = emptyList(),
        known: List<PlayerSummaryPacket> = emptyList(),
    ) = BackendPlayerListSnapshot(online.size, 20, online, emptyList(), emptyList(), known)

    @Test
    fun `known players come from history and the platform without repeating listed ones`() {
        val alice = summary("Alice", online = true)
        val oldOp = summary("OldOp", operator = true)
        history.onJoin(UUID.fromString(alice.uuid), "Alice")
        history.onJoin(UUID.fromString(oldOp.uuid), "OldOp")
        val visitor = UUID.randomUUID()
        now += 1000
        history.onJoin(visitor, "Visitor")
        history.onLeave(visitor, "Visitor")
        every { players.list(admin) } returns snapshot(listOf(alice), listOf(oldOp))

        handler().handleListGet(admin, PlayerListGetPacket("player_list_get", "r1"))

        val page = json.decodeFromString<PlayerListPacket>(sent.removeFirst())
        assertEquals(listOf("Alice"), page.onlinePlayers.map { it.name })
        // Most recently seen first; the operator keeps its flag from the platform.
        assertEquals(listOf("Visitor", "OldOp"), page.knownPlayers.map { it.name })
        assertTrue(page.knownPlayers.single { it.name == "OldOp" }.operator)
        assertFalse(page.knownPlayers.single { it.name == "Visitor" }.online)
    }

    @Test
    fun `offline players on any list say when they were last here`() {
        val alice = summary("Alice", online = true)
        val carol = summary("Carol")
        val stranger = summary("Stranger")
        for (player in listOf(alice, carol)) history.onJoin(UUID.fromString(player.uuid), player.name)
        now += 1000
        history.onLeave(UUID.fromString(carol.uuid), "Carol")
        // A whitelist entry for someone online says offline on Fabric; they still get no time.
        val whitelist = listOf(alice.copy(online = false), carol, stranger)
        every { players.list(admin) } returns snapshot(listOf(alice)).copy(whitelistedPlayers = whitelist)

        handler().handleListGet(admin, PlayerListGetPacket("player_list_get", "r3"))

        val page = json.decodeFromString<PlayerListPacket>(sent.removeFirst())
        assertNull(page.onlinePlayers.single().lastSeen)
        assertEquals(listOf(null, now, null), page.whitelistedPlayers.map { it.lastSeen })
    }

    @Test
    fun `many known players page under the packet limit and none are lost`() {
        val known = (1..450).map { summary("Player$it-${"x".repeat(10)}") }
        known.forEach { history.remember(UUID.fromString(it.uuid), it.name) }
        every { players.list(admin) } returns snapshot()
        val handler = handler()
        val received = mutableListOf<String>()
        var cursor: String? = null

        do {
            handler.handleListGet(admin, PlayerListGetPacket("player_list_get", "r2", cursor))
            val encoded = sent.removeFirst()
            assertTrue(encoded.toByteArray().size <= MAX_PACKET_SIZE)
            val page = json.decodeFromString<PlayerListPacket>(encoded)
            received += page.knownPlayers.map { it.uuid }
            cursor = page.nextCursor
        } while (cursor != null)

        assertEquals(known.map { it.uuid }.toSet(), received.toSet())
        assertEquals(known.size, received.size)
    }

    @Test
    fun `detail gets history fields and an online player is last seen now`() {
        val uuid = UUID.randomUUID()
        history.onJoin(uuid, "OldName")
        now += 120_000
        history.onLeave(uuid, "OldName")
        history.onJoin(uuid, "NewName")
        now += 30_000
        every { players.detail(admin, uuid) } returns
            PlayerDetailPacket("player_detail", PlayerDetail(uuid.toString(), "NewName", "NewName", true, false, false, false))

        handler().handleDetailGet(admin, PlayerDetailGetPacket("player_detail_get", uuid.toString()))

        val detail = json.decodeFromString<PlayerDetailPacket>(sent.removeFirst()).player
        assertEquals(5_000_000L, detail.firstSeen)
        assertEquals(now, detail.lastSeen)
        assertEquals(150L, detail.playtimeSeconds)
        assertEquals(listOf("OldName"), detail.pastNames)
    }

    @Test
    fun `adding by name resolves the profile and applies the list`() {
        val uuid = UUID.randomUUID()
        val profile = BackendPlayerProfile(uuid, "Steve")
        every { players.lookupProfile("Steve") } returns profile
        every { players.addToList(admin, profile, "ban", "spam") } returns BackendActionOutcome(true, "Steve banned.")

        handler().handleAdd(admin, PlayerAddPacket("player_add", "add-1", " Steve ", "ban", "spam"))

        val result = json.decodeFromString<PlayerActionResultPacket>(sent.removeFirst())
        assertEquals("add-1", result.requestId)
        assertEquals("add_ban", result.action)
        assertEquals(uuid.toString(), result.uuid)
        assertTrue(result.success)
        assertEquals("Steve banned.", result.message)
        assertEquals("Steve", history.get(uuid)!!.name)
    }

    @Test
    fun `adding an unknown name fails with a clear message`() {
        every { players.lookupProfile("Nobody") } returns null

        handler().handleAdd(admin, PlayerAddPacket("player_add", "add-2", "Nobody", "whitelist"))

        val result = json.decodeFromString<PlayerActionResultPacket>(sent.removeFirst())
        assertEquals("add-2", result.requestId)
        assertFalse(result.success)
        assertTrue(result.message.contains("Nobody"))
        assertNull(history.all().firstOrNull { it.second.name == "Nobody" })
        assertNotNull(result.uuid)
    }

    @Test
    fun `add packets reject bad names and lists`() {
        val bad = runCatching { PlayerAddPacket("player_add", "r", "x".repeat(40), "ban") }
        assertTrue(bad.isFailure)
        assertTrue(runCatching { PlayerAddPacket("player_add", "r", "Steve", "everyone") }.isFailure)
    }
}
