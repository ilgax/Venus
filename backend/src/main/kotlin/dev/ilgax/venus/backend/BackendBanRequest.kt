package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.MAX_REASON_LENGTH
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** What a `set_blocked` action asks for: ban or unban, and for a ban why and for how long. */
data class BackendBanRequest(
    val banned: Boolean,
    val reason: String? = null,
    /** Null for a permanent ban. */
    val durationMinutes: Long? = null,
) {
    /** When the ban ends, as epoch milliseconds, or null when it never does. */
    fun expiresAt(now: Long): Long? = durationMinutes?.let { now + it * 60_000L }

    /** What the banned player sees, and what the ban list records. */
    fun reasonOrDefault(): String = reason ?: DEFAULT_REASON

    companion object {
        const val DEFAULT_REASON = "Banned by Venus."

        /** Reads the old plain boolean or the `{"banned":true,"reason":..,"duration_minutes":..}` form; null when it is neither. */
        fun parse(value: JsonElement?): BackendBanRequest? =
            when (value) {
                is JsonObject -> {
                    val banned = (value["banned"] as? JsonPrimitive)?.booleanOrNull ?: true
                    val reason =
                        (value["reason"] as? JsonPrimitive)
                            ?.contentOrNull
                            ?.trim()
                            ?.take(MAX_REASON_LENGTH)
                            ?.takeIf { it.isNotEmpty() }
                    val minutes = (value["duration_minutes"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
                    BackendBanRequest(banned, reason, minutes)
                }
                is JsonPrimitive -> value.booleanOrNull?.let { BackendBanRequest(it) }
                else -> null
            }
    }
}
