package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.CutTextTip
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What list rows share: buttons that show while the row is in use, right-click menus and the tip for cut-off text. */
class RowTest {
    private val host = ComposeHost(FakeMeasurer)
    private val menu = MenuState()

    @AfterTest
    fun dispose() = host.dispose()

    private fun frame() {
        host.setBounds(Bounds(0, 0, 200, 100))
        host.frame(1)
    }

    private fun draws(text: String): Boolean {
        val canvas = RecordingCanvas()
        NodeRenderer.draw(host.root, canvas)
        return canvas.calls.any { "'$text'" in it }
    }

    // ---- Buttons that show with the row ----

    @Test
    fun `a row's button shows while the pointer or focus is in the row, or while it is kept`() {
        var kept = false
        host.setContent {
            Row(Mod.size(200, 20).hoverable().revealScope()) {
                Text("name", Mod.weight(1f))
                Row(
                    Mod
                        .size(60, 20)
                        .clickable { }
                        .focusable()
                        .reveal { kept },
                ) { Text("Remove") }
            }
        }
        frame()
        assertTrue(draws("name"))
        assertFalse(draws("Remove"))
        host.input.mouseMoved(5, 5)
        assertTrue(draws("Remove"))
        host.input.mouseMoved(150, 5)
        assertTrue(draws("Remove"), "over the button itself")
        host.input.mouseMoved(5, 50)
        assertFalse(draws("Remove"))
        host.input.focusNext()
        assertTrue(draws("Remove"), "Tab reaches it")
        host.input.clearFocus()
        assertFalse(draws("Remove"))
        kept = true
        assertTrue(draws("Remove"))
    }

    // ---- Right-click menus ----

    @Test
    fun `a right-click anywhere in a row opens its menu at the pointer`() {
        val ran = mutableListOf<String>()
        host.setContent {
            WithMenu(menu) {
                Row(
                    Mod.size(200, 20).contextMenu {
                        listOf(MenuItem("Copy") { ran += "copy" }, MenuItem("Delete", danger = true) { ran += "delete" })
                    },
                ) { Text("name") }
            }
        }
        frame()
        assertTrue(host.input.contextClicked(4, 4))
        assertEquals(listOf("Copy", "Delete"), menu.options)
        assertEquals(-1, menu.highlighted)
        menu.draw(RecordingCanvas(), Bounds(0, 0, 200, 100), 4, 4)
        assertEquals(4, menu.bounds.x)
        menu.key(Keys.DOWN)
        menu.key(Keys.DOWN)
        menu.key(Keys.ENTER)
        assertEquals(listOf("delete"), ran)
        assertFalse(host.input.contextClicked(4, 60), "no row there")
        assertFalse(menu.isOpen)
    }

    @Test
    fun `Enter before choosing anything only closes a right-click menu`() {
        var ran = false
        menu.openItems(this, 0, 0, listOf(MenuItem("Delete") { ran = true }))
        menu.key(Keys.ENTER)
        assertFalse(ran || menu.isOpen)
        menu.openItems(this, 0, 0, emptyList())
        assertFalse(menu.isOpen)
    }

    @Test
    fun `a dialog over a row keeps its menu shut`() {
        var dialog by mutableStateOf(false)
        host.setContent {
            WithMenu(menu) {
                Row(Mod.fillMaxSize().contextMenu { listOf(MenuItem("Copy") { }) }) { }
                if (dialog) Overlay { Text("Sure?") }
            }
        }
        frame()
        assertTrue(host.input.contextClicked(4, 4))
        menu.close()
        dialog = true
        host.frame(2)
        assertFalse(host.input.contextClicked(4, 4))
    }

    // ---- Cut-off text ----

    @Test
    fun `only text that is cut off gets a tip, once the pointer has rested`() {
        var now = 0L
        host.setContent {
            Column(Mod.fillMaxSize()) {
                Text("a long player name", Mod.width(40))
                Text("short", Mod.width(60))
            }
        }
        frame()
        val tip = CutTextTip(host.input) { now }
        assertNull(tip.lines(FakeMeasurer, 5, 4, 200, 450))
        now = 450
        assertEquals(listOf("a long player name"), tip.lines(FakeMeasurer, 5, 4, 200, 450))
        assertNull(tip.lines(FakeMeasurer, 5, 13, 200, 450))
        now = 2000
        assertNull(tip.lines(FakeMeasurer, 5, 13, 200, 450))
        assertNull(tip.lines(FakeMeasurer, 5, 4, 200, 450), "coming back starts the wait again")
    }

    @Test
    fun `a canvas that draws its own text can say what it cut`() {
        host.setContent {
            Canvas(Mod.size(50, 10).fullText { measurer, b -> "world_backup".takeIf { measurer.width(it) > b.width } }, onDraw = { })
        }
        frame()
        assertEquals(listOf("world_backup"), CutTextTip(host.input).lines(FakeMeasurer, 5, 4, 200, 0))
    }

    @Test
    fun `a long tip wraps at spaces, breaks long paths and stops after eight lines`() {
        assertEquals(listOf("one two", "three"), CutTextTip.wrap("one two three", 42, FakeMeasurer))
        assertEquals(listOf("at", "/abcde", "/fgh"), CutTextTip.wrap("at /abcde/fgh", 36, FakeMeasurer))
        val long = CutTextTip.wrap("word ".repeat(40), 30, FakeMeasurer)
        assertEquals(8, long.size)
        assertEquals("...", long.last())
    }
}
