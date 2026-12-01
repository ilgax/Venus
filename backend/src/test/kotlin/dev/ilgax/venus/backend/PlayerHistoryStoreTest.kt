package dev.ilgax.venus.backend

import io.mockk.mockk
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerHistoryStoreTest {
    private val logger = mockk<BackendLogger>(relaxed = true)
    private var now = 1_000_000L

    private fun store(file: Path) = PlayerHistoryStore(file, logger, clock = { now }, saveDelayMs = 3_600_000L)

    private fun file(): Path = createTempDirectory("venus-history").resolve("players.json")

    @Test
    fun `a visit adds playtime and sets first and last seen`() {
        val store = store(file())
        val uuid = UUID.randomUUID()

        store.onJoin(uuid, "Alice")
        assertEquals(now, store.get(uuid)!!.firstSeen)
        assertEquals(now, store.get(uuid)!!.joinedAt)

        now += 90_000
        assertEquals(90_000, store.get(uuid)!!.playtimeAt(now))
        store.onLeave(uuid, "Alice")

        val record = store.get(uuid)!!
        assertEquals(90_000, record.playtimeMs)
        assertEquals(now, record.lastSeen)
        assertEquals(0, record.joinedAt)

        now += 10_000
        store.onJoin(uuid, "Alice")
        now += 5_000
        store.onLeave(uuid, "Alice")
        assertEquals(95_000, store.get(uuid)!!.playtimeMs)
        assertEquals(1_000_000L, store.get(uuid)!!.firstSeen)
    }

    @Test
    fun `renames keep the newest past names first and capped`() {
        val store = store(file())
        val uuid = UUID.randomUUID()

        store.onJoin(uuid, "Old0")
        for (i in 1..14) store.onJoin(uuid, "Old$i")
        store.onJoin(uuid, "Final")

        val record = store.get(uuid)!!
        assertEquals("Final", record.name)
        assertEquals(PlayerHistoryStore.MAX_PAST_NAMES, record.pastNames.size)
        assertEquals("Old14", record.pastNames.first())
        // Going back to an earlier name takes it out of the past names.
        store.onJoin(uuid, "Old14")
        assertTrue("Old14" !in store.get(uuid)!!.pastNames)
        assertEquals("Final", store.get(uuid)!!.pastNames.first())
    }

    @Test
    fun `history survives a restart and open visits are closed on shutdown`() {
        val file = file()
        val first = store(file)
        val uuid = UUID.randomUUID()
        first.onJoin(uuid, "Alice")
        now += 60_000
        first.shutdown()
        assertTrue(Files.isRegularFile(file))

        val second = store(file)
        val record = second.get(uuid)!!
        assertEquals("Alice", record.name)
        assertEquals(60_000, record.playtimeMs)
        assertEquals(0, record.joinedAt)
    }

    @Test
    fun `a corrupt file is set aside and the history starts empty`() {
        val file = file()
        Files.writeString(file, "{ this is not json")

        val store = store(file)

        assertTrue(store.all().isEmpty())
        assertTrue(Files.isRegularFile(file.resolveSibling("players.json.corrupt")))
        val uuid = UUID.randomUUID()
        store.onJoin(uuid, "Bob")
        store.flush()
        assertEquals("Bob", store(file).get(uuid)!!.name)
    }

    @Test
    fun `remember adds a player without a visit`() {
        val store = store(file())
        val uuid = UUID.randomUUID()

        store.remember(uuid, "Carol")

        val record = store.get(uuid)!!
        assertEquals("Carol", record.name)
        assertEquals(0, record.firstSeen)
        assertEquals(0, record.playtimeMs)
    }

    @Test
    fun `ban requests read the old boolean and the new object`() {
        assertEquals(BackendBanRequest(true), BackendBanRequest.parse(JsonPrimitive(true)))
        assertEquals(BackendBanRequest(false), BackendBanRequest.parse(JsonPrimitive(false)))
        assertNull(BackendBanRequest.parse(JsonPrimitive("invalid")))
        assertNull(BackendBanRequest.parse(JsonNull))
        assertNull(BackendBanRequest.parse(null))

        val timed =
            BackendBanRequest.parse(
                buildJsonObject {
                    put("banned", true)
                    put("reason", "  griefing  ")
                    put("duration_minutes", 60)
                },
            )!!
        assertEquals(BackendBanRequest(true, "griefing", 60), timed)
        assertEquals(1_000L + 3_600_000L, timed.expiresAt(1_000L))
        assertNull(BackendBanRequest(true).expiresAt(1_000L))
        assertEquals(BackendBanRequest.DEFAULT_REASON, BackendBanRequest(true).reasonOrDefault())

        val permanent = BackendBanRequest.parse(buildJsonObject { put("reason", "") })!!
        assertEquals(BackendBanRequest(true, null, null), permanent)
    }
}
