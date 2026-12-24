package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Restoring a backup. The panel asks what a backup would replace, then sends a `restore` backup action.
 * The server makes a safety backup and writes down the restore, which happens at the next server start,
 * before the worlds load. `restore_cancel` calls it off and `restore_dismiss` clears the last result.
 */

@Serializable
data class BackupRestorePreviewPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val name: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(name.length <= MAX_BACKUP_NAME_LENGTH) { "name is too long" }
    }
}

/** What restoring [name] would replace, from the zip's contents. [success] is false when it can't be restored. */
@Serializable
data class BackupRestoreInfoPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val name: String,
    val success: Boolean,
    /** Why it can't be restored. */
    val message: String = "",
    /** World folders, replaced whole. */
    val worlds: List<String> = emptyList(),
    /** Other top-level folders, whose files are overwritten. */
    val folders: List<String> = emptyList(),
    /** Top-level files, overwritten. */
    val files: List<String> = emptyList(),
    /** Files that couldn't be read when the backup was made, so it doesn't have them. */
    val skipped: Int = 0,
)

/** The restore that is being prepared or waits for the restart, or how the last one ended. */
@Serializable
data class BackupRestoreState(
    /** The backup's file name. */
    val name: String,
    /** See [RESTORE_PREPARING] and the values beside it. */
    val state: String,
    @SerialName("requested_by") val requestedBy: String = "",
    @SerialName("requested_at") val requestedAt: Long = 0,
    @SerialName("finished_at") val finishedAt: Long = 0,
    /** Why it failed, or what to know about a finished one. */
    val message: String = "",
    @SerialName("safety_backup") val safetyBackup: String = "",
)

const val RESTORE_PREPARING = "preparing"
const val RESTORE_PENDING = "pending"
const val RESTORE_DONE = "restored"
const val RESTORE_FAILED = "failed"

/** The most names of one kind a preview lists. */
const val MAX_RESTORE_NAMES = 256
