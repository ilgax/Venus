package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.MAX_EVENT_CONDITIONS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EventBlocksModelTest {
    private fun nested(): List<EventAction> =
        listOf(
            EventAction(EVENT_ACTION_BROADCAST, "&eHello"),
            EventAction(
                EVENT_ACTION_IF,
                condition = EventCondition(EVENT_CONDITION_COMPARE, "{online}", ">", "5"),
                body = listOf(EventAction(EVENT_ACTION_TELL, "Welcome", target = "{player}")),
                otherwise =
                    listOf(
                        EventAction(EVENT_ACTION_REPEAT, times = 2, body = listOf(EventAction(EVENT_ACTION_COMMAND, "say again"))),
                        EventAction(EVENT_ACTION_SET, "0", variable = "coins"),
                    ),
            ),
            EventAction(EVENT_ACTION_WEBHOOK, "joined", "staff"),
            EventAction(EVENT_ACTION_WAIT, seconds = 30),
            EventAction(EVENT_ACTION_PROFILE, seconds = 60, onlySpikes = true),
            EventAction(EVENT_ACTION_BACKUP),
            EventAction(EVENT_ACTION_SCRIPT, "{player}", script = "greet"),
            EventAction(EVENT_ACTION_CHANGE, "1", variable = "player.coins"),
            EventAction(EVENT_ACTION_STOP),
        )

    @Test
    fun `actions survive the trip through blocks and back`() {
        val result = EventBlocksModel.toActions(EventBlocksModel.toBlocks(nested()))
        assertNull(result.problem)
        assertEquals(nested(), result.actions)
    }

    @Test
    fun `an else that was switched off drops its blocks`() {
        val blocks = EventBlocksModel.toBlocks(nested())
        blocks[1].hasElse = false
        val action = EventBlocksModel.toActions(blocks).actions!![1]
        assertTrue(action.otherwise.isEmpty())
        assertEquals(1, action.body.size)
    }

    @Test
    fun `text is trimmed and a block's own defaults fill what the action leaves out`() {
        val block = EventBlocksModel.toBlocks(listOf(EventAction(EVENT_ACTION_TELL, "  hi  ", target = " Steve ")))[0]
        assertEquals(EventAction(EVENT_ACTION_TELL, "hi", target = "Steve"), EventBlocksModel.toActions(listOf(block)).actions!![0])
        val bare = EventBlocksModel.toBlocks(listOf(EventAction(EVENT_ACTION_TELL, "x")))[0]
        assertEquals("{player}", bare.target)
        assertEquals("3", EventBlocksModel.toBlocks(listOf(EventAction(EVENT_ACTION_REPEAT)))[0].times)
        assertEquals("", EventBlocksModel.toBlocks(listOf(EventAction(EVENT_ACTION_WAIT)))[0].seconds)
    }

    @Test
    fun `a number that doesn't read is named by its block number`() {
        val blocks =
            EventBlocksModel.toBlocks(
                listOf(
                    EventAction(EVENT_ACTION_BROADCAST, "x"),
                    EventAction(EVENT_ACTION_REPEAT, times = 2, body = listOf(EventAction(EVENT_ACTION_WAIT, seconds = 5))),
                ),
            )
        blocks[1].body[0].seconds = "soon"
        val wait = EventBlocksModel.toActions(blocks)
        assertNull(wait.actions)
        assertEquals("Block 3: a wait needs a whole number.", wait.problem)
        blocks[1].body[0].seconds = "5"
        blocks[1].times = ""
        assertEquals("Block 2: a repeat needs a whole number.", EventBlocksModel.toActions(blocks).problem)
        val profile = EventBlocksModel.toBlocks(listOf(EventAction(EVENT_ACTION_PROFILE)))
        assertEquals("Block 1: a profile needs a whole number.", EventBlocksModel.toActions(profile).problem)
    }

    @Test
    fun `depth and count follow the blocks that show`() {
        val blocks = EventBlocksModel.toBlocks(nested())
        assertEquals(13, EventBlocksModel.flatten(blocks).size)
        assertEquals(2, EventBlocksModel.depthOf(blocks[1]))
        assertEquals(0, EventBlocksModel.depthOf(blocks[0]))
        blocks[1].hasElse = false
        assertEquals(1, EventBlocksModel.depthOf(blocks[1]))
        assertEquals(10, EventBlocksModel.flatten(blocks).size)
    }

    @Test
    fun `a list inside a block is found whatever its depth`() {
        val blocks = EventBlocksModel.toBlocks(nested())
        val inner = blocks[1].otherwise[0].body
        assertTrue(EventBlocksModel.holds(blocks[1], inner))
        assertTrue(EventBlocksModel.holds(blocks[1], blocks[1].otherwise))
        assertFalse(EventBlocksModel.holds(blocks[0], inner))
        assertFalse(EventBlocksModel.holds(blocks[1], blocks))
    }

    @Test
    fun `a drop is refused when the rule is full or nested too deep`() {
        val repeat = EventBlock(EVENT_ACTION_REPEAT)
        assertNull(EventBlocksModel.placementProblem(10, 3, EventBlock(EVENT_ACTION_COMMAND)))
        assertEquals("Blocks can be nested at most 4 deep.", EventBlocksModel.placementProblem(10, 4, repeat))
        assertNull(EventBlocksModel.placementProblem(10, 3, repeat))
        assertNull(EventBlocksModel.placementProblem(31, 0, EventBlock(EVENT_ACTION_COMMAND)))
        assertEquals("A rule can have at most 32 blocks.", EventBlocksModel.placementProblem(32, 0, EventBlock(EVENT_ACTION_COMMAND)))
        repeat.body += EventBlock(EVENT_ACTION_COMMAND)
        assertEquals("A rule can have at most 32 blocks.", EventBlocksModel.placementProblem(31, 0, repeat))
    }

    private class Point(
        override val x: Int,
        override val y: Int,
    ) : DropPoint

    @Test
    fun `the nearest gap wins, and at the same height the one whose indent fits the pointer`() {
        val outer = Point(10, 100)
        val inner = Point(24, 102)
        val below = Point(10, 130)
        val slots = listOf(outer, inner, below)
        assertSame(below, EventBlocksModel.bestSlot(slots, 12, 125))
        // Near both the outer and the inner gap: the pointer's indent picks.
        assertSame(inner, EventBlocksModel.bestSlot(slots, 40, 101))
        assertSame(outer, EventBlocksModel.bestSlot(slots, 12, 101))
        // Left of every candidate: the leftmost.
        assertSame(outer, EventBlocksModel.bestSlot(slots, -50, 101))
        assertNull(EventBlocksModel.bestSlot(emptyList<Point>(), 0, 0))
    }

    @Test
    fun `every kind has a label, a colour group and at most two boxes`() {
        for (kind in EVENT_ACTION_KINDS) {
            val block = EventBlocksModel.newBlock(kind, listOf("staff"), listOf("greet"))
            assertNotEquals(kind, EventBlocksModel.label(kind), kind)
            assertTrue(EventBlocksModel.bindings(block).size <= EventBlocksModel.BASE_FIELDS * MAX_EVENT_CONDITIONS, kind)
            assertTrue(EventBlocksModel.PALETTE_GROUPS.any { kind in it.second }, kind)
        }
        assertEquals("mystery", EventBlocksModel.label("mystery"))
        assertEquals(EventBlocksModel.colorOf(EVENT_ACTION_WAIT), EventBlocksModel.colorOf(EVENT_ACTION_SCRIPT))
        assertNotEquals(EventBlocksModel.colorOf(EVENT_ACTION_WAIT), EventBlocksModel.colorOf(EVENT_ACTION_IF))
        assertNotEquals(EventBlocksModel.colorOf(EVENT_ACTION_SET), EventBlocksModel.colorOf(EVENT_ACTION_COMMAND))
    }

    @Test
    fun `fresh blocks start with what their kind needs`() {
        val hooks = listOf("staff", "alerts")
        val scripts = listOf("greet")
        assertEquals("60", EventBlocksModel.newBlock(EVENT_ACTION_WAIT, hooks, scripts).seconds)
        assertEquals("60", EventBlocksModel.newBlock(EVENT_ACTION_PROFILE, hooks, scripts).seconds)
        assertEquals("staff", EventBlocksModel.newBlock(EVENT_ACTION_WEBHOOK, hooks, scripts).webhook)
        assertEquals("greet", EventBlocksModel.newBlock(EVENT_ACTION_SCRIPT, hooks, scripts).script)
        assertEquals("", EventBlocksModel.newBlock(EVENT_ACTION_WEBHOOK, emptyList(), scripts).webhook)
        assertEquals("1", EventBlocksModel.newBlock(EVENT_ACTION_CHANGE, hooks, scripts).text)
        val condition = EventBlocksModel.newBlock(EVENT_ACTION_IF, hooks, scripts)
        assertEquals(Triple("{online}", ">", "5"), Triple(condition.left, condition.op, condition.right))
        assertEquals("{player}", EventBlocksModel.newBlock(EVENT_ACTION_TELL, hooks, scripts).target)
    }

    @Test
    fun `text boxes write into the block they belong to`() {
        val tell = EventBlock(EVENT_ACTION_TELL)
        val (target, text) = EventBlocksModel.bindings(tell)
        target.set("Steve")
        text.set("hi")
        assertEquals("Steve" to "hi", tell.target to tell.text)
        assertEquals("Message, e.g. &aWelcome!", text.placeholder)
        val repeat = EventBlock(EVENT_ACTION_REPEAT)
        EventBlocksModel.bindings(repeat)[0].set("7")
        assertEquals("7", repeat.times)
        val change = EventBlock(EVENT_ACTION_CHANGE)
        EventBlocksModel.bindings(change).let {
            it[0].set("player.coins")
            it[1].set("-1")
        }
        assertEquals("player.coins" to "-1", change.variable to change.text)
        assertEquals(emptyList(), EventBlocksModel.bindings(EventBlock(EVENT_ACTION_STOP)).map { it.placeholder })
        assertEquals(emptyList(), EventBlocksModel.bindings(EventBlock(EVENT_ACTION_BACKUP)).map { it.placeholder })
    }

    @Test
    fun `an if block's boxes follow its condition`() {
        val block = EventBlock(EVENT_ACTION_IF)
        assertEquals(listOf("{online}", "5"), EventBlocksModel.bindings(block).map { it.placeholder })
        block.conditionKind = EVENT_CONDITION_OP
        assertEquals(listOf("{player}"), EventBlocksModel.bindings(block).map { it.placeholder })
        EventBlocksModel.bindings(block)[0].set("Steve")
        assertEquals("Steve", block.left)
        block.conditionKind = EVENT_CONDITION_CHANCE
        assertEquals(listOf("25"), EventBlocksModel.bindings(block).map { it.placeholder })
        EventBlocksModel.bindings(block)[0].set("40")
        assertEquals("40", block.right)
        assertEquals("is op", EventBlocksModel.conditionLabel(EventBlock(EVENT_ACTION_IF).apply { conditionKind = EVENT_CONDITION_OP }))
        assertEquals("compare", EventBlocksModel.conditionLabel(EventBlock(EVENT_ACTION_IF).apply { conditionKind = "weird" }))
        assertEquals("≥", EventBlocksModel.opLabel(">="))
        assertEquals("=", EventBlocksModel.opLabel("="))
    }

    @Test
    fun `the palette keeps its order and drops what the server can't run`() {
        val groups = EventBlocksModel.paletteGroups(listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_IF, EVENT_ACTION_WAIT))
        assertEquals(listOf("Do", "Server", "Control"), groups.map { it.first })
        assertEquals(listOf(EVENT_ACTION_COMMAND), groups[0].second)
        assertTrue(EventBlocksModel.paletteGroups(emptyList()).isEmpty())
        assertEquals(4, EventBlocksModel.paletteGroups(EVENT_ACTION_KINDS).size)
    }

    @Test
    fun `a narrow block moves its fields to a second line`() {
        val command = EventBlock(EVENT_ACTION_COMMAND)
        assertTrue(EventBlocksModel.twoLines(command, 160))
        assertFalse(EventBlocksModel.twoLines(command, 200))
        assertFalse(EventBlocksModel.twoLines(EventBlock(EVENT_ACTION_STOP), 20))
        assertTrue(EventBlocksModel.twoLines(EventBlock(EVENT_ACTION_IF), 280))
        assertFalse(EventBlocksModel.twoLines(EventBlock(EVENT_ACTION_WAIT), 130))
    }

    @Test
    fun `block widths shrink with the palette and the nesting`() {
        assertEquals(560 - 84 - 6 - 12, EventBlocksModel.blockWidth(560, 0))
        assertEquals(560 - 84 - 6 - 12 - 28, EventBlocksModel.blockWidth(560, 2))
        assertEquals(64, EventBlocksModel.paletteWidth(280))
        assertEquals(84, EventBlocksModel.paletteWidth(300))
    }

    @Test
    fun `cycling wraps and leaves an empty list alone`() {
        assertEquals("b", EventBlocksModel.next(listOf("a", "b"), "a"))
        assertEquals("a", EventBlocksModel.next(listOf("a", "b"), "b"))
        assertEquals("a", EventBlocksModel.next(listOf("a", "b"), "gone"))
        assertEquals("x", EventBlocksModel.next(emptyList(), "x"))
    }

    @Test
    fun `blocks have names of their own`() {
        val a = EventBlock(EVENT_ACTION_COMMAND)
        val b = EventBlock(EVENT_ACTION_COMMAND)
        assertNotEquals(a.id, b.id)
        assertNotNull(a.body)
        assertFalse(a.control)
        assertTrue(EventBlock(EVENT_ACTION_REPEAT).control)
    }
}
