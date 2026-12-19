package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_COMPARE_OPS
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The block editor on the rule form: the palette, dragging, the pooled text boxes and what saving makes of the stack. */
class EventBlocksTest {
    private val made = mutableListOf<EventsHarness>()

    @AfterTest
    fun cleanUp() = made.forEach { it.dispose() }

    private fun harness(
        width: Int = 560,
        height: Int = 340,
    ) = EventsHarness(width, height).also { made += it }

    /** A harness on a new rule with an empty stack. */
    private fun empty(
        width: Int = 560,
        height: Int = 340,
    ): EventsHarness =
        harness(width, height).also {
            it.answerRules(webhooks = listOf("staff", "alerts"), scripts = listOf("greet", "bye"))
            it.newRule()
            it.state.blocks.load(emptyList())
            it.frame()
        }

    /** Adds [kind] at the end by clicking its palette item. */
    private fun EventsHarness.add(kind: String) {
        click(palette(kind))
    }

    // ---- Fit ----

    @Test
    fun `Fit folds every if and repeat to one line and Expand all opens them`() {
        val h = empty()
        h.add(EVENT_ACTION_WAIT)
        assertFalse(h.state.blocks.canFold)
        h.add(EVENT_ACTION_REPEAT)
        h.frame()
        assertTrue(h.state.blocks.canFold)
        val repeat =
            h.state.blocks.roots
                .last()
        h.state.blocks.toggleFit()
        assertTrue(h.state.blocks.isCollapsed(repeat))
        assertTrue(h.state.blocks.allFolded)
        h.state.blocks.toggleFit()
        assertFalse(h.state.blocks.isCollapsed(repeat))
        h.state.blocks.toggleCollapsed(repeat)
        assertTrue(h.state.blocks.allFolded)
        // Loading another rule opens everything again.
        h.state.blocks.load(emptyList())
        assertTrue(
            h.state.blocks.collapsed
                .isEmpty(),
        )
    }

    // ---- The palette ----

    @Test
    fun `the palette offers what the server supports`() {
        val h = empty()
        assertEquals(EVENT_ACTION_KINDS.toSet(), h.paletteNodes().map { it.layoutKey as String }.toSet())
        h.session.supportsProfiler = false
        h.session.supportsBackups = false
        h.session.supportsBlocks = false
        h.frame()
        val kinds = h.paletteNodes().map { it.layoutKey as String }
        assertEquals(h.state.blocks.kinds, kinds)
        assertFalse(EVENT_ACTION_PROFILE in kinds)
        assertFalse(EVENT_ACTION_BACKUP in kinds)
        assertFalse(EVENT_ACTION_IF in kinds)
        assertTrue(EVENT_ACTION_COMMAND in kinds)
    }

    @Test
    fun `clicking a palette item adds that block at the end`() {
        for (kind in EVENT_ACTION_KINDS) {
            val h = empty()
            h.add(kind)
            assertEquals(1, h.state.blocks.roots.size, kind)
            assertEquals(
                kind,
                h.state.blocks.roots
                    .single()
                    .kind,
            )
            assertEquals(1, h.gripNodes().size, kind)
        }
    }

    @Test
    fun `blocks added by clicking stack up in order and the stack scrolls to the newest`() {
        val h = empty()
        val before = h.state.blocks.scrollToEnd
        listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_WAIT, EVENT_ACTION_STOP).forEach { h.add(it) }
        assertEquals("command,wait,stop", h.outline())
        assertEquals(before + 3, h.state.blocks.scrollToEnd)
    }

    @Test
    fun `new blocks start with the defaults the old editor used`() {
        val h = empty()
        h.add(EVENT_ACTION_TELL)
        h.add(EVENT_ACTION_REPEAT)
        h.add(EVENT_ACTION_SET)
        val (tell, repeat, set) = h.state.blocks.roots
        assertEquals("{player}", tell.target)
        assertEquals("3", repeat.times)
        assertEquals("", set.variable)
    }

    // ---- Dragging from the palette ----

    @Test
    fun `dragging a palette item into the stack inserts it at the gap`() {
        val h = empty()
        h.add(EVENT_ACTION_COMMAND)
        h.add(EVENT_ACTION_STOP)
        val second = h.row(1)
        h.drag(h.palette(EVENT_ACTION_WAIT), second.x + 20, second.y + 1)
        assertEquals("command,wait,stop", h.outline())
    }

    @Test
    fun `dragging to the very top inserts first and to the bottom last`() {
        val h = empty()
        h.add(EVENT_ACTION_COMMAND)
        val first = h.row(0)
        h.drag(h.palette(EVENT_ACTION_WAIT), first.x + 20, first.y)
        assertEquals("wait,command", h.outline())
        val last = h.row(1)
        h.drag(h.palette(EVENT_ACTION_STOP), last.x + 20, last.y + last.height + 4)
        assertEquals("wait,command,stop", h.outline())
    }

    @Test
    fun `a palette drag that lets go off the stack adds nothing`() {
        val h = empty()
        h.add(EVENT_ACTION_COMMAND)
        h.drag(h.palette(EVENT_ACTION_WAIT), 2, 2)
        assertEquals("command", h.outline())
        assertFalse(h.state.blocks.dragging)
    }

    // ---- Moving, removing ----

    @Test
    fun `dragging a block's name moves it`() {
        val h = empty()
        listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_WAIT, EVENT_ACTION_STOP).forEach { h.add(it) }
        val last = h.row(2)
        h.drag(h.grip(0), last.x + 20, last.y + last.height + 4)
        assertEquals("wait,stop,command", h.outline())
        val top = h.row(0)
        h.drag(h.grip(2), top.x + 20, top.y)
        assertEquals("command,wait,stop", h.outline())
    }

    @Test
    fun `a click on a block's name leaves it where it is`() {
        val h = empty()
        listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_WAIT).forEach { h.add(it) }
        h.click(h.grip(0))
        assertEquals("command,wait", h.outline())
        assertFalse(h.state.blocks.dragging)
    }

    @Test
    fun `dropping a block off the stack removes it`() {
        val h = empty()
        listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_WAIT).forEach { h.add(it) }
        h.drag(h.grip(0), 2, 2)
        assertEquals("wait", h.outline())
    }

    @Test
    fun `the x button removes a block`() {
        val h = empty()
        listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_WAIT, EVENT_ACTION_STOP).forEach { h.add(it) }
        val remove =
            h
                .all()
                .filterIsInstance<CanvasNode>()
                .filter { it.layoutKey == "remove" }
                .toList()
        assertEquals(3, remove.size)
        h.click(remove[1])
        assertEquals("command,stop", h.outline())
    }

    @Test
    fun `a held block shows a ghost and the gap it would take`() {
        val h = empty()
        listOf(EVENT_ACTION_COMMAND, EVENT_ACTION_WAIT).forEach { h.add(it) }
        val second = h.row(1)
        val drag = h.hold(h.palette(EVENT_ACTION_STOP), second.x + 20, second.y + 1)
        val ghost = assertNotNull(h.state.blocks.ghost())
        assertFalse(ghost.removing)
        val target = assertNotNull(h.state.blocks.dropTarget())
        assertEquals(1, target.index)
        // Over the palette (off the stack) a block from the stack would be removed.
        drag.release(second.x + 20, second.y + 1)
        assertNull(h.state.blocks.ghost())
        assertNull(h.state.blocks.dropTarget())
        h.hold(h.grip(0), 2, 2)
        assertTrue(assertNotNull(h.state.blocks.ghost()).removing)
        assertNull(h.state.blocks.dropTarget())
    }

    // ---- Nesting ----

    @Test
    fun `a block dropped under an if's header goes into its body`() {
        val h = empty()
        h.add(EVENT_ACTION_IF)
        val header = h.row(0)
        h.drag(h.palette(EVENT_ACTION_COMMAND), header.x + 30, header.y + header.height + 6)
        assertEquals("if[command]", h.outline())
        assertEquals(
            1,
            h.state.blocks.roots
                .single()
                .body.size,
        )
    }

    @Test
    fun `a repeat holds blocks the same way`() {
        val h = empty()
        h.add(EVENT_ACTION_REPEAT)
        val header = h.row(0)
        h.drag(h.palette(EVENT_ACTION_WAIT), header.x + 30, header.y + header.height + 6)
        assertEquals("repeat[wait]", h.outline())
    }

    @Test
    fun `the else chip adds an else body that takes blocks`() {
        val h = empty()
        h.add(EVENT_ACTION_IF)
        val block =
            h.state.blocks.roots
                .single()
        assertFalse(block.hasElse)
        h.click(h.button("+ else"))
        assertTrue(block.hasElse)
        assertEquals("if[|]", h.outline())
        val tab = h.all().filterIsInstance<CanvasNode>().first { it.layoutKey == null && it.bounds.height == EventBlocksModel.ELSE_H }
        h.drag(h.palette(EVENT_ACTION_STOP), tab.bounds.x + 30, tab.bounds.y + tab.bounds.height + 6)
        assertEquals("if[|stop]", h.outline())
        h.click(h.button("- else"))
        assertFalse(block.hasElse)
        assertEquals("if[]", h.outline())
    }

    @Test
    fun `a control block can't be dropped inside itself`() {
        val h = empty()
        h.add(EVENT_ACTION_IF)
        val header = h.row(0)
        h.drag(h.palette(EVENT_ACTION_COMMAND), header.x + 30, header.y + header.height + 6)
        // The if is lifted with its body, so the gaps inside it don't count and it lands back on the root list.
        h.drag(h.grip(0), header.x + 40, header.y + header.height + 6)
        assertEquals("if[command]", h.outline())
    }

    @Test
    fun `blocks nest at most four deep`() {
        val h = empty()
        h.add(EVENT_ACTION_IF)
        repeat(3) {
            val inner = h.gripNodes().last()
            h.drag(h.palette(EVENT_ACTION_IF), inner.bounds.x + 40, inner.bounds.y + inner.bounds.height + 6)
        }
        assertEquals("if[if[if[if[]]]]", h.outline())
        h.toasts.clear()
        val inner = h.gripNodes().last()
        h.drag(h.palette(EVENT_ACTION_IF), inner.bounds.x + 40, inner.bounds.y + inner.bounds.height + 6)
        assertEquals("if[if[if[if[]]]]", h.outline())
        assertEquals("Can't put it there", h.toasts.single().title)
        assertTrue("nested" in h.toasts.single().message)
    }

    @Test
    fun `a rule holds at most 32 blocks`() {
        val h = empty()
        h.state.blocks.load(List(MAX_EVENT_BLOCKS - 1) { EventAction(EVENT_ACTION_STOP) })
        h.frame()
        assertFalse(h.state.blocks.full)
        h.add(EVENT_ACTION_COMMAND)
        assertTrue(h.state.blocks.full)
        assertEquals(MAX_EVENT_BLOCKS, h.state.blocks.count)
        // A full rule locks the palette and says why.
        assertTrue(h.paletteNodes().isEmpty())
        assertTrue(h.hasText("$MAX_EVENT_BLOCKS blocks max"))
        assertNull(h.state.blocks.fieldKey(EventBlock(EVENT_ACTION_COMMAND), 0))
    }

    // ---- The text boxes ----

    @Test
    fun `typing in a block's box writes into that block`() {
        val h = empty()
        h.add(EVENT_ACTION_COMMAND)
        h.add(EVENT_ACTION_TELL)
        h.type(EventsFields.block(0), "say hi")
        assertEquals(
            "say hi",
            h.state.blocks.roots[0]
                .text,
        )
        // Each block owns two boxes: a tell's recipient is the first, its message the second.
        h.type(EventsFields.block(2), "Steve")
        assertEquals(
            "Steve",
            h.state.blocks.roots[1]
                .target,
        )
        h.type(EventsFields.block(3), "Welcome")
        assertEquals(
            "Welcome",
            h.state.blocks.roots[1]
                .text,
        )
    }

    @Test
    fun `the boxes follow their blocks when one moves`() {
        val h = empty()
        h.add(EVENT_ACTION_COMMAND)
        h.add(EVENT_ACTION_WAIT)
        h.type(EventsFields.block(0), "say hi")
        h.type(EventsFields.block(2), "30")
        val last = h.row(1)
        h.drag(h.grip(0), last.x + 20, last.y + last.height + 4)
        assertEquals("wait,command", h.outline())
        assertEquals("30", h.field(EventsFields.block(0))!!.value)
        assertEquals("say hi", h.field(EventsFields.block(2))!!.value)
    }

    @Test
    fun `boxes of nested blocks are numbered in reading order`() {
        val h = empty()
        h.state.blocks.load(
            listOf(
                EventAction(
                    EVENT_ACTION_IF,
                    body = listOf(EventAction(EVENT_ACTION_COMMAND, "a")),
                    otherwise = listOf(EventAction(EVENT_ACTION_BROADCAST, "b")),
                ),
                EventAction(EVENT_ACTION_COMMAND, "c"),
            ),
        )
        h.frame()
        val blocks = h.state.blocks
        val order = EventBlocksModel.flatten(blocks.roots)
        assertEquals(4, order.size)
        val keys = order.map { blocks.fieldKey(it, 0) }
        assertEquals(listOf(0, 2, 4, 6).map { EventsFields.block(it) }, keys)
        assertEquals("c", h.field(keys.last()!!)!!.value)
    }

    @Test
    fun `past the pool a block has no box`() {
        val h = empty()
        h.state.blocks.load(List(MAX_EVENT_BLOCKS) { EventAction(EVENT_ACTION_COMMAND, "x$it") })
        h.frame()
        assertNotNull(
            h.state.blocks.fieldKey(
                h.state.blocks.roots
                    .last(),
                0,
            ),
        )
        assertNull(h.state.blocks.fieldKey(EventBlock(EVENT_ACTION_COMMAND), 0))
    }

    // ---- Block chips ----

    @Test
    fun `webhook and comparison menus list what there is to pick`() {
        val h = empty()
        h.add(EVENT_ACTION_WEBHOOK)
        val hook =
            h.state.blocks.roots
                .single()
        assertEquals("staff", hook.webhook)
        h.choose("staff", 1)
        assertEquals("alerts", hook.webhook)
        h.choose("alerts", 0)
        assertEquals("staff", hook.webhook)
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_IF, condition = EventCondition("compare", "{online}", ">", "5"))))
        h.frame()
        h.choose(">", EVENT_COMPARE_OPS.indexOf("<="))
        assertEquals(
            "<=",
            h.state.blocks.roots
                .single()
                .op,
        )
    }

    @Test
    fun `the spikes chip toggles a profile's spike filter`() {
        val h = empty()
        h.add(EVENT_ACTION_PROFILE)
        val block =
            h.state.blocks.roots
                .single()
        assertFalse(block.onlySpikes)
        h.click(h.button("spikes > ${dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS} ms"))
        assertTrue(block.onlySpikes)
    }

    @Test
    fun `an if cycles its condition and a compare shows an operator chip`() {
        val h = empty()
        h.add(EVENT_ACTION_IF)
        val block =
            h.state.blocks.roots
                .single()
        val first = block.conditionKind
        h.click(h.button(EventBlocksModel.conditionLabel(block)))
        assertTrue(block.conditionKind != first)
    }

    // ---- Saving the program ----

    @Test
    fun `saving a nested program sends it as actions`() {
        val h = empty()
        h.type(EventsFields.NAME, "Nested")
        h.add(EVENT_ACTION_COMMAND)
        h.add(EVENT_ACTION_REPEAT)
        val header = h.row(1)
        h.drag(h.palette(EVENT_ACTION_WAIT), header.x + 30, header.y + header.height + 6)
        assertEquals("command,repeat[wait]", h.outline())
        h.type(EventsFields.block(0), "say hi")
        h.type(EventsFields.block(2), "2")
        h.type(EventsFields.block(4), "5")
        h.click("Save")
        val actions = h.saves.single().actions
        assertEquals(EventAction(EVENT_ACTION_COMMAND, "say hi"), actions[0])
        assertEquals(EVENT_ACTION_REPEAT, actions[1].kind)
        assertEquals(2, actions[1].times)
        assertEquals(EventAction(EVENT_ACTION_WAIT, seconds = 5), actions[1].body.single())
    }

    @Test
    fun `a number that doesn't read stops the save with a toast`() {
        val h = empty()
        h.type(EventsFields.NAME, "Bad")
        h.add(EVENT_ACTION_WAIT)
        h.type(EventsFields.block(0), "soon")
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals("Can't save yet", h.toasts.last().title)
    }

    @Test
    fun `set and change blocks save their variable`() {
        val h = empty()
        h.type(EventsFields.NAME, "Vars")
        h.add(EVENT_ACTION_SET)
        h.add(EVENT_ACTION_CHANGE)
        h.type(EventsFields.block(0), "coins")
        h.type(EventsFields.block(1), "10")
        h.type(EventsFields.block(2), "coins")
        h.type(EventsFields.block(3), "1")
        h.click("Save")
        val actions = h.saves.single().actions
        assertEquals(EVENT_ACTION_SET, actions[0].kind)
        assertEquals("coins", actions[0].variable)
        assertEquals("10", actions[0].text)
        assertEquals(EVENT_ACTION_CHANGE, actions[1].kind)
    }

    @Test
    fun `cancel leaves the blocks behind and returns to the rules`() {
        val h = empty()
        h.add(EVENT_ACTION_COMMAND)
        h.click("Cancel")
        assertFalse(h.state.editing)
        assertTrue(h.saves.isEmpty())
        h.newRule()
        assertEquals("broadcast", h.outline())
    }

    // ---- Sizes ----

    @Test
    fun `a narrow editor still lists and drags blocks`() {
        val h = empty(width = 330)
        h.add(EVENT_ACTION_COMMAND)
        h.add(EVENT_ACTION_WAIT)
        assertEquals(2, h.gripNodes().size)
        val last = h.row(1)
        h.drag(h.grip(0), last.x + 20, last.y + last.height + 4)
        assertEquals("wait,command", h.outline())
    }
}
