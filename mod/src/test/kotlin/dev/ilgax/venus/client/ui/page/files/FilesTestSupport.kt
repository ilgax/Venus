package dev.ilgax.venus.client.ui.page.files

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.editor.EditorClipboard
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.module.FileToolServices
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileEntryPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.FileTaskRequest
import dev.ilgax.venus.state.FileToolsMemory
import dev.ilgax.venus.state.FileTransferView
import java.nio.file.Files
import java.nio.file.Path

/** A session whose values the test sets directly. */
class FakeFilesSession : FilesSession {
    override var active = true
    override var roots: FileRootsPacket? = null
    override var list: FileListPacket? = null
    override var actionResult: FileActionResultPacket? = null
    override var editor: FileEditorState? = null
    override var transfers: List<FileTransferView> = emptyList()
    override var toolsSupported = true
    override val tools = FileToolsMemory()
    var editorCloses = 0

    override fun closeEditor() {
        editor = null
        editorCloses++
    }
}

data class ListRequest(
    val root: String,
    val path: String,
    val offset: Int,
    val after: String?,
)

data class FileActionCall(
    val root: String,
    val action: String,
    val path: String,
    val destination: String?,
    val overwrite: Boolean,
)

data class UploadCall(
    val local: String,
    val root: String,
    val destination: String,
    val overwrite: Boolean,
)

data class DownloadCall(
    val root: String,
    val path: String,
    val local: String,
    val overwrite: Boolean,
)

data class SaveCall(
    val root: String,
    val path: String,
    val content: String,
    val hash: String,
    val force: Boolean,
)

data class RootSaveCall(
    val action: String,
    val id: String?,
    val label: String,
    val path: String,
    val writable: Boolean,
)

data class Confirmation(
    val title: String,
    val message: String,
    val action: () -> Unit,
    val kind: ModalKind,
)

data class Toast(
    val kind: ToastKind,
    val title: String,
    val message: String,
)

fun rootsPacket(
    canManage: Boolean = false,
    roots: List<FileRootPacket> = listOf(FileRootPacket("r1", "World", true), FileRootPacket("r2", "Logs", false)),
) = FileRootsPacket("file_roots", "roots-1", roots, canManage)

fun fileEntry(
    name: String,
    path: String = name,
    kind: String = "file",
    size: Long = 2_048,
    editable: Boolean = true,
) = FileEntryPacket(name, path, kind, size, 1_700_000_000_000L, editable)

fun folderEntry(
    name: String,
    path: String = name,
) = fileEntry(name, path, "directory", 0, false)

fun fileList(
    requestId: String,
    entries: List<FileEntryPacket>,
    root: String = "r1",
    path: String = "",
    nextOffset: Int? = null,
    nextAfter: String? = null,
) = FileListPacket("file_list", requestId, root, path, entries, nextOffset, nextAfter)

fun actionResult(
    requestId: String,
    success: Boolean = true,
    code: String = "ok",
    message: String = "done",
) = FileActionResultPacket("file_action_result", requestId, success, code, message)

/** Remembers what the Files page asked its canvas to draw. */
class FilesRecorder : NodeCanvas {
    val texts = ArrayList<String>()
    val icons = ArrayList<String>()
    val empties = ArrayList<String>()
    val progress = ArrayList<Float>()

    override fun width(text: String): Int = FakeMeasurer.width(text)

    override val lineHeight: Int get() = FakeMeasurer.lineHeight

    override fun box(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fill: Int,
        fillEnd: Int,
        border: Int,
        borderWidth: Int,
        glass: Float,
    ) {}

    override fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    ) {
        texts += text
    }

    override fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {}

    override fun popClip() {}

    override fun icon(
        name: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        icons += name
    }

    override fun emptyState(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        empties += message
    }

    override fun progress(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        progress: Float,
        color: Int,
    ) {
        this.progress += progress
    }
}

/**
 * The real Files page content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Clicks go through the host's input dispatcher like the game's would; confirms are
 * recorded and only run when the test calls their action.
 */
class FilesHarness(
    width: Int = 560,
    height: Int = 340,
    val gameDirectory: Path = Files.createTempDirectory("venus-files-test"),
    active: Boolean = true,
) {
    /** What the code editor's clipboard holds. */
    val clipboard = FakeClipboard()

    /** The code editor's clock in milliseconds; tests move it to separate typing groups or clicks. */
    var now = 1_000L

    val session = FakeFilesSession().also { it.active = active }
    var rootRequests = 0
    var sequence = 0
    var failNextAction = false
    var failNextSave = false

    val listRequests = mutableListOf<ListRequest>()
    val actions = mutableListOf<FileActionCall>()
    val uploads = mutableListOf<UploadCall>()
    val downloads = mutableListOf<DownloadCall>()
    val opens = mutableListOf<Pair<String, String>>()
    val saves = mutableListOf<SaveCall>()
    val cancelled = mutableListOf<String>()
    val confirmations = mutableListOf<Confirmation>()
    val toasts = mutableListOf<Toast>()
    val rootSaves = mutableListOf<RootSaveCall>()
    val tasks = mutableListOf<FileTaskRequest>()
    val cancelledTasks = mutableListOf<String>()
    val searches = mutableListOf<List<String>>()

    val state =
        FilesState(
            session = session,
            requestRoots = { "roots-${++rootRequests}" },
            requestList = { root, path, offset, after ->
                listRequests += ListRequest(root, path, offset, after)
                "list-${++sequence}"
            },
            fileAction = { root, action, path, destination, overwrite ->
                if (failNextAction) {
                    failNextAction = false
                    error("invalid path")
                }
                actions += FileActionCall(root, action, path, destination, overwrite)
                "action-${++sequence}"
            },
            uploadFile = { local, root, destination, overwrite ->
                uploads += UploadCall(local, root, destination, overwrite)
                "upload-${++sequence}"
            },
            downloadFile = { root, path, local, overwrite ->
                downloads += DownloadCall(root, path, local, overwrite)
                "download-${++sequence}"
            },
            openFile = { root, path ->
                opens += root to path
                "open-${++sequence}"
            },
            saveFile = { root, path, content, hash, force ->
                if (failNextSave) {
                    failNextSave = false
                    error("invalid path")
                }
                saves += SaveCall(root, path, content, hash, force)
                "save-${++sequence}"
            },
            cancelTransferRequest = { cancelled += it },
            confirm = { title, message, action, kind -> confirmations += Confirmation(title, message, action, kind) },
            toast = { kind, title, message -> toasts += Toast(kind, title, message) },
            saveRoot = { action, id, label, path, writable ->
                rootSaves += RootSaveCall(action, id, label, path, writable)
                "root-${rootSaves.size}"
            },
            gameDirectory = { gameDirectory },
            clipboard = clipboard,
            editorClock = { now },
            tools =
                FileToolServices(
                    start = {
                        tasks += it
                        "task-${++sequence}"
                    },
                    cancel = { cancelledTasks += it },
                    search = { root, path, query, mode ->
                        searches += listOf(root, path, query, mode)
                        "search-${++sequence}"
                    },
                ),
        )
    val menu = MenuState()
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        host.setContent { WithMenu(menu) { FilesContent(state) } }
        host.setBounds(Bounds(0, 0, width, height))
        frame()
    }

    /** One render frame: poll the session, recompose, lay out. */
    fun frame() {
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    /** Opens the page like the screen does: the first frame after entering. */
    fun enter() {
        state.onEnter()
        frame()
    }

    /** A live session with roots, the page entered and the first folder listed with [entries]. */
    fun ready(
        entries: List<FileEntryPacket> = listOf(folderEntry("world"), fileEntry("notes.txt")),
        canManage: Boolean = false,
    ) {
        session.active = true
        session.roots = rootsPacket(canManage)
        enter()
        frame()
        answerList(entries)
    }

    /** Answers the newest list request with [entries] and renders. */
    fun answerList(
        entries: List<FileEntryPacket>,
        nextOffset: Int? = null,
        nextAfter: String? = null,
    ) {
        val request = state.snapshot().lastListRequest!!
        val last = listRequests.last()
        session.list = fileList(request, entries, last.root, last.path, nextOffset, nextAfter)
        frame()
    }

    fun all(): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out.asSequence()
    }

    /** The button labelled [label]. */
    fun button(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? Pair<*, *>)?.first == label }

    fun hasButton(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { (it.layoutKey as? Pair<*, *>)?.first == label }

    /** Whether the button labelled [label] reacts to clicks (disabled buttons do not). */
    fun enabled(label: String): Boolean = button(label).onClick != null

    /** The breadcrumb entry showing [label]. */
    fun crumb(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.layoutKey == label }

    fun hasCrumb(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.layoutKey == label }

    fun field(key: String): TextFieldNode? = all().filterIsInstance<TextFieldNode>().firstOrNull { it.key == key }

    /** The folder list's scrolling node, when it is showing entries. */
    fun list(): CanvasNode? = all().filterIsInstance<CanvasNode>().firstOrNull { it.style.scrollable }

    /** The rows composed in the list. */
    fun rows(): List<VNode> = list()?.children?.filter { it is BoxNode }.orEmpty()

    /** Draws the tree and reports what the page asked for. */
    fun draw(): FilesRecorder = FilesRecorder().also { NodeRenderer.draw(host.root, it) }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    fun click(label: String): Boolean = click(button(label))

    /** Opens the dropdown saying [label] with a click and picks option [index] of its menu. */
    fun choose(
        label: String,
        index: Int,
    ) {
        click(all().dropdown(label)!!)
        check(menu.isOpen) { "the menu of $label did not open" }
        menu.pick(index)
        frame()
    }

    /** Chooses the [index]th composed row. */
    fun selectRow(index: Int) = click(rows()[index])

    fun type(
        key: String,
        text: String,
    ) {
        field(key)!!.onValueChange!!.invoke(text)
        frame()
    }

    fun dispose() {
        host.dispose()
        gameDirectory.toFile().deleteRecursively()
    }
}

/** A clipboard held in memory. */
class FakeClipboard : EditorClipboard {
    var text = ""

    override fun read(): String = text

    override fun write(text: String) {
        this.text = text
    }
}
