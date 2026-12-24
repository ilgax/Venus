package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.editor.EditorClipboard
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.FileToolServices
import dev.ilgax.venus.client.ui.page.files.FilesContent
import dev.ilgax.venus.client.ui.page.files.FilesFields
import dev.ilgax.venus.client.ui.page.files.FilesSession
import dev.ilgax.venus.client.ui.page.files.FilesState
import dev.ilgax.venus.client.ui.page.files.FilesUiSnapshot
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.protocol.MAX_FILE_ROOT_LABEL_LENGTH
import dev.ilgax.venus.protocol.MAX_FILE_SEARCH_QUERY
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.FileToolsMemory
import dev.ilgax.venus.state.FileTransferView
import dev.ilgax.venus.state.SessionState
import dev.ilgax.venus.state.fileToolsFeed
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Files page built with Compose: the same folder list, breadcrumb, root button, path,
 * destination and local boxes, actions, editor and root setup as the classic `FilesPage`, with the same
 * constructor callbacks. All the logic lives in [FilesState] and `FilesModel`; [FilesContent]
 * draws it. This class connects them to the screen: it feeds `SessionState` into the state every
 * frame and hosts the native text boxes (the root setup's two boxes included). The file editor is
 * Venus's own code editor with syntax colours.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeFilesPage(
    requestRoots: () -> String,
    requestList: (root: String, path: String, offset: Int, after: String?) -> String,
    action: (String, String, String, String?, Boolean) -> String,
    upload: (String, String, String, Boolean) -> String,
    download: (String, String, String, Boolean) -> String,
    openEditor: (String, String) -> String,
    saveEditor: (String, String, String, String, Boolean) -> String,
    cancelTransfer: (String) -> Unit,
    confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    toast: (ToastKind, String, String) -> Unit,
    saveRoot: (String, String?, String, String, Boolean) -> String = { _, _, _, _, _ -> error("Root setup is unavailable") },
    tools: FileToolServices = FileToolServices(),
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: FilesState =
        FilesState(
            session = FilesSessionView,
            requestRoots = requestRoots,
            requestList = requestList,
            fileAction = action,
            uploadFile = upload,
            downloadFile = download,
            openFile = openEditor,
            saveFile = saveEditor,
            cancelTransferRequest = cancelTransfer,
            confirm = confirm,
            toast = toast,
            saveRoot = saveRoot,
            gameDirectory = UiRuntime::gameDirectory,
            clipboard = UiRuntimeClipboard,
            tools = tools,
        )
    private val page: ComposePage =
        ComposePage(
            { FilesContent(state) },
            listOf(
                TextFieldSpec(FilesFields.PATH, "Server directory", maxLength = PATH_LENGTH),
                TextFieldSpec(FilesFields.DESTINATION, "Server destination", maxLength = PATH_LENGTH),
                TextFieldSpec(FilesFields.LOCAL, "Local source / destination", maxLength = LOCAL_LENGTH),
                TextFieldSpec(FilesFields.ROOT_NAME, "Name, e.g. Configs", maxLength = MAX_FILE_ROOT_LABEL_LENGTH),
                TextFieldSpec(FilesFields.ROOT_PATH, "Folder, e.g. config (empty = server)", maxLength = PATH_LENGTH),
                TextFieldSpec(FilesFields.TOOL_TARGET, "Folder or name", maxLength = PATH_LENGTH),
                TextFieldSpec(FilesFields.SEARCH, "Search this folder and below", maxLength = MAX_FILE_SEARCH_QUERY),
            ),
        )

    init {
        // Ctrl+C in a text box copies its text, and Enter in the tools' boxes runs them.
        state.fileTools.typingField = page::focusedFieldKey
    }

    /** The page's native text boxes, for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    /** A key went down: Enter in the path box opens it, the code editor takes the rest. True when consumed. */
    fun keyPressed(
        key: Int,
        scanCode: Int,
        modifiers: Int,
    ): Boolean {
        val enter = key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER
        if (enter && page.isFieldFocused(FilesFields.PATH)) {
            state.refresh()
            return true
        }
        return page.keyPressed(key, scanCode, modifiers)
    }

    /** A character was typed; the focused code editor takes it. True when consumed. */
    fun charTyped(codepoint: Int): Boolean = page.charTyped(codepoint)

    /** The pointer moved with a button held (selecting text in the code editor). */
    fun mouseDragged(
        mouseX: Double,
        mouseY: Double,
    ): Boolean = page.mouseDragged(mouseX, mouseY)

    /** Whether the code editor holds keyboard focus, so typing there is not the panel's hotkey. */
    fun editorFocused(): Boolean = page.hasFocusedNode()

    /** The open file's path while it has unsaved edits, so closing the panel can warn first. */
    fun unsavedPath(): String? = state.unsavedPath

    /** The page's state, for tests. */
    internal val stateForTest: FilesState get() = state

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): FilesUiSnapshot = state.snapshot()

    override fun layout(contentBounds: Bounds) = page.layout(contentBounds)

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        state.poll()
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() {
        state.onEnter()
        page.onEnter()
    }

    override fun onLeave() = page.onLeave()

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean = page.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseClicked(mouseX, mouseY, button)

    override fun mouseReleased(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseReleased(mouseX, mouseY, button)

    override fun trail(): List<String> = state.editorName?.let { listOf(it) }.orEmpty()

    override fun back(): Boolean = state.back()

    override fun filesDropped(paths: List<String>): Boolean = state.dropFiles(paths)

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()

    private companion object {
        const val PATH_LENGTH = 1024
        const val LOCAL_LENGTH = 4096
    }
}

/** The system clipboard, for the code editor. */
private object UiRuntimeClipboard : EditorClipboard {
    override fun read(): String = UiRuntime.readClipboard()

    override fun write(text: String) = UiRuntime.copyToClipboard(text)
}

/** The session as the Files page reads it: straight from [SessionState]. */
private object FilesSessionView : FilesSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val roots: FileRootsPacket? get() = SessionState.latestFileRoots
    override val list: FileListPacket? get() = SessionState.latestFileList
    override val actionResult: FileActionResultPacket? get() = SessionState.latestFileActionResult
    override val editor: FileEditorState? get() = SessionState.fileEditor
    override val transfers: List<FileTransferView> get() = SessionState.activeFileTransfers
    override val toolsSupported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.FILE_TOOLS)
    override val tools: FileToolsMemory get() = fileToolsFeed

    override fun closeEditor() = SessionState.closeFileEditor()
}
