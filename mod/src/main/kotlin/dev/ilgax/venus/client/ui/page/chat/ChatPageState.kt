package dev.ilgax.venus.client.ui.page.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.protocol.MAX_CHAT_MESSAGE_LENGTH
import dev.ilgax.venus.state.ChatView

/** What the Chat tab reads from the live session; tests use a fake. */
interface ChatSession {
    val active: Boolean

    /** Whether the server has the Chat tab. */
    val supported: Boolean
    val view: ChatView

    /** Everything held has been looked at. */
    fun markSeen()

    /** The session ended. */
    fun unsubscribed()
}

enum class ChatScreen { INACTIVE, UNSUPPORTED, READY }

/** Everything the Chat tab knows and does apart from drawing it. */
class ChatPageState(
    private val session: ChatSession,
    private val subscribe: () -> Unit,
    /** Sends a message; returns the request id. */
    private val sendMessage: (String) -> String,
    /** Opens a player's profile on the Players page. */
    val openPlayer: (String) -> Unit = {},
) {
    var screen by mutableStateOf(ChatScreen.INACTIVE)
        private set
    var view by mutableStateOf(ChatView())
        private set
    var draft by mutableStateOf("")
        private set

    /** Why the message in the box can't be sent or wasn't. */
    var refusal by mutableStateOf<String?>(null)
        private set

    /** The log's scroll position; follows the newest line until the user scrolls up. */
    val list = LazyListState(follow = true, resumeAtBottom = true)

    private var pending: String? = null
    private var pendingText = ""

    /** Copies the session into state, once a frame; [showing] is whether the Chat tab is the open one. */
    fun poll(showing: Boolean) {
        screen =
            when {
                !session.active -> ChatScreen.INACTIVE
                !session.supported -> ChatScreen.UNSUPPORTED
                else -> ChatScreen.READY
            }
        if (screen == ChatScreen.INACTIVE) session.unsubscribed()
        if (screen == ChatScreen.READY && !session.view.subscribed) subscribe()
        if (showing) session.markSeen()
        view = session.view
        val result = view.result
        if (result != null && result.requestId == pending) {
            pending = null
            if (!result.success) {
                refusal = result.message
                // Nothing typed since: the refused message comes back to be mended.
                if (draft.isEmpty()) draft = pendingText
            }
        }
    }

    fun updateDraft(value: String) {
        if (value == draft) return
        draft = value
        refusal = if (value.trimStart().startsWith("/")) SLASH_HINT else null
    }

    val canSend: Boolean get() = screen == ChatScreen.READY && draft.isNotBlank() && pending == null

    fun send() {
        if (!canSend) return
        val message = draft.trim()
        if (message.startsWith("/")) {
            refusal = SLASH_HINT
            return
        }
        pendingText = message.take(MAX_CHAT_MESSAGE_LENGTH)
        pending = sendMessage(pendingText)
        draft = ""
        refusal = null
        list.setFollow(true)
    }

    companion object {
        const val SLASH_HINT = "Commands aren't run from chat. Use the Live tab."
    }
}
