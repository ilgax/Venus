package dev.ilgax.venus.client.ui.page

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerTimesTest {
    @Test
    fun `times read naturally`() {
        val now = 10_000_000_000L
        assertEquals("Just now", PlayerTimes.ago(now, now - 5_000))
        assertEquals("1 minute ago", PlayerTimes.ago(now, now - 61_000))
        assertEquals("3 days ago", PlayerTimes.ago(now, now - 3 * 86_400_000L))
        assertEquals("2 months ago", PlayerTimes.ago(now, now - 65 * 86_400_000L))
        assertEquals("in 2 hours", PlayerTimes.until(now, now + 2 * 3_600_000L + 1000))
        assertEquals("Expired", PlayerTimes.until(now, now - 1))
        assertEquals("12h 40m", PlayerTimes.duration(12 * 3600L + 40 * 60))
        assertEquals("3d 4h", PlayerTimes.duration(3 * 86_400L + 4 * 3600))
        assertEquals("<1m", PlayerTimes.duration(20))
    }
}
