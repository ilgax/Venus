package dev.ilgax.venus.client.ui.module

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.StatsRange
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.profile.UiModuleInstance
import dev.ilgax.venus.client.ui.profile.UiModuleSettings
import dev.ilgax.venus.client.ui.profile.UiModuleType
import dev.ilgax.venus.protocol.PeerProtocol
import dev.ilgax.venus.protocol.StatHistoryPacket
import dev.ilgax.venus.protocol.StatHistorySeries
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.SessionState
import dev.ilgax.venus.state.StatHistoryState
import io.mockk.verify
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatTrendTest : UiTestFixture() {
    private var now = 1_800_000_000_000L
    private val asked = mutableListOf<Triple<String, Int, Int>>()

    @BeforeTest
    fun setup() {
        val directory = createTempDirectory("venus-trend")
        UiRuntime.gameDirectoryProvider = { directory }
        VenusEffects.resetForTest()
        StatHistoryState.clock = { now }
    }

    @AfterTest
    fun restore() {
        StatHistoryState.clock = System::currentTimeMillis
        VenusEffects.resetForTest()
    }

    private fun newServer() {
        SessionState.markActive()
        SessionState.setServerProtocol(PeerProtocol(VenusProtocol.VERSION, setOf(VenusProtocol.STATS_HISTORY)))
    }

    private fun answer(
        requestId: String,
        avg: List<Int?>,
        worst: List<Int?> = avg,
    ) = StatHistoryPacket(
        "stat_history",
        requestId,
        3600,
        now = 500_000,
        start = 500_000 - avg.size * 20_000L,
        bucketSeconds = 20,
        oldest = 500_000 - avg.size * 20_000L,
        tps = StatHistorySeries(avg, worst),
    )

    @Test
    fun `server history keeps gaps and is extended by live samples`() {
        newServer()
        val id = assertNotNull(StatHistoryState.claim(3600))
        assertNull(StatHistoryState.claim(3600))
        StatHistoryState.update(answer(id, listOf(200, null, 180), listOf(100, null, 180)))
        now += 25_000
        SessionState.updateStats(StatsPacket(type = "stats", tps = 5.0))

        val trend = StatTrends.trend("tps", StatsRange.HOUR, StatHistoryState.view, StatHistoryState.liveSamples(), now)

        assertEquals(listOf(20.0, null, 18.0, null, 5.0), trend.points.map { it.avg })
        assertEquals(5.0, trend.points.last().worst)
        val columns = StatTrends.columns(trend, 30, lowIsWorst = true)
        // Thirty columns over an hour: the spikes survive, the rest of the hour is empty.
        assertEquals(5.0, columns.mapNotNull { it.worst }.min())
        assertNull(columns.first().avg)
    }

    @Test
    fun `an older server only has the live ten minutes`() {
        VenusEffects.setStatsRange(StatsRange.WEEK)
        SessionState.updateStats(StatsPacket(type = "stats", tps = 20.0))
        assertEquals(StatsRange.TEN_MINUTES, StatTrends.range())
        assertEquals(now, StatTrends.historyStart(StatTrends.range(), StatHistoryState.view, StatHistoryState.liveSamples(), now))
        val trend = StatTrends.trend("tps", StatTrends.range(), StatHistoryState.view, StatHistoryState.liveSamples(), now)
        assertEquals(listOf(20.0), trend.points.map { it.avg })
    }

    @Test
    fun `the range is remembered and picked with the mouse or the arrows`() {
        newServer()
        val banner = ServerStatusModule(UiModuleInstance("status", UiModuleType.SERVER_STATUS, "Server"))
        banner.layout(Bounds(0, 0, 400, 24))
        banner.render(graphics, font, -1, -1, 0f)
        val day = banner.rangeSegments[2]
        assertTrue(banner.mouseClicked(day.centerX.toDouble(), day.centerY.toDouble(), InputConstants.MOUSE_BUTTON_LEFT))
        assertTrue(banner.keyPressed(InputConstants.KEY_RIGHT))
        VenusEffects.resetForTest()
        assertEquals(StatsRange.WEEK, StatTrends.range())
    }

    @Test
    fun `a card asks once, shows a skeleton, then draws with a hover readout`() {
        newServer()
        VenusEffects.setStatsRange(StatsRange.HOUR)
        SessionState.updateStats(StatsPacket(type = "stats", tps = 20.0))
        val card =
            MetricCardModule(
                UiModuleInstance("tps", UiModuleType.METRIC_CARD, "TPS", UiModuleSettings("tps")),
                requestHistory = { id, range, points -> asked += Triple(id, range, points) },
            )
        card.layout(Bounds(0, 0, 130, 60))
        card.render(graphics, font, 60, 48, 0f)
        card.render(graphics, font, 60, 48, 0f)
        assertEquals(listOf(3600), asked.map { it.second })
        assertTrue(card.readout.isEmpty())

        StatHistoryState.update(answer(asked.single().first, List(180) { 200 }))
        card.render(graphics, font, 60, 48, 0f)
        assertEquals(listOf("avg 20.0", "min 20.0"), card.readout.drop(1))
        card.renderOverlay(graphics, font, 60, 48)
        verify { graphics.text(font, "avg 20.0", any(), any(), any(), false) }
    }
}
