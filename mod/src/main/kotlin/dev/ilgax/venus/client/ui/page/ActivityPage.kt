package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.component.VenusPlayerHead
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.module.ActivityServices
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusSearchField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.ACTIVITY_ACCESS
import dev.ilgax.venus.protocol.ACTIVITY_ADDONS
import dev.ilgax.venus.protocol.ACTIVITY_CONSOLE
import dev.ilgax.venus.protocol.ACTIVITY_FILES
import dev.ilgax.venus.protocol.ACTIVITY_OTHER_CATEGORIES
import dev.ilgax.venus.protocol.ACTIVITY_PLAYERS
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.ActivityState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The Activity page: who did what through Venus, newest first. It searches and filters on the server
 * (a fresh request when either changes) and asks for older entries when the list is scrolled to its end.
 */
class ActivityPage(
    private val services: ActivityServices,
    private val showPlayerHeads: () -> Boolean = { true },
) : VenusPageContract {
    private var contentBounds = Bounds(0, 0, 0, 0)
    private val hovers = HoverSet()
    private val thumb = SegmentThumb()
    private var list: VenusList? = null
    private val buttons = mutableListOf<Pair<Bounds, () -> Unit>>()

    private var query = ""
    private var queryChangedAt = 0L
    private var queryDirty = false
    private var filter = 0

    /** The query and filter the shown list was asked with, so paging continues the same search. */
    private var askedQuery = ""
    private var askedFilter = 0
    private var requested = false
    private var requestedAt = 0L
    private var pagingFrom: Long? = null

    private var hoveredEntry: ActivityEntry? = null

    private val search =
        VenusSearchField(UiRuntime.font(), width = 140, placeholder = "Search activity") {
            query = it.trim()
            queryChangedAt = System.currentTimeMillis()
            queryDirty = true
        }

    fun widgets(): List<AbstractWidget> = listOf(search.editBox())

    private fun inner(): Bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
    }

    override fun onEnter() {
        search.setVisible(false)
        requested = false
        requestIfNeeded()
    }

    override fun onLeave() {
        search.setVisible(false)
    }

    private fun supported(): Boolean = SessionState.serverProtocol.supports(VenusProtocol.ACTIVITY)

    private fun requestIfNeeded() {
        if (!SessionState.sessionActive || !supported()) {
            requested = false
            return
        }
        if (!requested) requestFresh()
    }

    /** Asks for the newest entries with the query and filter as they are now. */
    private fun requestFresh() {
        requested = true
        requestedAt = System.currentTimeMillis()
        queryDirty = false
        askedQuery = query
        askedFilter = filter
        pagingFrom = null
        list?.scroll(-Int.MAX_VALUE / 2, 0)
        services.request(null, askedQuery, FILTERS[askedFilter].second.orEmpty())
    }

    private fun requestOlder(beforeId: Long) {
        if (pagingFrom == beforeId) return
        pagingFrom = beforeId
        services.request(beforeId, askedQuery, FILTERS[askedFilter].second.orEmpty())
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        buttons.clear()
        hoveredEntry = null
        val inner = inner()
        if (!SessionState.sessionActive) {
            requested = false
            search.setVisible(false)
            emptyCard(g, font, inner, "Authenticate to see activity", "Your session is not active yet")
            return
        }
        if (!supported()) {
            search.setVisible(false)
            emptyCard(g, font, inner, "This server's Venus doesn't have Activity", "Update Venus on the server to see who did what")
            return
        }
        requestIfNeeded()
        if (queryDirty && System.currentTimeMillis() - queryChangedAt >= DEBOUNCE_MS) requestFresh()
        val view = ActivityState.view
        var y = inner.y

        // Search and Refresh.
        val refresh = Bounds(inner.right - REFRESH_W, y, REFRESH_W, HEADER_H)
        button(g, font, refresh, "Refresh", "refresh", mouseX, mouseY) { requestFresh() }
        val searchBounds = Bounds(inner.x, y, refresh.x - VenusSpacing.SM - inner.x, HEADER_H)
        if (search.bounds != searchBounds) search.layout(searchBounds)
        search.setVisible(true)
        search.render(g, mouseX, mouseY)
        y += HEADER_H + VenusSpacing.SM

        // Category filter: segments when they fit, otherwise one button that steps through them.
        val labels = FILTERS.map { it.first }
        val segmentsW = VenusControls.segmentedWidth(font, labels)
        if (segmentsW <= inner.width) {
            val bounds = Bounds(inner.x, y, segmentsW, HEADER_H)
            VenusControls.segmented(g, font, bounds, labels, filter, thumb, hovers, mouseX, mouseY).forEachIndexed { i, b ->
                buttons += b to { pick(i) }
            }
        } else {
            val bounds = Bounds(inner.x, y, inner.width.coerceAtMost(CYCLE_W), HEADER_H)
            button(g, font, bounds, "Show: ${labels[filter]}", "cycle", mouseX, mouseY) { pick((filter + 1) % FILTERS.size) }
        }
        y += HEADER_H + VenusSpacing.SM

        val listBounds = Bounds(inner.x, y, inner.width, (inner.bottom - y).coerceAtLeast(ROW_HEIGHT))
        val list =
            this.list?.takeIf { it.bounds == listBounds }
                ?: VenusList(listBounds, rowHeight = ROW_HEIGHT).also { fresh ->
                    fresh.scrollOffset = this.list?.scrollOffset ?: 0
                    this.list = fresh
                }
        val entries = view.entries
        val empty =
            when {
                view.error != null -> view.error
                !view.loaded && System.currentTimeMillis() - requestedAt > LOAD_TIMEOUT_MS -> "The server didn't answer; try Refresh"
                !view.loaded -> "Asking the server..."
                askedQuery.isNotEmpty() || askedFilter != 0 -> "Nothing matches that."
                else -> "Nothing has happened yet."
            }
        list.render(g, mouseX, mouseY, entries.size, scrollbarForList(list) { entries.size }, empty) { index, row, hovered ->
            val entry = entries[index]
            if (hovered) hoveredEntry = entry
            renderEntry(g, font, row.inset(0, 1), entry, hovered)
        }
        loadMoreIfAtEnd(view.nextBeforeId, view.loading, entries.size, list)
        hoveredEntry?.let { entry ->
            val lines = listOfNotNull(FULL_DATE.format(Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault())), entry.key)
            VenusDraw.tooltip(g, font, lines, mouseX + 8, mouseY)
        }
    }

    private fun pick(index: Int) {
        if (index == filter && requested) return
        filter = index
        requestFresh()
    }

    private fun loadMoreIfAtEnd(
        next: Long?,
        loading: Boolean,
        count: Int,
        list: VenusList,
    ) {
        if (next == null || loading) return
        if (list.scrollOffset + list.visibleRows() >= count - LOAD_AHEAD) requestOlder(next)
    }

    private fun renderEntry(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        entry: ActivityEntry,
        hovered: Boolean,
    ) {
        if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        val head = HEAD_SIZE
        VenusPlayerHead(rb.x + 6, rb.centerY - head / 2, entry.actorUuid ?: entry.actor, head).render(g, showPlayerHeads())
        val textX = rb.x + 6 + head + 6
        val right = rb.right - 6
        val top = rb.y + 4
        val age = relativeTime(System.currentTimeMillis(), entry.time)
        val ageW = font.width(age)
        VenusDraw.textRight(g, font, age, right, top, VenusTheme.TEXT_DISABLED)
        val label = entry.category
        val chipW = VenusDraw.chipWidth(font, label)
        val room = right - ageW - 8 - textX
        val actorW = font.width(entry.actor)
        if (room >= actorW + 6 + chipW) {
            VenusDraw.text(g, font, entry.actor, textX, top, VenusTheme.TEXT)
            VenusDraw.chip(g, font, label, textX + actorW + 6, top - 2, categoryColor(entry.category), CHIP_H)
        } else {
            VenusDraw.textTruncated(g, font, entry.actor, textX, top, room, VenusTheme.TEXT)
        }
        VenusDraw.textTruncated(g, font, entry.summary, textX, top + font.lineHeight + 3, right - textX, VenusTheme.TEXT_MUTED)
    }

    private fun emptyCard(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        message: String,
        subtext: String?,
    ) {
        VenusDraw.card(g, bounds, VenusTheme.SURFACE, VenusTheme.BORDER)
        VenusEmptyState(bounds)
            .apply {
                this.icon = "activity"
                this.message = message
                this.subtext = subtext
            }.render(g, font)
    }

    private fun button(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        onClick: () -> Unit,
    ) {
        VenusControls.button(g, font, bounds, label, hovers.value(key, bounds.contains(mouseX, mouseY)), VenusControls.Style.GHOST, true)
        buttons += bounds to onClick
    }

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        buttons.lastOrNull { it.first.contains(x, y) }?.let {
            it.second()
            return true
        }
        return false
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val list = this.list ?: return false
        if (!list.bounds.contains(mouseX.toInt(), mouseY.toInt())) return false
        list.scroll(-scrollY.toInt(), ActivityState.view.entries.size)
        return true
    }

    internal companion object {
        const val ROW_HEIGHT = 32
        const val HEADER_H = 20
        const val REFRESH_W = 60
        const val CYCLE_W = 160
        const val HEAD_SIZE = 16
        const val CHIP_H = 12
        const val DEBOUNCE_MS = 350L
        const val LOAD_TIMEOUT_MS = 6_000L
        const val LOAD_AHEAD = 3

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

        private val FULL_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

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
    }
}
