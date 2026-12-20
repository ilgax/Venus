package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Access page: clients whose key the server doesn't know yet ask to be let in, and a Venus user approves
 * or denies them from the panel, as `venus allow` and `venus deny` do from the console. The server sends the
 * list when asked and again to every live session whenever it changes.
 */

/** A client waiting to be let in. [id] is the player's UUID, which names the request. */
@Serializable
data class AccessRequestEntry(
    val id: String,
    @SerialName("player_name") val playerName: String,
    /** The fingerprint of the key the client asks with, e.g. SHA256:... */
    val fingerprint: String,
    /** Epoch milliseconds. */
    @SerialName("requested_at") val requestedAt: Long,
) {
    init {
        require(id.length <= MAX_REQUEST_ID_LENGTH) { "id is too long" }
        require(playerName.length <= MAX_ACCESS_NAME_LENGTH) { "player_name is too long" }
        require(fingerprint.length <= MAX_ACCESS_FINGERPRINT_LENGTH) { "fingerprint is too long" }
    }
}

@Serializable
data class AccessRequestsGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** The waiting requests, oldest first. [requestId] is empty when the server sends it because the list changed. */
@Serializable
data class AccessRequestsPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val requests: List<AccessRequestEntry>,
) {
    init {
        require(requests.size <= MAX_ACCESS_REQUESTS) { "requests must have at most $MAX_ACCESS_REQUESTS items" }
    }
}

/** Lets the client of request [id] in ([allow]) or turns it away. */
@Serializable
data class AccessDecisionPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val id: String,
    val allow: Boolean,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(id.isNotBlank() && id.length <= MAX_REQUEST_ID_LENGTH) { "id is invalid" }
    }
}

@Serializable
data class AccessResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val success: Boolean,
    val message: String,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

const val MAX_ACCESS_REQUESTS = 32
const val MAX_ACCESS_NAME_LENGTH = 64
const val MAX_ACCESS_FINGERPRINT_LENGTH = 128
