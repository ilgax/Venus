package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Console page's Logs tab: the files in the server's logs/ and crash-reports/ folders, read-only.
 * The panel names a file only by the [LogFileEntry.id] the server listed. A page of lines is filtered
 * and searched on the server; answers come in parts that each fit in a packet.
 */

@Serializable
data class LogFileEntry(
    val id: String,
    val name: String,
    /** One of [LOG_KIND_LATEST], [LOG_KIND_LOG], [LOG_KIND_DEBUG], [LOG_KIND_CRASH]. */
    val kind: String,
    /** Bytes on disk (compressed for a .gz file). */
    val size: Long,
    /** Epoch milliseconds. */
    val modified: Long,
)

@Serializable
data class LogFilesGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** The files, newest first; [done] marks the last part. */
@Serializable
data class LogFilesPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val files: List<LogFileEntry>,
    val done: Boolean = true,
)

/**
 * Asks for a page of [file]'s lines that pass [level] (0 all, 1 warnings and errors, 2 errors) and contain
 * [query]. [from] is the first matching line wanted, [before] asks for the page that ends before that
 * match; with neither the page is the last one.
 */
@Serializable
data class LogReadPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val file: String,
    val from: Int? = null,
    val before: Int? = null,
    val level: Int = 0,
    val query: String = "",
    val limit: Int = MAX_LOG_PAGE_LINES,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(file.length <= MAX_LOG_FILE_ID_LENGTH) { "file is invalid" }
        require(from == null || from >= 0) { "from is invalid" }
        require(before == null || before >= 0) { "before is invalid" }
        require(level in 0..2) { "level is invalid" }
        require(query.length <= MAX_LOG_QUERY_LENGTH) { "query is too long" }
        require(limit in 1..MAX_LOG_COPY_LINES) { "limit is invalid" }
    }
}

/** One part of the answer to a [LogReadPacket]. */
@Serializable
data class LogPagePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val lines: List<String>,
    /** The index, among all matching lines, of the page's first line. */
    val from: Int = 0,
    /** How many lines of the file match. */
    val total: Int = 0,
    val done: Boolean = true,
    /** The file was too large or took too long to read to the end. */
    val truncated: Boolean = false,
    /** A crash report's description and first exception. */
    val headline: List<String> = emptyList(),
)

/** Stops the read [requestId], whose answer is no longer wanted. */
@Serializable
data class LogCancelPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
)

/** Reads a log line's level for filtering, the same way on both sides. */
object LogLineLevels {
    private const val LEVEL = "(INFO|WARN|ERROR|DEBUG|TRACE|FATAL)"
    private val HEADER =
        Regex("""^\[(?:[^\]]*? )?\d{2}:\d{2}:\d{2}(?:\.\d+)?(?: $LEVEL)?\]:?\s*(?:\[[^\]]*/$LEVEL\])?""")

    /**
     * 2 for errors, 1 for warnings, 0 for other lines that start with a time, and -1 for lines that don't
     * (a stack trace's), which belong to the line above.
     */
    fun severity(line: String): Int {
        if (!line.startsWith("[")) return -1
        val match = HEADER.find(line) ?: return -1
        return when (match.groupValues[1].ifEmpty { match.groupValues[2] }) {
            "ERROR", "FATAL" -> 2
            "WARN" -> 1
            else -> 0
        }
    }
}

const val LOG_KIND_LATEST = "latest"
const val LOG_KIND_LOG = "log"
const val LOG_KIND_DEBUG = "debug"
const val LOG_KIND_CRASH = "crash"

const val MAX_LOG_FILES = 500
const val MAX_LOG_FILE_ID_LENGTH = 160
const val MAX_LOG_QUERY_LENGTH = 64

/** Lines in a page of the viewer. */
const val MAX_LOG_PAGE_LINES = 400

/** Most lines "Copy report" fetches. */
const val MAX_LOG_COPY_LINES = 3_000

/** Longer lines are cut, as on the live console. */
const val MAX_LOG_LINE_LENGTH = 4_096
