package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.ChatEntry
import dev.ilgax.venus.protocol.ChatMessagesPacket
import dev.ilgax.venus.protocol.ChatResultPacket
import dev.ilgax.venus.protocol.MAX_CHAT_HISTORY

/** What the Console page's Chat tab knows: the chat the server sent, and how much of it has been seen. */
object ChatState {
    @Volatile
    var view: ChatView = ChatView()
        private set

    private val lock = Any()

    /** The panel asked for the chat. */
    fun subscribed() {
        synchronized(lock) { view = view.copy(subscribed = true) }
    }

    /** The session ended, so the server has forgotten the subscription. */
    fun unsubscribed() {
        synchronized(lock) { if (view.subscribed) view = view.copy(subscribed = false) }
    }

    fun update(packet: ChatMessagesPacket) {
        synchronized(lock) {
            val current = view
            val kept = if (packet.reset) emptyList() else current.messages
            val last = kept.lastOrNull()?.id ?: 0L
            val messages = (kept + packet.messages.filter { it.id > last }).takeLast(MAX_CHAT_HISTORY)
            // What was said before the subscription isn't news. A server restart starts the ids again.
            val newest = messages.lastOrNull()?.id ?: 0L
            val seen = if (packet.history) newest else current.seenId
            view = current.copy(messages = messages, seenId = seen, loaded = true, error = null)
        }
    }

    /** Everything now held has been looked at. */
    fun markSeen() {
        synchronized(lock) {
            val newest = view.messages.lastOrNull()?.id ?: return
            if (newest != view.seenId) view = view.copy(seenId = newest)
        }
    }

    fun updateResult(result: ChatResultPacket) {
        synchronized(lock) { view = view.copy(result = result) }
    }

    /** The server couldn't answer: a refused message, or (without [requestId]) the subscription. */
    fun updateError(
        requestId: String?,
        message: String,
    ) {
        synchronized(lock) {
            view =
                if (requestId == null) {
                    view.copy(loaded = true, error = message)
                } else {
                    view.copy(result = ChatResultPacket("chat_result", requestId, false, message))
                }
        }
    }

    fun reset() {
        synchronized(lock) { view = ChatView() }
    }
}

data class ChatView(
    val messages: List<ChatEntry> = emptyList(),
    val subscribed: Boolean = false,
    /** Whether any chat has arrived, so an empty list means nothing was said. */
    val loaded: Boolean = false,
    /** The newest entry that has been looked at. */
    val seenId: Long = 0,
    /** The answer to the latest message sent. */
    val result: ChatResultPacket? = null,
    val error: String? = null,
) {
    val unread: Int get() = messages.count { it.id > seenId }
}
