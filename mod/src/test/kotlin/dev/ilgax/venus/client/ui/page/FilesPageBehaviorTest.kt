package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileEntryPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.FileTransferView
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.components.MultiLineEditBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesPageBehaviorTest : UiTestFixture() {
    @Test
    fun `roots lists navigation and pagination stay correlated to latest request`() {
        val harness = Harness()
        val page = harness.page()
        page.layout(Bounds(0, 0, 800, 500))

        page.onEnter()
        assertEquals(0, harness.rootRequests)
        SessionState.markActive()
        page.onEnter()
        page.onEnter()
        assertEquals(1, harness.rootRequests)

        SessionState.updateFileRoots(roots())
        page.render(graphics, font, 0, 0, 0f)
        val firstRequest = page.currentUiState().lastListRequest!!
        assertEquals("r1", page.currentUiState().selectedRootId)
        assertEquals(ListRequest("r1", "", 0, null), harness.listRequests.single().second)

        SessionState.updateFileList(fileList("stale", nextOffset = 25))
        page.render(graphics, font, 0, 0, 0f)
        assertNull(page.currentUiState().nextOffset)

        SessionState.updateFileList(fileList(firstRequest, nextOffset = 50, nextAfter = "f:notes.txt"))
        page.render(graphics, font, 0, 0, 0f)
        assertEquals(50, page.currentUiState().nextOffset)
        assertEquals(1, page.currentUiState().page)
        assertTrue(page.mouseScrolled(20.0, 80.0, 0.0, -1.0))
        assertFalse(page.mouseScrolled(0.0, 0.0, 0.0, -1.0))

        assertTrue(page.mouseClicked(20.0, 70.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals("notes.txt", page.currentUiState().selectedPath)
        assertTrue(page.currentUiState().selectedEditable)
        // The previous-page half of the last button slot does nothing on the first page.
        assertTrue(page.mouseClicked(700.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(1, harness.listRequests.size)
        assertTrue(page.mouseClicked(760.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(ListRequest("r1", "", 50, "f:notes.txt"), harness.listRequests.last().second)
        assertEquals(2, page.currentUiState().page)
        assertTrue(page.mouseClicked(700.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(ListRequest("r1", "", 0, null), harness.listRequests.last().second)
        assertEquals(1, page.currentUiState().page)

        SessionState.updateFileList(
            fileList(
                page.currentUiState().lastListRequest!!,
                entries = listOf(directory()),
            ),
        )
        page.render(graphics, font, 0, 0, 0f)
        assertTrue(page.mouseClicked(20.0, 70.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertTrue(page.mouseClicked(20.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals("world", page.currentUiState().currentPath)
        assertEquals(ListRequest("r1", "world", 0, null), harness.listRequests.last().second)

        page.render(graphics, font, 0, 0, 0f)
        assertTrue(page.mouseClicked(20.0, 38.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals("r2", page.currentUiState().selectedRootId)
        assertEquals("", page.currentUiState().currentPath)
    }

    @Test
    fun `file actions confirmations failures results and transfer cancellation route callbacks`() {
        val harness = Harness()
        val page = readyPage(harness)
        val widgets = page.widgets()

        assertTrue(page.mouseClicked(20.0, 70.0, InputConstants.MOUSE_BUTTON_LEFT))
        (widgets[2] as net.minecraft.client.gui.components.EditBox).setValue("missing-local.txt")

        assertTrue(page.mouseClicked(210.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(Download("r1", "notes.txt", "missing-local.txt", false), harness.downloads.single())
        assertFalse(harness.downloads.single().overwrite)

        // Upload goes into the selected file's folder under the local name, and asks before replacing anything.
        val confirmationsBefore = harness.confirmations.size
        assertTrue(page.mouseClicked(115.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(confirmationsBefore, harness.confirmations.size)
        assertEquals(listOf<Any>("missing-local.txt", "r1", "missing-local.txt", false), harness.uploads.single())
        SessionState.updateFileActionResult(
            FileActionResultPacket("file_action_result", page.currentUiState().lastActionRequest!!, false, "already_exists", "exists"),
        )
        page.render(graphics, font, 0, 0, 0f)
        assertEquals("Replace file", harness.confirmations.last().title)
        assertTrue(
            harness.confirmations
                .last()
                .message
                .contains("missing-local.txt"),
        )
        harness.confirmations.last().action()
        assertEquals(listOf<Any>("missing-local.txt", "r1", "missing-local.txt", true), harness.uploads.last())

        // Moving onto itself is refused locally; a folder destination keeps the name.
        assertTrue(page.mouseClicked(500.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals("Pick a destination", harness.toasts.removeLast().title)
        (widgets[1] as net.minecraft.client.gui.components.EditBox).setValue("archive/")
        assertTrue(page.mouseClicked(500.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(FileAction("r1", "move", "notes.txt", "archive/notes.txt", false), harness.actions.last())

        assertTrue(page.mouseClicked(600.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(ModalKind.DANGER, harness.confirmations.last().kind)
        harness.confirmations.last().action()
        assertEquals("delete", harness.actions.last().action)

        assertTrue(page.mouseClicked(305.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        val actionRequest = page.currentUiState().lastActionRequest!!
        SessionState.updateFileActionResult(FileActionResultPacket("file_action_result", "unrelated", true, "ok", "wrong"))
        page.render(graphics, font, 0, 0, 0f)
        assertTrue(harness.toasts.isEmpty())

        SessionState.updateFileActionResult(FileActionResultPacket("file_action_result", actionRequest, true, "ok", "created"))
        page.render(graphics, font, 0, 0, 0f)
        assertEquals(ToastKind.SUCCESS, harness.toasts.single().kind)

        SessionState.updateFileTransfer(FileTransferView("transfer-1", "download", "notes.txt", 10, 100, 5, "running"))
        page.render(graphics, font, 0, 0, 0f)
        assertTrue(page.mouseClicked(750.0, 30.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(listOf("transfer-1"), harness.cancelledTransfers)
    }

    @Test
    fun `editor supports ordinary save force confirmation close and request failure toast`() {
        val harness = Harness()
        val page = readyPage(harness)
        SessionState.openFileEditor(FileEditorState("r1", "notes.txt", "before", "hash-1"))
        page.render(graphics, font, 0, 0, 0f)
        assertEquals("hash-1", page.currentUiState().loadedEditorHash)

        val editor = page.widgets().last() as MultiLineEditBox
        editor.setValue("after")
        assertTrue(page.mouseClicked(630.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(EditorSave("r1", "notes.txt", "after", "hash-1", false), harness.editorSaves.last())

        assertTrue(page.mouseClicked(710.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals("Force save", harness.confirmations.last().title)
        harness.confirmations.last().action()
        assertTrue(harness.editorSaves.last().force)

        harness.failNextAction = true
        SessionState.closeFileEditor()
        page.render(graphics, font, 0, 0, 0f)
        assertTrue(page.mouseClicked(305.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(ToastKind.DANGER, harness.toasts.last().kind)

        SessionState.openFileEditor(FileEditorState("r1", "notes.txt", "again", "hash-2"))
        page.render(graphics, font, 0, 0, 0f)
        assertTrue(page.mouseClicked(20.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertNull(SessionState.fileEditor)
        assertNull(page.currentUiState().loadedEditorHash)
    }

    @Test
    fun `editor buttons work on a page rebuilt while the editor is open`() {
        val harness = Harness()
        val page = harness.page()
        page.layout(Bounds(0, 0, 800, 500))
        SessionState.markActive()
        SessionState.updateFileRoots(roots())
        SessionState.openFileEditor(FileEditorState("r1", "notes.txt", "before", "hash-1"))
        page.onEnter()
        page.render(graphics, font, 0, 0, 0f)
        assertNull(page.currentUiState().selectedRootId)

        assertTrue(page.mouseClicked(630.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(EditorSave("r1", "notes.txt", "before", "hash-1", false), harness.editorSaves.last())

        assertTrue(page.mouseClicked(20.0, 465.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertNull(SessionState.fileEditor)
    }

    @Test
    fun `a server without roots opens root setup and adds the suggested root`() {
        val harness = Harness()
        val page = harness.page()
        page.layout(Bounds(0, 0, 800, 500))
        SessionState.markActive()
        page.onEnter()
        SessionState.updateFileRoots(FileRootsPacket("file_roots", "roots-1", emptyList(), canManage = true))
        page.render(graphics, font, 0, 0, 0f)

        assertTrue(page.mouseClicked(750.0, 470.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(RootSave("save", null, "Server", "", false), harness.rootSaves.single())

        val requestsBefore = harness.rootRequests
        SessionState.updateFileActionResult(FileActionResultPacket("file_action_result", "root-1", true, "ok", "File roots saved."))
        page.render(graphics, font, 0, 0, 0f)
        assertEquals(ToastKind.SUCCESS, harness.toasts.last().kind)
        assertEquals(requestsBefore + 1, harness.rootRequests)
    }

    private fun readyPage(harness: Harness): FilesPage {
        val page = harness.page()
        page.layout(Bounds(0, 0, 800, 500))
        SessionState.markActive()
        page.onEnter()
        SessionState.updateFileRoots(roots())
        page.render(graphics, font, 0, 0, 0f)
        SessionState.updateFileList(fileList(page.currentUiState().lastListRequest!!))
        page.render(graphics, font, 0, 0, 0f)
        return page
    }

    private fun roots(): FileRootsPacket =
        FileRootsPacket(
            "file_roots",
            "roots-1",
            listOf(FileRootPacket("r1", "World", true), FileRootPacket("r2", "Logs", false)),
        )

    private fun fileList(
        requestId: String,
        entries: List<FileEntryPacket> = listOf(file()),
        nextOffset: Int? = null,
        nextAfter: String? = null,
    ): FileListPacket = FileListPacket("file_list", requestId, "r1", "", entries, nextOffset, nextAfter)

    private fun file(): FileEntryPacket = FileEntryPacket("notes.txt", "notes.txt", "file", 2_048, 1, true)

    private fun directory(): FileEntryPacket = FileEntryPacket("world", "world", "directory", 0, 1, false)

    private data class Confirmation(
        val title: String,
        val action: () -> Unit,
        val kind: ModalKind,
        val message: String = "",
    )

    private data class Toast(
        val kind: ToastKind,
        val title: String,
        val message: String,
    )

    private data class FileAction(
        val root: String,
        val action: String,
        val path: String,
        val destination: String?,
        val overwrite: Boolean,
    )

    private data class Download(
        val root: String,
        val path: String,
        val local: String,
        val overwrite: Boolean,
    )

    private data class RootSave(
        val action: String,
        val id: String?,
        val label: String,
        val path: String,
        val writable: Boolean,
    )

    private data class EditorSave(
        val root: String,
        val path: String,
        val content: String,
        val hash: String,
        val force: Boolean,
    )

    private class Harness {
        var rootRequests = 0
        var sequence = 0
        var failNextAction = false
        val listRequests = mutableListOf<Pair<String, ListRequest>>()
        val actions = mutableListOf<FileAction>()
        val uploads = mutableListOf<List<Any>>()
        val downloads = mutableListOf<Download>()
        val editorSaves = mutableListOf<EditorSave>()
        val cancelledTransfers = mutableListOf<String>()
        val confirmations = mutableListOf<Confirmation>()
        val toasts = mutableListOf<Toast>()
        val rootSaves = mutableListOf<RootSave>()

        fun page(): FilesPage =
            FilesPage(
                requestRoots = {
                    rootRequests++
                    "roots-$rootRequests"
                },
                requestList = { root, path, offset, after ->
                    val id = "list-${++sequence}"
                    listRequests += id to ListRequest(root, path, offset, after)
                    id
                },
                action = { root, action, path, destination, overwrite ->
                    if (failNextAction) {
                        failNextAction = false
                        error("invalid path")
                    }
                    actions += FileAction(root, action, path, destination, overwrite)
                    "action-${++sequence}"
                },
                upload = { local, root, destination, overwrite ->
                    uploads += listOf(local, root, destination, overwrite)
                    "upload-${++sequence}"
                },
                download = { root, path, local, overwrite ->
                    downloads += Download(root, path, local, overwrite)
                    "download-${++sequence}"
                },
                openEditor = { _, _ -> "open-${++sequence}" },
                saveEditor = { root, path, content, hash, force ->
                    editorSaves += EditorSave(root, path, content, hash, force)
                    "save-${++sequence}"
                },
                cancelTransfer = cancelledTransfers::add,
                confirm = { title, message, action, kind -> confirmations += Confirmation(title, action, kind, message) },
                toast = { kind, title, message -> toasts += Toast(kind, title, message) },
                saveRoot = { action, id, label, path, writable ->
                    rootSaves += RootSave(action, id, label, path, writable)
                    "root-${rootSaves.size}"
                },
            )
    }
}

private data class ListRequest(
    val root: String,
    val path: String,
    val offset: Int,
    val after: String?,
)
