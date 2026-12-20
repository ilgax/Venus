package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventTrigger
import kotlin.test.Test
import kotlin.test.assertEquals

class EventsDryRunTest {
    @Test
    fun `the sentence says when and what`() {
        val daily = EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "03:00")
        assertEquals("Every day at 03:00: backup", EventsModel.sentence(daily, listOf(EventAction(EVENT_ACTION_BACKUP))))
        assertEquals("When a player joins: nothing yet", EventsModel.sentence(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN), emptyList()))
    }

    @Test
    fun `the test lists each step with sample values and nests blocks`() {
        val actions =
            listOf(
                EventAction(EVENT_ACTION_BROADCAST, text = "Welcome {player} to {rule}"),
                EventAction(
                    EVENT_ACTION_IF,
                    condition = EventCondition(EVENT_CONDITION_OP, left = "{player}"),
                    body = listOf(EventAction(EVENT_ACTION_COMMAND, text = "/op {player}")),
                    otherwise = listOf(EventAction(EVENT_ACTION_WAIT, seconds = 5)),
                ),
                EventAction(EVENT_ACTION_REPEAT, times = 2, body = listOf(EventAction(EVENT_ACTION_BACKUP))),
            )
        assertEquals(
            listOf(
                "Say to everyone: Welcome Steve to Greeter",
                "If Steve is an operator:",
                "    Run /op Steve",
                "Otherwise:",
                "    Wait ${EventsModel.formatSeconds(5)}",
                "Do this 2 times:",
                "    Make a backup",
            ),
            EventsModel.dryRun(actions, "Greeter"),
        )
    }
}
