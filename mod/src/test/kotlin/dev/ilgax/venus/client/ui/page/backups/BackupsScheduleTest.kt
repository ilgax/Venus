package dev.ilgax.venus.client.ui.page.backups

import dev.ilgax.venus.protocol.BackupStatusPacket
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventTrigger
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BackupsScheduleTest {
    private val zone = ZoneId.of("Europe/Istanbul")

    // Wednesday 16 December 2026, 14:05 on the server's clock.
    private val now = ZonedDateTime.of(2026, 12, 16, 14, 5, 0, 0, zone).toInstant().toEpochMilli()

    private fun rule(
        trigger: EventTrigger,
        action: String = EVENT_ACTION_BACKUP,
        enabled: Boolean = true,
    ) = EventRule("r", "Backup", enabled, trigger, listOf(EventAction(action)))

    private fun next(vararg rules: EventRule) = BackupsModel.nextBackup(rules.toList(), "14:05 Europe/Istanbul", now)

    @Test
    fun `a daily backup says today, tomorrow or the weekday`() {
        assertEquals("Next backup today at 22:00", next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "22:00"))))
        assertEquals(
            "Next backup tomorrow at 03:00",
            next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "03:00"))),
        )
        assertEquals(
            "Next backup Saturday at 03:00",
            next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "03:00", days = listOf("sat")))),
        )
    }

    @Test
    fun `the soonest of several daily rules wins`() {
        val late = rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "23:30"))
        val soon = rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "15:00"))
        assertEquals("Next backup today at 15:00", next(late, soon))
    }

    @Test
    fun `interval and cron rules say how they run`() {
        assertEquals("Backs up every 6 h", next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, intervalMinutes = 360))))
        assertEquals(
            "Backs up every 45 min",
            next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, intervalMinutes = 45))),
        )
        assertEquals("Backs up on a schedule", next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_CRON, cron = "0 4 * * *"))))
    }

    @Test
    fun `rules that are off or don't back up are left out`() {
        assertNull(next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "03:00"), enabled = false)))
        assertNull(next(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "03:00"), EVENT_ACTION_BROADCAST)))
        assertNull(next())
    }

    @Test
    fun `the space bar compares the backups with the free space`() {
        val packet = BackupStatusPacket("backup_status", "r", BACKUP_SETTINGS, emptyList(), emptyList(), freeBytes = 300, totalBytes = 100)
        assertEquals(0.25f, BackupsModel.spaceFraction(packet))
        assertNull(BackupsModel.spaceFraction(packet.copy(freeBytes = null)))
    }
}

private val BACKUP_SETTINGS =
    dev.ilgax.venus.protocol
        .BackupSettings()
