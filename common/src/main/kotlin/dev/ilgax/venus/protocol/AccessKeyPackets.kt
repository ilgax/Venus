package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The approved keys on the Access page: who Venus lets in, when each key was last used, and revoking one
 * as `venus revoke` does from the console. Only fingerprints go over the wire, never the keys themselves.
 */

/** One approved key. Times are epoch milliseconds; null is unknown. */
@Serializable
data class AccessKeyEntry(
    val fingerprint: String,
    /** The name the client claimed when it was approved; empty when unknown. */
    @SerialName("player_name") val playerName: String,
    @SerialName("approved_at") val approvedAt: Long? = null,
    /** A Venus user's name, or "console". */
    @SerialName("approved_by") val approvedBy: String? = null,
    @SerialName("last_used") val lastUsed: Long? = null,
    /** A Venus session is signed in with this key right now. */
    val online: Boolean = false,
    /** The key the asking session signed in with. */
    val you: Boolean = false,
) {
    init {
        require(fingerprint.length <= MAX_ACCESS_FINGERPRINT_LENGTH) { "fingerprint is too long" }
        require(playerName.length <= MAX_ACCESS_NAME_LENGTH) { "player_name is too long" }
        require(approvedBy == null || approvedBy.length <= MAX_ACCESS_NAME_LENGTH) { "approved_by is too long" }
    }
}

@Serializable
data class AccessKeysGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** The approved keys. [total] counts them all, also those a long list leaves out. */
@Serializable
data class AccessKeysPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val keys: List<AccessKeyEntry>,
    val total: Int,
) {
    init {
        require(keys.size <= MAX_ACCESS_KEYS) { "keys must have at most $MAX_ACCESS_KEYS items" }
    }
}

/** Revokes the key with [fingerprint]; answered with an [AccessResultPacket]. */
@Serializable
data class AccessRevokePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val fingerprint: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(fingerprint.isNotBlank() && fingerprint.length <= MAX_ACCESS_FINGERPRINT_LENGTH) { "fingerprint is invalid" }
    }
}

const val MAX_ACCESS_KEYS = 100
