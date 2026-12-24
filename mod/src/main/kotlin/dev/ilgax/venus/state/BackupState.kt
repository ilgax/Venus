package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.BackupStatusPacket

/** What the Backups page knows: the server's last status answer and the answer to the last change. */
object BackupState {
    @Volatile
    var status: BackupStatusView = BackupStatusView()
        private set

    @Volatile
    var result: BackupResultPacket? = null
        private set

    /** What the newest preview said a restore would replace. */
    @Volatile
    var restorePreview: BackupRestoreInfoPacket? = null
        private set

    private val lock = Any()

    fun updateRestorePreview(packet: BackupRestoreInfoPacket) {
        synchronized(lock) {
            restorePreview = packet
        }
    }

    fun beginStatus(requestId: String) {
        synchronized(lock) {
            status = status.copy(requestId = requestId)
        }
    }

    fun updateStatus(packet: BackupStatusPacket) {
        synchronized(lock) {
            if (packet.requestId != status.requestId) return
            status = BackupStatusView(packet.requestId, packet)
        }
    }

    fun updateResult(packet: BackupResultPacket) {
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
                result = BackupResultPacket("backup_result", requestId, "", false, message)
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            status = BackupStatusView()
            result = null
            restorePreview = null
        }
    }
}

data class BackupStatusView(
    val requestId: String? = null,
    /** The last answer; kept while a newer request is on its way. */
    val packet: BackupStatusPacket? = null,
    val error: String? = null,
)
