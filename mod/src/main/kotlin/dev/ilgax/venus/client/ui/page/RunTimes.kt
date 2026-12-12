package dev.ilgax.venus.client.ui.page

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Wording for the times and lengths the Events, Backups and Profiler pages show for a run. */
internal object RunTimes {
    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE_CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d HH:mm")

    /** 90 as "90s", 300 as "5 min", 7200 as "2 h". */
    fun formatSeconds(seconds: Int): String =
        when {
            seconds >= 3600 && seconds % 3600 == 0 -> "${seconds / 3600} h"
            seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} min"
            else -> "${seconds}s"
        }

    /** A run's time on this computer's clock, with the date when it wasn't today. */
    fun formatWhen(epochMillis: Long): String {
        val time = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return if (time.toLocalDate() == LocalDate.now()) time.format(CLOCK) else time.format(DATE_CLOCK)
    }
}
