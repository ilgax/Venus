package dev.ilgax.venus.client.ui.page.activity

import dev.ilgax.venus.protocol.ActivityEntry
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class ActivityDaysTest {
    private val zone = ZoneId.of("UTC")

    private fun at(
        day: Int,
        hour: Int,
    ) = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun entry(
        id: Long,
        time: Long,
    ) = ActivityEntry(id, time, "Admin", category = "console", summary = "ran `list`")

    @Test
    fun `entries are grouped under their day, newest first`() {
        val entries = listOf(entry(4, at(20, 18)), entry(3, at(20, 9)), entry(2, at(19, 23)), entry(1, at(14, 12)))
        val rows = ActivityModel.rows(entries, at(20, 20), zone)
        assertEquals(
            listOf(
                ActivityRow.Day("Today"),
                ActivityRow.Entry(entries[0]),
                ActivityRow.Entry(entries[1]),
                ActivityRow.Day("Yesterday"),
                ActivityRow.Entry(entries[2]),
                ActivityRow.Day("Monday 14 December"),
                ActivityRow.Entry(entries[3]),
            ),
            rows,
        )
    }

    @Test
    fun `a day in another year names the year`() {
        assertEquals("Friday 31 December 2027", ActivityModel.dayLabel(LocalDate.of(2027, 12, 31), LocalDate.of(2028, 1, 5)))
    }
}
