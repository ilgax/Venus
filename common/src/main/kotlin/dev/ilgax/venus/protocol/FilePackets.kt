package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FileRootsGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    /** Also list roots whose folder is missing, marked [FileRootPacket.available] false. Only honoured for root setup. */
    @SerialName("include_unavailable") val includeUnavailable: Boolean = false,
)

@Serializable
data class FileRootPacket(
    val id: String,
    val label: String,
    val writable: Boolean,
    /** The configured path, relative to the server folder unless set by hand. Sent only when [FileRootsPacket.canManage]. */
    val path: String? = null,
    /** False when the root's folder is missing; such roots are only sent when asked for, for root setup. */
    val available: Boolean = true,
)

@Serializable
data class FileRootsPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val roots: List<FileRootPacket>,
    /** Whether this client may add, edit and remove roots with [FileRootSavePacket]. */
    @SerialName("can_manage") val canManage: Boolean = false,
)

/**
 * Adds, edits ([action] "save") or removes ([action] "remove") a file root. A save without an
 * existing [id] adds a new root. Answered with a [FileActionResultPacket].
 */
@Serializable
data class FileRootSavePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    val id: String? = null,
    val label: String = "",
    val path: String = "",
    val writable: Boolean = false,
) {
    init {
        require(label.length <= MAX_FILE_ROOT_LABEL_LENGTH) { "label is too long" }
        require(path.length <= MAX_FILE_PATH_LENGTH) { "path is too long" }
    }
}

@Serializable
data class FileListGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("root_id") val rootId: String,
    val path: String = "",
    val offset: Int = 0,
    val limit: Int = MAX_FILE_LIST_ENTRIES,
    /** The previous page's [FileListPacket.nextAfter]. When set, the page starts after that entry and [offset] is ignored. */
    val after: String? = null,
) {
    init {
        require(path.length <= MAX_FILE_PATH_LENGTH) { "path is too long" }
        require(after == null || after.length <= MAX_FILE_PATH_LENGTH) { "after is too long" }
        require(offset >= 0) { "offset must be non-negative" }
        require(limit in 1..MAX_FILE_LIST_ENTRIES) { "limit must be in 1..$MAX_FILE_LIST_ENTRIES" }
    }
}

@Serializable
data class FileEntryPacket(
    val name: String,
    val path: String,
    val kind: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("modified_at") val modifiedAt: Long,
    val editable: Boolean,
)

@Serializable
data class FileListPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("root_id") val rootId: String,
    val path: String,
    val entries: List<FileEntryPacket>,
    @SerialName("next_offset") val nextOffset: Int? = null,
    /** Cursor for the next page, sent back as [FileListGetPacket.after]. Older servers leave it out. */
    @SerialName("next_after") val nextAfter: String? = null,
) {
    init {
        require(entries.size <= MAX_FILE_LIST_ENTRIES) { "entries must have at most $MAX_FILE_LIST_ENTRIES items" }
    }
}

@Serializable
data class FileActionPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("root_id") val rootId: String,
    val action: String,
    val path: String,
    val destination: String? = null,
    val overwrite: Boolean = false,
) {
    init {
        require(path.length <= MAX_FILE_PATH_LENGTH) { "path is too long" }
        require(destination == null || destination.length <= MAX_FILE_PATH_LENGTH) { "destination is too long" }
    }
}

@Serializable
data class FileActionResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val success: Boolean,
    val code: String,
    val message: String,
)

@Serializable
data class FileUploadStartPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("root_id") val rootId: String,
    val path: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    val overwrite: Boolean = false,
    @SerialName("expected_sha256") val expectedSha256: String? = null,
) {
    init {
        require(path.length <= MAX_FILE_PATH_LENGTH) { "path is too long" }
        require(sizeBytes >= 0) { "size_bytes must be non-negative" }
    }
}

@Serializable
data class FileDownloadStartPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("root_id") val rootId: String,
    val path: String,
) {
    init {
        require(path.length <= MAX_FILE_PATH_LENGTH) { "path is too long" }
    }
}

@Serializable
data class FileTransferReadyPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("transfer_id") val transferId: String,
    val direction: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("chunk_bytes") val chunkBytes: Int = FILE_CHUNK_BYTES,
    @SerialName("window_chunks") val windowChunks: Int = FILE_WINDOW_CHUNKS,
)

@Serializable
data class FileChunkPacket(
    val type: String,
    @SerialName("transfer_id") val transferId: String,
    val offset: Long,
    val data: String,
) {
    init {
        require(offset >= 0) { "offset must be non-negative" }
        require(data.isNotEmpty()) { "chunk data must not be empty" }
        require(data.length <= FILE_CHUNK_BASE64_MAX) { "chunk data is too long" }
    }
}

@Serializable
data class FileAckPacket(
    val type: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("next_offset") val nextOffset: Long,
)

@Serializable
data class FileFinishPacket(
    val type: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    val sha256: String,
)

@Serializable
data class FileTransferResultPacket(
    val type: String,
    @SerialName("transfer_id") val transferId: String,
    val success: Boolean,
    val code: String,
    val message: String,
    val sha256: String? = null,
)

@Serializable
data class FileCancelPacket(
    val type: String,
    @SerialName("transfer_id") val transferId: String,
    val reason: String = "cancelled",
)

const val MAX_FILE_PATH_LENGTH = 1024
const val MAX_FILE_ROOT_LABEL_LENGTH = 64
const val MAX_FILE_ROOTS = 32
const val MAX_FILE_LIST_ENTRIES = 50
const val FILE_CHUNK_BYTES = 8192
const val FILE_WINDOW_CHUNKS = 16
const val FILE_CHUNK_BASE64_MAX = 10_924
const val MAX_EDITABLE_FILE_BYTES = 1_048_576L
