package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Profiler page drives spark (built into Paper, a separate mod on Fabric). The server runs spark's
 * own commands, reads spark's answers, and keeps the outcome: a viewer link, or a file when the profile
 * was saved instead of uploaded. One profile runs at a time.
 */

/** One CPU profile or heap summary, started from the panel or by an event rule. */
@Serializable
data class ProfileRunPacket(
    val id: String,
    /** cpu or heap. */
    val kind: String,
    /** A player's name, or the event rule that started it. */
    @SerialName("started_by") val startedBy: String,
    /** Epoch milliseconds. */
    @SerialName("started_at") val startedAt: Long,
    /** CPU profiles: how long it runs, or 0 to run until stopped. */
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    /** CPU profiles: only ticks slower than 50 ms are recorded. */
    @SerialName("only_spikes") val onlySpikes: Boolean = false,
    @SerialName("save_to_file") val saveToFile: Boolean = false,
    /** See [PROFILE_STATES]. */
    val state: String,
    /** The spark viewer link once uploaded. */
    val link: String? = null,
    /** Where spark wrote it, when saved to a file. */
    val file: String? = null,
    /** spark's last word on it, or why it failed. */
    val message: String = "",
    /** A timed profile that's still running: seconds until spark stops it. */
    @SerialName("remaining_seconds") val remainingSeconds: Int? = null,
)

@Serializable
data class ProfilerStatusGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** Whether spark is there, the profile in progress, and the recent ones (newest first). */
@Serializable
data class ProfilerStatusPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val available: Boolean,
    /** Why the page can't profile here, when [available] is false. */
    val reason: String? = null,
    val active: ProfileRunPacket? = null,
    val recent: List<ProfileRunPacket> = emptyList(),
)

/** start (a CPU profile), stop (upload it now), cancel (throw it away) or heap (a heap summary). */
@Serializable
data class ProfilerActionPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    @SerialName("only_spikes") val onlySpikes: Boolean = false,
    @SerialName("save_to_file") val saveToFile: Boolean = false,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(action in PROFILER_ACTIONS) { "action is invalid" }
        require(durationSeconds == 0 || durationSeconds in MIN_PROFILE_SECONDS..MAX_PROFILE_SECONDS) { "duration is invalid" }
    }
}

@Serializable
data class ProfilerResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    val success: Boolean,
    val message: String,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

const val PROFILE_KIND_CPU = "cpu"
const val PROFILE_KIND_HEAP = "heap"

const val PROFILE_STATE_STARTING = "starting"
const val PROFILE_STATE_RUNNING = "running"
const val PROFILE_STATE_UPLOADING = "uploading"
const val PROFILE_STATE_DONE = "done"
const val PROFILE_STATE_FAILED = "failed"
const val PROFILE_STATE_CANCELLED = "cancelled"
val PROFILE_STATES: List<String> =
    listOf(
        PROFILE_STATE_STARTING,
        PROFILE_STATE_RUNNING,
        PROFILE_STATE_UPLOADING,
        PROFILE_STATE_DONE,
        PROFILE_STATE_FAILED,
        PROFILE_STATE_CANCELLED,
    )

val PROFILER_ACTIONS: Set<String> = setOf("start", "stop", "cancel", "heap")

/** The lengths the page offers; 0 runs until stopped. */
val PROFILE_DURATIONS: List<Int> = listOf(30, 60, 300, 0)

/** spark won't run a timed profile shorter than this. */
const val MIN_PROFILE_SECONDS: Int = 11
const val MAX_PROFILE_SECONDS: Int = 3_600

/** A tick slower than this counts as a lag spike. */
const val PROFILE_SPIKE_MILLIS: Int = 50

const val MAX_RECENT_PROFILES: Int = 20

fun isFinishedProfileState(state: String): Boolean =
    state == PROFILE_STATE_DONE || state == PROFILE_STATE_FAILED || state == PROFILE_STATE_CANCELLED
