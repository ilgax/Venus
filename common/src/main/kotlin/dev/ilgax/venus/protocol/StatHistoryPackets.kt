package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Dashboard's longer trend ranges. The server records TPS, tick time, memory and players all the time
 * and answers for one range with at most [MAX_STAT_HISTORY_POINTS] points, each holding the average and the
 * worst value of its bucket.
 */

/** Asks for the last [rangeSeconds] in about [points] points (one per chart pixel column or so). */
@Serializable
data class StatHistoryGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("range_seconds") val rangeSeconds: Int,
    val points: Int,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(rangeSeconds in STAT_HISTORY_RANGES) { "range_seconds is invalid" }
        require(points in MIN_STAT_HISTORY_POINTS..MAX_STAT_HISTORY_POINTS) { "points is out of range" }
    }
}

/**
 * One metric's buckets, oldest first, in tenths (TPS 19.5 is 195); null where nothing was recorded.
 * [worst] is the lowest TPS and the highest tick time, memory use and player count.
 */
@Serializable
data class StatHistorySeries(
    val avg: List<Int?> = emptyList(),
    val worst: List<Int?> = emptyList(),
) {
    init {
        require(avg.size <= MAX_STAT_HISTORY_POINTS && worst.size == avg.size) { "series is invalid" }
    }
}

@Serializable
data class StatHistoryPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("range_seconds") val rangeSeconds: Int,
    /** The server's clock when it answered, epoch milliseconds. */
    val now: Long,
    /** When the first bucket begins, epoch milliseconds. */
    val start: Long,
    @SerialName("bucket_seconds") val bucketSeconds: Int,
    /** The oldest thing the server still has for this range; null when it has nothing. */
    val oldest: Long? = null,
    val tps: StatHistorySeries = StatHistorySeries(),
    val mspt: StatHistorySeries = StatHistorySeries(),
    val ram: StatHistorySeries = StatHistorySeries(),
    val players: StatHistorySeries = StatHistorySeries(),
) {
    init {
        require(bucketSeconds > 0) { "bucket_seconds is invalid" }
    }
}

/** 10 minutes, 1 hour, 24 hours and 7 days. */
val STAT_HISTORY_RANGES: List<Int> = listOf(600, 3600, 86_400, 604_800)

const val MIN_STAT_HISTORY_POINTS = 10
const val MAX_STAT_HISTORY_POINTS = 180

/** Values are clamped to this, which keeps a full answer under [MAX_PACKET_SIZE]. */
const val MAX_STAT_HISTORY_VALUE = 9_999_999
