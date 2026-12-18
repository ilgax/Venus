package dev.ilgax.venus.client.ui.page.activity

import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.ACTIVITY_ACCESS
import dev.ilgax.venus.protocol.ACTIVITY_CONSOLE
import dev.ilgax.venus.protocol.ACTIVITY_FILES
import dev.ilgax.venus.protocol.ACTIVITY_OTHER_CATEGORIES
import dev.ilgax.venus.protocol.ACTIVITY_PLAYERS
import dev.ilgax.venus.state.ActivityView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActivityModelTest {
    @Test
    fun `relative time counts up through the units`() {
        val now = 1_700_000_000_000L
        assertEquals("now", ActivityModel.relativeTime(now, now - 4_000))
        assertEquals("30s ago", ActivityModel.relativeTime(now, now - 30_000))
        assertEquals("2m ago", ActivityModel.relativeTime(now, now - 125_000))
        assertEquals("3h ago", ActivityModel.relativeTime(now, now - 3 * 3_600_000L))
        assertEquals("2d ago", ActivityModel.relativeTime(now, now - 2 * 86_400_000L - 5))
        assertEquals("now", ActivityModel.relativeTime(now, now + 60_000))
    }

    @Test
    fun `the filters send the matching categories and All sends none`() {
        assertEquals(listOf("All", "Console", "Files", "Players", "Addons", "Other"), ActivityModel.FILTER_LABELS)
        assertNull(ActivityModel.FILTERS[0].second)
        assertEquals("", ActivityModel.categories(0))
        assertEquals(ACTIVITY_CONSOLE, ActivityModel.categories(1))
        assertEquals(ACTIVITY_FILES, ActivityModel.categories(2))
        assertEquals(ACTIVITY_OTHER_CATEGORIES.joinToString(","), ActivityModel.categories(5))
    }

    @Test
    fun `categories have their colours`() {
        assertEquals(VenusTheme.ACCENT, ActivityModel.categoryColor(ACTIVITY_CONSOLE))
        assertEquals(VenusTheme.SUCCESS, ActivityModel.categoryColor(ACTIVITY_PLAYERS))
        assertEquals(VenusTheme.WARNING, ActivityModel.categoryColor(ACTIVITY_FILES))
        assertEquals(VenusTheme.DANGER, ActivityModel.categoryColor(ACTIVITY_ACCESS))
        assertEquals(VenusTheme.TEXT_MUTED, ActivityModel.categoryColor("backups"))
    }

    @Test
    fun `the empty list explains itself`() {
        val loaded = ActivityView(loaded = true)
        assertEquals("Asking the server...", ActivityModel.emptyText(ActivityView(), waitedOut = false, filtered = false))
        assertEquals("The server didn't answer; try Refresh", ActivityModel.emptyText(ActivityView(), waitedOut = true, filtered = false))
        assertEquals("Nothing has happened yet.", ActivityModel.emptyText(loaded, waitedOut = false, filtered = false))
        assertEquals("Nothing matches that.", ActivityModel.emptyText(loaded, waitedOut = false, filtered = true))
        assertEquals("Boom", ActivityModel.emptyText(ActivityView(error = "Boom"), waitedOut = true, filtered = true))
    }

    @Test
    fun `the tooltip has the date and the key when known`() {
        val plain = ActivityModel.tooltipLines(activityEntry(1))
        assertEquals(1, plain.size)
        assertTrue(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").matches(plain[0]))
        assertEquals("ab:cd", ActivityModel.tooltipLines(activityEntry(1, key = "ab:cd")).last())
    }

    @Test
    fun `layout decisions`() {
        assertTrue(ActivityModel.segmentsFit(200, 200))
        assertFalse(ActivityModel.segmentsFit(201, 200))
        assertEquals("Show: Files", ActivityModel.cycleLabel(2))
        assertTrue(ActivityModel.chipFits(102, 40, 54))
        assertFalse(ActivityModel.chipFits(101, 40, 54))
        // Three rows from the end counts as the end.
        assertTrue(ActivityModel.nearEnd(position = 310, viewportHeight = 100, contentHeight = 500))
        assertFalse(ActivityModel.nearEnd(position = 300, viewportHeight = 100, contentHeight = 500))
    }
}
