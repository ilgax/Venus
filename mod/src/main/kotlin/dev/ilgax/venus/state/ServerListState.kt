package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.ServerListPacket

/** The newest answers to list requests; the page keeps track of which of them it asked for. */
object ServerListState {
    @Volatile
    var latest: ServerListPacket? = null
        private set

    /** The request id and message of the newest list request the server couldn't answer. */
    @Volatile
    var failure: Pair<String, String>? = null
        private set

    fun update(packet: ServerListPacket) {
        latest = packet
    }

    fun updateError(
        requestId: String,
        message: String,
    ) {
        failure = requestId to message
    }

    fun reset() {
        latest = null
        failure = null
    }
}
