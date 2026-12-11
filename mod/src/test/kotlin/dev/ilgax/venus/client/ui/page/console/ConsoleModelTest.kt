package dev.ilgax.venus.client.ui.page.console

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConsoleModelTest {
    @Test
    fun `window keeps the newest lines up to the limit`() {
        val all = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "d"), ConsoleModel.window(all, 2))
        assertEquals(all, ConsoleModel.window(all, 10))
        assertEquals(emptyList(), ConsoleModel.window(all, 0))
        assertEquals(emptyList(), ConsoleModel.window(all, -3))
    }

    @Test
    fun `lines are the font height plus a gap`() {
        assertEquals(11, ConsoleModel.lineHeight(9))
    }

    @Test
    fun `a command needs text and a live session`() {
        assertEquals("say hi", ConsoleModel.commandToSend("  say hi \n", true))
        assertNull(ConsoleModel.commandToSend("   ", true))
        assertNull(ConsoleModel.commandToSend("say hi", false))
    }

    @Test
    fun `selection runs between two lines in either order`() {
        assertNull(ConsoleModel.selectionRange(null, null))
        assertEquals(2..2, ConsoleModel.selectionRange(2, null))
        assertEquals(1..4, ConsoleModel.selectionRange(4, 1))
    }

    @Test
    fun `copy joins the chosen lines and clamps to what exists`() {
        val lines = listOf("one", "two", "three")
        assertEquals("one", ConsoleModel.copyText(lines, 0..0))
        assertEquals("two\nthree", ConsoleModel.copyText(lines, 1..9))
        assertNull(ConsoleModel.copyText(lines, null))
        assertNull(ConsoleModel.copyText(lines, -1..-1))
        assertNull(ConsoleModel.copyText(emptyList(), 0..0))
    }

    @Test
    fun `header wording follows the session and pause`() {
        assertEquals("Authenticate to send commands", ConsoleModel.statusHint(sessionActive = false, paused = true))
        assertEquals("Paused", ConsoleModel.statusHint(sessionActive = true, paused = true))
        assertEquals("Live", ConsoleModel.statusHint(sessionActive = true, paused = false))
        assertEquals("Waiting for logs...", ConsoleModel.emptyMessage(true))
        assertEquals("Authenticate to view console", ConsoleModel.emptyMessage(false))
        assertEquals("Auto", ConsoleModel.autoLabel(true))
        assertEquals("Manual", ConsoleModel.autoLabel(false))
        assertEquals("Resume", ConsoleModel.pauseLabel(true))
        assertEquals("Pause", ConsoleModel.pauseLabel(false))
        assertEquals("7 newer ↓", ConsoleModel.newerLabel(7))
    }

    @Test
    fun `history walks back from the newest and forward again`() {
        val history = CommandHistory()
        assertNull(history.step(-1))
        history.record("a")
        history.record("b")
        history.record("c")
        assertNull(history.index)
        assertEquals("c", history.step(-1))
        assertEquals("b", history.step(-1))
        assertEquals("a", history.step(-1))
        assertEquals("a", history.step(-1), "stops at the oldest")
        assertEquals("b", history.step(1))
        assertEquals("c", history.step(1))
        assertEquals("c", history.step(1), "stops at the newest")
        assertEquals(2, history.index)
    }

    @Test
    fun `stepping forward before stepping back starts at the oldest`() {
        val history = CommandHistory()
        history.record("a")
        history.record("b")
        assertEquals("a", history.step(1))
    }

    @Test
    fun `recording skips a repeat of the last command and resets the walk`() {
        val history = CommandHistory()
        history.record("a")
        history.record("a")
        history.record("b")
        history.record("a")
        assertEquals(listOf("a", "b", "a"), history.entries)
        history.step(-1)
        history.record("a")
        assertNull(history.index)
        assertEquals(listOf("a", "b", "a"), history.entries)
    }

    @Test
    fun `history keeps only the newest commands`() {
        val history = CommandHistory(limit = 3)
        (1..5).forEach { history.record("c$it") }
        assertEquals(listOf("c3", "c4", "c5"), history.entries)
    }
}
