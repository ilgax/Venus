package dev.ilgax.venus.client.ui.page.files

import dev.ilgax.venus.client.ui.compose.editor.Pos
import dev.ilgax.venus.client.ui.compose.editor.SyntaxLanguage
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.state.FileEditorState
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Files page with Venus's own code editor, the default. */
class FilesCodeEditorTest {
    private val h = FilesHarness()

    @AfterTest
    fun tearDown() = h.dispose()

    private fun open(
        name: String = "server.properties",
        content: String = "motd=Hi\nmax-players=20",
        hash: String = "hash-1",
    ) {
        h.ready()
        h.session.editor = FileEditorState("r1", name, content, hash)
        h.frame()
    }

    private fun editorNode(): CanvasNode = h.all().filterIsInstance<CanvasNode>().first { it.focusable }

    private fun type(text: String) {
        h.host.input.mouseClicked(editorNode().bounds.centerX.toDouble(), editorNode().bounds.centerY.toDouble(), 0)
        h.host.input.mouseReleased(0.0, 0.0, 0)
        h.state.code.documentEnd()
        for (c in text) {
            h.now += 30
            h.host.input.charTyped(c.code)
        }
        h.frame()
    }

    @Test
    fun `opening a file shows the code editor with its text and no native editor`() {
        open("bukkit.yml", "settings:\n  allow-end: true")
        assertEquals(FilesView.EDITOR, h.state.view)
        assertNull(h.field(FilesFields.PATH))
        assertEquals("settings:\n  allow-end: true", h.state.code.text)
        assertEquals(SyntaxLanguage.YAML, h.state.code.language)
        assertFalse(h.state.code.dirty)
        assertEquals("hash-1", h.state.snapshot().loadedEditorHash)
        assertTrue(h.draw().texts.contains("bukkit.yml"))
        assertTrue(editorNode().focusable)
        assertTrue(h.hasButton("Save") && h.hasButton("Close") && h.hasButton("Force Save"))
    }

    @Test
    fun `the language comes from the file name`() {
        open("logs/latest.log", "[12:00:00] [main/INFO]: hi")
        assertEquals(SyntaxLanguage.LOG, h.state.code.language)
        h.click("Close")
        h.session.editor = FileEditorState("r1", "notes.txt", "x", "h2")
        h.frame()
        assertEquals(SyntaxLanguage.PLAIN, h.state.code.language)
    }

    @Test
    fun `typing then save sends the edited text and the loaded hash`() {
        open()
        type("#x")
        assertTrue(h.state.code.dirty)
        h.click("Save")
        assertEquals(SaveCall("r1", "server.properties", "motd=Hi\nmax-players=20#x", "hash-1", false), h.saves.single())
    }

    @Test
    fun `a file with CRLF is saved with CRLF`() {
        open("a.yml", "a: 1\r\nb: 2")
        type("!")
        h.click("Save")
        assertEquals("a: 1\r\nb: 2!", h.saves.single().content)
    }

    @Test
    fun `force save asks first and then sends with force`() {
        open("a.yml", "x: 1")
        type("0")
        h.click("Force Save")
        assertEquals(0, h.saves.size)
        val ask = h.confirmations.single()
        assertEquals(ModalKind.DANGER, ask.kind)
        ask.action()
        assertEquals(SaveCall("r1", "a.yml", "x: 10", "hash-1", true), h.saves.single())
    }

    @Test
    fun `an unedited save sends the loaded text`() {
        open("a.yml", "x: 1")
        h.click("Save")
        assertEquals("x: 1", h.saves.single().content)
    }

    @Test
    fun `close leaves the editor and reopening loads the text afresh`() {
        open("a.yml", "x: 1")
        type("999")
        h.click("Close")
        // Unsaved edits: Close asks before dropping them.
        assertEquals(0, h.session.editorCloses)
        val ask = h.confirmations.single()
        assertEquals("Discard changes to a.yml?", ask.title)
        assertEquals(ModalKind.DANGER, ask.kind)
        ask.action()
        h.frame()
        assertEquals(1, h.session.editorCloses)
        assertEquals(FilesView.BROWSER, h.state.view)
        assertNull(h.state.snapshot().loadedEditorHash)
        h.session.editor = FileEditorState("r1", "a.yml", "x: 1", "hash-1")
        h.frame()
        assertEquals("x: 1", h.state.code.text)
        assertFalse(h.state.code.dirty)
        assertEquals(Pos(0, 0), h.state.code.head)
    }

    @Test
    fun `a newer version of the open file replaces the text`() {
        open("a.yml", "old")
        h.session.editor = FileEditorState("r1", "a.yml", "new", "hash-2")
        h.frame()
        assertEquals("new", h.state.code.text)
        assertEquals("hash-2", h.state.snapshot().loadedEditorHash)
    }

    @Test
    fun `the counter shows the length against the limit`() {
        open("a.yml", "abc")
        val texts = h.draw().texts
        assertTrue(texts.contains("3/${FilesEditorLimits.CHARACTERS}"), texts.toString())
        assertTrue(texts.any { it.startsWith("YAML  Ln 1, Col 1") })
        type("zz")
        assertTrue(h.draw().texts.contains("5/${FilesEditorLimits.CHARACTERS}"))
        assertTrue(h.draw().texts.any { it.endsWith("Modified") })
    }

    @Test
    fun `the editor has the same limits as the classic one`() {
        assertEquals(1_048_576, FilesEditorLimits.CHARACTERS)
        assertEquals(100_000, FilesEditorLimits.LINES)
        open("a.yml", "x")
        h.state.code.insert("\n".repeat(FilesEditorLimits.LINES))
        assertEquals(FilesEditorLimits.LINES, h.state.code.lineCount)
    }

    @Test
    fun `copy and paste use the clipboard`() {
        open("a.yml", "alpha")
        h.host.input.mouseClicked(editorNode().bounds.centerX.toDouble(), editorNode().bounds.centerY.toDouble(), 0)
        assertTrue(h.host.input.keyPressed(65, 2))
        assertTrue(h.host.input.keyPressed(67, 2))
        assertEquals("alpha", h.clipboard.text)
        h.state.code.documentEnd()
        assertTrue(h.host.input.keyPressed(86, 2))
        assertEquals("alphaalpha", h.state.code.text)
    }
}
