package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Alerts for a closed panel. The client subscribes once its session is up; the server then sends an `alert`
 * when TPS stays low or a backup fails, and the current access requests (which it already pushes on change).
 * Which alerts are shown is the client's choice.
 */

/** Asks for alerts; sending it again changes the threshold. */
@Serializable
data class AlertSubscribePacket(
    val type: String,
    @SerialName("tps_threshold") val tpsThreshold: Int = DEFAULT_ALERT_TPS,
) {
    init {
        require(tpsThreshold in MIN_ALERT_TPS..MAX_ALERT_TPS) { "tps_threshold must be in $MIN_ALERT_TPS..$MAX_ALERT_TPS" }
    }
}

/** Something that happened: [kind] is one of the ALERT_ kinds, [message] says what in a few words. */
@Serializable
data class AlertPacket(
    val type: String,
    val kind: String,
    val message: String,
) {
    init {
        require(kind.length <= MAX_REASON_LENGTH) { "kind is too long" }
        require(message.length <= MAX_ALERT_MESSAGE_LENGTH) { "message is too long" }
    }
}

const val ALERT_LOW_TPS = "low_tps"
const val ALERT_BACKUP_FAILED = "backup_failed"

const val DEFAULT_ALERT_TPS = 15
const val MIN_ALERT_TPS = 1
const val MAX_ALERT_TPS = 19
const val MAX_ALERT_MESSAGE_LENGTH = 200
