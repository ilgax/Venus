package dev.ilgax.venus.state

import dev.ilgax.venus.client.ui.page.EventsPage
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.EventTrigger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventStateTest {
    @AfterTest
    fun reset() = EventState.reset()

    private fun rule(id: String) =
        EventRule(id, "Rule $id", true, EventTrigger("player_join"), listOf(EventAction(EVENT_ACTION_COMMAND, "say hi")))

    @Test
    fun `rule pages are collected until the last one`() {
        EventState.beginRules("r1")
        val next =
            EventState.updateRules(
                EventRulesPacket(
                    "event_rules",
                    "r1",
                    0,
                    3,
                    listOf(rule("a"), rule("b")),
                    2,
                    problems =
                        mapOf(
                            "a" to "x",
                        ),
                ),
            )
        assertEquals(2, next)
        assertTrue(EventState.rules.rules.isEmpty())
        assertNull(EventState.updateRules(EventRulesPacket("event_rules", "r1", 2, 3, listOf(rule("c")), webhooks = listOf("staff"))))
        assertEquals(listOf("a", "b", "c"), EventState.rules.rules.map { it.id })
        assertEquals(mapOf("a" to "x"), EventState.rules.problems)
        assertEquals(listOf("staff"), EventState.rules.webhooks)
        assertTrue(EventState.rules.loaded)
    }

    @Test
    fun `stale answers and errors go where they belong`() {
        EventState.beginRules("r1")
        EventState.beginRules("r2")
        assertNull(EventState.updateRules(EventRulesPacket("event_rules", "r1", 0, 1, listOf(rule("a")))))
        assertTrue(EventState.rules.rules.isEmpty())
        EventState.beginHistory("h1")
        EventState.updateError("h1", "nope")
        assertEquals("nope", EventState.history.error)
        EventState.updateHistory(EventHistoryPacket("event_history", "h1", emptyList()))
        assertTrue(EventState.history.loaded)
        EventState.updateError("save-1", "bad")
        assertEquals("bad", EventState.result?.message)
    }

    @Test
    fun `summaries read like the editor`() {
        assertEquals(
            "Mon, Fri at 04:00",
            EventsPage.triggerSummary(
                EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00", days = listOf("mon", "fri")),
            ),
        )
        assertEquals(
            "Every 2 h",
            EventsPage.triggerSummary(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, intervalMinutes = 120)),
        )
        assertEquals("When TPS < 15", EventsPage.triggerSummary(EventTrigger(EVENT_TRIGGER_TPS_BELOW, threshold = 15.0)))
        assertEquals(
            "/stop, wait 5 min",
            EventsPage.actionsSummary(listOf(EventAction(EVENT_ACTION_COMMAND, "/stop"), EventAction(EVENT_ACTION_WAIT, seconds = 300))),
        )
        assertEquals("b", EventsPage.cycle(listOf("a", "b", "c"), "a", 1))
        assertEquals("c", EventsPage.cycle(listOf("a", "b", "c"), "a", -1))
    }
}
