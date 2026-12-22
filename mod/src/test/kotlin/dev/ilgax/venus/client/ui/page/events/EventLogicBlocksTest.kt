package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_JOIN_AND
import dev.ilgax.venus.protocol.EVENT_JOIN_OR
import dev.ilgax.venus.protocol.EVENT_LOGIC_KINDS
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.MAX_EVENT_TEXT_LENGTH
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Conditions with several tests, the value blocks, the newer loops and the test on the blocks. */
class EventLogicBlocksTest {
    private val made = mutableListOf<EventsHarness>()
    private val toasts = mutableListOf<ToastCall>()

    @AfterTest
    fun cleanUp() {
        made.forEach { it.dispose() }
        EventClipboard.blocks = emptyList()
    }

    private val tests =
        EventCondition(
            EVENT_CONDITION_COMPARE,
            "{online}",
            ">",
            "5",
            not = true,
            join = EVENT_JOIN_OR,
            more = listOf(EventCondition(EVENT_CONDITION_OP, "{player}"), EventCondition(EVENT_CONDITION_CHANCE, right = "5", not = true)),
        )

    private fun say(text: String) = EventAction(EVENT_ACTION_BROADCAST, text)

    private fun state(vararg actions: EventAction) =
        EventBlocksState({ kind, title, message -> toasts += ToastCall(kind, title, message) }).also {
            it.kinds = EVENT_ACTION_KINDS
            it.logic = true
            it.load(actions.toList())
        }

    private fun harness(
        width: Int = 560,
        height: Int = 340,
    ) = EventsHarness(width, height).also { made += it }

    private fun value(label: String) = EventBlocksModel.VALUES.first { it.label == label }

    @Test
    fun `conditions and the newer loops come back as they were`() {
        val actions =
            listOf(
                EventAction(EVENT_ACTION_IF, condition = tests, body = listOf(say("a"))),
                EventAction(EVENT_ACTION_EACH_PLAYER, body = listOf(say("b"))),
                EventAction(EVENT_ACTION_UNTIL, condition = tests, body = listOf(say("c"))),
            )
        val s = state(*actions.toTypedArray())
        assertEquals(actions, s.toActions())
        assertEquals(actions, EventBlocksModel.toActions(s.roots.map { it.copy() }).actions)
    }

    @Test
    fun `tests are added up to three, removed, turned around and joined, each one undo step`() {
        val s = state(EventAction(EVENT_ACTION_IF, condition = EventCondition(EVENT_CONDITION_COMPARE, "a", "=", "a")))
        val block = s.roots[0]
        s.addTest(block, EVENT_JOIN_OR)
        s.addTest(block, block.join)
        s.addTest(block, block.join)
        assertEquals(3, block.conditions.size)
        assertEquals("{online}", block.conditions[1].left)
        s.toggleNot(block, 1)
        s.toggleJoin(block)
        assertEquals(EVENT_JOIN_AND, block.join)
        s.removeTest(block, 2)
        s.removeTest(block, 0)
        assertEquals(2, block.conditions.size)
        s.undo()
        assertEquals(3, s.roots[0].conditions.size)
        s.undo()
        assertEquals(EVENT_JOIN_OR, s.roots[0].join)
        s.undo()
        assertFalse(s.roots[0].conditions[1].not)
        s.undo()
        s.undo()
        assertEquals(1, s.roots[0].conditions.size)
        assertFalse(s.canUndo)
    }

    @Test
    fun `every test has boxes of its own and the first ones keep their places`() {
        val s =
            state(
                EventAction(EVENT_ACTION_IF, condition = tests.copy(more = listOf(tests.copy(more = emptyList())))),
                say("a"),
            )
        val (first, second) = s.roots
        val keys = (0 until 4).map { s.fieldKey(first, it) } + s.fieldKey(second, 0)
        assertEquals(listOf(0, 1, 64, 65, 2).map { EventsFields.block(it) }, keys)
    }

    @Test
    fun `without event logic there are no newer blocks or values`() {
        val h = harness()
        h.newRule()
        assertTrue(h.hasText("Values"))
        h.session.supportsLogic = false
        h.frame()
        assertFalse(h.hasText("Values"))
        assertTrue(EVENT_LOGIC_KINDS.none { it in h.state.blocks.kinds })
        assertTrue(EVENT_ACTION_IF in h.state.blocks.kinds)
    }

    @Test
    fun `an old server is not sent a rule that needs event logic`() {
        val h = harness()
        h.session.supportsLogic = false
        h.newRule()
        h.type(EventsFields.NAME, "Maths")
        h.type(EventsFields.block(0), "{online + 1}")
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals(ToastKind.WARN, h.toasts.last().kind)
        assertTrue("update Venus on the server" in h.toasts.last().message)
    }

    @Test
    fun `an old server takes no pasted logic`() {
        val s = state(EventAction(EVENT_ACTION_IF, condition = tests))
        s.copy(s.roots[0])
        s.logic = false
        s.paste()
        assertEquals(1, s.roots.size)
        assertEquals("Can't paste here", toasts.last().title)
    }

    @Test
    fun `values go at the end and maths wraps the last tag`() {
        val insert = EventBlocksModel::insertValue
        assertEquals("{player}", insert("", value("Player")))
        assertEquals("hi {online}", insert("hi", value("Online")))
        assertEquals("hi {tps}", insert("hi ", value("TPS")))
        assertEquals("{online + 1}", insert("{online}", value("+")))
        assertEquals("{online + 1 + 1}", insert("{online + 1}", value("+")))
        assertEquals("a {online - 1}", insert("a {online}", value("−")))
        assertEquals("{online * 1}", insert("{online}", value("×")))
        assertEquals("{online / 1}", insert("{online}", value("÷")))
        assertEquals("{round(tps)}", insert("{tps}", value("Round")))
        assertEquals("{0 + 1}", insert("", value("+")))
        assertEquals("{tps} now {round(0)}", insert("{tps} now", value("Round")))
    }

    @Test
    fun `a value drops into a box as one step, unless the box refuses it or is full`() {
        val s =
            state(
                say("x".repeat(MAX_EVENT_TEXT_LENGTH - 3)),
                EventAction(EVENT_ACTION_WAIT, seconds = 5),
                EventAction(EVENT_ACTION_SET, "1", variable = "coins"),
                EventAction(EVENT_ACTION_REPEAT, times = 2),
                EventAction(EVENT_ACTION_IF, condition = EventCondition(EVENT_CONDITION_CHANCE, right = "5")),
            )
        val (long, wait, set, repeat, chance) = s.roots
        s.insertValue(long, 0, value("Player"))
        assertEquals("Can't add it", toasts.last().title)
        for (refused in listOf(wait, repeat, chance)) {
            s.insertValue(refused, 0, value("Player"))
            assertEquals("This box takes a plain number", toasts.last().message)
        }
        s.insertValue(set, 0, value("Player"))
        assertEquals("This box takes a variable name", toasts.last().message)
        assertFalse(s.canUndo)
        s.insertValue(set, 1, value("Player"))
        assertEquals("1 {player}", set.text)
        s.undo()
        assertEquals("1", s.roots[2].text)
        assertEquals(listOf("coins"), EventBlocksModel.variableValues(s.roots).map { it.label })
    }

    @Test
    fun `a value dragged onto a box lands in it, and a click goes to the box last typed in`() {
        // Tall enough for the whole palette to show without scrolling.
        val h = harness(height = 700)
        h.newRule()
        h.state.blocks.load(listOf(say("hi")))
        h.frame()

        fun pill(label: String) =
            h.all().filterIsInstance<dev.ilgax.venus.client.ui.compose.node.CanvasNode>().first {
                (it.layoutKey as? ValueItem)?.label == label
            }
        h.click(pill("Player"))
        assertEquals("Drag it onto a text box", h.toasts.last().message)
        val box = h.field(EventsFields.block(0))!!.bounds
        h.drag(pill("Player"), box.centerX, box.centerY)
        assertEquals(
            "hi {player}",
            h.state.blocks.roots[0]
                .text,
        )
        h.state.blocks.focusedField = { EventsFields.block(0) }
        h.frame()
        h.click(pill("Online"))
        assertEquals(
            "hi {player} {online}",
            h.state.blocks.roots[0]
                .text,
        )
    }

    @Test
    fun `the test marks the blocks that ran, read only, and reruns when a sample changes`() {
        for (width in listOf(330, 700)) {
            val h = harness(width)
            h.newRule()
            val rule = EventCondition(EVENT_CONDITION_COMPARE, "{online}", ">", "5")
            h.state.blocks.load(listOf(EventAction(EVENT_ACTION_IF, condition = rule, body = listOf(say("busy")))))
            h.frame()
            h.click("Test")
            val (check, busy) = EventBlocksModel.flatten(h.state.blocks.roots)
            val marks = h.state.blocks.testMarks
            assertNotNull(marks)
            assertEquals(mapOf(check.id to 1), marks)
            assertTrue(h.hasText("If {online} > 5: no"))
            assertNull(h.field(EventsFields.block(0)))
            assertTrue(h.gripNodes().isEmpty() && h.paletteNodes().isEmpty())
            h.type(EventsFields.TEST_ONLINE, "9")
            assertEquals(mapOf(check.id to 1, busy.id to 1), h.state.blocks.testMarks)
            h.click("Back to blocks")
            assertNull(h.state.blocks.testMarks)
            assertNotNull(h.field(EventsFields.block(0)))
        }
    }

    @Test
    fun `further tests make the block taller and get their own lines`() {
        val h = harness()
        h.newRule()
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_IF, condition = tests)))
        h.frame()
        val block = h.state.blocks.roots[0]
        assertEquals(
            EventBlocksModel.ROW_H + 2 * EventBlocksModel.LINE_H,
            EventBlocksModel.rowHeight(block, 400),
        )
        assertEquals(2, h.buttons("or").size)
        assertEquals(3, h.buttons("not").size)
        h.click(h.buttons("or").first())
        assertEquals(EVENT_JOIN_AND, block.join)
    }
}
