package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.ACTIVITY_CATEGORIES
import dev.ilgax.venus.protocol.ACTIVITY_CONSOLE
import dev.ilgax.venus.protocol.ACTIVITY_FILES
import dev.ilgax.venus.protocol.ACTIVITY_PLAYERS
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.protocol.ActivityGetPacket
import dev.ilgax.venus.protocol.ActivityListPacket
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ConfigSavePacket
import dev.ilgax.venus.protocol.ConsoleCmdPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.FileActionPacket
import dev.ilgax.venus.protocol.MAX_ACTIVITY_PAGE_ENTRIES
import dev.ilgax.venus.protocol.MAX_ACTIVITY_SUMMARY_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.ServerSettingsSavePacket
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendActivityLogTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val viewer = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private var now = 1_800_000_000_000L
    private lateinit var data: Path
    private lateinit var platform: BackendPlatform
    private lateinit var log: BackendActivityLog

    @BeforeTest
    fun setup() {
        data = createTempDirectory("venus-activity")
        platform = mockk(relaxed = true)
        every { platform.dataDirectory } returns data
        every { platform.sendData(viewer, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        log = newLog()
    }

    private fun newLog() = BackendActivityLog(platform, json, null, { now++ }) { it.run() }

    private fun page(
        before: Long? = null,
        query: String? = null,
        categories: Set<String> = emptySet(),
        limit: Int = 100,
    ): BackendActivityLog.Page {
        lateinit var result: BackendActivityLog.Page
        log.query(before, query, categories, limit) { result = it }
        return result
    }

    @Test
    fun `entries get growing ids and come back newest first`() {
        log.record(viewer, ACTIVITY_CONSOLE, "ran `say hi`")
        log.record(viewer, ACTIVITY_FILES, "deleted a.txt")
        val entries = page().entries
        assertEquals(listOf("deleted a.txt", "ran `say hi`"), entries.map { it.summary })
        assertEquals(listOf(2L, 1L), entries.map { it.id })
        assertEquals("Admin", entries.first().actor)
        assertEquals(viewer.uuid.toString(), entries.first().actorUuid)
    }

    @Test
    fun `search matches actor and summary ignoring case and filters categories`() {
        log.record(viewer, ACTIVITY_CONSOLE, "ran `say Hello`")
        log.record(viewer, ACTIVITY_FILES, "deleted a.txt")
        log.record("Other", null, null, ACTIVITY_PLAYERS, "banned Steve")
        assertEquals(listOf("ran `say Hello`"), page(query = "hello").entries.map { it.summary })
        assertEquals(listOf("banned Steve"), page(query = "OTHER").entries.map { it.summary })
        assertEquals(listOf("deleted a.txt"), page(categories = setOf(ACTIVITY_FILES)).entries.map { it.summary })
    }

    @Test
    fun `pages continue before an id and say when more is left`() {
        repeat(5) { log.record(viewer, ACTIVITY_CONSOLE, "entry $it") }
        val first = page(limit = 2)
        assertEquals(listOf("entry 4", "entry 3"), first.entries.map { it.summary })
        assertTrue(first.hasMore)
        val second = page(before = first.entries.last().id, limit = 2)
        assertEquals(listOf("entry 2", "entry 1"), second.entries.map { it.summary })
        val last = page(before = second.entries.last().id, limit = 2)
        assertEquals(listOf("entry 0"), last.entries.map { it.summary })
        assertFalse(last.hasMore)
    }

    @Test
    fun `entries survive a restart and ids keep growing`() {
        log.record(viewer, ACTIVITY_CONSOLE, "before restart")
        log = newLog()
        log.record(viewer, ACTIVITY_CONSOLE, "after restart")
        assertEquals(listOf(2L, 1L), page().entries.map { it.id })
        assertEquals(2, data.resolve("activity.log").readLines().size)
    }

    @Test
    fun `old entries are read from the files and the log rotates`() {
        val padding = "x".repeat(MAX_ACTIVITY_SUMMARY_LENGTH)
        // Roughly 2 MB per file; enough entries to rotate once and overflow the memory.
        val total = 7_600
        repeat(total) { log.record(viewer, ACTIVITY_CONSOLE, "e$it $padding".take(MAX_ACTIVITY_SUMMARY_LENGTH)) }
        assertTrue(data.resolve("activity.log.1").exists())
        assertTrue(Files.size(data.resolve("activity.log")) < BackendActivityLog.ROTATE_BYTES + 1_000)
        log = newLog()
        val all = ArrayList<ActivityEntry>()
        var before: Long? = null
        while (true) {
            val next = page(before = before, limit = 500)
            all += next.entries
            if (!next.hasMore) break
            before = next.entries.last().id
        }
        assertEquals(total, all.size)
        assertEquals(all.map { it.id }, all.map { it.id }.sortedDescending())
        assertEquals(total.toLong(), all.first().id)
        // A search reaches past the memory into the files.
        assertEquals(
            "e5",
            page(query = "e5 x")
                .entries
                .last()
                .summary
                .substringBefore(' '),
        )
    }

    @Test
    fun `a full page of the longest entries still fits in one packet`() {
        val actor = "A".repeat(64)
        val summary = "é".repeat(MAX_ACTIVITY_SUMMARY_LENGTH)
        repeat(
            MAX_ACTIVITY_PAGE_ENTRIES + 10,
        ) { log.record(actor, UUID.randomUUID().toString(), "SHA256:abcdefgh", ACTIVITY_CONSOLE, summary) }
        BackendActivityHandler(platform, json, log).handleGet(viewer, ActivityGetPacket("activity_get", "r1"))
        val reply = json.decodeFromString(ActivityListPacket.serializer(), sent.single())
        assertTrue(sent.single().toByteArray().size <= MAX_PACKET_SIZE)
        assertTrue(reply.entries.isNotEmpty())
        assertEquals(reply.entries.last().id, reply.nextBeforeId)
    }

    @Test
    fun `summaries name what happened without secrets`() {
        val router = BackendActivitySummaries(platform) { "Nightly restart" }

        fun text(
            type: String,
            packet: Any,
        ) = router.summarize(viewer, type, packet)?.text

        assertEquals("ran `say hi`", text("console_cmd", ConsoleCmdPacket("console_cmd", "say hi")))
        assertEquals("ran `/login (arguments hidden)`", text("console_cmd", ConsoleCmdPacket("console_cmd", "/login hunter2")))
        assertEquals(
            "deleted world/region/r.0.0.mca",
            text("file_action", FileActionPacket("file_action", "r", "server", "delete", "world/region/r.0.0.mca")),
        )
        assertEquals(
            "saved rule Nightly restart",
            text(
                "event_rule_save",
                EventRuleSavePacket("event_rule_save", "r", EventRule("", "Nightly restart", true, EventTrigger("join"), emptyList())),
            ),
        )
        assertEquals(
            "saved server.properties (max-players, motd)",
            text(
                "server_settings_save",
                ServerSettingsSavePacket(
                    "server_settings_save",
                    "r",
                    mapOf(
                        "max-players" to "20",
                        "motd" to "secret",
                    ),
                    0,
                ),
            ),
        )
        val config =
            ConfigSavePacket("config_save", "r", "plugins/X/config.yml", 0, listOf(ConfigChange(listOf("db", "password"), "hunter2")))
        assertEquals("saved plugins/X/config.yml (db.password)", text("config_save", config))
        val ban = PlayerActionPacket("player_action", "r", UUID.randomUUID().toString(), "set_blocked", JsonPrimitive(true))
        assertTrue(text("player_action", ban)!!.startsWith("banned "))
        assertNull(text("player_list_get", Unit))
        assertEquals("sent player_add", text("player_add", Unit))
        assertTrue(ACTIVITY_CATEGORIES.contains(ACTIVITY_PLAYERS))
    }
}
