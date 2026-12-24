package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.LogFileEntry
import dev.ilgax.venus.protocol.LogFilesPacket
import dev.ilgax.venus.protocol.LogPagePacket

/** What the Console page's Logs tab has received: the file list, the page being looked at and a report to copy. */
object ServerLogState {
    @Volatile
    var files: LogFilesView = LogFilesView()
        private set

    @Volatile
    var page: LogPageView = LogPageView()
        private set

    /** The whole report asked for by "Copy report". */
    @Volatile
    var copy: LogPageView = LogPageView()
        private set

    private val lock = Any()
    private val fileParts = mutableListOf<LogFileEntry>()
    private val pageParts = mutableListOf<String>()
    private val copyParts = mutableListOf<String>()

    fun beginFiles(requestId: String) {
        synchronized(lock) {
            fileParts.clear()
            files = files.copy(requestId = requestId, loading = true, error = null)
        }
    }

    fun beginPage(requestId: String) {
        synchronized(lock) {
            pageParts.clear()
            page = LogPageView(requestId = requestId, loading = true)
        }
    }

    fun beginCopy(requestId: String) {
        synchronized(lock) {
            copyParts.clear()
            copy = LogPageView(requestId = requestId, loading = true)
        }
    }

    fun updateFiles(packet: LogFilesPacket) {
        synchronized(lock) {
            if (packet.requestId != files.requestId) return
            fileParts += packet.files
            if (packet.done) files = files.copy(files = fileParts.toList(), loading = false, loaded = true)
        }
    }

    fun updatePage(packet: LogPagePacket) {
        synchronized(lock) {
            if (packet.requestId == page.requestId) {
                pageParts += packet.lines
                if (packet.done) page = finished(packet, pageParts)
            } else if (packet.requestId == copy.requestId) {
                copyParts += packet.lines
                if (packet.done) copy = finished(packet, copyParts)
            }
        }
    }

    /** A request the server couldn't answer. */
    fun updateError(
        requestId: String,
        message: String,
    ) {
        synchronized(lock) {
            when (requestId) {
                files.requestId -> files = files.copy(loading = false, error = message)
                page.requestId -> page = page.copy(loading = false, error = message)
                copy.requestId -> copy = copy.copy(loading = false, error = message)
            }
        }
    }

    /** Forgets the page being loaded, so a late answer to a cancelled read is ignored. */
    fun cancelPage() {
        synchronized(lock) {
            pageParts.clear()
            page = LogPageView()
        }
    }

    fun reset() {
        synchronized(lock) {
            fileParts.clear()
            pageParts.clear()
            copyParts.clear()
            files = LogFilesView()
            page = LogPageView()
            copy = LogPageView()
        }
    }

    private fun finished(
        packet: LogPagePacket,
        lines: List<String>,
    ) = LogPageView(
        requestId = packet.requestId,
        lines = lines.toList(),
        from = packet.from,
        total = packet.total,
        truncated = packet.truncated,
        headline = packet.headline,
    )
}

data class LogFilesView(
    val requestId: String? = null,
    val files: List<LogFileEntry> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

data class LogPageView(
    val requestId: String? = null,
    val lines: List<String> = emptyList(),
    val from: Int = 0,
    val total: Int = 0,
    val loading: Boolean = false,
    val truncated: Boolean = false,
    val headline: List<String> = emptyList(),
    val error: String? = null,
)
