package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.FileSearchHit
import dev.ilgax.venus.protocol.FileSearchResultPacket
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.protocol.MAX_FILE_SEARCH_HITS

/** A file operation as the Files page asks for it; see `FileTaskStartPacket`. */
data class FileTaskRequest(
    val operation: String,
    val rootId: String,
    val paths: List<String>,
    val destinationRootId: String = "",
    val destination: String = "",
    val resolutions: Map<String, String> = emptyMap(),
    val resolveAll: String? = null,
)

/** The operation the server is working on. */
data class RunningFileTask(
    val requestId: String,
    val request: FileTaskRequest,
)

/** What was copied or cut on the Files page, waiting to be pasted. It names server files only. */
data class FileClipboard(
    val rootId: String,
    val paths: List<String>,
    val cut: Boolean,
)

/** A search and everything it has found so far. */
data class FileSearchView(
    val requestId: String,
    val rootId: String,
    val hits: List<FileSearchHit> = emptyList(),
    val done: Boolean = false,
    val stopped: String = "",
    val scanned: Int = 0,
    val skippedBinary: Int = 0,
    val skippedLarge: Int = 0,
    val skippedUnreadable: Int = 0,
)

/** What outlives the Files page: closing the panel keeps the clipboard and the running operation's Cancel. */
class FileToolsMemory {
    @Volatile
    var running: RunningFileTask? = null

    /** The newest progress or result packet. */
    @Volatile
    var task: FileTaskPacket? = null

    @Volatile
    var search: FileSearchView? = null

    @Volatile
    var clipboard: FileClipboard? = null

    fun updateTask(packet: FileTaskPacket) {
        task = packet
    }

    /** Adds a batch of the current search's results; batches of an older search are dropped. */
    fun addSearch(packet: FileSearchResultPacket) {
        val current = search?.takeIf { it.requestId == packet.requestId } ?: return
        search =
            current.copy(
                hits = (current.hits + packet.hits).take(MAX_FILE_SEARCH_HITS),
                done = packet.done,
                stopped = packet.stopped,
                scanned = packet.scanned,
                skippedBinary = packet.skippedBinary,
                skippedLarge = packet.skippedLarge,
                skippedUnreadable = packet.skippedUnreadable,
            )
    }

    fun reset() {
        running = null
        task = null
        search = null
        clipboard = null
    }
}

/** The live session's [FileToolsMemory]. */
val fileToolsFeed = FileToolsMemory()
