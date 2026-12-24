package dev.ilgax.venus.client.ui.page.files

import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.FILE_CONFLICT_KEEP_BOTH
import dev.ilgax.venus.protocol.FILE_CONFLICT_REPLACE
import dev.ilgax.venus.protocol.FILE_TASK_COPY
import dev.ilgax.venus.protocol.FILE_TASK_DELETE
import dev.ilgax.venus.protocol.FILE_TASK_MOVE
import dev.ilgax.venus.protocol.FILE_TASK_ZIP
import dev.ilgax.venus.protocol.FileSearchHit
import dev.ilgax.venus.protocol.FileSearchResultPacket
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.state.FileEditorState
import dev.ilgax.venus.state.FileTaskRequest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileToolsTest {
    private val h = FilesHarness()
    private val tools get() = h.state.fileTools

    @AfterTest
    fun tearDown() = h.dispose()

    private fun ready() = h.ready(listOf(folderEntry("world"), fileEntry("a.txt"), fileEntry("b.txt")))

    private fun click(
        index: Int,
        modifiers: Int = 0,
    ) {
        h.host.input.modifiersProvider = { modifiers }
        h.selectRow(index)
        h.host.input.modifiersProvider = { 0 }
    }

    private fun answer(
        state: String,
        conflicts: List<String> = emptyList(),
        message: String = "",
    ) {
        h.session.tools.updateTask(
            FileTaskPacket(
                "file_task",
                h.session.tools.running!!
                    .requestId,
                state,
                conflicts = conflicts,
                message = message,
            ),
        )
        h.frame()
    }

    @Test
    fun `ctrl and shift clicks pick several rows and a plain click one`() {
        ready()
        click(0)
        click(2, Keys.MOD_CONTROL)
        assertEquals(listOf("world", "b.txt"), tools.targets())
        assertNull(h.state.selectedPath)
        click(0)
        click(2, Keys.MOD_SHIFT)
        assertEquals(listOf("world", "a.txt", "b.txt"), tools.targets())
        click(1)
        assertEquals(listOf("a.txt"), tools.targets())
        assertTrue(tools.picked.isEmpty)
    }

    @Test
    fun `ctrl c and ctrl v copy the chosen row into the open folder`() {
        ready()
        click(1)
        assertTrue(tools.key(Keys.C, Keys.MOD_CONTROL))
        h.state.navigate("world")
        h.frame()
        assertTrue(tools.key(Keys.V, Keys.MOD_CONTROL))

        assertEquals(FileTaskRequest(FILE_TASK_COPY, "r1", listOf("a.txt"), "r1", "world"), h.tasks.single())
    }

    @Test
    fun `keys belong to a focused text box`() {
        ready()
        click(1)
        tools.typingField = { FilesFields.PATH }

        assertEquals(false, tools.key(Keys.C, Keys.MOD_CONTROL))
        assertNull(tools.clipboard)
    }

    @Test
    fun `taken names are asked about one by one, then sent together`() {
        ready()
        click(1)
        click(2, Keys.MOD_CONTROL)
        h.click("Copy to…")
        h.type(FilesFields.TOOL_TARGET, "world")
        // The toolbar has a Copy of its own, so the form is sent with Enter.
        tools.typingField = { FilesFields.TOOL_TARGET }
        tools.key(Keys.ENTER, 0)
        h.frame()
        answer("conflicts", listOf("a.txt", "b.txt"))
        assertTrue(h.draw().texts.any { it.startsWith("a.txt already exists") })
        h.click("Keep both")
        h.click("Replace")

        assertEquals(mapOf("a.txt" to FILE_CONFLICT_KEEP_BOTH, "b.txt" to FILE_CONFLICT_REPLACE), h.tasks.last().resolutions)
        assertEquals(2, h.tasks.size)
    }

    @Test
    fun `apply to all answers the rest at once`() {
        ready()
        click(1)
        h.click("Zip")
        tools.submitPanel()
        assertEquals(FileTaskRequest(FILE_TASK_ZIP, "r1", listOf("a.txt"), destination = "a.zip"), h.tasks.single())
        answer("conflicts", listOf("a.zip"))
        tools.toggleApplyAll(true)
        h.frame()
        h.click("Skip")

        assertEquals("skip", h.tasks.last().resolveAll)
    }

    @Test
    fun `a running operation can be cancelled and ends with its summary`() {
        ready()
        click(1)
        tools.cut()
        h.state.navigate("world")
        h.frame()
        tools.paste()
        h.frame()
        h.click("Cancel")
        assertEquals(
            listOf(
                h.session.tools.running!!
                    .requestId,
            ),
            h.cancelledTasks,
        )

        answer("done", message = "Moved 1.")

        assertEquals(FILE_TASK_MOVE, h.tasks.single().operation)
        assertEquals(ToastKind.SUCCESS, h.toasts.last().kind)
        assertNull(tools.running)
        assertNull(tools.clipboard)
    }

    @Test
    fun `deleting several asks first and needs the count typed`() {
        ready()
        click(1)
        click(2, Keys.MOD_CONTROL)
        h.click("Delete")
        val ask = h.confirmations.single()
        assertEquals("Delete 2 items?", ask.title)
        assertEquals(ModalKind.IRREVERSIBLE, ask.kind)
        assertEquals(emptyList(), h.tasks)
        ask.action()

        assertEquals(FileTaskRequest(FILE_TASK_DELETE, "r1", listOf("a.txt", "b.txt")), h.tasks.single())
    }

    @Test
    fun `an older server's tools are off`() {
        h.session.toolsSupported = false
        ready()
        click(1)

        assertTrue(listOf("Copy", "Zip", "Search").none(h::enabled))
    }

    @Test
    fun `search matches show and open the file at their line`() {
        ready()
        h.click("Search")
        h.type(FilesFields.SEARCH, "needle")
        tools.selectMode(1)
        h.frame()
        h.click("Search")
        assertEquals(listOf("r1", "", "needle", "contents"), h.searches.single())
        val id =
            h.session.tools.search!!
                .requestId
        h.session.tools.addSearch(
            FileSearchResultPacket("file_search_result", id, listOf(FileSearchHit("w/a.txt", "file", 3, "a needle")), done = true),
        )
        h.frame()
        assertTrue(h.draw().texts.containsAll(listOf("w/a.txt:3", "a needle", "1 match")))

        tools.openHit(tools.results!!.hits.single())
        assertEquals("r1" to "w/a.txt", h.opens.single())
        h.session.editor = FileEditorState("r1", "w/a.txt", "1\n2\n3\n4", "hash")
        h.frame()

        assertEquals(2, h.state.code.head.line)
        h.state.closeEditor()
        h.frame()
        assertTrue(tools.searchOpen)
        assertTrue(h.state.back())
        assertEquals(false, tools.searchOpen)
    }

    @Test
    fun `a name match opens its folder and selects it`() {
        ready()
        tools.openSearch()
        tools.updateQuery("a")
        tools.search()
        h.frame()
        tools.openHit(FileSearchHit("world/a.txt", "file"))
        h.frame()
        h.answerList(listOf(fileEntry("a.txt", "world/a.txt")))

        assertEquals("world", h.state.currentPath)
        assertEquals("world/a.txt", h.state.selectedPath)
    }
}
