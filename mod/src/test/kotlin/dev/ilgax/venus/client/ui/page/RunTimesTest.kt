package dev.ilgax.venus.client.ui.page

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RunTimesTest {
    @Test
    fun `seconds read as the biggest whole unit`() {
        assertEquals("45s", RunTimes.formatSeconds(45))
        assertEquals("90s", RunTimes.formatSeconds(90))
        assertEquals("5 min", RunTimes.formatSeconds(300))
        assertEquals("1 h", RunTimes.formatSeconds(3600))
        assertEquals("61 min", RunTimes.formatSeconds(3660))
        assertEquals("2 h", RunTimes.formatSeconds(7200))
    }

    @Test
    fun `a run from today shows only the time and an older one shows the date`() {
        val now = System.currentTimeMillis()
        // HH:mm, unless the test runs across midnight.
        assertEquals(5, RunTimes.formatWhen(now).length)
        // MMM d HH:mm
        assertTrue(RunTimes.formatWhen(now - 3L * 365 * 24 * 3600 * 1000).length > 5)
    }
}
