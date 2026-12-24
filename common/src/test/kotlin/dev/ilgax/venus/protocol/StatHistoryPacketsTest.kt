package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StatHistoryPacketsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `packets round trip with gaps`() {
        val packet =
            StatHistoryPacket(
                "stat_history",
                "r1",
                600,
                now = 1_000,
                start = 0,
                bucketSeconds = 10,
                tps = StatHistorySeries(listOf(200, null), listOf(120, null)),
            )
        val text = json.encodeToString(StatHistoryPacket.serializer(), packet)
        assertEquals(packet, json.decodeFromString(StatHistoryPacket.serializer(), text))
    }

    @Test
    fun `the largest answer fits in a packet`() {
        val full = List<Int?>(MAX_STAT_HISTORY_POINTS) { MAX_STAT_HISTORY_VALUE }
        val series = StatHistorySeries(full, full)
        val packet =
            StatHistoryPacket(
                "stat_history",
                "r".repeat(MAX_REQUEST_ID_LENGTH),
                604_800,
                Long.MAX_VALUE,
                Long.MAX_VALUE,
                Int.MAX_VALUE,
                Long.MAX_VALUE,
                series,
                series,
                series,
                series,
            )
        assertTrue(json.encodeToString(StatHistoryPacket.serializer(), packet).toByteArray().size <= MAX_PACKET_SIZE)
    }

    @Test
    fun `requests are bounded`() {
        assertFailsWith<IllegalArgumentException> { StatHistoryGetPacket("stat_history_get", "r", 601, 100) }
        assertFailsWith<IllegalArgumentException> { StatHistoryGetPacket("stat_history_get", "r", 600, MAX_STAT_HISTORY_POINTS + 1) }
        assertFailsWith<IllegalArgumentException> { StatHistoryGetPacket("stat_history_get", "", 600, 100) }
    }
}
