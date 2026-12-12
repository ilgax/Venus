package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.page.files.FilesContent
import dev.ilgax.venus.client.ui.page.files.FilesFields
import dev.ilgax.venus.client.ui.page.files.FilesSession
import dev.ilgax.venus.client.ui.page.files.FilesState
import dev.ilgax.venus.client.ui.page.files.FilesUiSnapshot
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.protocol.MAX_FILE_ROOT_LABEL_LENGTH
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.FileTransferView
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Files page built with Compose: the same folder list, breadcrumb, root button, path,
 * destination and local boxes, actions, editor and root setup as [FilesPage], with the same
 * constructor callbacks. All the logic lives in [FilesState] and `FilesModel`; [FilesContent]
 * draws it. This class connects them to the screen: it feeds `SessionState` into the state every
 * frame and hosts the native text boxes, including Minecraft's multi-line editor for the file
 * editor and the root setup's two boxes. Set the JVM property `venus.legacyFiles=true` to get
 * [FilesPage] instead.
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
) : VenusPageContract {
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
            editorText = { page.fieldText(FilesFields.EDITOR).orEmpty() },
            gameDirectory = UiRuntime::gameDirectory,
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
                TextFieldSpec(
                    FilesFields.EDITOR,
                    "File contents",
                    maxLength = EDITOR_CHARACTER_LIMIT,
                    multiline = true,
                    lineLimit = EDITOR_LINE_LIMIT,
                ),
            ),
        )

    /** The page's native text boxes (the editor last), for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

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

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()

    private companion object {
        const val PATH_LENGTH = 1024
        const val LOCAL_LENGTH = 4096
        const val EDITOR_CHARACTER_LIMIT = 1_048_576
        const val EDITOR_LINE_LIMIT = 100_000
    }
}

/** The session as the Files page reads it: straight from [SessionState]. */
private object FilesSessionView : FilesSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val roots: FileRootsPacket? get() = SessionState.latestFileRoots
    override val list: FileListPacket? get() = SessionState.latestFileList
    override val actionResult: FileActionResultPacket? get() = SessionState.latestFileActionResult
    override val editor: FileEditorState? get() = SessionState.fileEditor
    override val transfers: List<FileTransferView> get() = SessionState.activeFileTransfers

    override fun closeEditor() = SessionState.closeFileEditor()
}
