package dev.ilgax.venus.client.ui.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NavigationGroupsTest {
    private data class Page(
        val id: String,
        val order: Int,
    )

    @Test
    fun `pages sort by group and keep their order inside it`() {
        val pages =
            listOf(
                Page("dashboard", 0),
                Page("players", 1),
                Page("files", 2),
                Page("console", 4),
                Page("activity", 7),
                Page("access", 9),
                Page("settings", 11),
                Page("my_custom", 3),
            )
        val ids = NavigationGroups.arrange(pages, Page::id, Page::order).map(Page::id)
        assertEquals(listOf("dashboard", "activity", "players", "access", "files", "console", "my_custom", "settings"), ids)
    }

    @Test
    fun `unknown pages go to other and settings is pinned`() {
        assertEquals(NavigationGroups.OTHER, NavigationGroups.groupOf("my_custom"))
        assertEquals(NavigationGroups.PINNED, NavigationGroups.groupOf("settings"))
        assertEquals(NavigationGroups.SERVER, NavigationGroups.groupOf("server_settings"))
    }

    @Test
    fun `a tall panel labels each group and pins settings to the bottom`() {
        val groups = listOf("Overview", "Overview", "People", "Server", "")
        val nav = NavigationGroups.vertical(groups, top = 0, bottom = 400, labelHeight = 14, maxStep = 28, minStep = 16)
        assertEquals(listOf("Overview", "People", "Server", ""), nav.headings.map { it.text })
        assertEquals(14, nav.itemY[0])
        assertEquals(42, nav.itemY[1])
        assertEquals(400 - 28, nav.itemY[4])
        assertEquals(24, nav.itemHeight)
    }

    @Test
    fun `a short panel swaps labels for thin dividers`() {
        val groups = List(4) { "Overview" } + List(3) { "People" } + List(6) { "Server" } + ""
        val nav = NavigationGroups.vertical(groups, top = 0, bottom = 280, labelHeight = 14, maxStep = 28, minStep = 16)
        assertTrue(nav.headings.all { it.text.isEmpty() })
        // Two dividers between the three groups, one over the pinned item.
        assertEquals(3, nav.headings.size)
        assertTrue(nav.itemY.zipWithNext().all { (a, b) -> b > a })
        assertTrue(nav.itemY.last() + nav.itemHeight <= 280)
    }
}
