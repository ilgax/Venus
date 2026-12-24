package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Backups page: zips the parts of the server folder the panel picked into the backups folder,
 * while the server keeps running (saving is paused and flushed first). Old backups are pruned to
 * the newest few unless kept. Scheduling is an Events "backup" action.
 */

/** Something at the top of the server folder a backup can include. */
@Serializable
data class BackupItem(
    /** The name in the server folder, e.g. world or server.properties. */
    val path: String,
    /** world, config, folder or file. */
    val kind: String,
    val directory: Boolean,
)

/** What a backup includes and how many are kept. The panel edits these; the server stores them. */
@Serializable
data class BackupSettings(
    /** Top-level names in the server folder; ones that disappear are skipped. */
    val selection: List<String> = emptyList(),
    /** Jars are left out unless this is on, so plugins and mods folders keep only their configs. */
    @SerialName("include_jars") val includeJars: Boolean = false,
    /** How many backups to keep, besides the kept ones. */
    val keep: Int = DEFAULT_BACKUPS_KEPT,
    /** 0 for no cap; otherwise the oldest unkept backups go until the folder fits. */
    @SerialName("max_total_mb") val maxTotalMb: Long = 0,
)

/** A finished backup in the backups folder. */
@Serializable
data class BackupEntry(
    /** The zip's file name. */
    val name: String,
    /** Epoch milliseconds. */
    @SerialName("created_at") val createdAt: Long,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("started_by") val startedBy: String = "",
    /** Never pruned. */
    val kept: Boolean = false,
    val files: Int = 0,
    /** Files that couldn't be read and were left out. */
    val skipped: Int = 0,
)

/** The backup being made. */
@Serializable
data class BackupRunPacket(
    val name: String,
    @SerialName("started_by") val startedBy: String,
    @SerialName("started_at") val startedAt: Long,
    /** See [BACKUP_STATES]. */
    val state: String,
    @SerialName("bytes_done") val bytesDone: Long = 0,
    @SerialName("bytes_total") val bytesTotal: Long = 0,
    @SerialName("files_done") val filesDone: Int = 0,
    @SerialName("files_total") val filesTotal: Int = 0,
    val message: String = "",
)

@Serializable
data class BackupStatusGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** Everything the page shows. [backups] is newest first and may be cut short to fit; [total] counts them all. */
@Serializable
data class BackupStatusPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val settings: BackupSettings,
    val items: List<BackupItem>,
    val backups: List<BackupEntry>,
    val total: Int = backups.size,
    val active: BackupRunPacket? = null,
    /** The last backup that failed since the server started, so the page can say why. */
    @SerialName("last_failure") val lastFailure: String? = null,
    /** The backups folder as configured, e.g. backups. */
    val directory: String = "",
    @SerialName("free_bytes") val freeBytes: Long? = null,
    @SerialName("total_bytes") val totalBytes: Long = 0,
    /** A restore that is waiting or has just run; absent from a server that can't restore. */
    val restore: BackupRestoreState? = null,
)

@Serializable
data class BackupSettingsSavePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val settings: BackupSettings,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** start (a backup now), delete, keep, unkeep or restore (a backup by [name]), restore_cancel or restore_dismiss. */
@Serializable
data class BackupActionPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    val name: String = "",
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(action in BACKUP_ACTIONS) { "action is invalid" }
        require(name.length <= MAX_BACKUP_NAME_LENGTH) { "name is too long" }
    }
}

@Serializable
data class BackupResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    val success: Boolean,
    val message: String,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

const val BACKUP_ITEM_WORLD = "world"
const val BACKUP_ITEM_CONFIG = "config"
const val BACKUP_ITEM_FOLDER = "folder"
const val BACKUP_ITEM_FILE = "file"

const val BACKUP_STATE_PREPARING = "preparing"
const val BACKUP_STATE_ZIPPING = "zipping"
val BACKUP_STATES: List<String> = listOf(BACKUP_STATE_PREPARING, BACKUP_STATE_ZIPPING)

val BACKUP_ACTIONS: Set<String> = setOf("start", "delete", "keep", "unkeep", "restore", "restore_cancel", "restore_dismiss")

const val DEFAULT_BACKUPS_KEPT: Int = 10
const val MAX_BACKUPS_KEPT: Int = 1_000
const val MAX_BACKUP_SELECTION: Int = 256
const val MAX_BACKUP_NAME_LENGTH: Int = 128

/** Why [settings] can't be saved, worded for the panel, or null when they can. */
fun backupSettingsProblem(settings: BackupSettings): String? {
    if (settings.selection.isEmpty()) return "Pick at least one thing to back up."
    if (settings.selection.size > MAX_BACKUP_SELECTION) return "Too many things picked."
    if (settings.selection.any {
            it.isBlank() || it.length > MAX_BACKUP_NAME_LENGTH || '/' in it || '\\' in it || it == "." || it == ".."
        }
    ) {
        return "A picked name is invalid."
    }
    if (settings.keep !in 1..MAX_BACKUPS_KEPT) return "Keep 1 to $MAX_BACKUPS_KEPT backups."
    if (settings.maxTotalMb < 0) return "The size cap can't be negative."
    return null
}
