package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Starts a long file operation ([operation] is one of the `FILE_TASK_` names) on [paths] in [rootId].
 * [destination] is the folder to copy or move into, the zip to make, or the folder to unzip into, in
 * [destinationRootId] (empty for [rootId]). Answered with [FileTaskPacket]s, or a [FileActionResultPacket]
 * when it can't start at all.
 *
 * Names that are already taken come back in a `conflicts` answer with nothing changed; the client then
 * sends the request again with a choice per name in [resolutions], or one for all of them in [resolveAll].
 */
@Serializable
data class FileTaskStartPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val operation: String,
    @SerialName("root_id") val rootId: String,
    val paths: List<String>,
    @SerialName("destination_root_id") val destinationRootId: String = "",
    val destination: String = "",
    /** The taken name to one of the `FILE_CONFLICT_` choices. */
    val resolutions: Map<String, String> = emptyMap(),
    @SerialName("resolve_all") val resolveAll: String? = null,
) {
    init {
        require(paths.size in 1..MAX_FILE_TASK_PATHS) { "paths must have 1..$MAX_FILE_TASK_PATHS items" }
        require(paths.all { it.length <= MAX_FILE_PATH_LENGTH }) { "path is too long" }
        require(destination.length <= MAX_FILE_PATH_LENGTH) { "destination is too long" }
        require(resolutions.size <= MAX_FILE_TASK_PATHS) { "too many resolutions" }
    }
}

/** Stops the sender's file operation or search started as [requestId]. */
@Serializable
data class FileTaskCancelPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
)

/** How a file operation is going: [state] is `running`, `conflicts`, `done`, `cancelled` or `failed`. */
@Serializable
data class FileTaskPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val state: String,
    val files: Int = 0,
    @SerialName("total_files") val totalFiles: Int = 0,
    val bytes: Long = 0,
    @SerialName("total_bytes") val totalBytes: Long = 0,
    /** The taken names to ask about, with state `conflicts`. */
    val conflicts: List<String> = emptyList(),
    /** The summary once it ended. */
    val message: String = "",
    /** The first few things that went wrong. */
    val errors: List<String> = emptyList(),
    val failed: Int = 0,
)

/** Searches [path] and below for [query]; [mode] is [FILE_SEARCH_NAMES] or [FILE_SEARCH_CONTENTS]. */
@Serializable
data class FileSearchPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("root_id") val rootId: String,
    val path: String = "",
    val query: String,
    val mode: String,
) {
    init {
        require(path.length <= MAX_FILE_PATH_LENGTH) { "path is too long" }
        require(query.length in 1..MAX_FILE_SEARCH_QUERY) { "query must be 1..$MAX_FILE_SEARCH_QUERY characters" }
    }
}

/** One match. [line] counts from 1 and is 0 for a name match. */
@Serializable
data class FileSearchHit(
    val path: String,
    val kind: String,
    val line: Int = 0,
    val snippet: String = "",
)

/** Matches as they are found. With [done] the search ended, early when [stopped] says why (a `FILE_SEARCH_STOPPED_` name). */
@Serializable
data class FileSearchResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val hits: List<FileSearchHit> = emptyList(),
    val done: Boolean = false,
    val stopped: String = "",
    val scanned: Int = 0,
    @SerialName("skipped_binary") val skippedBinary: Int = 0,
    @SerialName("skipped_large") val skippedLarge: Int = 0,
    @SerialName("skipped_unreadable") val skippedUnreadable: Int = 0,
)

const val FILE_TASK_COPY = "copy"
const val FILE_TASK_MOVE = "move"
const val FILE_TASK_ZIP = "zip"
const val FILE_TASK_UNZIP = "unzip"
const val FILE_TASK_DELETE = "delete"

const val FILE_CONFLICT_REPLACE = "replace"
const val FILE_CONFLICT_KEEP_BOTH = "keep_both"
const val FILE_CONFLICT_SKIP = "skip"

const val FILE_SEARCH_NAMES = "names"
const val FILE_SEARCH_CONTENTS = "contents"

const val FILE_SEARCH_STOPPED_RESULTS = "results"
const val FILE_SEARCH_STOPPED_TIME = "time"
const val FILE_SEARCH_STOPPED_FILES = "files"
const val FILE_SEARCH_STOPPED_CANCELLED = "cancelled"

/** As many as one folder page lists, which is as many as can be picked at once. */
const val MAX_FILE_TASK_PATHS = MAX_FILE_LIST_ENTRIES
const val MAX_FILE_SEARCH_QUERY = 200
const val MAX_FILE_SEARCH_HITS = 200
