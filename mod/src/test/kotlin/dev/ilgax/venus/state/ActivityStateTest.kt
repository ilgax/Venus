package dev.ilgax.venus.state

import dev.ilgax.venus.client.ui.page.ActivityPage
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.protocol.ActivityListPacket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActivityStateTest {
    @AfterTest
    fun reset() = ActivityState.reset()

    private fun entry(id: Long) = ActivityEntry(id, 1_000L * id, "Admin", null, null, "console", "ran `say $id`")

    private fun list(
        requestId: String,
        vararg ids: Long,
        next: Long? = null,
    ) = ActivityListPacket("activity_list", requestId, ids.map(::entry), next)

    @Test
    fun `a fresh request replaces and a paging request appends without repeats`() {
        ActivityState.begin("a", append = false)
        ActivityState.update(list("a", 5, 4, next = 4))
        assertEquals(listOf(5L, 4L), ActivityState.view.entries.map { it.id })
        assertEquals(4L, ActivityState.view.nextBeforeId)

        ActivityState.begin("b", append = true)
        ActivityState.update(list("b", 4, 3, 2))
        assertEquals(listOf(5L, 4L, 3L, 2L), ActivityState.view.entries.map { it.id })
        assertNull(ActivityState.view.nextBeforeId)

        ActivityState.begin("c", append = false)
        ActivityState.update(list("c", 9))
        assertEquals(listOf(9L), ActivityState.view.entries.map { it.id })
    }

    @Test
    fun `answers to an older request and errors for other requests are ignored`() {
        ActivityState.begin("a", append = false)
        ActivityState.begin("b", append = false)
        ActivityState.update(list("a", 1))
        assertTrue(ActivityState.view.entries.isEmpty())
        ActivityState.updateError("a", "late")
        assertNull(ActivityState.view.error)
        ActivityState.updateError("b", "nope")
        assertEquals("nope", ActivityState.view.error)
        assertEquals(false, ActivityState.view.loading)
    }

    @Test
    fun `times read as relative ages`() {
        val now = 10_000_000_000L
        assertEquals("now", ActivityPage.relativeTime(now, now - 4_000))
        assertEquals("2m ago", ActivityPage.relativeTime(now, now - 125_000))
        assertEquals("3h ago", ActivityPage.relativeTime(now, now - 3 * 3_600_000L))
        assertEquals("2d ago", ActivityPage.relativeTime(now, now - 2 * 86_400_000L - 5))
        assertEquals("now", ActivityPage.relativeTime(now, now + 60_000))
    }
}
