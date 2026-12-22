package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import dev.ilgax.venus.protocol.MAX_EVENT_DEPTH
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Undo and redo, duplicate, copy and paste, and the "When" hat over the blocks. */
class EventBlocksEditingTest {
    private val made = mutableListOf<EventsHarness>()
    private val toasts = mutableListOf<ToastCall>()
    private var now = 0L

    @BeforeTest
    fun emptyClipboard() {
        EventClipboard.blocks = emptyList()
    }

    @AfterTest
    fun cleanUp() {
        made.forEach { it.dispose() }
        EventClipboard.blocks = emptyList()
    }

    private fun state(vararg actions: EventAction): EventBlocksState =
        EventBlocksState({ kind, title, message -> toasts += ToastCall(kind, title, message) }) { now }.also {
            it.kinds = EVENT_ACTION_KINDS
            it.load(actions.toList())
        }

    private fun command(text: String = "a") = EventAction(EVENT_ACTION_COMMAND, text)

    private fun EventBlocksState.kindsInOrder() = EventBlocksModel.flatten(roots).map { it.kind }

    private fun EventBlocksState.texts() = roots.map { it.text }

    @Test
    fun `undo and redo step through remove, duplicate, paste and condition changes`() {
        val s = state(command("a"), EventAction(EVENT_ACTION_IF, body = listOf(command("in"))))
        assertFalse(s.canUndo)
        s.remove(s.roots, s.roots[0])
        s.duplicate(s.roots, s.roots[0])
        assertEquals(2, s.roots.size)
        assertEquals(
            "in",
            s.roots[1]
                .body
                .single()
                .text,
        )
        assertNotEquals(s.roots[0].id, s.roots[1].id)
        s.copy(s.roots[0])
        s.paste()
        assertEquals(3, s.roots.size)
        s.cycleCondition(s.roots[0])
        assertEquals(EVENT_CONDITION_OP, s.roots[0].conditionKind)
        s.undo()
        assertEquals(EVENT_CONDITION_COMPARE, s.roots[0].conditionKind)
        s.undo()
        assertEquals(2, s.roots.size)
        s.undo()
        assertEquals(1, s.roots.size)
        s.undo()
        assertEquals(listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_IF, EVENT_ACTION_COMMAND), s.kindsInOrder())
        assertFalse(s.canUndo)
        repeat(4) { s.redo() }
        assertEquals(3, s.roots.size)
        assertEquals(EVENT_CONDITION_OP, s.roots[0].conditionKind)
        assertFalse(s.canRedo)
    }

    @Test
    fun `a hidden else comes back with undo, and folds stay`() {
        val s = state(EventAction(EVENT_ACTION_IF, otherwise = listOf(command("else"))))
        s.toggleCollapsed(s.roots[0])
        s.toggleElse(s.roots[0])
        s.remove(s.roots, s.roots[0])
        s.undo()
        assertTrue(s.isCollapsed(s.roots[0]))
        assertFalse(s.roots[0].hasElse)
        assertEquals(
            "else",
            s.roots[0]
                .otherwise
                .single()
                .text,
        )
    }

    @Test
    fun `typing in one box is one step until it pauses or another change comes`() {
        val s = state(command(""), command(""))
        val (first, second) = s.roots
        s.typed(first, 0, "s")
        now += 1_000
        s.typed(first, 0, "sa")
        now += 1_000
        s.typed(first, 0, "say")
        now += 1_600
        s.typed(first, 0, "say x")
        s.typed(second, 0, "y")
        // A box told its own value is not an edit.
        s.typed(second, 0, "y")
        s.undo()
        assertEquals(listOf("say x", ""), s.texts())
        s.undo()
        assertEquals(listOf("say", ""), s.texts())
        s.undo()
        assertEquals(listOf("", ""), s.texts())
        assertFalse(s.canUndo)
    }

    @Test
    fun `a new change clears redo and loading clears both`() {
        val s = state(command("a"), command("b"))
        s.remove(s.roots, s.roots[0])
        s.undo()
        assertTrue(s.canRedo)
        s.duplicate(s.roots, s.roots[0])
        assertFalse(s.canRedo)
        s.undo()
        s.load(listOf(command()))
        assertFalse(s.canUndo)
        assertFalse(s.canRedo)
    }

    @Test
    fun `only the latest hundred steps are kept`() {
        val s = state(EventAction(EVENT_ACTION_IF))
        repeat(105) { s.toggleElse(s.roots[0]) }
        var steps = 0
        while (s.canUndo) {
            s.undo()
            steps++
        }
        assertEquals(100, steps)
    }

    @Test
    fun `duplicate and paste are refused past the block limit and the nesting limit`() {
        val full = state(*Array(MAX_EVENT_BLOCKS) { EventAction(EVENT_ACTION_STOP) })
        full.duplicate(full.roots, full.roots[0])
        full.copy(full.roots[0])
        full.paste()
        assertEquals(MAX_EVENT_BLOCKS, full.count)
        assertEquals(listOf("Can't duplicate", "Can't paste here"), toasts.map { it.title })
        assertFalse(full.canUndo)

        toasts.clear()
        var nest = EventAction(EVENT_ACTION_REPEAT)
        repeat(MAX_EVENT_DEPTH - 1) { nest = EventAction(EVENT_ACTION_REPEAT, body = listOf(nest)) }
        val deep = state(nest)
        deep.copy(deep.roots[0])
        var inner = deep.roots[0]
        while (inner.body.isNotEmpty()) inner = inner.body[0]
        deep.paste(inner.body)
        assertEquals(MAX_EVENT_DEPTH, deep.count)
        assertEquals(ToastKind.WARN, toasts.single().kind)
        assertTrue("nested" in toasts.single().message)
    }

    @Test
    fun `the clipboard carries over to another rule`() {
        val first = state(EventAction(EVENT_ACTION_REPEAT, times = 2, body = listOf(command("hi"))))
        first.copy(first.roots[0])
        first.roots[0].body[0].text = "changed"
        val second = state(command("z"))
        assertTrue(second.canPaste)
        second.paste(second.roots, second.roots[0])
        assertEquals(
            "hi",
            second.roots[1]
                .body
                .single()
                .text,
        )
        second.paste()
        assertNotEquals(second.roots[1].id, second.roots[2].id)
    }

    @Test
    fun `paste refuses kinds the server doesn't offer`() {
        val s = state(EventAction(EVENT_ACTION_REPEAT, body = listOf(EventAction(EVENT_ACTION_BACKUP))))
        s.copy(s.roots[0])
        s.kinds = EVENT_ACTION_KINDS - EVENT_ACTION_BACKUP
        s.paste()
        assertEquals(1, s.roots.size)
        assertTrue("Backup" in toasts.single().message)
    }

    @Test
    fun `the keys undo and redo unless a text box has focus`() {
        val s = state(command())
        s.remove(s.roots, s.roots[0])
        s.fieldFocused = { true }
        assertFalse(s.onKey(Keys.Z, Keys.MOD_CONTROL))
        s.fieldFocused = { false }
        assertFalse(s.onKey(Keys.Z, 0))
        assertTrue(s.onKey(Keys.Z, Keys.MOD_CONTROL))
        assertEquals(1, s.roots.size)
        assertTrue(s.onKey(Keys.Z, Keys.MOD_CONTROL or Keys.MOD_SHIFT))
        assertEquals(0, s.roots.size)
        s.undo()
        assertTrue(s.onKey(Keys.Y, Keys.MOD_SUPER))
        assertEquals(0, s.roots.size)
    }

    // ---- On the page ----

    private fun page(
        width: Int = 560,
        height: Int = 340,
    ): EventsHarness =
        EventsHarness(width, height).also {
            made += it
            it.newRule()
            it.state.blocks.load(emptyList())
            it.frame()
        }

    @Test
    fun `dragging a block is one step, and clicking one is none`() {
        val h = page()
        h.click(h.palette(EVENT_ACTION_COMMAND))
        h.click(h.palette(EVENT_ACTION_STOP))
        h.click(h.grip(0))
        val last = h.row(1)
        h.drag(h.grip(0), last.x + 20, last.y + last.height + 4)
        assertEquals("stop,command", h.outline())
        h.drag(h.grip(0), 2, 2)
        assertEquals("command", h.outline())
        h.click("Undo")
        assertEquals("stop,command", h.outline())
        h.click("Undo")
        assertEquals("command,stop", h.outline())
        h.click("Undo")
        assertEquals("command", h.outline())
        h.click("Redo")
        assertEquals("command,stop", h.outline())
    }

    @Test
    fun `undo puts the old text back in the box`() {
        val h = page()
        h.click(h.palette(EVENT_ACTION_COMMAND))
        h.type(EventsFields.block(0), "say hi")
        h.click("Undo")
        assertEquals("", h.field(EventsFields.block(0))!!.value)
    }

    @Test
    fun `right-clicking a block's row offers its actions, but not on a text box`() {
        val h = page()
        h.click(h.palette(EVENT_ACTION_COMMAND))
        val box = h.field(EventsFields.block(0))!!.bounds
        h.host.input.contextClicked(box.centerX, box.centerY)
        assertFalse(h.menu.isOpen)
        val grip = h.row(0)
        assertTrue(h.host.input.contextClicked(grip.centerX, grip.centerY))
        assertEquals(listOf("Duplicate", "Copy", "Paste after", "Delete"), h.menu.options)
        // Nothing is on the clipboard yet, so Paste after can't be picked.
        h.menu.pick(2)
        assertTrue(h.menu.isOpen)
        h.menu.pick(1)
        h.frame()
        h.click("Paste")
        assertEquals("command,command", h.outline())
    }

    @Test
    fun `the When hat holds the trigger above the blocks, also in a narrow window`() {
        for (width in listOf(560, 300)) {
            val h = page(width, 400)
            assertTrue(h.hasText("When"))
            h.click(h.palette(EVENT_ACTION_COMMAND))
            val trigger = h.field(EventsFields.TRIGGER)!!.bounds
            assertTrue(trigger.bottom <= h.row(0).y, "$width")
            assertTrue(trigger.right <= h.state.blocks.canvasBounds.right, "$width")
        }
    }
}
