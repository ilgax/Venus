package dev.ilgax.venus.client.ui.page.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.compose.ui.RowSelection
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.module.FileToolServices
import dev.ilgax.venus.protocol.FILE_SEARCH_CONTENTS
import dev.ilgax.venus.protocol.FILE_SEARCH_NAMES
import dev.ilgax.venus.protocol.FILE_TASK_COPY
import dev.ilgax.venus.protocol.FILE_TASK_DELETE
import dev.ilgax.venus.protocol.FILE_TASK_MOVE
import dev.ilgax.venus.protocol.FILE_TASK_UNZIP
import dev.ilgax.venus.protocol.FILE_TASK_ZIP
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.protocol.FileSearchHit
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.state.FileClipboard
import dev.ilgax.venus.state.FileSearchView
import dev.ilgax.venus.state.FileTaskRequest
import dev.ilgax.venus.state.RunningFileTask

/** The form for "Copy to…", "Move to…", Zip and Unzip: what it works on and what is typed. */
data class ToolPanel(
    val operation: String,
    val rootId: String,
    val paths: List<String>,
    /** The writable roots to copy or move into. */
    val roots: List<FileRootPacket> = emptyList(),
    val destinationRoot: Int = 0,
    val input: String = "",
)

/** Names that are taken at the destination, asked about one at a time. Nothing has been changed yet. */
data class ConflictPrompt(
    val request: FileTaskRequest,
    val names: List<String>,
    val index: Int = 0,
    val resolutions: Map<String, String> = request.resolutions,
    val applyAll: Boolean = false,
) {
    val name: String get() = names[index]
}

/**
 * The Files page's picked rows, clipboard, long operations and search. [FilesState] owns it; what has
 * to outlive the page is kept in [FilesSession.tools].
 */
class FileToolsState(
    private val files: FilesState,
    private val session: FilesSession,
    private val requests: FileToolServices,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    private val toast: (ToastKind, String, String) -> Unit,
) {
    /** The rows picked with Ctrl- and Shift-click. */
    val picked = RowSelection<String>()

    var supported by mutableStateOf(false)
        private set
    var clipboard by mutableStateOf<FileClipboard?>(null)
        private set
    var running by mutableStateOf<RunningFileTask?>(null)
        private set

    /** The running operation's newest progress. */
    var progress by mutableStateOf<FileTaskPacket?>(null)
        private set
    var panel by mutableStateOf<ToolPanel?>(null)
        private set
    var conflict by mutableStateOf<ConflictPrompt?>(null)
        private set

    var searchOpen by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var searchContents by mutableStateOf(false)
        private set
    var results by mutableStateOf<FileSearchView?>(null)
        private set
    val resultList = LazyListState()

    /** The name of the text box with keyboard focus, or null; the page sets it. */
    var typingField: () -> String? = { null }

    /** Whether a search is waiting for more. */
    val searching: Boolean get() = results?.done == false

    /** What the tools work on: the picked rows in the order listed, else the chosen one. */
    fun targets(): List<String> {
        val chosen = picked.selected
        if (chosen.isEmpty()) return listOfNotNull(files.selectedPath)
        return files.entries.map { it.path }.filter { it in chosen }
    }

    private val writable: Boolean get() = files.selectedRoot?.writable == true

    // ---- Per frame ----

    fun poll() {
        val memory = session.tools
        supported = session.toolsSupported
        clipboard = memory.clipboard
        settle()
        running = memory.running
        results = memory.search
        failedSearch()
    }

    private fun settle() {
        val memory = session.tools
        val run = memory.running ?: return
        val refused = session.actionResult?.takeIf { it.requestId == run.requestId && !it.success }
        if (refused != null) {
            memory.running = null
            progress = null
            toast(ToastKind.DANGER, "File operation failed", refused.message)
            return
        }
        val packet = memory.task?.takeIf { it.requestId == run.requestId } ?: return
        if (packet === progress) return
        progress = packet
        when (packet.state) {
            "running" -> return
            "conflicts" ->
                if (packet.conflicts.isNotEmpty()) conflict = ConflictPrompt(run.request, packet.conflicts)
            else -> {
                val kind =
                    when {
                        packet.state == "failed" -> ToastKind.DANGER
                        packet.state == "cancelled" || packet.failed > 0 -> ToastKind.WARN
                        else -> ToastKind.SUCCESS
                    }
                val title =
                    when {
                        packet.state == "cancelled" -> "Cancelled"
                        packet.state == "failed" -> "File operation failed"
                        packet.failed > 0 -> "Finished with problems"
                        else -> "File operation complete"
                    }
                toast(kind, title, (listOf(packet.message) + packet.errors).joinToString(" "))
                // Cut files have moved, so they can't be pasted again.
                val cut = memory.clipboard?.takeIf { it.cut && it.paths == run.request.paths && it.rootId == run.request.rootId }
                if (packet.state == "done" && run.request.operation == FILE_TASK_MOVE && cut != null) {
                    memory.clipboard = null
                    clipboard = null
                }
                // With a file open, a reload would take over from its save's answer.
                if (session.editor == null) files.navigate(files.currentPath, keepPage = true)
            }
        }
        memory.running = null
        progress = null
    }

    private fun failedSearch() {
        val search = results?.takeIf { !it.done } ?: return
        val refused = session.actionResult?.takeIf { it.requestId == search.requestId && !it.success } ?: return
        results = search.copy(done = true)
        session.tools.search = results
        toast(ToastKind.DANGER, "Search failed", refused.message)
    }

    // ---- Clipboard ----

    fun copy() = keep(cut = false)

    fun cut() = keep(cut = true)

    private fun keep(cut: Boolean) {
        if (!ready()) return
        val root = files.selectedRootId ?: return
        val paths = targets()
        if (paths.isEmpty() || (cut && !writable)) return
        session.tools.clipboard = FileClipboard(root, paths, cut)
        clipboard = session.tools.clipboard
        toast(ToastKind.INFO, if (cut) "Cut" else "Copied", "${countLabel(paths)}. Paste puts it in the open folder.")
    }

    /** Copies or moves the clipboard into the open folder. */
    fun paste() {
        val held = clipboard ?: return
        val root = files.selectedRootId ?: return
        if (!ready() || !writable) return
        val operation = if (held.cut) FILE_TASK_MOVE else FILE_TASK_COPY
        start(FileTaskRequest(operation, held.rootId, held.paths, root, files.currentPath))
    }

    // ---- Operations ----

    /** Opens the form for [operation] on the targets. */
    fun openPanel(operation: String) {
        if (!ready()) return
        val root = files.selectedRootId ?: return
        val paths = targets()
        if (paths.isEmpty()) return
        conflict = null
        val first = paths.first().substringAfterLast('/')
        panel =
            when (operation) {
                FILE_TASK_ZIP ->
                    ToolPanel(operation, root, paths, input = if (paths.size == 1) "${stem(first)}.zip" else "archive.zip")
                FILE_TASK_UNZIP -> ToolPanel(operation, root, paths, input = join(files.currentPath, stem(first)))
                else -> {
                    val into = files.roots.filter { it.writable }
                    if (into.isEmpty()) return
                    ToolPanel(operation, root, paths, into, into.indexOfFirst { it.id == root }.coerceAtLeast(0), files.currentPath)
                }
            }
    }

    fun updatePanel(input: String) {
        panel = panel?.copy(input = input)
    }

    fun pickDestinationRoot(index: Int) {
        panel = panel?.copy(destinationRoot = index)
    }

    fun submitPanel() {
        val form = panel ?: return
        val request =
            when (form.operation) {
                FILE_TASK_ZIP -> {
                    val name = form.input.trim()
                    if (name.isEmpty()) return toast(ToastKind.WARN, "Name the zip", "Type a name for the new zip.")
                    val zip = if (name.endsWith(".zip", ignoreCase = true)) name else "$name.zip"
                    FileTaskRequest(form.operation, form.rootId, form.paths, destination = join(files.currentPath, zip))
                }
                FILE_TASK_UNZIP ->
                    FileTaskRequest(form.operation, form.rootId, form.paths, destination = FilesModel.normalizePath(form.input))
                else -> {
                    val into = form.roots.getOrNull(form.destinationRoot) ?: return
                    FileTaskRequest(form.operation, form.rootId, form.paths, into.id, FilesModel.normalizePath(form.input))
                }
            }
        if (start(request)) panel = null
    }

    /** Asks, then deletes every target. */
    fun delete() {
        if (!ready()) return
        val root = files.selectedRootId ?: return
        val paths = targets()
        if (paths.isEmpty() || !writable) return
        confirm(
            "Delete ${countLabel(paths)}?",
            "They are deleted for good; folders go with everything in them. This can't be undone.",
            { start(FileTaskRequest(FILE_TASK_DELETE, root, paths)) },
            ModalKind.IRREVERSIBLE,
        )
    }

    private fun start(request: FileTaskRequest): Boolean {
        if (session.tools.running != null) {
            toast(ToastKind.WARN, "Busy", "Another file operation is still running.")
            return false
        }
        return runCatching { requests.start(request) }
            .onSuccess {
                progress = null
                session.tools.running = RunningFileTask(it, request)
                running = session.tools.running
            }.onFailure { toast(ToastKind.DANGER, "File request failed", it.message ?: "Invalid path") }
            .isSuccess
    }

    fun cancelRunning() {
        running?.let { requests.cancel(it.requestId) }
    }

    // ---- Conflicts ----

    fun toggleApplyAll(on: Boolean) {
        conflict = conflict?.copy(applyAll = on)
    }

    /** Answers the name being asked about with one of the `FILE_CONFLICT_` choices. */
    fun answer(choice: String) {
        val prompt = conflict ?: return
        val request =
            if (prompt.applyAll) {
                prompt.request.copy(resolutions = prompt.resolutions, resolveAll = choice)
            } else {
                val resolutions = prompt.resolutions + (prompt.name to choice)
                if (prompt.index + 1 < prompt.names.size) {
                    conflict = prompt.copy(index = prompt.index + 1, resolutions = resolutions)
                    return
                }
                prompt.request.copy(resolutions = resolutions)
            }
        if (start(request)) conflict = null
    }

    fun dropConflict() {
        conflict = null
    }

    fun closePanel() {
        panel = null
    }

    /** Escape and Back: closes the question, the form or the search. False when none is open. */
    fun dismiss(): Boolean {
        when {
            conflict != null -> dropConflict()
            panel != null -> closePanel()
            searchOpen -> closeSearch()
            else -> return false
        }
        return true
    }

    // ---- Search ----

    fun openSearch() {
        if (!ready()) return
        panel = null
        conflict = null
        searchOpen = true
    }

    fun updateQuery(value: String) {
        query = value
    }

    fun selectMode(index: Int) {
        searchContents = index == 1
    }

    /** Searches the open folder and below. */
    fun search() {
        val root = files.selectedRootId ?: return
        val text = query.trim()
        if (text.isEmpty() || !ready()) return
        val mode = if (searchContents) FILE_SEARCH_CONTENTS else FILE_SEARCH_NAMES
        runCatching { requests.search(root, files.currentPath, text, mode) }
            .onSuccess {
                resultList.scrollTo(0)
                session.tools.search = FileSearchView(it, root)
                results = session.tools.search
            }.onFailure { toast(ToastKind.DANGER, "Search failed", it.message ?: "Invalid search") }
    }

    fun stopSearch() {
        results?.takeIf { !it.done }?.let { requests.cancel(it.requestId) }
    }

    fun closeSearch() {
        stopSearch()
        session.tools.search = null
        results = null
        searchOpen = false
    }

    /** A click on a match: a line opens the file there, a name shows it in its folder. */
    fun openHit(hit: FileSearchHit) {
        val root = results?.rootId ?: return
        if (hit.line > 0) {
            files.openAtLine(root, hit.path, hit.line)
        } else {
            closeSearch()
            files.reveal(hit.path)
        }
    }

    // ---- Keys ----

    /** Ctrl+C, X and V on the rows, and Enter in the tools' own boxes. True when taken. */
    fun key(
        key: Int,
        modifiers: Int,
    ): Boolean {
        val field = typingField()
        if (field != null) {
            if (!Keys.isEnter(key)) return false
            return when (field) {
                FilesFields.SEARCH -> {
                    search()
                    true
                }
                FilesFields.TOOL_TARGET -> {
                    submitPanel()
                    true
                }
                else -> false
            }
        }
        if (modifiers and (Keys.MOD_CONTROL or Keys.MOD_SUPER) == 0 || searchOpen || panel != null || conflict != null) return false
        when {
            key == Keys.C && targets().isNotEmpty() -> copy()
            key == Keys.X && targets().isNotEmpty() -> cut()
            key == Keys.V && clipboard != null -> paste()
            else -> return false
        }
        return true
    }

    /** Whether the server can do this, saying so when it can't. */
    private fun ready(): Boolean {
        if (!supported) toast(ToastKind.WARN, "Not available", NEEDS_NEWER)
        return supported
    }

    companion object {
        const val NEEDS_NEWER = "Needs a newer Venus on the server"

        fun countLabel(paths: List<String>): String = if (paths.size == 1) paths.single().substringAfterLast('/') else "${paths.size} items"

        /** [name] without its extension. */
        fun stem(name: String): String = name.substringBeforeLast('.').ifEmpty { name }

        fun join(
            folder: String,
            name: String,
        ): String = if (folder.isEmpty()) name else "$folder/$name"
    }
}
