package dev.ilgax.venus.client.ui.shell

/**
 * The side navigation's groups: Overview, People, Server and Other, with the client's own Venus page
 * pinned at the bottom. Pages join a group by id, so a custom profile's copy of a built-in page lands in
 * the same group as the original; a page Venus doesn't know goes to Other.
 */
object NavigationGroups {
    const val OVERVIEW = "Overview"
    const val PEOPLE = "People"
    const val SERVER = "Server"
    const val OTHER = "Other"

    /** The pinned group has no label; a divider sets it apart. */
    const val PINNED = ""

    /** The client's own settings page, pinned at the bottom of the navigation. */
    const val PINNED_PAGE_ID = "settings"

    private val ORDER = listOf(OVERVIEW, PEOPLE, SERVER, OTHER, PINNED)

    private val BY_PAGE =
        mapOf(
            "dashboard" to OVERVIEW,
            "activity" to OVERVIEW,
            "profiler" to OVERVIEW,
            "players" to PEOPLE,
            "access" to PEOPLE,
            "console" to SERVER,
            "files" to SERVER,
            "addons" to SERVER,
            "events" to SERVER,
            "backups" to SERVER,
            "server_settings" to SERVER,
        )

    fun groupOf(pageId: String): String = if (pageId == PINNED_PAGE_ID) PINNED else BY_PAGE[pageId] ?: OTHER

    /** [pages] in navigation order: by group, then by each page's own order within its group. */
    fun <T> arrange(
        pages: List<T>,
        id: (T) -> String,
        order: (T) -> Int,
    ): List<T> = pages.sortedWith(compareBy<T>({ ORDER.indexOf(groupOf(id(it))) }, order))

    /** A group heading in the side navigation; an empty [text] is a thin divider line instead. */
    data class Heading(
        val text: String,
        val y: Int,
    )

    /** Where each side navigation item and heading sits. */
    data class Vertical(
        val itemY: List<Int>,
        val itemHeight: Int,
        val headings: List<Heading>,
    )

    /**
     * Lays the side navigation out between [top] and [bottom]: a small label over each group, pinned
     * items at the bottom under a divider. When the labels don't leave each item [COMFORT_STEP] units,
     * the groups are split by thin dividers instead, and items squeeze down to [minStep] at most.
     */
    fun vertical(
        groups: List<String>,
        top: Int,
        bottom: Int,
        labelHeight: Int,
        maxStep: Int,
        minStep: Int,
    ): Vertical {
        val count = groups.size
        if (count == 0) return Vertical(emptyList(), 0, emptyList())
        val main = groups.filter { it != PINNED }
        val pinned = count - main.size
        val mainGroups = main.zipWithNext().count { (a, b) -> a != b } + if (main.isEmpty()) 0 else 1
        val pinGap = if (pinned > 0 && main.isNotEmpty()) DIVIDER else 0
        val labelled = (bottom - top - mainGroups * labelHeight - pinGap) / count >= COMFORT_STEP
        val headingSpace = if (labelled) mainGroups * labelHeight else (mainGroups - 1).coerceAtLeast(0) * DIVIDER
        val step = ((bottom - top - headingSpace - pinGap) / count).coerceIn(minStep, maxStep)
        val itemY = MutableList(count) { 0 }
        val headings = mutableListOf<Heading>()
        var y = top
        var previous: String? = null
        groups.forEachIndexed { index, group ->
            if (group == PINNED) return@forEachIndexed
            if (group != previous) {
                if (labelled) {
                    headings += Heading(group, y)
                    y += labelHeight
                } else if (previous != null) {
                    headings += Heading("", y + DIVIDER / 2)
                    y += DIVIDER
                }
                previous = group
            }
            itemY[index] = y
            y += step
        }
        if (pinned > 0) {
            // Pinned items sit at the bottom, unless the list above already reaches them.
            var py = maxOf(bottom - pinned * step, y + pinGap)
            if (main.isNotEmpty()) headings += Heading("", py - DIVIDER / 2)
            groups.forEachIndexed { index, group ->
                if (group == PINNED) {
                    itemY[index] = py
                    py += step
                }
            }
        }
        return Vertical(itemY, minOf(MAX_ITEM_HEIGHT, step - 2), headings)
    }

    /** The space between two groups when only a divider separates them. */
    const val DIVIDER = 7

    private const val COMFORT_STEP = 22
    private const val MAX_ITEM_HEIGHT = 24
}
