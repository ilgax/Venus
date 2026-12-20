package dev.ilgax.venus.client.ui.page.activity

import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.ACTIVITY_ACCESS
import dev.ilgax.venus.protocol.ACTIVITY_ADDONS
import dev.ilgax.venus.protocol.ACTIVITY_CONSOLE
import dev.ilgax.venus.protocol.ACTIVITY_FILES
import dev.ilgax.venus.protocol.ACTIVITY_OTHER_CATEGORIES
import dev.ilgax.venus.protocol.ACTIVITY_PLAYERS
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.state.ActivityView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A row of the Activity list: a day heading or an entry. */
sealed interface ActivityRow {
    data class Day(
        val label: String,
    ) : ActivityRow

    data class Entry(
        val entry: ActivityEntry,
    ) : ActivityRow
}

/**
 * The Activity page's decisions that need no screen: the category filters, wording, colours and
 * when to ask the server again. Both the classic and the Compose Activity page use it, so they stay
 * in step.
 */
object ActivityModel {
    val ROW_HEIGHT: Int get() = 32 + VenusDimensions.GROW
    const val HEADER_H = 20
    const val REFRESH_W = 60
    const val MENU_W = 160
    const val HEAD_SIZE = 16
    const val CHIP_H = 12
    const val DEBOUNCE_MS = 350L
    const val LOAD_TIMEOUT_MS = 6_000L
    const val LOAD_AHEAD = 3
    const val SEARCH_PLACEHOLDER = "Search activity"

    /** What the filter shows, with the category list sent to the server (null for everything). */
    val FILTERS: List<Pair<String, String?>> =
        listOf(
            "All" to null,
            "Console" to ACTIVITY_CONSOLE,
            "Files" to ACTIVITY_FILES,
            "Players" to ACTIVITY_PLAYERS,
            "Addons" to ACTIVITY_ADDONS,
            "Other" to ACTIVITY_OTHER_CATEGORIES.joinToString(","),
        )

    /** The labels of [FILTERS], in order. */
    val FILTER_LABELS: List<String> = FILTERS.map { it.first }

    private val FULL_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
    private val DAY_WITH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)

    /**
     * The log as rows: each entry, with a day heading ("Today", "Yesterday", "Monday 14 December") before
     * the first entry of each day. [now] is epoch milliseconds.
     */
    fun rows(
        entries: List<ActivityEntry>,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ActivityRow> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val out = ArrayList<ActivityRow>(entries.size + DAYS_GUESS)
        var last: LocalDate? = null
        for (entry in entries) {
            val day = Instant.ofEpochMilli(entry.time).atZone(zone).toLocalDate()
            if (day != last) {
                out += ActivityRow.Day(dayLabel(day, today))
                last = day
            }
            out += ActivityRow.Entry(entry)
        }
        return out
    }

    fun dayLabel(
        day: LocalDate,
        today: LocalDate,
    ): String =
        when {
            day == today -> "Today"
            day == today.minusDays(1) -> "Yesterday"
            day.year == today.year -> DAY.format(day)
            else -> DAY_WITH_YEAR.format(day)
        }

    private const val DAYS_GUESS = 8

    /** The category list the server is asked for under filter [index]; empty for everything. */
    fun categories(index: Int): String = FILTERS[index].second.orEmpty()

    fun categoryColor(category: String): Int =
        when (category) {
            ACTIVITY_CONSOLE -> VenusTheme.ACCENT
            ACTIVITY_PLAYERS -> VenusTheme.SUCCESS
            ACTIVITY_FILES -> VenusTheme.WARNING
            ACTIVITY_ACCESS -> VenusTheme.DANGER
            else -> VenusTheme.TEXT_MUTED
        }

    /** "now", "5m ago", "3h ago", "2d ago". */
    fun relativeTime(
        now: Long,
        then: Long,
    ): String {
        val seconds = (now - then) / 1000
        return when {
            seconds < 10 -> "now"
            seconds < 60 -> "${seconds}s ago"
            seconds < 3600 -> "${seconds / 60}m ago"
            seconds < 86_400 -> "${seconds / 3600}h ago"
            else -> "${seconds / 86_400}d ago"
        }
    }

    /** The tooltip over an entry: its date and time, then the fingerprint of the key it signed in with, when known. */
    fun tooltipLines(entry: ActivityEntry): List<String> =
        listOfNotNull(FULL_DATE.format(Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault())), entry.key)

    /** What the list says while it has nothing to show. [filtered] is whether the shown list was asked with a search or a category. */
    fun emptyText(
        view: ActivityView,
        waitedOut: Boolean,
        filtered: Boolean,
    ): String =
        when {
            view.error != null -> view.error
            !view.loaded && waitedOut -> "The server didn't answer; try Refresh"
            !view.loaded -> "Asking the server..."
            filtered -> "Nothing matches that."
            else -> "Nothing has happened yet."
        }

    /** Whether the filter fits as segments in [innerWidth] ([segmentsWidth] wide); otherwise it is a dropdown. */
    fun segmentsFit(
        segmentsWidth: Int,
        innerWidth: Int,
    ): Boolean = segmentsWidth <= innerWidth

    /** What the filter's dropdown says when the segments do not fit. */
    fun menuLabel(filter: Int): String = "Show: ${FILTER_LABELS[filter]}"

    /** Whether the category chip fits beside the actor on a row: [room] is what the actor and chip share. */
    fun chipFits(
        room: Int,
        actorWidth: Int,
        chipWidth: Int,
    ): Boolean = room >= actorWidth + CHIP_GAP + chipWidth

    const val CHIP_GAP = Space.SM

    /** Whether the list has been scrolled close enough to its end to ask for older entries. */
    fun nearEnd(
        position: Int,
        viewportHeight: Int,
        contentHeight: Int,
    ): Boolean = position + viewportHeight >= contentHeight - LOAD_AHEAD * ROW_HEIGHT
}
