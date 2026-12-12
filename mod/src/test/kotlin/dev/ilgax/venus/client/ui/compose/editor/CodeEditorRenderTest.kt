package dev.ilgax.venus.client.ui.compose.editor

import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.ui.CodeEditor
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A box the editor drew. */
data class DrawnBox(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val fill: Int,
)

/** A run of code text the editor drew. */
data class DrawnCode(
    val text: String,
    val x: Int,
    val y: Int,
    val color: Int,
)

/** A canvas with a 6 pixel monospace font and 9 pixel lines that remembers boxes and code text. */
class EditorRecorder : NodeCanvas {
    val boxes = ArrayList<DrawnBox>()
    val code = ArrayList<DrawnCode>()
    val clips = ArrayList<String>()

    override fun width(text: String): Int = text.length * 6

    override val lineHeight: Int get() = 9

    override val codeAdvance: Float get() = 6f

    override val codeLineHeight: Int get() = 9

    override fun codeText(
        text: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        code += DrawnCode(text, x, y, color)
    }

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
    ) {
        boxes += DrawnBox(x, y, width, height, fill)
    }

    override fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    ) {}

    override fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        clips += "$x,$y ${width}x$height"
    }

    override fun popClip() {}
}

class CodeEditorRenderTest {
    private var now = 0L
    private val clipboard = FakeEditorClipboard()
    private val state = CodeEditorState(clipboard = clipboard) { now }
    private val canvas = EditorRecorder()
    private val host = ComposeHost(canvas)

    private fun open(
        text: String,
        language: SyntaxLanguage = SyntaxLanguage.PLAIN,
        width: Int = 300,
        height: Int = 112,
    ) {
        state.load(text, language)
        host.setContent { CodeEditor(state, Mod.fillMaxSize()) }
        host.setBounds(Bounds(0, 0, width, height))
        host.frame(0)
    }

    private fun draw(): EditorRecorder {
        canvas.boxes.clear()
        canvas.code.clear()
        canvas.clips.clear()
        host.frame(0)
        NodeRenderer.draw(host.root, canvas)
        return canvas
    }

    private fun gutterEdge(): Int = canvas.boxes.first { it.width == 1 && it.height == 110 }.x

    @AfterTest
    fun tearDown() = host.dispose()

    @Test
    fun `only the visible lines are drawn`() {
        open((1..5_000).joinToString("\n") { "row $it" })
        val drawn = draw().code.filter { it.text.startsWith("row") }
        // 112 px high, 11 px per line: ten full lines and the start of an eleventh.
        assertTrue(drawn.size in 9..12, "drew ${drawn.size} lines")
        assertEquals("row 1", drawn.first().text)
        state.scrollBy(0, 11 * 2_000)
        val scrolled = draw().code.filter { it.text.startsWith("row") }
        assertTrue(scrolled.size in 9..12)
        assertEquals("row 2001", scrolled.first().text)
        assertTrue(scrolled.none { it.text == "row 1" })
    }

    @Test
    fun `the gutter shows line numbers and grows with the line count`() {
        open((1..9).joinToString("\n") { "x$it" })
        draw()
        val narrow = gutterEdge()
        assertTrue(canvas.code.any { it.text == "9" })
        state.load((1..120).joinToString("\n") { "x$it" })
        draw()
        val wide = gutterEdge()
        assertEquals(6, wide - narrow)
        state.load((1..1200).joinToString("\n") { "x$it" })
        draw()
        assertEquals(6, gutterEdge() - wide)
        // Numbers are right aligned, so single digits sit further right than the widest.
        val one = canvas.code.first { it.text == "1" }
        val ten = canvas.code.first { it.text == "10" }
        assertEquals(6, one.x - ten.x)
    }

    @Test
    fun `text is coloured per token and starts after the gutter`() {
        open("max: 20 # n", SyntaxLanguage.YAML)
        val drawn = draw().code.filter { !it.text.all { c -> c.isDigit() } || it.text == "20" }
        val key = drawn.first { it.text == "max" }
        assertEquals(SyntaxColors.color(TokenKind.KEY), key.color)
        assertEquals(SyntaxColors.color(TokenKind.NUMBER), drawn.first { it.text == "20" }.color)
        assertEquals(SyntaxColors.color(TokenKind.COMMENT), drawn.first { it.text == "# n" }.color)
        // Columns sit 6 px apart: "20" starts at column 5.
        assertEquals(6 * 5, drawn.first { it.text == "20" }.x - key.x)
        assertTrue(key.x > gutterEdge())
    }

    @Test
    fun `long lines scroll sideways and only the visible columns are drawn`() {
        open("0123456789".repeat(100))
        val before = draw().code.first { it.text.startsWith("0123") || it.text.startsWith("1") }
        assertTrue(before.text.length < 100, "cut to the view: ${before.text.length}")
        state.documentEnd()
        val after = draw().code.first { it.text.length > 10 }
        assertTrue(state.scrollX > 0)
        assertTrue(after.text.endsWith("789"))
        assertTrue(after.x < gutterEdge() + 400)
    }

    @Test
    fun `the caret and selection are drawn and the caret blinks`() {
        open("hello world")
        val node = host.root.children.single()
        host.input.mouseClicked(node.bounds.x + 40.0, node.bounds.y + 5.0, 0)
        assertTrue(node.focused)
        val withCaret = draw().boxes.filter { it.width == 1 && it.height == 11 }
        assertEquals(1, withCaret.size)
        val textX = gutterEdge() + 3
        assertEquals(textX + 6 * state.head.col, withCaret.single().x)
        // Select "llo w" and look for its rectangle.
        state.setCaret(Pos(0, 2))
        state.setCaret(Pos(0, 7), extend = true)
        val selected = draw().boxes.filter { it.width == 30 && it.height == 11 }
        assertEquals(1, selected.size)
        assertEquals(textX + 2 * 6, selected.single().x)
        now += CodeEditorState.BLINK_MS
        assertTrue(draw().boxes.none { it.width == 1 && it.height == 11 })
    }

    // ---- Input through the dispatcher ----

    @Test
    fun `clicking focuses the editor and typing goes into it`() {
        open("abc\ndef")
        val node = host.root.children.single()
        assertFalse(node.focused)
        assertFalse(host.input.charTyped('x'.code))
        draw()
        val b = node.bounds
        val textX = gutterEdge() + 3
        // Column 2 of the second line.
        assertTrue(host.input.mouseClicked(textX + 6 * 2 + 1.0, b.y + 2 + 11 + 5.0, 0))
        host.input.mouseReleased(0.0, 0.0, 0)
        assertTrue(node.focused)
        assertEquals(Pos(1, 2), state.head)
        assertTrue(host.input.charTyped('X'.code))
        assertEquals("abc\ndeXf", state.text)
        assertTrue(host.input.keyPressed(257, 0))
        assertEquals("abc\ndeX\nf", state.text)
        assertTrue(host.input.keyPressed(259, 0))
        assertTrue(host.input.keyPressed(90, 2))
        assertEquals("abc\ndeX\nf", state.text)
    }

    @Test
    fun `shift click and dragging select and clicking outside takes focus away`() {
        open("hello world")
        val node = host.root.children.single()
        draw()
        val textX = gutterEdge() + 3
        val y = node.bounds.y + 5.0
        host.input.mouseClicked(textX + 0.0, y, 0)
        host.input.mouseDragged(textX + 6 * 5.0, y)
        assertEquals("hello", state.selectedText())
        host.input.mouseReleased(0.0, 0.0, 0)
        assertFalse(host.input.mouseDragged(10.0, 10.0))
        host.input.modifiersProvider = { 1 }
        host.input.mouseClicked(textX + 6 * 8.0, y, 0)
        assertEquals("hello wo", state.selectedText())
        // A click on nothing the editor owns (outside every node) blurs it.
        host.input.mouseClicked(900.0, 900.0, 0)
        assertFalse(node.focused)
        assertFalse(host.input.charTyped('x'.code))
    }

    @Test
    fun `the wheel scrolls the text and a short text leaves it to the page`() {
        open((1..100).joinToString("\n") { "r$it" })
        val node = host.root.children.single()
        draw()
        assertTrue(host.input.mouseScrolled(node.bounds.x + 20, node.bounds.y + 20, -1.0))
        assertEquals(33, state.scrollY)
        assertTrue(host.input.mouseScrolled(node.bounds.x + 20, node.bounds.y + 20, 1.0))
        assertEquals(0, state.scrollY)
        state.load("short")
        draw()
        assertFalse(host.input.mouseScrolled(node.bounds.x + 20, node.bounds.y + 20, -1.0))
        assertNotNull(node)
    }

    @Test
    fun `escape is left for the screen and the editor claims no hover key`() {
        open("x")
        val node = host.root.children.single()
        host.input.mouseClicked(node.bounds.x + 40.0, node.bounds.y + 5.0, 0)
        assertFalse(host.input.keyPressed(256, 0))
    }
}
