package dev.ilgax.venus.client.ui.page.activity

import dev.ilgax.venus.state.ActivityView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActivityPageTest {
    private val made = mutableListOf<ActivityHarness>()

    private fun harness(
        width: Int = 560,
        height: Int = 340,
        active: Boolean = true,
        view: ActivityView = ActivityView(),
    ) = ActivityHarness(width, height, active, view).also { made += it }

    @AfterTest
    fun tearDown() = made.forEach(ActivityHarness::dispose)

    private fun entries(count: Int) = (count downTo 1).map { activityEntry(it.toLong(), actor = "Player$it", summary = "did thing $it") }

    // ---- Requests and states ----

    @Test
    fun `an active session asks for the newest entries once`() {
        val h = harness()
        assertEquals(listOf(ActivityCall(null, "", "")), h.calls)
        h.advance(60_000)
        assertEquals(1, h.calls.size)
        h.state.onEnter()
        assertEquals(2, h.calls.size)
    }

    @Test
    fun `without a session nothing is requested and it asks to authenticate`() {
        val h = harness(active = false)
        assertEquals(ActivityScreen.INACTIVE, h.state.screen)
        assertTrue(h.calls.isEmpty())
        assertEquals(emptyList<String>(), h.draw().empties)
        assertFalse(h.hasButton("Refresh"))
        assertFalse(h.hasSearchBox())
    }

    @Test
    fun `losing the session asks again when it returns`() {
        val h = harness()
        h.session.active = false
        h.frame()
        assertEquals(ActivityScreen.INACTIVE, h.state.screen)
        h.session.active = true
        h.frame()
        assertEquals(2, h.calls.size)
        assertTrue(h.hasSearchBox())
    }

    @Test
    fun `a server without activity says so and asks nothing`() {
        val h = harness()
        h.session.supported = false
        h.frame()
        assertEquals(ActivityScreen.UNSUPPORTED, h.state.screen)
        assertEquals(listOf("This server's Venus doesn't have Activity"), h.draw().empties)
        assertFalse(h.hasSearchBox())
        h.advance(60_000)
        assertEquals(1, h.calls.size)
    }

    @Test
    fun `the list says why it is empty`() {
        val h = harness()
        assertEquals(emptyList<String>(), h.draw().empties, "the first page loads behind a skeleton")
        h.advance(6_500)
        assertEquals(listOf("The server didn't answer; try Refresh"), h.draw().empties)
        h.answer(emptyList())
        assertEquals(listOf("Nothing has happened yet."), h.draw().empties)
        h.pickFilter(1)
        h.answer(emptyList())
        assertEquals(listOf("Nothing matches that."), h.draw().empties)
        h.answer(emptyList(), error = "Server said no")
        assertEquals(listOf("Server said no"), h.draw().empties)
    }

    // ---- Rows ----

    @Test
    fun `rows show the actor, category, age and summary`() {
        val h = harness()
        h.answer(
            listOf(
                activityEntry(2, "Steve", "players", "banned Alex", time = h.now - 5 * 60_000),
                activityEntry(1, "console", "files", "edited server.properties", time = h.now - 3 * 3_600_000L),
            ),
        )
        assertEquals(2, h.rows().size)
        assertEquals(listOf("Steve | 5m ago | banned Alex", "console | 3h ago | edited server.properties"), h.rowTexts())
        assertEquals(listOf("players", "files"), h.rowChips())
        assertTrue(h.draw().empties.isEmpty())
    }

    @Test
    fun `a narrow row drops the chip to keep the actor`() {
        val h = harness(width = 120)
        h.answer(listOf(activityEntry(1, "SomeLongPlayerName", "players", "did it")))
        assertTrue(h.rowChips().isEmpty())
        assertTrue(h.rowTexts().single().startsWith("SomeLongPlayerName"))
    }

    @Test
    fun `ages keep counting up while nothing else changes`() {
        val h = harness()
        h.answer(listOf(activityEntry(1, time = h.now)))
        assertTrue(h.rowTexts().single().contains("now"))
        h.advance(125_000)
        assertTrue(h.rowTexts().single().contains("2m ago"))
    }

    @Test
    fun `only the rows in view are composed`() {
        val h = harness()
        h.answer(entries(500), next = 1)
        assertTrue(h.rows().size < 40, "${h.rows().size} rows composed")
        assertTrue(h.rowTexts().first().contains("Player500"))
    }

    @Test
    fun `the player head setting reaches the rows`() {
        val h = harness()
        assertTrue(h.state.showHeads)
        h.heads = false
        h.frame()
        assertFalse(h.state.showHeads)
    }

    @Test
    fun `hovering a row shows its full date and key in a tooltip`() {
        val h = harness()
        h.answer(listOf(activityEntry(1, "Steve", key = "ab:cd:ef"), activityEntry(2, "Alex")))
        assertTrue(h.draw().tooltips.isEmpty())
        h.hover(0)
        val tips = h.draw().tooltips
        assertEquals(1, tips.size)
        assertEquals(2, tips[0].size)
        assertEquals("ab:cd:ef", tips[0][1])
        // Once drawn it is gone until a row is drawn hovered again.
        h.host.input.mouseMoved(-5, -5, inside = false)
        h.frame()
        assertTrue(h.draw().tooltips.isEmpty())
    }

    // ---- Search ----

    @Test
    fun `typing in the search asks again once typing pauses`() {
        val h = harness()
        h.state.updateQuery("  steve ")
        h.advance(200)
        assertEquals(1, h.calls.size)
        h.state.updateQuery("  steve a ")
        h.advance(200)
        assertEquals(1, h.calls.size)
        h.advance(200)
        assertEquals(ActivityCall(null, "steve a", ""), h.calls.last())
        assertEquals(2, h.calls.size)
        h.advance(5_000)
        assertEquals(2, h.calls.size)
    }

    @Test
    fun `a fresh request scrolls the log back to the top`() {
        val h = harness()
        h.answer(entries(100), next = 1)
        h.state.list.scrollTo(400)
        h.frame()
        assertEquals(400, h.state.list.position)
        h.click("Refresh")
        assertEquals(0, h.state.list.position)
    }

    // ---- Filter ----

    @Test
    fun `the filter segments send their categories and a fresh request`() {
        val h = harness()
        assertTrue(h.hasFilterSegments())
        h.pickFilter(1)
        assertEquals(ActivityCall(null, "", "console"), h.calls.last())
        h.pickFilter(5)
        assertEquals(ActivityModel.categories(5), h.calls.last().categories)
        h.pickFilter(0)
        assertEquals(ActivityCall(null, "", ""), h.calls.last())
        val count = h.calls.size
        h.pickFilter(0)
        assertEquals(count, h.calls.size, "the filter already shown is not asked again")
    }

    @Test
    fun `a narrow page steps through the filters with one button`() {
        val h = harness(width = 150)
        assertFalse(h.hasFilterSegments())
        assertTrue(h.hasButton("Show: All"))
        h.click("Show: All")
        assertEquals(1, h.state.filter)
        assertEquals("console", h.calls.last().categories)
        assertTrue(h.hasButton("Show: Console"))
        repeat(ActivityModel.FILTERS.size - 1) { h.click(h.button("Show: ${ActivityModel.FILTER_LABELS[h.state.filter]}")) }
        assertEquals(0, h.state.filter, "after the last it wraps to All")
    }

    @Test
    fun `Refresh asks again with the search and filter as they are`() {
        val h = harness()
        h.pickFilter(3)
        h.state.updateQuery("alex")
        h.advance(400)
        val before = h.calls.size
        h.click("Refresh")
        assertEquals(before + 1, h.calls.size)
        assertEquals(ActivityCall(null, "alex", "players"), h.calls.last())
    }

    // ---- Paging ----

    @Test
    fun `scrolling to the end asks for older entries once`() {
        val h = harness()
        h.answer(entries(50), next = 1)
        assertEquals(1, h.calls.size, "near the top nothing older is asked for")
        h.state.list.scrollTo(Int.MAX_VALUE)
        h.frame()
        assertEquals(ActivityCall(1L, "", ""), h.calls.last())
        assertEquals(2, h.calls.size)
        h.frame()
        h.advance(1_000)
        assertEquals(2, h.calls.size, "the same page is not asked for twice")
    }

    @Test
    fun `older entries are asked for with the search and filter the list was asked with`() {
        val h = harness()
        h.pickFilter(2)
        h.answer(entries(50), next = 7)
        h.state.list.scrollTo(Int.MAX_VALUE)
        h.frame()
        assertEquals(ActivityCall(7L, "", "files"), h.calls.last())
    }

    @Test
    fun `nothing older is asked for while loading or at the end of the log`() {
        val h = harness()
        h.answer(entries(50), next = 1, loading = true)
        h.state.list.scrollTo(Int.MAX_VALUE)
        h.frame()
        assertEquals(1, h.calls.size)
        h.answer(entries(50), next = null)
        h.frame()
        assertEquals(1, h.calls.size)
    }

    @Test
    fun `snapshot reflects the page`() {
        val h = harness()
        h.pickFilter(4)
        h.answer(entries(3))
        val snap = h.state.snapshot()
        assertEquals(ActivityUiSnapshot(ActivityScreen.READY, "", 4, 3), snap)
    }
}
