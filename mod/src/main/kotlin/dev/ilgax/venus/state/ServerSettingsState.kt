package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsResultPacket

/** What the Server Settings page knows: the server's last answer about server.properties and the answer to the last change. */
object ServerSettingsState {
    @Volatile
    var status: ServerSettingsView = ServerSettingsView()
        private set

    @Volatile
    var result: ServerSettingsResultPacket? = null
        private set

    private val lock = Any()

    fun beginStatus(requestId: String) {
        synchronized(lock) {
            status = status.copy(requestId = requestId)
        }
    }

    fun updateStatus(packet: ServerSettingsPacket) {
        synchronized(lock) {
            if (packet.requestId != status.requestId) return
            status = ServerSettingsView(packet.requestId, packet)
        }
    }

    fun updateResult(packet: ServerSettingsResultPacket) {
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
                status = status.copy(error = message)
            } else {
                result = ServerSettingsResultPacket("server_settings_result", requestId, false, message)
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            status = ServerSettingsView()
            result = null
        }
    }
}

data class ServerSettingsView(
    val requestId: String? = null,
    /** The last answer; kept while a newer request is on its way. */
    val packet: ServerSettingsPacket? = null,
    val error: String? = null,
)
