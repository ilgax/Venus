package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Console page's Chat tab. The server keeps the newest chat in memory only; `chat_subscribe` sends it
 * and then everything new. `chat_send` says something to everyone from the panel.
 */

/** One line of chat. */
@Serializable
data class ChatEntry(
    /** Grows with every entry until the server restarts. */
    val id: Long,
    /** Epoch milliseconds. */
    val time: Long,
    /** One of [CHAT_KIND_CHAT], [CHAT_KIND_PANEL], [CHAT_KIND_JOIN], [CHAT_KIND_LEAVE], [CHAT_KIND_DEATH], [CHAT_KIND_SAY]. */
    val kind: String,
    /** Who it is from or about; empty for a broadcast nobody is named in. */
    val name: String,
    val uuid: String? = null,
    /** What was said; for the other kinds the whole line as players saw it. */
    val text: String,
) {
    init {
        require(name.length <= MAX_CHAT_NAME_LENGTH) { "name is too long" }
        require(text.length <= MAX_CHAT_TEXT_LENGTH) { "text is too long" }
    }
}

@Serializable
data class ChatSubscribePacket(
    val type: String,
)

/**
 * Chat lines, oldest first. [history] marks what was said before the subscription; its first packet has
 * [reset] set and replaces what the panel holds.
 */
@Serializable
data class ChatMessagesPacket(
    val type: String,
    val messages: List<ChatEntry>,
    val history: Boolean = false,
    val reset: Boolean = false,
)

/** Says [message] to everyone on the server. */
@Serializable
data class ChatSendPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val message: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(message.length <= MAX_CHAT_MESSAGE_LENGTH) { "message is too long" }
    }
}

@Serializable
data class ChatResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val success: Boolean,
    val message: String,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message is too long" }
    }
}

const val CHAT_KIND_CHAT = "chat"
const val CHAT_KIND_PANEL = "panel"
const val CHAT_KIND_JOIN = "join"
const val CHAT_KIND_LEAVE = "leave"
const val CHAT_KIND_DEATH = "death"
const val CHAT_KIND_SAY = "say"

/** How many lines the server and the panel keep. */
const val MAX_CHAT_HISTORY = 500
const val MAX_CHAT_NAME_LENGTH = 64
const val MAX_CHAT_TEXT_LENGTH = 512

/** The longest message the panel can send, the same as the game's chat box. */
const val MAX_CHAT_MESSAGE_LENGTH = 256
