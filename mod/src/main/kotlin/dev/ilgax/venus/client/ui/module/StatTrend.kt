package dev.ilgax.venus.client.ui.module

import dev.ilgax.venus.client.ui.core.StatsRange
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.protocol.StatHistoryPacket
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.SessionState
import dev.ilgax.venus.state.StatHistoryState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One bucket of a trend line; [avg] and [worst] are null where nothing was recorded. */
internal data class TrendPoint(
    val time: Long,
    val avg: Double?,
    val worst: Double?,
)

/** A metric over [start]..[end] on this computer's clock, in buckets of [bucketMs], oldest first. */
internal data class Trend(
    val start: Long,
    val end: Long,
    val bucketMs: Long,
    val points: List<TrendPoint>,
)

/** The Dashboard's trend data: the server's recorded history, extended by the live samples. */
internal object StatTrends {
    /** What the server records; the other metrics only have the live ten minutes. */
    val RECORDED = setOf("tps", "mspt", "ram_used", "online_players")

    /** Buckets for the live samples when there is no recorded history to draw. */
    private const val LIVE_BUCKET_MS = 4_000L

    /** Whether the connected server records history; before that only ten minutes can be shown. */
    fun supported(): Boolean = SessionState.serverProtocol.supports(VenusProtocol.STATS_HISTORY)

    /** The range in use: the chosen one, or ten minutes on an older server. */
    fun range(): StatsRange {
        VenusEffects.ensureLoaded()
        return if (supported()) VenusEffects.statsRange else StatsRange.TEN_MINUTES
    }

    /** Whether TPS is the metric, whose worst value is the lowest one. */
    fun lowIsWorst(metric: String): Boolean = metric == "tps"

    fun trend(
        metric: String,
        range: StatsRange,
        view: StatHistoryState.View,
        live: List<StatHistoryState.Live>,
        now: Long,
    ): Trend {
        // A metric the server doesn't record only ever has the live ten minutes.
        val seconds = if (metric in RECORDED) range.seconds else StatsRange.TEN_MINUTES.seconds
        val start = now - seconds * 1000L
        val answer = view.answer?.takeIf { view.rangeSeconds == seconds && metric in RECORDED }
        val points =
            if (answer == null) {
                if (seconds == StatsRange.TEN_MINUTES.seconds) livePoints(metric, live, start) else emptyList()
            } else {
                recordedPoints(metric, answer, view.receivedAt, live)
            }
        val bucket = answer?.let { it.bucketSeconds * 1000L } ?: LIVE_BUCKET_MS
        return Trend(start, now, bucket, points.filter { it.time + bucket > start })
    }

    /** When the data begins, or null when it covers the whole range, or nothing is known yet. */
    fun historyStart(
        range: StatsRange,
        view: StatHistoryState.View,
        live: List<StatHistoryState.Live>,
        now: Long,
    ): Long? {
        val answer = view.answer?.takeIf { view.rangeSeconds == range.seconds }
        val oldest =
            when {
                answer != null -> answer.oldest?.plus(view.receivedAt - answer.now) ?: live.firstOrNull()?.time
                !supported() -> live.firstOrNull()?.time
                else -> null
            } ?: return null
        val slack = maxOf((answer?.bucketSeconds ?: 0) * 2000L, 10_000L)
        return oldest.takeIf { it > now - range.seconds * 1000L + slack }
    }

    private fun value(
        stats: StatsPacket,
        metric: String,
    ): Double? = statValue(stats, metric)

    private fun livePoints(
        metric: String,
        live: List<StatHistoryState.Live>,
        start: Long,
    ): List<TrendPoint> {
        val buckets =
            live
                .filter { it.time >= start }
                .groupBy({ Math.floorDiv(it.time, LIVE_BUCKET_MS) }) { value(it.stats, metric) }
        if (buckets.isEmpty()) return emptyList()
        return (buckets.keys.min()..buckets.keys.max()).map { key ->
            val values = buckets[key]?.filterNotNull().orEmpty()
            val worst = if (lowIsWorst(metric)) values.minOrNull() else values.maxOrNull()
            TrendPoint(key * LIVE_BUCKET_MS, values.takeIf { it.isNotEmpty() }?.average(), worst)
        }
    }

    private fun recordedPoints(
        metric: String,
        answer: StatHistoryPacket,
        receivedAt: Long,
        live: List<StatHistoryState.Live>,
    ): List<TrendPoint> {
        val series =
            when (metric) {
                "tps" -> answer.tps
                "mspt" -> answer.mspt
                "ram_used" -> answer.ram
                else -> answer.players
            }
        val bucket = answer.bucketSeconds * 1000L
        // The server's times moved onto this computer's clock.
        val start = answer.start + (receivedAt - answer.now)
        val points =
            series.avg.indices.mapTo(ArrayList()) { i ->
                TrendPoint(start + i * bucket, series.avg[i]?.div(10.0), series.worst[i]?.div(10.0))
            }
        val newer =
            live
                .filter { it.time > receivedAt && it.time >= start }
                .groupBy({ ((it.time - start) / bucket).toInt() }) { value(it.stats, metric) }
        for ((index, found) in newer.toSortedMap()) {
            val values = found.filterNotNull()
            if (values.isEmpty()) continue
            while (points.size <= index) points.add(TrendPoint(start + points.size * bucket, null, null))
            val old = points[index]
            // The server's part of this bucket counts once per second it covered, like the live samples.
            val seconds = old.avg?.let { ((receivedAt - old.time).coerceIn(0, bucket) / 1000).coerceAtLeast(1) } ?: 0
            val avg = ((old.avg ?: 0.0) * seconds + values.sum()) / (seconds + values.size)
            val all = values + listOfNotNull(old.worst)
            points[index] = TrendPoint(old.time, avg, if (lowIsWorst(metric)) all.min() else all.max())
        }
        return points
    }

    /**
     * [trend] at [width] pixel columns. A column spanning several buckets averages them and keeps the worst
     * of them all, so a spike never drops out; columns between two buckets blend them. Gaps stay null.
     */
    fun columns(
        trend: Trend,
        width: Int,
        lowIsWorst: Boolean,
    ): List<TrendPoint> {
        val span = (trend.end - trend.start).toDouble() / width.coerceAtLeast(1)
        val points = trend.points
        var first = 0
        return List(width) { column ->
            val from = trend.start + (column * span).toLong()
            val to = trend.start + ((column + 1) * span).toLong()
            val middle = (from + to) / 2
            while (first < points.size && points[first].time + trend.bucketMs <= from) first++
            if (span < trend.bucketMs) {
                var i = first
                if (i < points.size && points[i].time + trend.bucketMs <= middle) i++
                val point = points.getOrNull(i)?.takeIf { middle >= it.time && it.avg != null }
                if (point == null) {
                    TrendPoint(middle, null, null)
                } else {
                    val offset = (middle - point.time - trend.bucketMs / 2.0) / trend.bucketMs
                    val next = points.getOrNull(if (offset >= 0) i + 1 else i - 1)?.avg
                    val avg = point.avg!!
                    TrendPoint(middle, if (next == null) avg else avg + (next - avg) * kotlin.math.abs(offset), point.worst)
                }
            } else {
                var i = first
                var sum = 0.0
                var count = 0
                var worst: Double? = null
                // Each bucket belongs to the one column its middle falls in; the last one also takes the newest.
                val until = if (column == width - 1) Long.MAX_VALUE else to
                while (i < points.size && points[i].time + trend.bucketMs / 2 < until) {
                    val point = points[i++]
                    if (point.time + trend.bucketMs / 2 < from) continue
                    val avg = point.avg ?: continue
                    sum += avg
                    count++
                    val other = point.worst ?: avg
                    worst = worst?.let { if (lowIsWorst) minOf(it, other) else maxOf(it, other) } ?: other
                }
                TrendPoint(middle, if (count == 0) null else sum / count, worst)
            }
        }
    }

    /** A time on the chart: seconds for short ranges, the weekday for a week. */
    fun formatTime(
        time: Long,
        range: StatsRange,
    ): String {
        val pattern =
            when (range) {
                StatsRange.TEN_MINUTES, StatsRange.HOUR -> "HH:mm:ss"
                StatsRange.DAY -> "HH:mm"
                StatsRange.WEEK -> "EEE HH:mm"
            }
        return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
    }

    /** "history starts at 14:05", with the weekday when a time alone would be unclear. */
    fun historyStartLabel(
        time: Long,
        range: StatsRange,
    ): String {
        val pattern = if (range == StatsRange.WEEK || range == StatsRange.DAY) "EEE HH:mm" else "HH:mm"
        val formatter = DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).withZone(ZoneId.systemDefault())
        return "history starts at ${formatter.format(Instant.ofEpochMilli(time))}"
    }
}
