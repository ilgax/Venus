package dev.ilgax.venus.client.ui.page.files

import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.state.FileEditorState
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Files page with Minecraft's own multi-line box as its editor (`-Dvenus.mcEditor=true`). */
class FilesNativeEditorTest {
    private val h = FilesHarness(nativeEditor = true)

    @AfterTest
    fun tearDown() = h.dispose()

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
}
