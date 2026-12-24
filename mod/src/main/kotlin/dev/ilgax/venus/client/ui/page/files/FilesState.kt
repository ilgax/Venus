package dev.ilgax.venus.client.ui.page.files

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.editor.CodeEditorState
import dev.ilgax.venus.client.ui.compose.editor.EditorClipboard
import dev.ilgax.venus.client.ui.compose.editor.Pos
import dev.ilgax.venus.client.ui.compose.editor.SyntaxLanguage
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.module.FileToolServices
import dev.ilgax.venus.protocol.FILE_TASK_MOVE
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileEntryPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.FileToolsMemory
import dev.ilgax.venus.state.FileTransferView
import java.nio.file.Path

/** How much the file editor takes: the same caps as the classic page's multi-line box. */
object FilesEditorLimits {
    const val CHARACTERS = 1_048_576
    const val LINES = 100_000
}

/**
 * What the Files page reads from the live session. In the game this is `SessionState`; tests use a
 * fake. Reads must be cheap: [FilesState.poll] makes them every frame.
 */
interface FilesSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean
    val roots: FileRootsPacket?
    val list: FileListPacket?

    /** The newest answer to a file action, upload start or root save. */
    val actionResult: FileActionResultPacket?

    /** The file open in the editor, or null while browsing. */
    val editor: FileEditorState?
    val transfers: List<FileTransferView>

    /** Whether the server has copy, move, zip, unzip and search. */
    val toolsSupported: Boolean

    /** The file tools' clipboard, running operation and search. */
    val tools: FileToolsMemory

    /** Closes the editor without saving. */
    fun closeEditor()
}

/** What the Files page shows right now. */
enum class FilesView {
    /** No live session: asks to authenticate. */
    INACTIVE,

    /** A file is open in the editor. */
    EDITOR,

    /** The file roots setup. */
    SETUP,

    /** Roots are not loaded yet, or the server has none to browse and the user may not set any up. */
    UNAVAILABLE,

    /** The folder list and its controls. */
    BROWSER,
}

/** A plain copy of the page's state, for tests. */
data class FilesUiSnapshot(
    val selectedRootId: String?,
    val currentPath: String,
    val selectedPath: String?,
    val selectedKind: String?,
    val selectedEditable: Boolean,
    val nextOffset: Int?,
    val page: Int,
    val requestedRoots: Boolean,
    val lastListRequest: String?,
    val lastActionRequest: String?,
    val loadedEditorHash: String?,
)

private const val PICK_MODIFIERS = Keys.MOD_CONTROL or Keys.MOD_SUPER or Keys.MOD_SHIFT

/** A request that is resent with replace on if the server says [path] already exists. */
private class PendingReplace(
    val requestId: String,
    val path: String,
    val retry: () -> String,
)

/** Where a page of a folder listing starts: [after] from newer servers, else the [offset] older ones use. */
private data class PageStart(
    val offset: Int,
    val after: String?,
)

/**
 * Everything the Compose Files page knows and does, apart from drawing it: the root and folder
 * being browsed, the page of the listing, the chosen entry, the three text boxes, the requests in
 * flight and how their answers are handled, the editor and the root setup. The fields are Compose
 * state, so the composables recompose when they change; the methods are what clicks call.
 *
 * The session is not Compose state, so [poll] copies what the page shows from it each frame and
 * settles answers that arrive for the request in flight. Callbacks are injected like the classic
 * page's, so the state has no Minecraft in it. The file editor is Venus's own [code] editor;
 * [clipboard] serves its copy and paste.
 * [gameDirectory] is where relative local paths start.
 */
class FilesState(
    private val session: FilesSession,
    private val requestRoots: () -> String,
    private val requestList: (root: String, path: String, offset: Int, after: String?) -> String,
    private val fileAction: (String, String, String, String?, Boolean) -> String,
    private val uploadFile: (String, String, String, Boolean) -> String,
    private val downloadFile: (String, String, String, Boolean) -> String,
    private val openFile: (String, String) -> String,
    private val saveFile: (String, String, String, String, Boolean) -> String,
    private val cancelTransferRequest: (String) -> Unit,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    private val toast: (ToastKind, String, String) -> Unit,
    saveRoot: (action: String, id: String?, label: String, path: String, writable: Boolean) -> String,
    private val gameDirectory: () -> Path = { Path.of("") },
    clipboard: EditorClipboard = EditorClipboard.None,
    editorClock: () -> Long = System::currentTimeMillis,
    tools: FileToolServices = FileToolServices(),
) {
    /** The code editor's text and caret; loaded whenever a file (or a newer version of it) is opened. */
    val code: CodeEditorState =
        CodeEditorState(FilesEditorLimits.CHARACTERS, FilesEditorLimits.LINES, clipboard, editorClock)

    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    private var rootsPacket by mutableStateOf<FileRootsPacket?>(null, referentialEqualityPolicy())

    /** The entries of the folder being shown; empty until the list for the latest request arrives. */
    var entries by mutableStateOf<List<FileEntryPacket>>(emptyList(), referentialEqualityPolicy())
        private set

    /** The file open in the editor, or null. */
    var editor by mutableStateOf<FileEditorState?>(null, referentialEqualityPolicy())
        private set

    /** The newest transfer, or null when there is none. */
    var transfer by mutableStateOf<FileTransferView?>(null)
        private set

    /** Every root, including ones whose folder is missing (the setup lists them). */
    val allRoots: List<FileRootPacket> get() = rootsPacket?.roots.orEmpty()

    private val available = derivedStateOf { rootsPacket?.roots.orEmpty().filter { it.available } }

    /** The roots that can be browsed. */
    val roots: List<FileRootPacket> get() = available.value

    /** Whether this client may add, edit and remove roots. */
    val canManage: Boolean get() = rootsPacket?.canManage == true

    /** Whether the server has answered the roots request yet. */
    val rootsLoaded: Boolean get() = rootsPacket != null

    // ---- The page itself ----
    var selectedRootId by mutableStateOf<String?>(null)
        private set
    var currentPath by mutableStateOf("")
        private set
    var selectedPath by mutableStateOf<String?>(null)
        private set
    var selectedKind by mutableStateOf<String?>(null)
        private set
    var selectedEditable by mutableStateOf(false)
        private set
    private var selectedSize = 0L

    /** Files dropped from the desktop that wait for the upload before them to be answered. */
    private val dropped = ArrayDeque<String>()
    var nextOffset by mutableStateOf<Int?>(null)
        private set
    private var nextAfter: String? = null
    var pathInput by mutableStateOf("")
        private set
    var destinationInput by mutableStateOf("")
        private set
    var localInput by mutableStateOf("")
        private set

    /** The folder list's scroll position. */
    val list = LazyListState()

    // Where each page seen so far in this folder started, so Previous can go back. The last one is the current page.
    private val pageStarts = mutableListOf(PageStart(0, null))

    /** The page of the listing being shown, from 1. */
    var pageNumber by mutableIntStateOf(1)
        private set

    /** Why the folder typed in the path box couldn't be listed, until the box is edited. */
    var pathError by mutableStateOf<String?>(null)
        private set

    /** The list request and folder of a typed path that isn't answered yet; the listing stays until it is. */
    private var typedRequest: Pair<String, String>? = null
    private var requestedRoots = false
    private var lastListRequest: String? = null
    private var lastActionRequest: String? = null
    private var pendingReplace: PendingReplace? = null
    private var handledActionRequest: String? = null
    private val refreshedUploads = mutableSetOf<String>()
    private var loadedEditorHash: String? = null
    private var setupOpen by mutableStateOf(false)

    /** The root setup's state. */
    val setup: FileRootsState = FileRootsState(session, saveRoot, requestRoots, confirm, toast) { setupOpen = false }

    /** Multi-select, copy and paste, zip and search. */
    val fileTools: FileToolsState = FileToolsState(this, session, tools, confirm, toast)

    /** The line the editor goes to when the file at this path opens, from a search result. */
    private var pendingLine: Pair<String, Int>? = null

    /** A search result to select once its folder is listed. */
    private var revealPath: String? = null

    /** What the page shows now. */
    val view: FilesView
        get() =
            when {
                editor != null -> FilesView.EDITOR
                !sessionActive && roots.isEmpty() -> FilesView.INACTIVE
                canManage && (setupOpen || roots.isEmpty()) -> FilesView.SETUP
                roots.isEmpty() -> FilesView.UNAVAILABLE
                else -> FilesView.BROWSER
            }

    /** The root being browsed. */
    val selectedRoot: FileRootPacket? get() = roots.firstOrNull { it.id == selectedRootId }

    /** Whether Previous has a page to go back to. */
    val hasPreviousPage: Boolean get() = pageNumber > 1

    /** Whether Next has a page to go on to. */
    val hasNextPage: Boolean get() = nextOffset != null

    /** The line under the local box that shows where its path really is. */
    val localPreview: String get() = FilesModel.localPreview(localInput, gameDirectory())

    /** The breadcrumb for the folder being shown, folded when it is deep. */
    val crumbs: List<Crumb>
        get() = selectedRoot?.let { FilesModel.collapseCrumbs(FilesModel.breadcrumbs(it.label, currentPath)) }.orEmpty()

    /** A plain copy of the page's state. */
    fun snapshot(): FilesUiSnapshot =
        FilesUiSnapshot(
            selectedRootId = selectedRootId,
            currentPath = currentPath,
            selectedPath = selectedPath,
            selectedKind = selectedKind,
            selectedEditable = selectedEditable,
            nextOffset = nextOffset,
            page = pageStarts.size,
            requestedRoots = requestedRoots,
            lastListRequest = lastListRequest,
            lastActionRequest = lastActionRequest,
            loadedEditorHash = loadedEditorHash,
        )

    // ---- Per frame ----

    /** Copies the session into state and settles answers. Call once per frame. */
    fun poll() {
        val active = session.active
        if (active != sessionActive) sessionActive = active
        if (!active) {
            requestedRoots = false
        } else {
            requestRootsOnce()
        }
        val packet = session.roots
        if (packet !== rootsPacket) rootsPacket = packet
        setup.poll(allRoots)
        resolveActionResult()
        fileTools.poll()
        val transfers = session.transfers
        transfer = transfers.lastOrNull()
        refreshAfterUploads(transfers)
        syncEditor()
        if (view != FilesView.SETUP) setupOpen = false
        if (view == FilesView.BROWSER) {
            ensureRoot()
            resolveTypedPath()
            syncEntries()
        }
    }

    private fun requestRootsOnce() {
        if (FilesModel.shouldRequestFileRoots(session.active, requestedRoots)) {
            requestRoots()
            requestedRoots = true
        }
    }

    private fun syncEditor() {
        val state = session.editor
        if (state !== editor) editor = state
        if (state == null) {
            loadedEditorHash = null
        } else if (loadedEditorHash != state.sha256) {
            code.load(state.content, SyntaxLanguage.forFileName(state.path))
            loadedEditorHash = state.sha256
            pendingLine?.takeIf { it.first == state.path }?.let {
                code.setCaret(Pos(it.second - 1, 0))
                pendingLine = null
            }
        }
    }

    private fun syncEntries() {
        val packet = session.list?.takeIf { FilesModel.isCurrentFileList(it, selectedRootId, currentPath, lastListRequest) }
        val next = packet?.entries ?: emptyList()
        if (next !== entries) entries = next
        nextOffset = packet?.nextOffset
        nextAfter = packet?.nextAfter
        val wanted = revealPath
        if (wanted != null && next.isNotEmpty()) {
            revealPath = null
            next.indexOfFirst { it.path == wanted }.takeIf { it >= 0 }?.let {
                select(next[it])
                list.scrollTo(it * VenusDimensions.ROW_HEIGHT)
            }
        }
    }

    private fun ensureRoot() {
        if (roots.none { it.id == selectedRootId }) {
            selectedRootId = roots.first().id
            navigate("")
        }
    }

    // ---- Page lifecycle ----

    /** The page became active: ask for the roots once the session is live. */
    fun onEnter() = requestRootsOnce()

    // ---- Folder ----

    /** Switches to the root [id] and lists its top. */
    fun pickRoot(id: String) {
        if (id == selectedRootId || roots.none { it.id == id }) return
        selectedRootId = id
        navigate("")
    }

    /** Opens the root setup, or says setup is off on a server that does not allow it. */
    fun openRootSetup() {
        if (canManage) {
            setupOpen = true
        } else {
            toast(ToastKind.WARN, "Root setup is off", "This server only allows file roots set in its config.yml.")
        }
    }

    fun updatePath(value: String) {
        if (value != pathInput) pathError = null
        pathInput = value
    }

    fun updateDestination(value: String) {
        destinationInput = value
    }

    fun updateLocal(value: String) {
        localInput = value
    }

    /** Lists the folder typed in the path box. Another folder than the current one only opens once it is listed. */
    fun refresh() {
        val root = selectedRootId ?: return
        val path = FilesModel.normalizePath(pathInput)
        if (path == currentPath) {
            navigate(path)
            return
        }
        pathError = null
        pathInput = path
        typedRequest = requestList(root, path, 0, null) to path
    }

    private fun resolveTypedPath() {
        val (request, path) = typedRequest ?: return
        val failure = session.actionResult?.takeIf { it.requestId == request && !it.success }
        if (failure != null) {
            typedRequest = null
            pathError = failure.message
        } else if (session.list?.requestId == request) {
            typedRequest = null
            currentPath = path
            pathInput = path
            pageStarts.clear()
            pageStarts += PageStart(0, null)
            list.scrollTo(0)
            selectedPath = null
            selectedKind = null
            selectedEditable = false
            pageNumber = 1
            lastListRequest = request
        }
    }

    /** Lists the folder above the current one. */
    fun up() {
        if (selectedRootId == null) return
        navigate(FilesModel.parentPath(currentPath))
    }

    /** Lists [path] from its first page, or reloads the current page when [keepPage] (after a change in this folder). */
    fun navigate(
        path: String,
        keepPage: Boolean = false,
    ) {
        val root = selectedRootId ?: return
        currentPath = FilesModel.normalizePath(path)
        pathInput = currentPath
        pathError = null
        typedRequest = null
        if (!keepPage) {
            pageStarts.clear()
            pageStarts += PageStart(0, null)
            list.scrollTo(0)
        }
        requestPage(root)
    }

    private fun requestPage(root: String) {
        val start = pageStarts.last()
        clearSelection()
        fileTools.picked.clear()
        nextOffset = null
        nextAfter = null
        entries = emptyList()
        pageNumber = pageStarts.size
        lastListRequest = requestList(root, currentPath, start.offset, start.after)
        lastActionRequest = lastListRequest
    }

    fun nextPage() {
        val root = selectedRootId ?: return
        nextOffset?.let {
            pageStarts += PageStart(it, nextAfter)
            requestPage(root)
        }
    }

    fun previousPage() {
        val root = selectedRootId ?: return
        if (pageStarts.size > 1) {
            pageStarts.removeLast()
            requestPage(root)
        }
    }

    // ---- Entries and actions ----

    /** Chooses [entry]; the destination box then points at its folder, so Upload goes next to it rather than over it. */
    fun select(entry: FileEntryPacket) {
        selectedPath = entry.path
        selectedKind = entry.kind
        selectedEditable = entry.editable
        selectedSize = entry.sizeBytes
        // Type a name after it to rename on Move.
        destinationInput = FilesModel.destinationFolderOf(entry.path)
    }

    private fun clearSelection() {
        selectedPath = null
        selectedKind = null
        selectedEditable = false
    }

    /** A click on [entry]'s row: Ctrl toggles it in the pick, Shift picks the run to it, else it alone is chosen. */
    fun click(
        entry: FileEntryPacket,
        modifiers: Int,
    ) {
        val picked = fileTools.picked
        val order = entries.map { it.path }
        // The entry already chosen starts the pick.
        if (modifiers and PICK_MODIFIERS != 0 && picked.isEmpty) selectedPath?.let { picked.click(it, Keys.MOD_CONTROL, order) }
        if (!picked.click(entry.path, modifiers, order)) return select(entry)
        val only = picked.selected.singleOrNull()
        val alone = entries.firstOrNull { it.path == only }
        if (alone != null) select(alone) else clearSelection()
    }

    /** Opens a search match inside a file in the editor at its [line]. */
    fun openAtLine(
        root: String,
        path: String,
        line: Int,
    ) {
        pendingLine = path to line
        runRequest { openFile(root, path) }
    }

    /** Lists the folder that holds [path] and selects it there. */
    fun reveal(path: String) {
        navigate(path.substringBeforeLast('/', ""))
        revealPath = path
    }

    /** Opens the chosen folder, or the chosen file in the editor. */
    fun open() {
        val root = selectedRootId ?: return
        val path = selectedPath ?: return
        if (selectedKind == "directory") {
            navigate(path)
        } else if (selectedEditable) {
            runRequest { openFile(root, path) }
        } else {
            val name = path.substringAfterLast('/')
            confirm("Download $name?", FilesModel.cannotOpenReason(name, selectedSize), ::download, ModalKind.INFO)
        }
    }

    /**
     * Files dropped on the window from the desktop ([paths] absolute): each is uploaded into the open
     * folder, one after another, asking before replacing one that is there. False when no root is open.
     */
    fun dropFiles(paths: List<String>): Boolean {
        if (selectedRootId == null || session.editor != null) return false
        val files = paths.filter { FilesModel.localFileName(it) != null }
        if (files.isEmpty()) return false
        val idle = dropped.isEmpty()
        dropped.addAll(files)
        if (idle) nextDrop()
        toast(ToastKind.INFO, "Uploading", FilesModel.dropSummary(files.size, currentPath))
        return true
    }

    private fun nextDrop() {
        val root = selectedRootId ?: return dropped.clear()
        val local = dropped.firstOrNull() ?: return
        val name = FilesModel.localFileName(local) ?: return
        val destination = FilesModel.destinationFor("", currentPath, entries, name)
        sendReplaceable(destination) { overwrite -> uploadFile(local, root, destination, overwrite) }
    }

    /** The answer to a dropped file's upload came: the next one goes. */
    private fun dropAnswered() {
        if (dropped.isEmpty()) return
        dropped.removeFirst()
        nextDrop()
    }

    fun upload() {
        val root = selectedRootId ?: return
        val local = localInput.trim()
        val name = FilesModel.localFileName(local)
        if (local.isEmpty() || name == null) {
            toast(ToastKind.WARN, "Choose a local file", "Type the path of the file to upload in the local field.")
            return
        }
        val destination = destinationFor(name)
        sendReplaceable(destination) { overwrite -> uploadFile(local, root, destination, overwrite) }
    }

    fun download() {
        val root = selectedRootId ?: return
        val path = selectedPath ?: return
        val local = localInput
        if (FilesModel.localTargetExists(local, gameDirectory())) {
            confirm("Replace local file", "The selected local destination exists. Replace it?", {
                runRequest { downloadFile(root, path, local, true) }
            }, ModalKind.WARN)
        } else {
            runRequest { downloadFile(root, path, local, false) }
        }
    }

    fun newFile() = runAction("create_file", destinationInput)

    fun newFolder() = runAction("create_directory", destinationInput)

    fun move() {
        if (fileTools.picked.selected.size > 1) return fileTools.openPanel(FILE_TASK_MOVE)
        val root = selectedRootId ?: return
        val source = selectedPath ?: return
        val destination = destinationFor(source.substringAfterLast('/'))
        if (destination == source) {
            toast(ToastKind.WARN, "Pick a destination", "Type a new name or folder to move it to.")
            return
        }
        sendReplaceable(destination) { overwrite -> fileAction(root, "move", source, destination, overwrite) }
    }

    fun delete() {
        if (fileTools.picked.selected.size > 1) return fileTools.delete()
        val root = selectedRootId ?: return
        val path = selectedPath ?: return
        val name = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }
        confirm("Delete $name?", "$path is deleted for good; a folder goes with everything in it. This can't be undone.", {
            runRequest { fileAction(root, "delete", path, null, false) }
        }, ModalKind.IRREVERSIBLE)
    }

    /** Stops the newest running transfer. */
    fun cancelRunningTransfer() {
        session.transfers.lastOrNull { it.status == "running" }?.let { cancelTransferRequest(it.transferId) }
    }

    private fun destinationFor(name: String): String = FilesModel.destinationFor(destinationInput, currentPath, entries, name)

    /**
     * Sends a request without replacing anything. If the server says [path] already exists, a confirm naming it
     * offers to send it again with replace on, so nothing is replaced without asking.
     */
    private fun sendReplaceable(
        path: String,
        send: (overwrite: Boolean) -> String,
    ) {
        runCatching { send(false) }
            .onSuccess {
                lastActionRequest = it
                pendingReplace = PendingReplace(it, path) { send(true) }
            }.onFailure { toast(ToastKind.DANGER, "File request failed", it.message ?: "Invalid path") }
    }

    private fun runAction(
        actionName: String,
        path: String,
    ) {
        val root = selectedRootId ?: return
        runRequest { fileAction(root, actionName, path, null, false).also { lastActionRequest = it } }
    }

    private fun runRequest(block: () -> String) {
        runCatching(block)
            .onSuccess { lastActionRequest = it }
            .onFailure { toast(ToastKind.DANGER, "File request failed", it.message ?: "Invalid path") }
    }

    private fun resolveActionResult() {
        val result = session.actionResult ?: return
        if (result.requestId != lastActionRequest || result.requestId == handledActionRequest) return
        handledActionRequest = result.requestId
        val replace = pendingReplace?.takeIf { it.requestId == result.requestId }
        pendingReplace = null
        if (!result.success && result.code == "already_exists" && replace != null) {
            confirm("Replace file", "${replace.path} already exists on the server. Replace it?", {
                runRequest(replace.retry)
            }, ModalKind.WARN)
            dropAnswered()
            return
        }
        dropAnswered()
        toast(
            if (result.success) ToastKind.SUCCESS else ToastKind.DANGER,
            if (result.success) "File action complete" else "File action failed",
            result.message,
        )
        if (result.success) navigate(currentPath, keepPage = true)
    }

    // An upload (including an editor save) changes the listing, e.g. the file size, so
    // reload it once each upload finishes.
    private fun refreshAfterUploads(transfers: List<FileTransferView>) {
        val finished = transfers.filter { it.direction == "upload" && it.status == "completed" && it.transferId !in refreshedUploads }
        if (finished.isEmpty()) return
        finished.forEach { refreshedUploads += it.transferId }
        if (session.editor == null) navigate(currentPath, keepPage = true)
    }

    // ---- Editor ----

    /** The name of the file open in the editor, or null while browsing. */
    val editorName: String? get() = session.editor?.path?.substringAfterLast('/')

    /** Goes up one level: closes the editor (asking first when there are unsaved edits), or lists the folder above. */
    fun back(): Boolean {
        when {
            session.editor != null -> requestCloseEditor()
            fileTools.dismiss() -> Unit
            selectedRootId != null && currentPath.isNotEmpty() -> up()
            else -> return false
        }
        return true
    }

    /** The open file's path while it has edits that are not saved, else null. */
    val unsavedPath: String? get() = session.editor?.path?.takeIf { code.dirty }

    /** The Close button: closes at once when nothing is unsaved, otherwise asks before dropping the edits. */
    fun requestCloseEditor() {
        val path = unsavedPath ?: return closeEditor()
        confirm(
            FilesModel.discardTitle(path),
            "Your changes to $path aren't saved. Closing drops them.",
            ::closeEditor,
            ModalKind.DANGER,
        )
    }

    /** Closes the editor without saving; reopening the file loads its text afresh. */
    fun closeEditor() {
        session.closeEditor()
        loadedEditorHash = null
    }

    /** Sends the editor's text for saving; the server refuses when the file changed since it was opened. */
    fun saveEditor() = sendSave(force = false)

    /** Asks, then saves even if the file changed on the server. */
    fun forceSaveEditor() =
        confirm("Force save", "Overwrite the server file even if it changed?", { sendSave(force = true) }, ModalKind.DANGER)

    private fun sendSave(force: Boolean) {
        val state = session.editor ?: return
        runRequest { saveFile(state.rootId, state.path, code.text, state.sha256, force) }
    }
}
