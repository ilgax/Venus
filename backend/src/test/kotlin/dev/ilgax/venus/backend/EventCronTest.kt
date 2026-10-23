package dev.ilgax.venus.backend

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventCronTest {
    // 2026-10-23 is a Friday.
    private fun at(
        day: Int,
        hour: Int,
        minute: Int,
        month: Int = 10,
    ) = LocalDateTime.of(2026, month, day, hour, minute)

    @Test
    fun `fixed time matches only that minute`() {
        val cron = EventCron.parse("0 4 * * *")
        assertTrue(cron.matches(at(23, 4, 0)))
        assertFalse(cron.matches(at(23, 4, 1)))
        assertFalse(cron.matches(at(23, 5, 0)))
    }

    @Test
    fun `steps ranges and lists`() {
        val cron = EventCron.parse("*/15 9-17/4 * * 1,3,5")
        assertTrue(cron.matches(at(23, 13, 45)))
        assertTrue(cron.matches(at(23, 9, 0)))
        assertFalse(cron.matches(at(23, 10, 0)))
        assertFalse(cron.matches(at(23, 13, 10)))
        // Saturday.
        assertFalse(cron.matches(at(24, 13, 45)))
    }

    @Test
    fun `day names and sunday as 7`() {
        assertTrue(EventCron.parse("30 12 * * fri").matches(at(23, 12, 30)))
        assertTrue(EventCron.parse("30 12 * * 7").matches(at(25, 12, 30)))
        assertTrue(EventCron.parse("30 12 * * sun").matches(at(25, 12, 30)))
        assertTrue(EventCron.parse("0 0 1 jan *").matches(at(1, 0, 0, month = 1)))
    }

    @Test
    fun `restricted day of month and weekday match either`() {
        val cron = EventCron.parse("0 0 1 * mon")
        assertTrue(cron.matches(at(1, 0, 0)))
        assertTrue(cron.matches(at(26, 0, 0)))
        assertFalse(cron.matches(at(23, 0, 0)))
    }

    @Test
    fun `invalid lines are refused with a message`() {
        listOf("", "* * * *", "60 * * * *", "* 24 * * *", "5-1 * * * *", "*/0 * * * *", "a * * * *", "1,,2 * * * *").forEach {
            assertFailsWith<IllegalArgumentException>(it) { EventCron.parse(it) }
        }
    }
}
