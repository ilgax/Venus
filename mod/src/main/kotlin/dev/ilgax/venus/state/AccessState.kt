package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.AccessRequestEntry
import dev.ilgax.venus.protocol.AccessRequestsPacket
import dev.ilgax.venus.protocol.AccessResultPacket

/** What the Access page knows: the clients waiting to be let in, and the answer to the last decision. */
object AccessState {
    /** The waiting requests, oldest first; the server sends them again whenever they change. */
    @Volatile
    var requests: List<AccessRequestEntry> = emptyList()
        private set

    /** Whether the list has been asked for in this session. */
    @Volatile
    var asked: Boolean = false
        private set

    @Volatile
    var result: AccessResultPacket? = null
        private set

    fun begin() {
        asked = true
    }

    fun update(packet: AccessRequestsPacket) {
        requests = packet.requests
    }

    fun updateResult(packet: AccessResultPacket) {
        result = packet
    }

    fun reset() {
        requests = emptyList()
        asked = false
        result = null
    }
}
