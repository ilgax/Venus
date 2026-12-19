package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MenuTest {
    private val page = Bounds(0, 0, 300, 200)
    private val anchor = Bounds(20, 20, 80, 18)
    private val owner = Any()
    private val menu = MenuState()
    private val picked = mutableListOf<Int>()

    private fun options(count: Int) = (1..count).map { "Option $it" }

    private fun open(
        count: Int = 4,
        selected: Int = 1,
        at: Bounds = anchor,
    ) {
        menu.open(owner, at, options(count), selected) { picked += it }
        draw()
    }

    private fun draw(
        x: Int = -1,
        y: Int = -1,
    ): List<String> = RecordingCanvas().also { menu.draw(it, page, x, y) }.calls

    private val rowHeight get() = (menu.bounds.height - MenuMath.PAD * 2) / menu.options.size

    /** The middle of option [index] in a menu that shows all of them. */
    private fun rowY(index: Int) = menu.bounds.y + MenuMath.PAD + rowHeight * index + rowHeight / 2

    // ---- Where it goes ----

    @Test
    fun `it opens under the button, as wide as the button or the longest option`() {
        val narrow = MenuMath.place(anchor, page, widest = 30, count = 4, rowHeight = 16)
        assertEquals(anchor.x, narrow.bounds.x)
        assertEquals(anchor.bottom + MenuMath.GAP, narrow.bounds.y)
        assertEquals(anchor.width, narrow.bounds.width)
        assertEquals(4, narrow.rows)
        val wide = MenuMath.place(anchor, page, widest = 150, count = 4, rowHeight = 16)
        assertEquals(150 + MenuMath.TEXT_PAD * 2, wide.bounds.width)
    }

    @Test
    fun `it opens above a button near the bottom and stays inside the page`() {
        val low = Bounds(250, 175, 45, 18)
        val placed = MenuMath.place(low, page, widest = 100, count = 4, rowHeight = 16).bounds
        assertEquals(low.y - MenuMath.GAP, placed.bottom)
        assertTrue(placed.right <= page.right && placed.x >= page.x)
    }

    @Test
    fun `it shows only the options there is room for, on the side with more room`() {
        val placed = MenuMath.place(anchor, page, widest = 30, count = 40, rowHeight = 16)
        assertTrue(placed.rows in 5..39, "rows ${placed.rows}")
        assertTrue(placed.bounds.y > anchor.y && placed.bounds.bottom <= page.bottom)
        val tiny = MenuMath.place(anchor, Bounds(0, 0, 60, 45), widest = 30, count = 40, rowHeight = 16)
        assertEquals(1, tiny.rows)
        assertTrue(tiny.bounds.width <= 60)
    }

    // ---- Clicks ----

    @Test
    fun `a click on an option picks it and closes the menu`() {
        open()
        menu.click(menu.bounds.centerX, rowY(2))
        assertEquals(listOf(2), picked)
        assertFalse(menu.isOpen)
        assertTrue(draw().isEmpty(), "a closed menu draws nothing")
    }

    @Test
    fun `a click outside closes it without picking, another button does nothing on an option`() {
        open()
        menu.click(menu.bounds.centerX, rowY(2), left = false)
        assertTrue(menu.isOpen)
        menu.click(page.right - 1, page.bottom - 1)
        assertFalse(menu.isOpen)
        assertTrue(picked.isEmpty())
    }

    @Test
    fun `only its own button closes it, and no options open nothing`() {
        open()
        assertTrue(menu.isOpenFor(owner))
        menu.close(Any())
        assertTrue(menu.isOpen)
        menu.close(owner)
        assertFalse(menu.isOpen)
        menu.open(owner, anchor, emptyList(), 0) {}
        assertFalse(menu.isOpen)
    }

    // ---- Keys ----

    @Test
    fun `the arrows start at the current choice and wrap, Enter picks`() {
        open(count = 4, selected = 2)
        assertEquals(2, menu.highlighted)
        menu.key(Keys.DOWN)
        menu.key(Keys.DOWN)
        assertEquals(0, menu.highlighted)
        menu.key(Keys.UP)
        assertEquals(3, menu.highlighted)
        menu.key(Keys.HOME)
        assertEquals(0, menu.highlighted)
        menu.key(Keys.END)
        menu.key(Keys.ENTER)
        assertEquals(listOf(3), picked)
        assertFalse(menu.isOpen)
    }

    @Test
    fun `Escape and Tab close it without picking`() {
        for (key in listOf(Keys.ESCAPE, Keys.TAB)) {
            open()
            menu.key(key)
            assertFalse(menu.isOpen)
        }
        assertTrue(picked.isEmpty())
    }

    // ---- Pointer and scrolling ----

    @Test
    fun `the pointer takes the highlight only when it moves`() {
        open(selected = 0)
        draw(menu.bounds.centerX, rowY(3))
        assertEquals(3, menu.highlighted)
        menu.key(Keys.UP)
        draw(menu.bounds.centerX, rowY(3))
        assertEquals(2, menu.highlighted, "a pointer at rest leaves the arrow keys alone")
    }

    @Test
    fun `a long menu opens at the current choice and follows the keys and the wheel`() {
        open(count = 40, selected = 30)
        assertTrue(draw().any { "'Option 31'" in it })
        assertFalse(draw().any { "'Option 1'" in it })
        menu.key(Keys.HOME)
        assertTrue(draw().any { "'Option 1'" in it })
        menu.scroll(-1.0)
        val calls = draw()
        assertFalse(calls.any { "'Option 1'" in it })
        assertTrue(calls.any { "'Option 2'" in it })
        repeat(60) { menu.scroll(-1.0) }
        assertTrue(draw().any { "'Option 40'" in it })
    }

    // ---- The controls ----

    @Test
    fun `a dropdown opens its menu where it was drawn and shows what was picked`() {
        var choice by mutableStateOf(0)
        var shown by mutableStateOf(true)
        val host = ComposeHost(FakeMeasurer)
        host.setContent {
            WithMenu(menu) {
                if (shown) Dropdown(listOf("One", "Two", "Three"), choice, { choice = it })
            }
        }
        host.setBounds(page)
        host.frame(1)
        NodeRenderer.draw(host.root, RecordingCanvas())
        val button = host.root.children.single() as CanvasNode
        assertEquals(DropdownKey("One"), button.layoutKey)
        host.input.mouseClicked(button.bounds.centerX.toDouble(), button.bounds.centerY.toDouble(), 0)
        assertTrue(menu.isOpen)
        draw()
        assertEquals(button.bounds.bottom + MenuMath.GAP, menu.bounds.y)
        menu.key(Keys.DOWN)
        menu.key(Keys.ENTER)
        host.frame(2)
        assertEquals(1, choice)
        assertEquals(DropdownKey("Two"), (host.root.children.single() as CanvasNode).layoutKey)

        // A dropdown that goes away takes its menu along.
        host.input.mouseClicked(button.bounds.centerX.toDouble(), button.bounds.centerY.toDouble(), 0)
        assertTrue(menu.isOpen)
        shown = false
        host.frame(3)
        assertFalse(menu.isOpen)
        host.dispose()
    }

    @Test
    fun `a switch asks for the other value and follows its state, and waits while busy`() {
        var on by mutableStateOf(false)
        var busy by mutableStateOf(false)
        val host = ComposeHost(FakeMeasurer)
        host.setContent { Switch(on, { on = it }, label = "Glows", busy = busy) }
        host.setBounds(page)
        host.frame(1)
        val node = host.root.children.single() as CanvasNode
        assertEquals(SWITCH_LABEL_ROOM + FakeMeasurer.width("Glows"), node.bounds.width)
        host.input.mouseClicked(node.bounds.right - 2.0, node.bounds.centerY.toDouble(), 0)
        host.frame(2)
        assertTrue(on, "the label can be clicked too")
        assertEquals(SwitchKey(true, "Glows"), node.layoutKey)
        busy = true
        host.frame(3)
        assertNull(node.onClick)
        host.dispose()
    }
}
