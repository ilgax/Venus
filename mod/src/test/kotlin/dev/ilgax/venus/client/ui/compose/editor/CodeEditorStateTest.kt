package dev.ilgax.venus.client.ui.compose.editor

import dev.ilgax.venus.client.ui.compose.runtime.Keys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FakeEditorClipboard : EditorClipboard {
    var text = ""

    override fun read(): String = text

    override fun write(text: String) {
        this.text = text
    }
}

class CodeEditorStateTest {
    private var now = 0L
    private val clipboard = FakeEditorClipboard()

    private fun editor(
        text: String = "",
        maxChars: Int = Int.MAX_VALUE,
        maxLines: Int = Int.MAX_VALUE,
        language: SyntaxLanguage = SyntaxLanguage.PLAIN,
    ) = CodeEditorState(maxChars, maxLines, clipboard) { now }.also { it.load(text, language) }

    private fun CodeEditorState.type(text: String) {
        for (c in text) {
            now += 50
            typeChar(c.code)
        }
    }

    private fun CodeEditorState.caret(
        line: Int,
        col: Int,
    ) = setCaret(Pos(line, col))

    // ---- Text and loading ----

    @Test
    fun `load normalises line endings and keeps the CRLF choice for text`() {
        val e = editor("a\r\nb\r\nc")
        assertEquals(3, e.lineCount)
        assertEquals("b", e.line(1))
        assertTrue(e.crlf)
        assertEquals("a\r\nb\r\nc", e.text)
        val lf = editor("a\nb\r\n")
        assertFalse(lf.crlf)
        assertEquals("a\nb\n", lf.text)
        assertEquals("", editor("").text)
        assertEquals(1, editor("").lineCount)
        assertEquals("a\nb", editor("a\rb").text)
    }

    @Test
    fun `typing inserts at the caret and marks the text dirty until saved`() {
        val e = editor("ab")
        assertFalse(e.dirty)
        e.caret(0, 1)
        e.type("XY")
        assertEquals("aXYb", e.text)
        assertEquals(Pos(0, 3), e.head)
        assertTrue(e.dirty)
        e.markClean()
        assertFalse(e.dirty)
        e.type("!")
        assertTrue(e.dirty)
    }

    @Test
    fun `control characters are not typed`() {
        val e = editor("a")
        assertFalse(e.typeChar(9))
        assertFalse(e.typeChar(13))
        assertFalse(e.typeChar(127))
        assertEquals("a", e.text)
        assertTrue(e.typeChar('é'.code))
        assertTrue(e.typeChar(0x1F600))
        assertEquals("é😀a", e.text)
    }

    @Test
    fun `backspace and delete remove characters and join lines`() {
        val e = editor("ab\ncd")
        e.caret(1, 0)
        e.backspace()
        assertEquals("abcd", e.text)
        assertEquals(Pos(0, 2), e.head)
        e.delete()
        assertEquals("abd", e.text)
        e.documentStart()
        assertFalse(e.backspace())
        e.documentEnd()
        assertFalse(e.delete())
        e.caret(0, 0)
        e.insert("x\ny")
        assertEquals("x\nyabd", e.text)
        e.caret(0, 1)
        e.delete()
        assertEquals("xyabd", e.text)
    }

    @Test
    fun `typing over a selection replaces it`() {
        val e = editor("hello world")
        e.setCaret(Pos(0, 0))
        e.setCaret(Pos(0, 5), extend = true)
        e.type("bye")
        assertEquals("bye world", e.text)
        assertFalse(e.hasSelection)
    }

    @Test
    fun `newline keeps the indent of the line up to the caret`() {
        val e = editor("  key: 1")
        e.documentEnd()
        e.newline()
        assertEquals("  key: 1\n  ", e.text)
        assertEquals(Pos(1, 2), e.head)
        // Enter inside the indentation does not copy more than is left of the caret.
        val inner = editor("    x")
        inner.caret(0, 2)
        inner.newline()
        assertEquals("  \n  " + "  x", inner.text)
        // A selection is replaced, and the indent comes from where it starts.
        val sel = editor("  ab cd")
        sel.caret(0, 4)
        sel.setCaret(Pos(0, 6), extend = true)
        sel.newline()
        assertEquals("  ab\n  d", sel.text)
    }

    @Test
    fun `tab inserts spaces to the next stop and the width follows the language and the file`() {
        val yaml = editor("a: 1", language = SyntaxLanguage.YAML)
        assertEquals(2, yaml.indentWidth)
        yaml.documentStart()
        yaml.tab()
        assertEquals("  a: 1", yaml.text)
        val plain = editor("ab")
        assertEquals(4, plain.indentWidth)
        plain.caret(0, 1)
        plain.tab()
        assertEquals("a   b", plain.text)
        // A file indented by three spaces tells the editor to use three.
        val detected = editor("top:\n   child: 1\n      deeper: 2", language = SyntaxLanguage.YAML)
        assertEquals(3, detected.indentWidth)
    }

    @Test
    fun `tab and shift tab indent and unindent every selected line`() {
        val e = editor("a\nb\n\nc", language = SyntaxLanguage.YAML)
        e.selectAll()
        e.tab()
        assertEquals("  a\n  b\n\n  c", e.text)
        assertEquals(Pos(0, 0), e.anchor)
        e.backtab()
        assertEquals("a\nb\n\nc", e.text)
        assertFalse(e.backtab())
        // A single caret unindents its own line.
        val one = editor("    x\n  y")
        one.caret(0, 5)
        one.backtab()
        assertEquals("  x\n  y", one.text)
        assertEquals(Pos(0, 3), one.head)
        // A selection that ends at the start of a line leaves that line alone.
        val partial = editor("a\nb\nc")
        partial.setCaret(Pos(0, 0))
        partial.setCaret(Pos(2, 0), extend = true)
        partial.tab()
        assertEquals("    a\n    b\nc", partial.text)
        // Undo brings it all back in one step.
        partial.undo()
        assertEquals("a\nb\nc", partial.text)
    }

    // ---- Moving and selecting ----

    @Test
    fun `arrows move and shift extends and a plain move collapses`() {
        val e = editor("ab\ncd")
        e.moveRight()
        e.moveRight()
        e.moveRight()
        assertEquals(Pos(1, 0), e.head)
        e.moveLeft()
        assertEquals(Pos(0, 2), e.head)
        e.moveRight(extend = true)
        e.moveRight(extend = true)
        assertEquals("\nc", e.selectedText())
        e.moveLeft()
        assertEquals(Pos(0, 2), e.head)
        assertFalse(e.hasSelection)
        e.documentEnd()
        e.moveRight()
        assertEquals(Pos(1, 2), e.head)
    }

    @Test
    fun `up and down keep the wanted column through short lines`() {
        val e = editor("abcdef\nab\nabcdef")
        e.caret(0, 5)
        e.moveDown()
        assertEquals(Pos(1, 2), e.head)
        e.moveDown()
        assertEquals(Pos(2, 5), e.head)
        e.moveUp(extend = true)
        e.moveUp(extend = true)
        assertEquals(Pos(0, 5), e.head)
        assertEquals(Pos(2, 5), e.anchor)
        e.moveUp()
        assertEquals(Pos(0, 0), e.head)
        e.documentEnd()
        e.moveDown()
        assertEquals(Pos(2, 6), e.head)
    }

    @Test
    fun `home goes to the first non blank first and then the line start`() {
        val e = editor("    key: 1")
        e.documentEnd()
        e.home()
        assertEquals(Pos(0, 4), e.head)
        e.home()
        assertEquals(Pos(0, 0), e.head)
        e.home()
        assertEquals(Pos(0, 4), e.head)
        e.end(extend = true)
        assertEquals("key: 1", e.selectedText())
        e.documentStart(extend = true)
        assertEquals(Pos(0, 0), e.head)
    }

    @Test
    fun `word jumps stop at word starts and ends`() {
        val e = editor("foo.bar  baz_1 qux\nnext")
        e.documentStart()
        e.moveRight(word = true)
        assertEquals(Pos(0, 3), e.head)
        e.moveRight(word = true)
        assertEquals(Pos(0, 4), e.head)
        e.moveRight(word = true)
        assertEquals(Pos(0, 9), e.head)
        e.moveRight(word = true)
        assertEquals(Pos(0, 15), e.head)
        e.moveRight(word = true)
        e.moveRight(word = true)
        assertEquals(Pos(1, 0), e.head)
        e.moveLeft(word = true)
        assertEquals(Pos(0, 18), e.head)
        e.moveLeft(word = true)
        assertEquals(Pos(0, 15), e.head)
        e.moveLeft(word = true)
        assertEquals(Pos(0, 9), e.head)
        e.moveLeft(extend = true, word = true)
        assertEquals(Pos(0, 4), e.head)
        assertEquals("bar  ", e.selectedText())
    }

    @Test
    fun `ctrl backspace and delete remove a word`() {
        val e = editor("alpha beta gamma")
        e.documentEnd()
        e.backspace(word = true)
        assertEquals("alpha beta ", e.text)
        e.caret(0, 6)
        e.delete(word = true)
        assertEquals("alpha ", e.text)
    }

    @Test
    fun `page keys move by the visible lines and select all spans everything`() {
        val e = editor((1..100).joinToString("\n") { "line $it" })
        e.setMetrics(EditorMetrics(6f, 10, 200, 100))
        assertEquals(9, e.pageLines())
        e.pageDown()
        assertEquals(9, e.head.line)
        e.pageDown(extend = true)
        assertEquals(18, e.head.line)
        assertEquals(Pos(9, 0), e.anchor)
        e.pageUp()
        assertEquals(9, e.head.line)
        e.selectAll()
        assertEquals(Pos(0, 0), e.selectionStart)
        assertEquals(Pos(99, 8), e.selectionEnd)
        e.documentStart()
        assertEquals(0, e.scrollY)
    }

    @Test
    fun `the caret is kept in view when it moves`() {
        val e = editor((1..100).joinToString("\n") { "x".repeat(it) })
        e.setMetrics(EditorMetrics(6f, 10, 120, 50))
        e.documentEnd()
        // The last line is fully visible and so is the caret column.
        assertEquals(100 * 10 - 50, e.scrollY)
        assertTrue(e.scrollX > 0)
        assertTrue(e.head.col * 6 - e.scrollX in 0..120)
        e.documentStart()
        assertEquals(0, e.scrollY)
        assertEquals(0, e.scrollX)
        // Typing at the right edge scrolls sideways.
        e.type("y".repeat(40))
        assertTrue(e.scrollX > 0)
    }

    // ---- Undo ----

    @Test
    fun `typing coalesces into one undo step and redo restores it`() {
        val e = editor("")
        e.type("hello")
        e.undo()
        assertEquals("", e.text)
        assertFalse(e.dirty)
        e.redo()
        assertEquals("hello", e.text)
        assertEquals(Pos(0, 5), e.head)
        assertFalse(e.canRedo)
    }

    @Test
    fun `a pause moving the caret or a newline end a typing group`() {
        val e = editor("")
        e.type("one")
        now += 2_000
        e.type("two")
        e.undo()
        assertEquals("one", e.text)
        e.type("X")
        e.caret(0, 0)
        e.type("Y")
        e.undo()
        assertEquals("oneX", e.text)
        e.undo()
        assertEquals("one", e.text)
        e.redo()
        e.redo()
        assertEquals("YoneX", e.text)
        val lines = editor("")
        lines.type("ab")
        lines.newline()
        lines.type("cd")
        lines.undo()
        assertEquals("ab\n", lines.text)
        lines.undo()
        assertEquals("ab", lines.text)
        lines.undo()
        assertEquals("", lines.text)
    }

    @Test
    fun `repeated backspace is one step and undo restores the selection`() {
        val e = editor("abcdef")
        e.documentEnd()
        now = 10
        e.backspace()
        now = 20
        e.backspace()
        now = 30
        e.backspace()
        assertEquals("abc", e.text)
        e.undo()
        assertEquals("abcdef", e.text)
        assertEquals(Pos(0, 6), e.head)
        e.setCaret(Pos(0, 1))
        e.setCaret(Pos(0, 4), extend = true)
        e.type("Z")
        assertEquals("aZef", e.text)
        e.undo()
        assertEquals("abcdef", e.text)
        assertEquals(Pos(0, 1), e.anchor)
        assertEquals(Pos(0, 4), e.head)
        e.redo()
        assertEquals("aZef", e.text)
    }

    @Test
    fun `forward deletes coalesce and a new edit clears redo`() {
        val e = editor("abcdef")
        e.documentStart()
        e.delete()
        e.delete()
        e.undo()
        assertEquals("abcdef", e.text)
        assertTrue(e.canRedo)
        e.type("Q")
        assertFalse(e.canRedo)
    }

    @Test
    fun `undo back to the saved text is not dirty and saving ends the group`() {
        val e = editor("a")
        e.documentEnd()
        e.type("b")
        e.markClean()
        e.type("c")
        assertTrue(e.dirty)
        // Typing after a save is a new step, so undo returns to the saved text.
        e.undo()
        assertEquals("ab", e.text)
        assertFalse(e.dirty)
        e.undo()
        assertTrue(e.dirty)
        e.redo()
        assertFalse(e.dirty)
    }

    // ---- Limits ----

    @Test
    fun `the character limit cuts inserts and typing stops at it`() {
        val e = editor("abc", maxChars = 6)
        e.documentEnd()
        e.type("defgh")
        assertEquals("abcdef", e.text)
        assertEquals(6, e.charCount)
        assertFalse(e.typeChar('x'.code))
        e.documentStart()
        e.insert("12345")
        assertEquals("abcdef", e.text)
        // Replacing a selection makes room.
        e.setCaret(Pos(0, 0))
        e.setCaret(Pos(0, 3), extend = true)
        e.insert("123456789")
        assertEquals("123def", e.text)
        assertEquals(6, e.charCount)
        // Line breaks count as characters.
        val lines = editor("a\nb", maxChars = 3)
        lines.documentEnd()
        assertFalse(lines.newline())
    }

    @Test
    fun `the line limit stops new lines`() {
        val e = editor("a\nb", maxLines = 3)
        e.documentEnd()
        e.newline()
        assertEquals(3, e.lineCount)
        assertFalse(e.newline())
        e.type("c")
        assertEquals("a\nb\nc", e.text)
        e.insert("x\ny\nz")
        assertEquals("a\nb\ncx", e.text)
        // A limit larger than the pasted lines allows takes what fits.
        val partial = editor("", maxLines = 3)
        partial.insert("1\n2\n3\n4\n5")
        assertEquals("1\n2\n3", partial.text)
    }

    @Test
    fun `a file larger than the limit still loads whole`() {
        val e = editor("x".repeat(20), maxChars = 5)
        assertEquals(20, e.text.length)
        assertFalse(e.typeChar('a'.code))
        e.documentEnd()
        assertTrue(e.backspace())
    }

    // ---- Clipboard ----

    @Test
    fun `copy cut and paste go through the clipboard`() {
        val e = editor("hello world")
        assertFalse(e.copy())
        e.setCaret(Pos(0, 0))
        e.setCaret(Pos(0, 5), extend = true)
        assertTrue(e.copy())
        assertEquals("hello", clipboard.text)
        assertEquals("hello world", e.text)
        assertTrue(e.cut())
        assertEquals(" world", e.text)
        e.documentEnd()
        clipboard.text = "A\r\nB"
        assertTrue(e.paste())
        assertEquals(" worldA\nB", e.text)
        e.undo()
        assertEquals(" world", e.text)
        clipboard.text = ""
        assertFalse(e.paste())
    }

    // ---- Mouse ----

    @Test
    fun `a click places the caret and shift click extends`() {
        val e = editor("hello\nworld")
        e.mouseDown(Pos(0, 2), extend = false)
        assertEquals(Pos(0, 2), e.head)
        assertFalse(e.hasSelection)
        e.mouseDown(Pos(1, 3), extend = true)
        assertEquals(Pos(0, 2), e.anchor)
        assertEquals(Pos(1, 3), e.head)
        e.mouseDown(Pos(9, 99), extend = false)
        assertEquals(Pos(1, 5), e.head)
    }

    @Test
    fun `dragging selects from the press to the pointer`() {
        val e = editor("hello\nworld")
        e.mouseDown(Pos(0, 1), false)
        now += 1_000
        e.mouseDrag(Pos(1, 2))
        assertEquals("ello\nwo", e.selectedText())
        e.mouseDrag(Pos(0, 0))
        assertEquals(Pos(0, 1), e.anchor)
        assertEquals(Pos(0, 0), e.head)
    }

    @Test
    fun `double click selects a word and triple click the line`() {
        val e = editor("foo bar_1 baz\nsecond")
        e.mouseDown(Pos(0, 5), false)
        now += 100
        e.mouseDown(Pos(0, 5), false)
        assertEquals("bar_1", e.selectedText())
        now += 100
        e.mouseDown(Pos(0, 5), false)
        assertEquals("foo bar_1 baz\n", e.selectedText())
        // A fourth press starts over with a plain click.
        now += 100
        e.mouseDown(Pos(0, 5), false)
        assertFalse(e.hasSelection)
        // A slow second press, or one somewhere else, is only a click.
        now += 1_000
        e.mouseDown(Pos(0, 5), false)
        assertFalse(e.hasSelection)
        now += 100
        e.mouseDown(Pos(0, 6), false)
        assertFalse(e.hasSelection)
    }

    @Test
    fun `dragging after a double click extends by words`() {
        val e = editor("one two three four")
        e.mouseDown(Pos(0, 5), false)
        now += 50
        e.mouseDown(Pos(0, 5), false)
        e.mouseDrag(Pos(0, 11))
        assertEquals("two three", e.selectedText())
        e.mouseDrag(Pos(0, 1))
        assertEquals("one two", e.selectedText())
    }

    @Test
    fun `the position under a pixel accounts for scroll and clamps`() {
        val e = editor("abcdef\nxy")
        e.setMetrics(EditorMetrics(6f, 10, 100, 100))
        assertEquals(Pos(0, 2), e.posAt(12, 5))
        assertEquals(Pos(0, 3), e.posAt(16, 5))
        assertEquals(Pos(1, 2), e.posAt(100, 15))
        assertEquals(Pos(1, 0), e.posAt(1, 500))
        assertEquals(Pos(0, 0), e.posAt(-10, -10))
    }

    @Test
    fun `the caret blinks and any activity makes it show again`() {
        val e = editor("a")
        assertTrue(e.caretVisible())
        now += CodeEditorState.BLINK_MS
        assertFalse(e.caretVisible())
        now += CodeEditorState.BLINK_MS
        assertTrue(e.caretVisible())
        now += CodeEditorState.BLINK_MS
        e.moveRight()
        assertTrue(e.caretVisible())
    }

    // ---- Keys ----

    @Test
    fun `keys map to editing`() {
        val e = editor("one two")
        val k = Keys
        val ctrl = Keys.MOD_CONTROL
        val shift = Keys.MOD_SHIFT
        assertTrue(EditorKeys.handle(e, k.A, ctrl))
        assertTrue(EditorKeys.handle(e, k.C, ctrl))
        assertEquals("one two", clipboard.text)
        assertTrue(EditorKeys.handle(e, k.X, ctrl))
        assertEquals("", e.text)
        assertTrue(EditorKeys.handle(e, k.Z, ctrl))
        assertEquals("one two", e.text)
        assertTrue(EditorKeys.handle(e, k.Z, ctrl or shift))
        assertEquals("", e.text)
        assertTrue(EditorKeys.handle(e, k.Z, ctrl))
        assertTrue(EditorKeys.handle(e, k.Y, ctrl))
        assertEquals("", e.text)
        assertTrue(EditorKeys.handle(e, k.V, ctrl))
        assertEquals("one two", e.text)
        assertTrue(EditorKeys.handle(e, k.LEFT, ctrl))
        assertEquals(Pos(0, 4), e.head)
        assertTrue(EditorKeys.handle(e, k.ENTER, 0))
        assertEquals("one \ntwo", e.text)
        assertTrue(EditorKeys.handle(e, k.TAB, 0))
        assertTrue(EditorKeys.handle(e, k.TAB, shift))
        assertTrue(EditorKeys.handle(e, k.BACKSPACE, 0))
        assertEquals("one two", e.text)
        assertFalse(EditorKeys.handle(e, k.ESCAPE, 0))
        assertFalse(EditorKeys.handle(e, 83, ctrl))
        assertTrue(EditorKeys.handle(e, k.END, ctrl))
        assertEquals(Pos(0, 7), e.head)
    }
}
