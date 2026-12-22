package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventTrigger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventsDiscardTest {
    private val made = mutableListOf<EventsHarness>()

    @AfterTest
    fun tearDown() = made.forEach(EventsHarness::dispose)

    private val rule =
        eventRule(
            "nightly",
            "Nightly",
            actions = listOf(EventAction(EVENT_ACTION_BROADCAST, "Hi"), EventAction(EVENT_ACTION_WAIT, seconds = 5)),
            cooldown = 60,
        )
    private val command = eventRule("cmd", "Cmd", trigger = EventTrigger(EVENT_TRIGGER_COMMAND, text = "hi"))
    private val zone = eventRule("area", "Area", trigger = EventTrigger(EVENT_TRIGGER_AREA_ENTER))
    private val own = EventBlockDef("b1", "Greet", listOf("who"), listOf(EventAction(EVENT_ACTION_BROADCAST, "Hi {who}")))

    /** A page with its form open, whose confirms are held back. */
    private fun editing(open: EventsPageState.() -> Unit = { openEditor(rule) }): EventsHarness {
        val h = EventsHarness().also { made += it }
        h.extras(own)
        h.confirmHook = { }
        h.state.open()
        h.frame()
        return h
    }

    private fun EventsHarness.assertAsks(change: EventsPageState.() -> Unit) {
        state.change()
        frame()
        val asked = confirms.size
        state.requestCloseEditor()
        assertEquals(asked + 1, confirms.size, "asked")
        assertTrue(state.editing)
    }

    private fun EventsHarness.assertSilent(change: EventsPageState.() -> Unit = {}) {
        state.change()
        frame()
        state.requestCloseEditor()
        assertTrue(confirms.isEmpty(), "$confirms")
        assertFalse(state.editing)
    }

    private fun EventsPageState.retype(
        slot: Int,
        value: String,
    ) = blocks.typed(blocks.roots[slot], 0, value)

    @Test
    fun `a form left as it was opened closes at once`() {
        editing().assertSilent()
        editing { openEditor(null) }.assertSilent()
        editing { openBlockEditor(own) }.assertSilent()
        editing { openBlockEditor(null) }.assertSilent()
        editing { openEditor(command) }.assertSilent()
        editing { openEditor(zone) }.assertSilent()
    }

    @Test
    fun `the question names what would be lost`() {
        val h = editing()
        h.assertAsks { updateName("Weekly") }
        assertEquals(
            Confirmation("Discard changes to Weekly?", "Your changes to Weekly aren't saved. Closing drops them.", ModalKind.DANGER),
            h.confirms.last(),
        )
        h.assertAsks { updateName("") }
        assertEquals("Discard changes to this rule?", h.confirms.last().title)

        val block = editing { openBlockEditor(null) }
        block.assertAsks { addInput() }
        assertEquals("Discard changes to this block?", block.confirms.last().title)
    }

    @Test
    fun `each part of a rule counts as a change`() {
        editing().assertAsks { updateCooldown("61") }
        editing().assertAsks { pickTrigger(EVENT_TRIGGER_PLAYER_JOIN) }
        editing().assertAsks { pickSchedule(EVENT_SCHEDULE_INTERVAL) }
        editing().assertAsks { updateTrigger("05:00") }
        editing().assertAsks { toggleDay("mon") }
        editing().assertAsks { retype(0, "Bye") }
        editing().assertAsks { blocks.remove(blocks.roots, blocks.roots[0]) }
        editing { openEditor(command) }.assertAsks { toggleOpsOnly() }
        editing { openEditor(zone) }.assertAsks { updateArea(area.copy(world = "overworld")) }
    }

    @Test
    fun `an own block's name, inputs and blocks count as changes`() {
        editing { openBlockEditor(own) }.assertAsks { updateName("Wave") }
        editing { openBlockEditor(own) }.assertAsks { updateInput(0, "whom") }
        editing { openBlockEditor(own) }.assertAsks { addInput() }
        editing { openBlockEditor(own) }.assertAsks { removeInput(0) }
        editing { openBlockEditor(own) }.assertAsks { retype(0, "Yo") }
    }

    @Test
    fun `typing something back or undoing it is no change`() {
        editing().assertSilent {
            updateName("x")
            updateName("Nightly")
            updateCooldown("6")
            updateCooldown("60")
            updateTrigger("05:00")
            updateTrigger("04:00")
            toggleDay("mon")
            toggleDay("mon")
            retype(0, "Bye")
            retype(0, "Hi")
        }
        editing().assertSilent {
            retype(0, "Bye")
            blocks.remove(blocks.roots, blocks.roots[1])
            blocks.undo()
            blocks.undo()
        }
    }

    @Test
    fun `folding, searching, another trigger and back and a test are no change`() {
        val h = editing()
        h.assertSilent {
            blocks.toggleCollapsed(blocks.roots[0])
            blocks.search = "wait"
            pickTrigger(EVENT_TRIGGER_COMMAND)
            updateTrigger("other")
            toggleOpsOnly()
            pickTrigger(EVENT_TRIGGER_SCHEDULE)
            pickSchedule(EVENT_SCHEDULE_INTERVAL)
            updateTrigger("7")
            pickSchedule(EVENT_SCHEDULE_DAILY)
            test()
        }
    }

    @Test
    fun `unfinished blocks are compared without complaint`() {
        val h = editing()
        h.assertAsks { retype(1, "soon") }
        assertTrue(h.toasts.isEmpty(), "${h.toasts}")

        // A rule that already reads wrong when it is opened.
        editing {
            openEditor(rule.copy(actions = listOf(EventAction(EVENT_ACTION_WAIT))))
        }.assertSilent()
    }

    @Test
    fun `a reload from the server while the form is open changes nothing`() {
        val h = editing()
        h.state.refresh()
        h.answerRules(listOf(rule.copy(name = "Renamed elsewhere")))
        h.assertSilent()
    }

    @Test
    fun `holding the question keeps the draft, and Cancel, Back and Esc all ask`() {
        val h = editing()
        h.state.updateName("Weekly")
        h.frame()
        h.click("Cancel")
        h.click("Back")
        assertTrue(h.state.back())
        assertEquals(3, h.confirms.size)
        assertTrue(h.state.editing)
        assertEquals("Weekly", h.state.name)

        h.confirmHook = null
        assertTrue(h.state.back())
        assertFalse(h.state.editing)
        assertFalse(h.state.back())
    }

    @Test
    fun `saving and deleting close without asking`() {
        val h = editing()
        h.state.updateName("Weekly")
        h.state.save()
        h.answer("save")
        assertFalse(h.state.editing)
        assertTrue(h.confirms.isEmpty())

        h.state.openEditor(rule)
        h.state.updateName("Weekly")
        h.confirmHook = null
        h.state.delete()
        h.answer("delete")
        assertFalse(h.state.editing)
        assertEquals(listOf("Delete Weekly?"), h.confirms.map { it.title })
    }

    @Test
    fun `an answer to a save does not close a form opened after it`() {
        val h = editing()
        h.state.save()
        h.state.requestCloseEditor()
        h.state.openEditor(command)
        h.state.updateName("Draft")
        h.answer("save")
        assertTrue(h.state.editing)
        assertEquals("Draft", h.state.name)
    }
}
