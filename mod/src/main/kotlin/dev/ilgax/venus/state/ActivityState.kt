package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.protocol.ActivityListPacket

/** What the Activity page knows: the pages it has fetched of the server's log, newest first. */
object ActivityState {
    @Volatile
    var view: ActivityView = ActivityView()
        private set

    private val lock = Any()

    /** Starts a request; [append] adds the answer after what is shown, otherwise it replaces it. */
    fun begin(
        requestId: String,
        append: Boolean,
    ) {
        synchronized(lock) {
            view = view.copy(requestId = requestId, append = append, loading = true, error = null)
        }
    }

    fun update(packet: ActivityListPacket) {
        synchronized(lock) {
            val current = view
            if (packet.requestId != current.requestId) return
            val entries =
                if (current.append) {
                    val known = current.entries.mapTo(HashSet()) { it.id }
                    current.entries + packet.entries.filter { it.id !in known }
                } else {
                    packet.entries
                }
            view = current.copy(entries = entries, nextBeforeId = packet.nextBeforeId, loading = false, loaded = true)
        }
    }

    /** A request the server couldn't answer. */
    fun updateError(
        requestId: String,
        message: String,
    ) {
        synchronized(lock) {
            if (requestId != view.requestId) return
            view = view.copy(loading = false, error = message)
        }
    }

    fun reset() {
        synchronized(lock) {
            view = ActivityView()
        }
    }
}

data class ActivityView(
    val requestId: String? = null,
    val append: Boolean = false,
    val entries: List<ActivityEntry> = emptyList(),
    /** Ask for older entries with this as `before_id`; null when the log has no more. */
    val nextBeforeId: Long? = null,
    val loading: Boolean = false,
    /** Whether any answer has come in since the last reset. */
    val loaded: Boolean = false,
    val error: String? = null,
)
