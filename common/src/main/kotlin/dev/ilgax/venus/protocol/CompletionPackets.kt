package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Most suggestions one `command_completions` answer carries. */
const val MAX_COMPLETIONS: Int = 64

/** The client asks how [command], typed so far in the console, could go on (the Tab key). */
@Serializable
data class CommandCompletePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val command: String,
) {
    init {
        require(
            requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH,
        ) { "request_id must be 1..$MAX_REQUEST_ID_LENGTH chars" }
        require(command.length <= MAX_COMMAND_LENGTH) { "command must be at most $MAX_COMMAND_LENGTH chars" }
    }
}

/**
 * The server's answer to a [CommandCompletePacket]: whole command lines, each [command] with its
 * last word completed one way, in the order the server suggests them.
 */
@Serializable
data class CommandCompletionsPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val command: String,
    val suggestions: List<String>,
) {
    init {
        require(
            requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH,
        ) { "request_id must be 1..$MAX_REQUEST_ID_LENGTH chars" }
        require(suggestions.size <= MAX_COMPLETIONS) { "at most $MAX_COMPLETIONS suggestions" }
        require(suggestions.all { it.length <= MAX_COMMAND_LENGTH }) { "suggestions must be at most $MAX_COMMAND_LENGTH chars" }
    }
}
