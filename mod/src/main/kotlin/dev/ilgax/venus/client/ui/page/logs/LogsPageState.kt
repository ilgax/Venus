package dev.ilgax.venus.client.ui.page.logs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.module.LogReadRequest
import dev.ilgax.venus.client.ui.module.ServerLogServices
import dev.ilgax.venus.client.ui.page.console.ConsoleLevel
import dev.ilgax.venus.client.ui.page.console.ConsoleModel
import dev.ilgax.venus.protocol.LOG_KIND_CRASH
import dev.ilgax.venus.protocol.LogFileEntry
import dev.ilgax.venus.protocol.MAX_LOG_QUERY_LENGTH
import dev.ilgax.venus.state.LogFilesView
import dev.ilgax.venus.state.LogPageView

/** What the Logs tab reads from the live session; tests use a fake. */
interface LogsSession {
    val active: Boolean

    /** Whether the server has the Logs tab. */
    val supported: Boolean
    val files: LogFilesView
    val page: LogPageView
    val copy: LogPageView
}

enum class LogsScreen { INACTIVE, UNSUPPORTED, READY }

/**
 * Everything the Logs tab knows and does apart from drawing it: the file list, the open file, the page of it
 * on screen and the level and search that pick its lines. The server does the filtering; only one page is held.
 */
class LogsPageState(
    private val session: LogsSession,
    private val services: ServerLogServices,
    private val copyToClipboard: (String) -> Unit,
    /** Whether the search box has focus, so Ctrl+C is its own. */
    private val searchFocused: () -> Boolean = { false },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var screen by mutableStateOf(LogsScreen.INACTIVE)
        private set
    var files by mutableStateOf(LogFilesView(), referentialEqualityPolicy())
        private set
    var page by mutableStateOf(LogPageView(), referentialEqualityPolicy())
        private set

    /** The open file, or null on the list. */
    var open by mutableStateOf<LogFileEntry?>(null)
        private set
    var level by mutableStateOf(ConsoleLevel.ALL)
        private set
    var search by mutableStateOf("")
        private set

    /** Whether the user stopped the read, so the page says so instead of waiting. */
    var cancelled by mutableStateOf(false)
        private set

    /** A crash report's description and first exception, kept while other pages of it load. */
    var headline by mutableStateOf<List<String>>(emptyList())
        private set

    /** What "Copy report" last did. */
    var copyNote by mutableStateOf<String?>(null)
        private set
    var pathShown by mutableStateOf(false)
    private var selectedStart by mutableStateOf<Int?>(null)
    private var selectedEnd by mutableStateOf<Int?>(null)

    val list = LazyListState()
    val fileList = LazyListState()

    private var listed = false
    private var requestId: String? = null
    private var copyId: String? = null
    private var shownId: String? = null
    private var atEnd = false
    private var searchDue: Long? = null
    private var dragIndex = 0
    private var dragY = 0

    val selection: IntRange? get() = ConsoleModel.selectionRange(selectedStart, selectedEnd)

    val loading: Boolean get() = open != null && !cancelled && (page.loading || searchDue != null)

    val filtered: Boolean get() = level != ConsoleLevel.ALL || search.isNotBlank()

    val canGoOlder: Boolean get() = !loading && page.from > 0

    val canGoNewer: Boolean get() = !loading && page.from + page.lines.size < page.total

    /** Copies the session into state, once a frame; asks for the list the first time the tab is [showing]. */
    fun poll(showing: Boolean) {
        screen =
            when {
                !session.active -> LogsScreen.INACTIVE
                !session.supported -> LogsScreen.UNSUPPORTED
                else -> LogsScreen.READY
            }
        if (screen != LogsScreen.READY) {
            // A new session may be another server: start over from its list.
            close()
            listed = false
            return
        }
        if (showing && !listed) {
            listed = true
            refresh()
        }
        files = session.files
        searchDue?.let { due -> if (clock() >= due) read() }
        val next = session.page
        if (next.requestId == requestId && next !== page) {
            page = next
            if (next.headline.isNotEmpty()) headline = next.headline
            if (!next.loading && shownId != next.requestId) {
                shownId = next.requestId
                list.setFollow(atEnd)
                if (!atEnd) list.scrollTo(0)
            }
        }
        val report = session.copy
        if (copyId != null && report.requestId == copyId && !report.loading) {
            copyId = null
            copyNote =
                report.error ?: run {
                    copyToClipboard(report.lines.joinToString("\n"))
                    if (report.lines.size < report.total) "Copied the first ${report.lines.size} lines" else "Report copied"
                }
        }
    }

    fun refresh() {
        services.requestFiles()
    }

    fun openFile(file: LogFileEntry) {
        open = file
        level = ConsoleLevel.ALL
        search = ""
        copyNote = null
        copyId = null
        headline = emptyList()
        read()
    }

    /** Back to the list; a read still going is stopped. */
    fun close(): Boolean {
        if (open == null) return false
        stopRead()
        open = null
        searchDue = null
        page = LogPageView()
        clearSelection()
        return true
    }

    fun selectLevel(value: ConsoleLevel) {
        if (value == level) return
        level = value
        read()
    }

    /** Typing restarts a short wait, so the file is not searched once a letter. */
    fun updateSearch(value: String) {
        val next = value.take(MAX_LOG_QUERY_LENGTH)
        if (next == search) return
        search = next
        stopRead()
        searchDue = clock() + SEARCH_DELAY_MS
        clearSelection()
    }

    fun showAll() {
        level = ConsoleLevel.ALL
        search = ""
        read()
    }

    fun cancel() {
        searchDue = null
        stopRead()
        page = LogPageView()
        cancelled = true
    }

    fun first() = read(from = 0)

    fun older() = read(before = page.from)

    fun newer() = read(from = page.from + page.lines.size)

    fun latest() = read(before = null, from = null, end = true)

    fun copyReport() {
        val file = open ?: return
        if (copyId != null) return
        copyNote = "Copying..."
        copyId = services.read(LogReadRequest(file.id, from = 0, copy = true))
    }

    private fun stopRead() {
        val id = requestId ?: return
        if (session.page.requestId == id && session.page.loading) services.cancel(id)
        requestId = null
    }

    /** Reads a page: from a line, before one, or else the file's natural start (a report's top, a log's end). */
    private fun read(
        from: Int? = null,
        before: Int? = null,
        end: Boolean = false,
    ) {
        val file = open ?: return
        searchDue = null
        cancelled = false
        clearSelection()
        val start = if (from == null && before == null && !end && file.kind == LOG_KIND_CRASH) 0 else from
        atEnd = start == null
        requestId = services.read(LogReadRequest(file.id, start, before, level.minSeverity, search.trim()))
    }

    private fun clearSelection() {
        selectedStart = null
        selectedEnd = null
    }

    fun isSelected(index: Int): Boolean = selection?.let { index in it } == true

    fun pressLine(
        index: Int,
        y: Int,
        modifiers: Int,
    ) {
        if (index !in page.lines.indices) return
        if (modifiers and Keys.MOD_SHIFT != 0 && selectedStart != null) {
            selectedEnd = index
        } else {
            selectedStart = index
            selectedEnd = index
        }
        dragIndex = index
        dragY = y
    }

    fun dragTo(
        y: Int,
        lineHeight: Int,
    ) {
        if (selectedStart == null || page.lines.isEmpty()) return
        val step = Math.floorDiv(y - dragY + lineHeight / 2, lineHeight.coerceAtLeast(1))
        selectedEnd = (dragIndex + step).coerceIn(0, page.lines.lastIndex)
    }

    fun copySelection() {
        ConsoleModel.copyText(page.lines, selection)?.let(copyToClipboard)
    }

    fun onKey(
        key: Int,
        modifiers: Int,
    ): Boolean {
        if (searchFocused() || key != Keys.C || modifiers and Keys.MOD_CONTROL == 0) return false
        val text = ConsoleModel.copyText(page.lines, selection) ?: return false
        copyToClipboard(text)
        return true
    }

    private companion object {
        const val SEARCH_DELAY_MS = 300L
    }
}
