package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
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
}
