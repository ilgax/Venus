package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.protocol.ProfilerStatusPacket

/** What the Profiler page knows: the server's last status answer and the answer to the last button. */
object ProfilerState {
    @Volatile
    var status: ProfilerStatusView = ProfilerStatusView()
        private set

    @Volatile
    var result: ProfilerResultPacket? = null
        private set

    private val lock = Any()

    fun beginStatus(requestId: String) {
        synchronized(lock) {
            status = status.copy(requestId = requestId, loading = true)
        }
    }

    fun updateStatus(packet: ProfilerStatusPacket) {
        synchronized(lock) {
            if (packet.requestId != status.requestId) return
            status = ProfilerStatusView(packet.requestId, packet, receivedAt = System.currentTimeMillis())
        }
    }

    fun updateResult(packet: ProfilerResultPacket) {
        synchronized(lock) {
            result = packet
        }
    }

    /** A request the server couldn't answer: fail whatever was waiting on it. */
    fun updateError(
        requestId: String,
        message: String,
    ) {
        synchronized(lock) {
            if (requestId == status.requestId) {
                status = status.copy(loading = false, error = message)
            } else {
                result = ProfilerResultPacket("profiler_result", requestId, "", false, message)
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            status = ProfilerStatusView()
            result = null
        }
    }
}

data class ProfilerStatusView(
    val requestId: String? = null,
    /** The last answer; kept while a newer request is on its way. */
    val packet: ProfilerStatusPacket? = null,
    /** When [packet] arrived, to count a timed profile down between answers. */
    val receivedAt: Long = 0L,
    val loading: Boolean = false,
    val error: String? = null,
) {
    val loaded: Boolean get() = packet != null
}
