package dev.ilgax.venus.client.ui.page.files

import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.FileTransferView
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesPageTest {
    private val h = FilesHarness()

    @AfterTest
    fun tearDown() = h.dispose()

    // ---- Roots and the list ----

    @Test
    fun `roots are asked for once the session is live`() {
        val idle = FilesHarness(active = false)
        idle.enter()
        assertEquals(0, idle.rootRequests)
        idle.session.active = true
        idle.frame()
        idle.enter()
        idle.enter()
        assertEquals(1, idle.rootRequests)
        // Losing the session forgets it, so the next one asks again.
        idle.session.active = false
        idle.frame()
        idle.session.active = true
        idle.frame()
        assertEquals(2, idle.rootRequests)
        idle.dispose()
    }

    @Test
    fun `the first root is listed from its top and its entries show`() {
        h.ready(listOf(folderEntry("world"), fileEntry("notes.txt", size = 2_048), fileEntry("link", kind = "symlink")))
        assertEquals(ListRequest("r1", "", 0, null), h.listRequests.single())
        assertEquals("r1", h.state.snapshot().selectedRootId)
        assertEquals(FilesView.BROWSER, h.state.view)
        val drawn = h.draw()
        assertTrue(drawn.texts.containsAll(listOf("world", "notes.txt", "link", "2.0 KiB")))
        assertEquals(listOf("folder", "file", "link"), drawn.icons)
        assertEquals(emptyList(), drawn.empties)
        assertEquals("World", h.button("World").layoutKey.let { (it as Pair<*, *>).first })
    }

    @Test
    fun `a list for another request is ignored and an empty folder says so`() {
        h.ready(emptyList())
        assertEquals(listOf("Directory is empty"), h.draw().empties)
        h.session.list = fileList("stale", listOf(fileEntry("x.txt")), nextOffset = 25)
        h.frame()
        assertEquals(emptyList(), h.state.entries)
        assertNull(h.state.snapshot().nextOffset)
        h.answerList(listOf(fileEntry("x.txt")), nextOffset = 50)
        assertEquals(1, h.state.entries.size)
        assertEquals(50, h.state.snapshot().nextOffset)
    }

    @Test
    fun `a full page of entries composes only the rows in view`() {
        h.ready((1..50).map { fileEntry("file-$it.txt") })
        assertTrue(h.rows().size < 30, "composed ${h.rows().size} rows")
        assertEquals(50, h.state.entries.size)
        h.state.list.scrollTo(1_000)
        h.frame()
        assertTrue(h.draw().texts.contains("file-50.txt"))
    }

    // ---- Navigation ----

    @Test
    fun `opening a folder lists it and the breadcrumb leads back`() {
        h.ready(listOf(folderEntry("plugins"), fileEntry("notes.txt")))
        h.selectRow(0)
        assertEquals("plugins", h.state.snapshot().selectedPath)
        assertEquals("directory", h.state.snapshot().selectedKind)
        assertTrue(h.click("Open"))
        assertEquals(ListRequest("r1", "plugins", 0, null), h.listRequests.last())
        assertEquals("plugins", h.state.snapshot().currentPath)
        assertEquals("plugins", h.state.pathInput)
        assertNull(h.state.snapshot().selectedPath)
        h.answerList(listOf(folderEntry("Essentials", "plugins/Essentials")))
        h.selectRow(0)
        h.click("Open")
        assertEquals("plugins/Essentials", h.state.snapshot().currentPath)
        assertTrue(h.hasCrumb("plugins"))
        assertTrue(h.hasCrumb("Essentials"))
        // The last crumb is where we are, so it does not react; an earlier one goes back to it.
        assertNull(h.crumb("Essentials").onClick)
        assertTrue(h.click(h.crumb("plugins")))
        assertEquals(ListRequest("r1", "plugins", 0, null), h.listRequests.last())
        assertEquals("plugins", h.state.snapshot().currentPath)
        assertTrue(h.click(h.crumb("World")))
        assertEquals(ListRequest("r1", "", 0, null), h.listRequests.last())
        assertEquals("", h.state.snapshot().currentPath)
    }

    @Test
    fun `up goes to the parent folder and refresh lists what the path box says`() {
        h.ready()
        h.state.navigate("a/b")
        h.frame()
        h.click("Up")
        assertEquals("a", h.state.snapshot().currentPath)
        h.click("Up")
        h.click("Up")
        assertEquals("", h.state.snapshot().currentPath)
        h.type(FilesFields.PATH, "logs\\old/")
        h.click("Refresh")
        assertEquals(ListRequest("r1", "logs/old", 0, null), h.listRequests.last())
        assertEquals("logs/old", h.state.pathInput)
    }

    @Test
    fun `the root button cycles through the browsable roots`() {
        h.session.roots =
            rootsPacket(
                roots =
                    listOf(
                        FileRootPacket("r1", "World", true),
                        FileRootPacket("gone", "Gone", true, available = false),
                        FileRootPacket("r2", "Logs", false),
                    ),
            )
        h.enter()
        h.frame()
        h.state.navigate("deep")
        h.click(h.button("World"))
        assertEquals("r2", h.state.snapshot().selectedRootId)
        assertEquals("", h.state.snapshot().currentPath)
        assertEquals(ListRequest("r2", "", 0, null), h.listRequests.last())
        assertTrue(h.hasButton("Logs"))
        h.click(h.button("Logs"))
        assertEquals("r1", h.state.snapshot().selectedRootId)
    }

    @Test
    fun `next and previous page walk the listing with the cursor the server gave`() {
        h.ready(listOf(fileEntry("a.txt")))
        h.answerList(listOf(fileEntry("a.txt")), nextOffset = 50, nextAfter = "f:a.txt")
        assertFalse(h.enabled("<"))
        assertTrue(h.enabled(">"))
        assertEquals(1, h.state.snapshot().page)
        h.click(">")
        assertEquals(ListRequest("r1", "", 50, "f:a.txt"), h.listRequests.last())
        assertEquals(2, h.state.snapshot().page)
        // The new page has no list yet, so Next is off until it arrives.
        assertFalse(h.enabled(">"))
        assertTrue(h.enabled("<"))
        h.answerList(listOf(fileEntry("b.txt")), nextOffset = 100, nextAfter = "f:b.txt")
        h.click(">")
        assertEquals(ListRequest("r1", "", 100, "f:b.txt"), h.listRequests.last())
        h.click("<")
        h.click("<")
        assertEquals(ListRequest("r1", "", 0, null), h.listRequests.last())
        assertEquals(1, h.state.snapshot().page)
        assertFalse(h.enabled("<"))
    }

    @Test
    fun `changing folder starts at page one and the top of the list`() {
        h.ready((1..50).map { fileEntry("f$it.txt") })
        h.answerList((1..50).map { fileEntry("f$it.txt") }, nextOffset = 50)
        h.click(">")
        assertEquals(2, h.state.snapshot().page)
        h.state.list.scrollTo(100)
        h.state.navigate("other")
        assertEquals(1, h.state.snapshot().page)
        assertEquals(0, h.state.list.position)
    }

    // ---- Actions ----

    @Test
    fun `choosing an entry points the destination at its folder`() {
        h.ready(listOf(fileEntry("a.txt", "logs/a.txt"), fileEntry("b.txt")))
        h.selectRow(0)
        assertEquals("logs/", h.state.destinationInput)
        h.selectRow(1)
        assertEquals("", h.state.destinationInput)
        assertEquals(true, h.state.snapshot().selectedEditable)
    }

    @Test
    fun `download sends the chosen file and asks before replacing a local one`() {
        h.ready()
        h.selectRow(1)
        h.type(FilesFields.LOCAL, "missing-local.txt")
        h.click("Download")
        assertEquals(DownloadCall("r1", "notes.txt", "missing-local.txt", false), h.downloads.single())
        assertEquals(0, h.confirmations.size)
        Files.writeString(h.gameDirectory.resolve("there.txt"), "x")
        h.type(FilesFields.LOCAL, "there.txt")
        h.click("Download")
        assertEquals(1, h.downloads.size)
        val ask = h.confirmations.single()
        assertEquals("Replace local file", ask.title)
        assertEquals(ModalKind.WARN, ask.kind)
        ask.action()
        assertEquals(DownloadCall("r1", "notes.txt", "there.txt", true), h.downloads.last())
    }

    @Test
    fun `download does nothing without a chosen entry`() {
        h.ready()
        h.click("Download")
        assertEquals(0, h.downloads.size)
    }

    @Test
    fun `upload goes next to the chosen file and asks before replacing on the server`() {
        h.ready()
        h.selectRow(1)
        h.type(FilesFields.LOCAL, "mods/local.jar")
        h.click("Upload")
        assertEquals(UploadCall("mods/local.jar", "r1", "local.jar", false), h.uploads.single())
        h.session.actionResult = actionResult(h.state.snapshot().lastActionRequest!!, false, "already_exists", "exists")
        h.frame()
        val ask = h.confirmations.single()
        assertEquals("Replace file", ask.title)
        assertTrue(ask.message.contains("local.jar"))
        assertEquals(emptyList(), h.toasts)
        ask.action()
        assertEquals(UploadCall("mods/local.jar", "r1", "local.jar", true), h.uploads.last())
        // The same answer is not handled twice.
        h.frame()
        assertEquals(1, h.confirmations.size)
    }

    @Test
    fun `upload needs a local file`() {
        h.ready()
        h.click("Upload")
        assertEquals("Choose a local file", h.toasts.single().title)
        assertEquals(0, h.uploads.size)
    }

    @Test
    fun `the destination box picks the folder or the new name for an upload`() {
        h.ready(listOf(folderEntry("world"), fileEntry("notes.txt")))
        h.type(FilesFields.LOCAL, "a.txt")
        h.type(FilesFields.DESTINATION, "world")
        h.click("Upload")
        assertEquals("world/a.txt", h.uploads.last().destination)
        h.type(FilesFields.DESTINATION, "other/renamed.txt")
        h.click("Upload")
        assertEquals("other/renamed.txt", h.uploads.last().destination)
    }

    @Test
    fun `new file and new folder send the destination as typed`() {
        h.ready()
        h.type(FilesFields.DESTINATION, "plugins/new.yml")
        h.click("New File")
        assertEquals(FileActionCall("r1", "create_file", "plugins/new.yml", null, false), h.actions.last())
        h.type(FilesFields.DESTINATION, "plugins/fresh")
        h.click("New Folder")
        assertEquals(FileActionCall("r1", "create_directory", "plugins/fresh", null, false), h.actions.last())
    }

    @Test
    fun `move refuses to move onto itself and keeps the name when given a folder`() {
        h.ready()
        h.selectRow(1)
        h.type(FilesFields.DESTINATION, "")
        h.click("Move")
        assertEquals("Pick a destination", h.toasts.removeLast().title)
        assertEquals(0, h.actions.size)
        h.type(FilesFields.DESTINATION, "archive/")
        h.click("Move")
        assertEquals(FileActionCall("r1", "move", "notes.txt", "archive/notes.txt", false), h.actions.last())
        // Moving onto something that exists offers to replace it.
        h.session.actionResult = actionResult(h.state.snapshot().lastActionRequest!!, false, "already_exists", "exists")
        h.frame()
        h.confirmations.last().action()
        assertEquals(FileActionCall("r1", "move", "notes.txt", "archive/notes.txt", true), h.actions.last())
    }

    @Test
    fun `delete confirms as a danger before sending`() {
        h.ready()
        h.selectRow(1)
        h.click("Delete")
        assertEquals(0, h.actions.size)
        val ask = h.confirmations.single()
        assertEquals(ModalKind.DANGER, ask.kind)
        assertTrue(ask.message.contains("notes.txt"))
        ask.action()
        assertEquals(FileActionCall("r1", "delete", "notes.txt", null, false), h.actions.last())
    }

    @Test
    fun `a failing request becomes a toast`() {
        h.ready()
        h.failNextAction = true
        h.type(FilesFields.DESTINATION, "x")
        h.click("New File")
        assertEquals(ToastKind.DANGER, h.toasts.single().kind)
        assertEquals("invalid path", h.toasts.single().message)
    }

    @Test
    fun `results toast once for their own request and a success reloads the page`() {
        h.ready()
        h.type(FilesFields.DESTINATION, "x.txt")
        h.click("New File")
        val request = h.state.snapshot().lastActionRequest!!
        h.session.actionResult = actionResult("unrelated")
        h.frame()
        assertEquals(emptyList(), h.toasts)
        val listsBefore = h.listRequests.size
        h.session.actionResult = actionResult(request, message = "created")
        h.frame()
        h.frame()
        assertEquals(ToastKind.SUCCESS, h.toasts.single().kind)
        assertEquals("created", h.toasts.single().message)
        assertEquals(listsBefore + 1, h.listRequests.size)
        // A refusal toasts as a danger and leaves the list alone.
        h.type(FilesFields.DESTINATION, "y.txt")
        h.click("New File")
        h.session.actionResult = actionResult(h.state.snapshot().lastActionRequest!!, false, "denied", "no")
        h.frame()
        assertEquals(ToastKind.DANGER, h.toasts.last().kind)
        assertEquals(listsBefore + 1, h.listRequests.size)
    }

    @Test
    fun `open on a file that cannot be edited warns`() {
        h.ready(listOf(fileEntry("big.bin", editable = false), fileEntry("notes.txt")))
        h.selectRow(0)
        h.click("Open")
        assertEquals("Cannot edit file", h.toasts.single().title)
        assertEquals(0, h.opens.size)
        h.selectRow(1)
        h.click("Open")
        assertEquals("r1" to "notes.txt", h.opens.single())
    }

    @Test
    fun `the local box shows where its path really is`() {
        h.ready()
        assertEquals("", h.state.localPreview)
        h.type(FilesFields.LOCAL, "saves/a.txt")
        val expected =
            h.gameDirectory
                .resolve("saves/a.txt")
                .toAbsolutePath()
                .normalize()
                .toString()
        assertEquals(expected, h.state.localPreview)
        assertTrue(h.draw().texts.any { it.startsWith("Local: ") })
    }

    // ---- Transfers ----

    @Test
    fun `a running transfer shows its progress and can be cancelled`() {
        h.ready()
        assertFalse(h.hasButton("Cancel"))
        h.session.transfers = listOf(FileTransferView("t-1", "download", "notes.txt", 10, 100, 5, "running"))
        h.frame()
        val drawn = h.draw()
        assertTrue(drawn.texts.contains("download: 10 B / 100 B 5 B/s running"))
        assertEquals(listOf(0.1f), drawn.progress)
        h.click("Cancel")
        assertEquals(listOf("t-1"), h.cancelled)
        h.session.transfers = listOf(FileTransferView("t-1", "download", "notes.txt", 100, 100, 5, "completed"))
        h.frame()
        assertFalse(h.hasButton("Cancel"))
        assertTrue(h.draw().texts.any { it.endsWith("completed") })
    }

    @Test
    fun `a finished upload reloads the folder once`() {
        h.ready()
        val before = h.listRequests.size
        h.session.transfers = listOf(FileTransferView("up-1", "upload", "a.txt", 5, 5, 1, "completed"))
        h.frame()
        h.frame()
        assertEquals(before + 1, h.listRequests.size)
        h.session.transfers = listOf(FileTransferView("up-1", "upload", "a.txt", 5, 5, 1, "completed"))
        h.frame()
        assertEquals(before + 1, h.listRequests.size)
        h.session.transfers = listOf(FileTransferView("up-2", "upload", "b.txt", 5, 5, 1, "completed"))
        h.frame()
        assertEquals(before + 2, h.listRequests.size)
    }

    // ---- Editor ----

    @Test
    fun `the editor replaces the browser and hands its text to save`() {
        h.ready()
        h.session.editor = FileEditorState("r1", "server.properties", "motd=Hi", "hash-1")
        h.frame()
        assertEquals(FilesView.EDITOR, h.state.view)
        assertEquals("motd=Hi", h.field(FilesFields.EDITOR)!!.value)
        assertEquals("hash-1", h.state.snapshot().loadedEditorHash)
        assertNull(h.field(FilesFields.PATH))
        assertFalse(h.hasButton("Open"))
        assertTrue(h.draw().texts.contains("server.properties"))
        h.editorText = "motd=Changed"
        h.click("Save")
        assertEquals(SaveCall("r1", "server.properties", "motd=Changed", "hash-1", false), h.saves.single())
    }

    @Test
    fun `force save asks first and then saves with force`() {
        h.ready()
        h.session.editor = FileEditorState("r1", "a.yml", "x: 1", "hash-1")
        h.frame()
        h.editorText = "x: 2"
        h.click("Force Save")
        assertEquals(0, h.saves.size)
        val ask = h.confirmations.single()
        assertEquals("Force save", ask.title)
        assertEquals(ModalKind.DANGER, ask.kind)
        ask.action()
        assertEquals(SaveCall("r1", "a.yml", "x: 2", "hash-1", true), h.saves.single())
    }

    @Test
    fun `a failing save becomes a toast`() {
        h.ready()
        h.session.editor = FileEditorState("r1", "a.yml", "x: 1", "hash-1")
        h.frame()
        h.failNextSave = true
        h.click("Save")
        assertEquals(ToastKind.DANGER, h.toasts.single().kind)
    }

    @Test
    fun `close leaves the editor and reopening the same file loads its text again`() {
        h.ready()
        val file = FileEditorState("r1", "a.yml", "x: 1", "hash-1")
        h.session.editor = file
        h.frame()
        h.click("Close")
        assertEquals(1, h.session.editorCloses)
        assertNull(h.state.snapshot().loadedEditorHash)
        assertEquals(FilesView.BROWSER, h.state.view)
        assertNull(h.field(FilesFields.EDITOR))
        h.session.editor = file
        h.frame()
        assertEquals("hash-1", h.state.snapshot().loadedEditorHash)
        assertEquals("x: 1", h.field(FilesFields.EDITOR)!!.value)
    }

    @Test
    fun `a newer version of the open file replaces the editor text`() {
        h.ready()
        h.session.editor = FileEditorState("r1", "a.yml", "old", "hash-1")
        h.frame()
        h.session.editor = FileEditorState("r1", "a.yml", "new", "hash-2")
        h.frame()
        assertEquals("new", h.field(FilesFields.EDITOR)!!.value)
        assertEquals("hash-2", h.state.snapshot().loadedEditorHash)
    }

    @Test
    fun `the editor buttons work on a page built while the editor was open`() {
        session(FileEditorState("r1", "a.yml", "x", "hash-1"))
        assertNull(h.state.snapshot().selectedRootId)
        h.click("Save")
        assertEquals(SaveCall("r1", "a.yml", "", "hash-1", false), h.saves.single())
        h.click("Close")
        assertNull(h.session.editor)
    }

    private fun session(editor: FileEditorState) {
        h.session.roots = rootsPacket()
        h.session.editor = editor
        h.enter()
    }

    // ---- States without a browser ----

    @Test
    fun `without a session the page asks to authenticate`() {
        h.session.active = false
        h.frame()
        assertEquals(FilesView.INACTIVE, h.state.view)
        assertEquals(listOf("Authenticate to manage files"), h.draw().empties)
        assertNull(h.field(FilesFields.PATH))
    }

    @Test
    fun `roots that have not arrived show loading and none configured show disabled`() {
        h.session.active = true
        h.enter()
        assertEquals(FilesView.UNAVAILABLE, h.state.view)
        assertEquals(listOf("Loading file roots"), h.draw().empties)
        h.session.roots = rootsPacket(roots = emptyList())
        h.frame()
        assertEquals(listOf("File access is disabled"), h.draw().empties)
        // Roots whose folder is missing cannot be browsed either.
        h.session.roots = rootsPacket(roots = listOf(FileRootPacket("r1", "World", true, available = false)))
        h.frame()
        assertEquals(FilesView.UNAVAILABLE, h.state.view)
    }

    @Test
    fun `the roots button is off unless the server allows setup`() {
        h.ready()
        assertFalse(h.enabled("Roots"))
        h.state.openRootSetup()
        assertEquals("Root setup is off", h.toasts.single().title)
        assertEquals(FilesView.BROWSER, h.state.view)
    }

    // ---- Root setup ----

    @Test
    fun `a server without roots opens setup with a suggested root and adds it`() {
        h.session.active = true
        h.session.roots = rootsPacket(canManage = true, roots = emptyList())
        h.enter()
        assertEquals(FilesView.SETUP, h.state.view)
        assertEquals("Server", h.state.setup.nameInput)
        assertEquals("Server", h.field(FilesFields.ROOT_NAME)!!.value)
        assertEquals(listOf("No roots yet. Add the first one below."), h.draw().empties)
        assertFalse(h.hasButton("Done"))
        assertFalse(h.enabled("Remove"))
        h.click("Add")
        assertEquals(RootSaveCall("save", null, "Server", "", false), h.rootSaves.single())
        val before = h.rootRequests
        h.session.actionResult = actionResult("root-1", message = "File roots saved.")
        h.frame()
        assertEquals(ToastKind.SUCCESS, h.toasts.last().kind)
        assertEquals(before + 1, h.rootRequests)
        assertEquals("", h.state.setup.nameInput)
    }

    @Test
    fun `a refused root save toasts the reason and keeps the form`() {
        h.session.active = true
        h.session.roots = rootsPacket(canManage = true, roots = emptyList())
        h.enter()
        h.type(FilesFields.ROOT_NAME, "Configs")
        h.type(FilesFields.ROOT_PATH, "config")
        h.click("Add")
        h.session.actionResult = actionResult("root-1", success = false, code = "bad", message = "No such folder")
        h.frame()
        assertEquals(ToastKind.DANGER, h.toasts.last().kind)
        assertEquals("No such folder", h.toasts.last().message)
        assertEquals("Configs", h.state.setup.nameInput)
    }

    @Test
    fun `a root needs a name`() {
        h.session.active = true
        h.session.roots = rootsPacket(canManage = true, roots = emptyList())
        h.enter()
        h.type(FilesFields.ROOT_NAME, "  ")
        h.click("Add")
        assertEquals("Name needed", h.toasts.single().title)
        assertEquals(0, h.rootSaves.size)
    }

    @Test
    fun `a writable root asks first and editing a root saves it by id`() {
        h.session.active = true
        h.session.roots = rootsPacket(canManage = true)
        h.enter()
        h.click("Roots")
        assertEquals(FilesView.SETUP, h.state.view)
        assertTrue(h.hasButton("Done"))
        // Pick the read-only Logs root and make it writable.
        h.click(h.rows()[1])
        assertEquals("r2", h.state.setup.editingId)
        assertEquals("Logs", h.field(FilesFields.ROOT_NAME)!!.value)
        assertEquals("Save", h.state.setup.saveLabel)
        h.state.setup.selectMode(1)
        h.frame()
        h.click("Save")
        assertEquals(0, h.rootSaves.size)
        val ask = h.confirmations.single()
        assertEquals("Writable root", ask.title)
        ask.action()
        assertEquals(RootSaveCall("save", "r2", "Logs", "", true), h.rootSaves.single())
        // Saving a root that was already writable needs no question.
        h.click(h.rows()[0])
        h.click("Save")
        assertEquals(RootSaveCall("save", "r1", "World", "", true), h.rootSaves.last())
        assertEquals(1, h.confirmations.size)
    }

    @Test
    fun `remove confirms and sends the edited root`() {
        h.session.active = true
        h.session.roots = rootsPacket(canManage = true)
        h.enter()
        h.click("Roots")
        h.click(h.rows()[0])
        assertTrue(h.enabled("Remove"))
        h.click("Remove")
        assertEquals(ModalKind.WARN, h.confirmations.single().kind)
        h.confirmations.single().action()
        assertEquals(RootSaveCall("remove", "r1", "World", "", true), h.rootSaves.single())
        // New empties the form again.
        h.click("New")
        assertNull(h.state.setup.editingId)
        assertEquals("Add", h.state.setup.saveLabel)
    }

    @Test
    fun `done goes back to the files`() {
        h.session.active = true
        h.session.roots = rootsPacket(canManage = true)
        h.enter()
        h.click("Roots")
        assertEquals(FilesView.SETUP, h.state.view)
        h.click("Done")
        assertEquals(FilesView.BROWSER, h.state.view)
        assertTrue(h.hasButton("Open"))
    }

    @Test
    fun `setup lists roots whose folder is missing`() {
        h.session.active = true
        h.session.roots =
            rootsPacket(
                canManage = true,
                roots =
                    listOf(
                        FileRootPacket("r1", "World", true, path = "world"),
                        FileRootPacket("r2", "Gone", false, path = "gone", available = false),
                    ),
            )
        h.enter()
        h.click("Roots")
        assertEquals(2, h.rows().size)
        val texts = h.draw().texts
        assertTrue(texts.containsAll(listOf("World", "world", "Writable", "Gone", "gone", "Folder missing")))
    }
}
