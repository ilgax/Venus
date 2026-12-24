package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.StatHistoryGetPacket
import dev.ilgax.venus.protocol.StatHistoryPacket
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.appendText
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readLines
import kotlin.io.path.writeBytes
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendStatHistoryTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val logger = mockk<BackendLogger>(relaxed = true)
    private lateinit var file: Path

    // A whole number of 10 minute buckets.
    private val start = 1_800_000_000_000L

    @BeforeTest
    fun setup() {
        file = createTempDirectory("venus-stats").resolve(BackendStatHistoryStore.FILE_NAME)
    }

    private fun store() = BackendStatHistoryStore(file, logger)

    private fun sample(
        tps: Double = 20.0,
        mspt: Double = 10.0,
    ) = StatSample(tps, mspt, 1000.0, 2.0)

    private fun BackendStatHistoryStore.record(
        seconds: IntRange,
        value: (Int) -> StatSample = { sample() },
    ) = seconds.forEach { add(start + it * 1000L, value(it)) }

    private fun now(seconds: Int) = start + seconds * 1000L

    @Test
    fun `buckets keep the average and the worst value`() {
        val store = store()
        store.record(0..9) { if (it == 3) sample(tps = 10.0, mspt = 110.0) else sample() }
        val answer = store.query("r", now(9), 600, 180)
        assertEquals(10, answer.bucketSeconds)
        assertEquals(60, answer.tps.avg.size)
        assertEquals(190, answer.tps.avg.last())
        assertEquals(100, answer.tps.worst.last())
        assertEquals(200, answer.mspt.avg.last())
        assertEquals(1100, answer.mspt.worst.last())
    }

    @Test
    fun `long ranges are bounded and keep spikes, and downtime is a gap`() {
        val store = store()
        store.record(0..59) { if (it == 30) sample(tps = 2.0) else sample() }
        store.record(7200..7259)
        for (range in listOf(3600, 86_400, 604_800)) {
            val answer = store.query("r", now(7259), range, 100)
            assertTrue(answer.tps.avg.size <= 100)
        }
        val day = store.query("r", now(7259), 86_400, 180)
        assertEquals(480, day.bucketSeconds)
        assertEquals(
            20,
            day.tps.worst
                .filterNotNull()
                .min(),
        )
        assertTrue(day.tps.avg.any { it == null })
        assertEquals(start, day.oldest)
    }

    @Test
    fun `history survives a restart, including the buckets still open`() {
        store().apply {
            record(0..24)
            flush()
        }
        val answer = store().query("r", now(24), 600, 180)
        assertEquals(
            3,
            answer.tps.avg
                .filterNotNull()
                .size,
        )
        assertEquals(start, answer.oldest)
    }

    @Test
    fun `torn and unreadable lines are skipped and repaired`() {
        store().record(0..30)
        file.appendText("garbage\n10 18000")
        val answer = store().query("r", now(30), 600, 180)
        assertEquals(
            3,
            answer.tps.avg
                .filterNotNull()
                .size,
        )
        assertTrue(file.readLines().all { it.endsWith(";") })

        file.writeBytes(byteArrayOf(-1, -2, 0, 17))
        assertNull(store().query("r", now(30), 600, 180).oldest)
    }

    @Test
    fun `a clock set back keeps recording`() {
        val store = store()
        store.record(100_000..100_100)
        store.record(0..30)
        assertEquals(
            3 + 1,
            store
                .query("r", now(30), 600, 180)
                .tps.avg
                .filterNotNull()
                .size,
        )
    }

    @Test
    fun `the file is compacted`() {
        val store = store()
        (0 until 8000).forEach { store.add(start + it * 10_000L, sample()) }
        store.flush()
        assertTrue(file.readLines().size <= BackendStatHistoryStore.COMPACT_LINES)
        assertEquals(
            60,
            store()
                .query("r", start + 7999 * 10_000L, 600, 180)
                .tps.avg
                .filterNotNull()
                .size,
        )
    }

    @Test
    fun `the handler records from the platform's stats, answers and limits requests`() {
        val platform = mockk<BackendPlatform>(relaxed = true)
        val player = BackendPlayer(UUID.randomUUID(), "Admin")
        val sent = mutableListOf<String>()
        every { platform.dataDirectory } returns file.parent
        every { platform.buildStatsJson(any()) } returns """{"type":"stats","tps":19.0,"mspt":12.0,"ram_used":512,"online_players":1}"""
        every { platform.sendData(player, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        every { platform.scheduler.runLater(any(), any()) } answers {
            secondArg<() -> Unit>()()
            mockk(relaxed = true)
        }
        val handler = BackendStatHistoryHandler(platform, json, clock = { start }, worker = { it.run() })
        handler.sample()
        repeat(
            BackendStatHistoryHandler.RATE_LIMIT + 1,
        ) { handler.handleGet(player, StatHistoryGetPacket("stat_history_get", "r", 600, 60)) }

        assertEquals(BackendStatHistoryHandler.RATE_LIMIT + 1, sent.size)
        val answer = json.decodeFromString(StatHistoryPacket.serializer(), sent.first())
        assertEquals(190, answer.tps.avg.last())
        assertEquals(5120, answer.ram.worst.last())
        assertTrue("rate_limited" in sent.last())
    }
}
