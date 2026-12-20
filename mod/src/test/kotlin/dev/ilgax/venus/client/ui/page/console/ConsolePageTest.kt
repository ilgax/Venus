package dev.ilgax.venus.client.ui.page.console

import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.page.ConsoleParts
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsolePageTest {
    private val h = ConsoleHarness()

    @AfterTest
    fun tearDown() = h.dispose()

    // ---- Log ----

    @Test
    fun `lines appear as the session adds them`() {
        assertEquals(listOf("Waiting for logs..."), h.draw().empties)
        h.add("[12:00:01] [INFO] Server started", "[12:00:02] [WARN] Low memory", "plain text")
        assertEquals(emptyList(), h.draw().empties)
        assertEquals(listOf("Server started", "Low memory", "plain text"), h.drawnLines())
        h.add("[12:00:03] [Server thread/ERROR]: Boom")
        assertEquals(4, h.drawnLines().size)
        assertEquals(
            "ERROR",
            h
                .draw()
                .lines
                .last()
                .line.level,
        )
    }

    @Test
    fun `without a session the log asks to authenticate`() {
        h.session.active = false
        h.frame()
        assertEquals(emptyList<String>(), h.draw().empties)
        assertEquals("Authenticate to send commands", ConsoleModel.statusHint(h.state.sessionActive, h.state.paused))
    }

    @Test
    fun `thousands of lines compose only the visible rows`() {
        val big = ConsoleHarness(historyLimit = 5000)
        big.add(*lines(5000).toTypedArray())
        assertTrue(big.rows().size < 30, "composed ${big.rows().size} rows")
        assertEquals(5000, big.state.lines.size)
        assertEquals("line 5000", big.visibleLines().last())
        big.dispose()
    }

    @Test
    fun `the history limit keeps only the newest lines`() {
        val limited = ConsoleHarness(historyLimit = 3)
        limited.add("old", "one", "two", "three")
        assertEquals(listOf("one", "two", "three"), limited.state.lines)
        limited.dispose()
    }

    @Test
    fun `follow mode shows the newest line and stays on it`() {
        h.add(*lines(100).toTypedArray())
        assertTrue(h.state.autoScroll)
        assertEquals("line 100", h.visibleLines().last())
        assertEquals(h.state.list.maxScroll, h.state.list.position)
        h.add("[12:01:00] [INFO] newest")
        assertEquals("newest", h.visibleLines().last())
    }

    @Test
    fun `scrolling up stops following and new lines do not move the view`() {
        h.add(*lines(100).toTypedArray())
        assertTrue(h.wheel(1.0))
        assertFalse(h.state.autoScroll)
        assertEquals("Manual", h.state.snapshot().let { ConsoleModel.autoLabel(it.autoScroll) })
        val held = h.state.list.position
        val before = h.visibleLines()
        h.add(*lines(50).toTypedArray())
        assertEquals(held, h.state.list.position)
        assertEquals(before, h.visibleLines())
        // A button counts what is below the view, and jumps there.
        assertTrue(h.state.list.itemsBelow > 50)
        h.frame()
        val newer = h.button(ConsoleModel.newerLabel(h.state.list.itemsBelow))
        assertTrue(h.click(newer))
        h.frame()
        assertTrue(h.state.autoScroll)
        assertEquals(0, h.state.list.itemsBelow)
    }

    @Test
    fun `the level filter keeps warnings, errors and their stack traces`() {
        h.add("[10:00:00] [INFO] hello", "[10:00:01] [Server thread/WARN]: careful", "[10:00:02] [ERROR] boom", "\tat Foo.bar(Foo.java:1)")
        h.state.selectLevel(ConsoleLevel.ERROR)
        h.frame()
        assertEquals(listOf("[10:00:02] [ERROR] boom", "\tat Foo.bar(Foo.java:1)"), h.state.shown)
        h.state.selectLevel(ConsoleLevel.WARN)
        assertEquals(3, h.state.shown.size)
        h.state.updateSearch("CAREFUL")
        assertEquals(listOf("[10:00:01] [Server thread/WARN]: careful"), h.state.shown)
    }

    @Test
    fun `Tab asks the server and steps through its suggestions`() {
        val asked = mutableListOf<String>()
        val session = FakeConsoleSession().apply { active = true }
        val state =
            ConsoleState(session, {}, {}, {}, requestCompletions = {
                asked += it
                "r1"
            })
        state.poll()
        state.updateInput("gamemode cr")
        assertTrue(state.onKey(Keys.TAB, 0))
        assertEquals(listOf("gamemode cr"), asked)
        session.completions =
            dev.ilgax.venus.protocol.CommandCompletionsPacket(
                "command_completions",
                "r1",
                "gamemode cr",
                listOf("gamemode creative", "gamemode crazy"),
            )
        state.poll()
        assertEquals("gamemode creative", state.input)
        state.onKey(Keys.TAB, 0)
        assertEquals("gamemode crazy", state.input)
        assertEquals(1, asked.size)
        // Typing something else forgets the suggestions.
        state.updateInput("gamemode crazy!")
        assertTrue(state.completions.isEmpty())
    }

    @Test
    fun `the Auto button brings follow back and jumps to the end`() {
        h.add(*lines(100).toTypedArray())
        h.wheel(1.0)
        assertTrue(h.hasButton("Manual"))
        h.click(h.button("Manual"))
        assertTrue(h.state.autoScroll)
        assertTrue(h.hasButton("Auto"))
        assertEquals("line 100", h.visibleLines().last())
        assertTrue(h.draw().badges.isEmpty())
        h.click(h.button("Auto"))
        assertFalse(h.state.autoScroll)
        h.add("more")
        assertEquals("line 100", h.visibleLines().last(), "Manual holds the view")
    }

    @Test
    fun `pause holds the view while following and resume catches up`() {
        h.add(*lines(100).toTypedArray())
        h.click(h.button("Pause"))
        assertTrue(h.state.paused)
        assertTrue(h.hasButton("Resume"))
        assertTrue(h.state.autoScroll, "Auto stays on")
        h.add(*lines(30).toTypedArray())
        assertEquals("line 100", h.visibleLines().last())
        assertTrue(h.draw().badges.isEmpty(), "no badge while Auto is on")
        assertFalse(
            h
                .draw()
                .dots
                .last()
                .second,
            "the dot stops pulsing",
        )
        h.click(h.button("Resume"))
        assertEquals("line 30", h.visibleLines().last())
    }

    @Test
    fun `clear empties the log and the choice`() {
        h.add(*lines(20).toTypedArray())
        h.click(h.rows().first())
        assertNotNull(h.state.selection)
        h.click(h.button("Clear"))
        assertEquals(1, h.session.clears)
        assertTrue(h.state.lines.isEmpty())
        assertNull(h.state.selection)
        assertEquals(listOf("Waiting for logs..."), h.draw().empties)
        assertNull(h.list())
    }

    @Test
    fun `clicking a line chooses it and takes focus off the command box`() {
        h.add("one", "two", "three")
        assertEquals(0, h.blurs)
        h.click(h.rows()[1])
        assertEquals(1..1, h.state.selection)
        assertEquals(1, h.blurs)
        assertEquals(listOf(false, true, false), h.draw().lines.map { it.selected })
        // A click on the log but not on a line only blurs.
        h.click(h.list()!!)
        assertEquals(1..1, h.state.selection)
    }

    @Test
    fun `Ctrl+C copies the chosen line unless the command box has focus`() {
        h.add("one", "two", "three")
        assertFalse(h.press(Keys.C, Keys.MOD_CONTROL), "nothing chosen")
        h.click(h.rows()[2])
        assertFalse(h.press(Keys.C), "needs Ctrl")
        assertTrue(h.press(Keys.C, Keys.MOD_CONTROL))
        assertEquals(listOf("three"), h.copied)
        h.inputFocused = true
        assertFalse(h.press(Keys.C, Keys.MOD_CONTROL), "the box copies its own text")
        assertEquals(1, h.copied.size)
    }

    @Test
    fun `logs are subscribed once and only with a live session`() {
        h.session.active = false
        h.frame()
        h.state.onEnter()
        assertEquals(0, h.subscriptions)
        h.session.active = true
        h.frame()
        h.state.onEnter()
        h.state.onEnter()
        assertEquals(1, h.subscriptions)
        assertTrue(h.state.snapshot().logsSubscribed)
    }

    // ---- Command box ----

    @Test
    fun `the command box is a native field under the log`() {
        val field = assertNotNull(h.field())
        h.add("one")
        assertTrue(field.bounds.y >= h.list()!!.bounds.bottom, "the command box sits under the log")
        assertEquals(20, field.bounds.height)
    }

    @Test
    fun `Enter sends the typed command and clears the box`() {
        h.type("  say hi  ")
        assertEquals("  say hi  ", h.state.input)
        assertTrue(h.press(Keys.ENTER))
        assertEquals(listOf("say hi"), h.sent)
        assertEquals("", h.state.input)
        assertEquals("", h.field()!!.value)
    }

    @Test
    fun `blank commands and a dead session send nothing but still use the key`() {
        h.type("   ")
        assertTrue(h.press(Keys.ENTER))
        h.session.active = false
        h.frame()
        h.type("say hi")
        assertTrue(h.press(Keys.KEYPAD_ENTER))
        assertTrue(h.sent.isEmpty())
        assertEquals("say hi", h.state.input)
    }

    @Test
    fun `keys go to the page only while the command box has focus`() {
        h.inputFocused = false
        h.type("say hi")
        assertFalse(h.press(Keys.ENTER))
        assertFalse(h.press(Keys.UP))
        assertTrue(h.sent.isEmpty())
    }

    @Test
    fun `history walks with Up and Down and skips repeats`() {
        for (command in listOf("say alpha", "say alpha", "say beta")) {
            h.type(command)
            h.press(Keys.ENTER)
        }
        assertEquals(listOf("say alpha", "say alpha", "say beta"), h.sent)
        assertEquals(listOf("say alpha", "say beta"), h.state.snapshot().commandHistory)

        assertTrue(h.press(Keys.UP))
        assertEquals("say beta", h.state.input)
        assertEquals("say beta", h.field()!!.value)
        assertTrue(h.press(Keys.UP))
        assertEquals("say alpha", h.state.input)
        assertTrue(h.press(Keys.DOWN))
        assertEquals("say beta", h.state.input)
        assertEquals(1, h.state.snapshot().historyIndex)
        h.type("x")
        h.press(Keys.ENTER)
        assertNull(h.state.snapshot().historyIndex)
    }

    @Test
    fun `ctrl r finds older commands holding what is typed`() {
        for (command in listOf("whitelist add Steve", "say hi", "whitelist remove Alex")) {
            h.type(command)
            h.press(Keys.ENTER)
        }
        h.type("white")
        assertTrue(h.state.onKey(Keys.R, Keys.MOD_CONTROL))
        h.frame()
        assertEquals("whitelist remove Alex", h.state.input)
        assertEquals("white", h.state.historyQuery)
        h.state.onKey(Keys.R, Keys.MOD_CONTROL)
        assertEquals("whitelist add Steve", h.state.input)
        h.state.onKey(Keys.R, Keys.MOD_CONTROL)
        assertTrue(h.state.historyMissed)
        assertEquals("whitelist add Steve", h.state.input)
        h.type("say")
        assertNull(h.state.historyQuery)
        assertEquals(1, CommandHistory().also { it.record("a") }.size)
    }

    @Test
    fun `history is bounded`() {
        repeat(60) {
            h.type("cmd $it")
            h.press(Keys.ENTER)
        }
        val kept = h.state.snapshot().commandHistory
        assertEquals(50, kept.size)
        assertEquals("cmd 59", kept.last())
    }

    // ---- Parts ----

    @Test
    fun `the full page has header, log and command box`() {
        assertTrue(h.hasButton("Auto") && h.hasButton("Pause") && h.hasButton("Clear"))
        assertEquals(listOf("Console"), h.draw().eyebrows)
        assertNotNull(h.field())
        assertEquals(listOf(true), h.draw().dots.map { it.second })
        assertEquals(ConsoleParts.FULL, h.state.parts)
    }

    @Test
    fun `the log part draws no command box`() {
        val log = ConsoleHarness(ConsoleParts.LOG)
        log.add("one")
        assertNull(log.field())
        assertTrue(log.hasButton("Clear"))
        assertEquals(listOf("one"), log.drawnLines())
        // Keys are not the page's: there is no command box to type in.
        log.inputFocused = true
        assertFalse(log.press(Keys.ENTER))
        log.dispose()
    }

    @Test
    fun `the input part draws only the command box, centred`() {
        val input = ConsoleHarness(ConsoleParts.INPUT, height = 60)
        assertNotNull(input.field())
        assertNull(input.list())
        assertFalse(input.hasButton("Clear"))
        assertTrue(input.draw().eyebrows.isEmpty())
        val field = input.field()!!
        assertEquals(20, field.bounds.height)
        assertEquals(20, field.bounds.y, "centred in a 60 px card")
        // Side padding only.
        assertEquals(14, field.bounds.x)
        input.type("list")
        assertTrue(input.press(Keys.ENTER))
        assertEquals(listOf("list"), input.sent)
        input.add("ignored")
        assertTrue(input.state.lines.isEmpty(), "the input part does not read the log")
        input.dispose()
    }
}
