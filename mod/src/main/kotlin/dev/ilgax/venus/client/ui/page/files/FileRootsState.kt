package dev.ilgax.venus.client.ui.page.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.FileRootPacket

/**
 * The Files page's root setup, apart from drawing it: the form for a root's name, folder and
 * mode, which root is being edited, and the save, remove and new actions. The server checks every
 * change and writes it to its config. The fields are Compose state; the methods are what clicks call.
 */
class FileRootsState(
    private val session: FilesSession,
    private val saveRoot: (action: String, id: String?, label: String, path: String, writable: Boolean) -> String,
    private val requestRoots: () -> String,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    private val toast: (ToastKind, String, String) -> Unit,
    private val onClose: () -> Unit,
) {
    /** The roots list's scroll position. */
    val list = LazyListState()
    var nameInput by mutableStateOf("")
        private set
    var pathInput by mutableStateOf("")
        private set

    /** The root being edited, or null while the form adds a new one. */
    var editingId by mutableStateOf<String?>(null)
        private set
    var writable by mutableStateOf(false)
        private set
    private var pendingRequest: String? = null
    private var pendingWasAdd = false
    private var prefilled = false
    private var handledRequest: String? = null

    /** The label of the form's action button. */
    val saveLabel: String get() = if (editingId == null) "Add" else "Save"

    /** The heading over the name box. */
    val formTitle: String get() = if (editingId == null) "New root" else "Edit root"

    /** Settles an answer to the save in flight, and suggests a first root on a server with none. Call once a frame. */
    fun poll(roots: List<FileRootPacket>) {
        resolveResult()
        if (roots.isEmpty() && !prefilled) {
            // A sensible first root: the whole server folder, read-only.
            prefilled = true
            if (nameInput.isEmpty() && pathInput.isEmpty()) nameInput = "Server"
        }
    }

    fun updateName(value: String) {
        nameInput = value
    }

    fun updatePath(value: String) {
        pathInput = value
    }

    fun selectMode(index: Int) {
        writable = index == 1
    }

    /** Loads [root] into the form for editing. */
    fun select(root: FileRootPacket) {
        editingId = root.id
        nameInput = root.label
        pathInput = root.path.orEmpty()
        writable = root.writable
    }

    /** Finishes with the setup and goes back to the files. */
    fun done() {
        clearForm()
        onClose()
    }

    /** Empties the form so it adds a new root. */
    fun startNew() = clearForm()

    fun remove(roots: List<FileRootPacket>) {
        val root = roots.firstOrNull { it.id == editingId } ?: return
        confirm(
            "Remove root",
            "Stop showing ${root.label} in the panel? The files stay on the server.",
            { send("remove", root.id, root.label, root.path.orEmpty(), root.writable) },
            ModalKind.WARN,
        )
    }

    fun save(roots: List<FileRootPacket>) {
        val label = nameInput.trim()
        if (label.isEmpty()) {
            toast(ToastKind.WARN, "Name needed", "Give the root a name to show in the panel.")
            return
        }
        val wasWritable = roots.firstOrNull { it.id == editingId }?.writable == true
        val folder = pathInput.trim()
        val where = folder.ifEmpty { "the server folder" }
        val id = editingId
        val submit = { send("save", id, label, folder, writable) }
        if (writable && !wasWritable) {
            confirm(
                "Writable root",
                "Approved panel users will be able to change, upload and delete files in $where. Continue?",
                submit,
                ModalKind.WARN,
            )
        } else {
            submit()
        }
    }

    private fun send(
        action: String,
        id: String?,
        label: String,
        path: String,
        writable: Boolean,
    ) {
        runCatching { saveRoot(action, id, label, path, writable) }
            .onSuccess {
                pendingRequest = it
                pendingWasAdd = action == "save" && id == null || action == "remove"
            }.onFailure { toast(ToastKind.DANGER, "Could not save root", it.message ?: "Invalid root") }
    }

    private fun resolveResult() {
        val result = session.actionResult ?: return
        if (result.requestId != pendingRequest || result.requestId == handledRequest) return
        handledRequest = result.requestId
        if (result.success) {
            toast(ToastKind.SUCCESS, "Roots saved", "The server updated its file roots.")
            if (pendingWasAdd) clearForm()
            requestRoots()
        } else {
            toast(ToastKind.DANGER, "Could not save root", result.message)
        }
    }

    private fun clearForm() {
        editingId = null
        writable = false
        nameInput = ""
        pathInput = ""
    }

    companion object {
        /** The two modes a root can have, in the order of the mode switch. */
        val MODES = listOf("Read-only", "Writable")
    }
}
