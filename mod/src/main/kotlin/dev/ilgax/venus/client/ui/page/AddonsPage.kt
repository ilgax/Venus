package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.component.VenusPlayerHead
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.module.AddonServices
import dev.ilgax.venus.client.ui.render.TextRenderUtil
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.image.ImageDecoding
import dev.ilgax.venus.client.ui.render.image.RemoteImages
import dev.ilgax.venus.client.ui.widget.SearchFilter
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusSearchField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.ADDON_SOURCE_HANGAR
import dev.ilgax.venus.protocol.ADDON_SOURCE_MODRINTH
import dev.ilgax.venus.protocol.AddonGalleryImagePacket
import dev.ilgax.venus.protocol.AddonInstalledEntryPacket
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.AddonVersionPacket
import dev.ilgax.venus.state.AddonState
import dev.ilgax.venus.state.AddonVersionsView
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * Plugins (Paper) or Mods (Fabric) page, in the spirit of Resourcify: browse Modrinth (or Hangar, on Paper) for the
 * server's loader and Minecraft version, open a project to pick a version, and manage the
 * installed jars. The server does the downloading; the page only sends requests and shows
 * what [AddonState] holds. Every change waits for a server restart, and the page says so.
 */
class AddonsPage(
    private val services: AddonServices,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    private val toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
) : VenusPageContract {
    enum class Tab(
        val label: String,
    ) {
        BROWSE("Browse"),
        INSTALLED("Installed"),
    }

    private var contentBounds = Bounds(0, 0, 0, 0)
    private var font: Font? = null
    private var tab = Tab.BROWSE
    private val searchField =
        VenusSearchField(UiRuntime.font(), width = 200, placeholder = "Search Modrinth...") { query ->
            this.query = query
            queryChangedAt = System.currentTimeMillis()
        }
    private var query = ""
    private var queryChangedAt = 0L
    private var sort = "relevance"
    private var allVersions = false

    /** Where Browse searches: Modrinth, or Hangar on Paper. */
    private var source = ADDON_SOURCE_MODRINTH
    private val sourceThumb = SegmentThumb()
    private var list: VenusList? = null
    private var versionList: VenusList? = null
    private val hovers = HoverSet()
    private val tabThumb = SegmentThumb()

    private var requestedInfo = false
    private var infoRequestedAt = 0L
    private var requestedInstalled = false
    private var pendingRequestId: String? = null
    private var pendingKey: String? = null
    private var pendingProjectId: String? = null

    /** Clickable areas drawn this frame, keyed by what they do. */
    private val buttons = mutableListOf<Pair<Bounds, () -> Unit>>()
    private var listArea = Bounds(0, 0, 0, 0)
    private var detailScroll = 0
    private var galleryOffset = 0

    /** The gallery image shown large over the project, if any. */
    private var lightbox: Int? = null

    fun widgets(): List<AbstractWidget> = listOf(searchField.editBox())

    private fun inner(): Bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
        val inner = inner()
        val searchY = inner.y + HEADER_HEIGHT + VenusSpacing.SM
        searchField.layout(Bounds(inner.x, searchY, inner.width, VenusDimensions.INPUT_HEIGHT))
        val listTop = searchY + VenusDimensions.INPUT_HEIGHT + VenusSpacing.SM + LINE_HEIGHT + VenusSpacing.SM
        listArea = Bounds(inner.x, listTop, inner.width, (inner.bottom - listTop).coerceAtLeast(40))
        val saved = list?.scrollOffset ?: 0
        list = VenusList(listArea, rowHeight = ROW_HEIGHT).also { it.scrollOffset = saved }
    }

    override fun onEnter() {
        searchField.setVisible(AddonState.versions == null)
        requestInfoIfNeeded()
    }

    override fun onLeave() {
        searchField.setVisible(false)
    }

    private fun requestInfoIfNeeded() {
        if (!SessionState.sessionActive) {
            requestedInfo = false
            requestedInstalled = false
            return
        }
        if (!requestedInfo) {
            services.requestInfo()
            requestedInfo = true
            infoRequestedAt = System.currentTimeMillis()
        }
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        this.font = font
        buttons.clear()
        val inner = inner()
        requestInfoIfNeeded()

        if (!SessionState.sessionActive) {
            searchField.setVisible(false)
            emptyCard(g, font, inner, "access", "Authenticate to manage ${noun(plural = true)}", "Your session is not active yet")
            return
        }
        val info = AddonState.info
        if (info == null) {
            searchField.setVisible(false)
            val error = AddonState.infoError
            val tooOld = System.currentTimeMillis() - infoRequestedAt > INFO_TIMEOUT_MS
            when {
                error != null -> emptyCard(g, font, inner, "plugins", error, null)
                tooOld ->
                    emptyCard(
                        g,
                        font,
                        inner,
                        "plugins",
                        "This server's Venus doesn't have this page",
                        "Update Venus on the server to browse Modrinth",
                    )
                else -> emptyCard(g, font, inner, "plugins", "Loading...", null)
            }
            return
        }

        resolveActionResult()
        if (source !in info.sources) source = ADDON_SOURCE_MODRINTH
        searchField.placeholder = "Search ${sourceName()}..."
        if (AddonState.search.requestId == null) runSearch(append = false)

        val versions = AddonState.versions
        if (versions != null) {
            searchField.setVisible(false)
            renderDetail(g, font, inner, versions, mouseX, mouseY)
            return
        }

        searchField.setVisible(true)
        renderHeader(g, font, inner, mouseX, mouseY)
        searchField.render(g, mouseX, mouseY)
        if (tab == Tab.BROWSE) {
            searchIfQueryChanged()
            renderBrowse(g, font, mouseX, mouseY)
        } else {
            if (!requestedInstalled) {
                services.requestInstalled(false)
                requestedInstalled = true
            }
            renderInstalled(g, font, mouseX, mouseY)
        }
    }

    // ---- Header ----

    private fun renderHeader(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        val installedCount = AddonState.installed.entries.size
        val labels = listOf(Tab.BROWSE.label, if (installedCount > 0) "Installed ($installedCount)" else Tab.INSTALLED.label)
        val tabsBounds = Bounds(inner.x, inner.y, VenusControls.segmentedWidth(font, labels), HEADER_HEIGHT)
        val segments = VenusControls.segmented(g, font, tabsBounds, labels, tab.ordinal, tabThumb, hovers, mouseX, mouseY)
        segments.forEachIndexed { i, b -> buttons += b to { switchTab(Tab.entries[i]) } }
        var left = tabsBounds.right

        val sources = AddonState.info?.sources.orEmpty()
        if (tab == Tab.BROWSE && sources.size > 1) {
            val sourceLabels = sources.map(::sourceName)
            val sourceBounds = Bounds(left + VenusSpacing.SM, inner.y, VenusControls.segmentedWidth(font, sourceLabels), HEADER_HEIGHT)
            val picked = sources.indexOf(source).coerceAtLeast(0)
            val sourceSegments = VenusControls.segmented(g, font, sourceBounds, sourceLabels, picked, sourceThumb, hovers, mouseX, mouseY)
            sourceSegments.forEachIndexed { i, b -> buttons += b to { switchSource(sources[i]) } }
            left = sourceBounds.right
        }

        var right = inner.right
        if (tab == Tab.BROWSE) {
            val versionLabel = if (allVersions) "All versions" else "${AddonState.info?.gameVersion ?: ""} only"
            val versionW = font.width(versionLabel) + 18
            val versionBounds = Bounds(right - versionW, inner.y, versionW, HEADER_HEIGHT)
            button(g, font, versionBounds, versionLabel, "versions", mouseX, mouseY, VenusControls.Style.GHOST) {
                allVersions = !allVersions
                runSearch(append = false)
            }
            right = versionBounds.x - VenusSpacing.SM
            val sortLabel = "Sort: ${SORT_LABELS.getValue(sort)}"
            val sortW = font.width(sortLabel) + 18
            val sortBounds = Bounds(right - sortW, inner.y, sortW, HEADER_HEIGHT)
            if (sortBounds.x > left + VenusSpacing.SM) {
                button(g, font, sortBounds, sortLabel, "sort", mouseX, mouseY, VenusControls.Style.GHOST) {
                    sort = SORTS[(SORTS.indexOf(sort) + 1) % SORTS.size]
                    runSearch(append = false)
                }
            }
        } else {
            val refreshBounds = Bounds(right - 70, inner.y, 70, HEADER_HEIGHT)
            button(g, font, refreshBounds, "Refresh", "refresh", mouseX, mouseY, VenusControls.Style.GHOST) {
                services.requestInstalled(true)
            }
        }

        // Status line: what is being browsed, the restart reminder, and whether installs are allowed.
        val info = AddonState.info ?: return
        val y = searchField.bounds.bottom + VenusSpacing.SM
        val pending = AddonState.pendingChanges
        var x = inner.x
        if (pending > 0) {
            x +=
                VenusDraw.chip(g, font, "Restart to apply $pending change${if (pending == 1) "" else "s"}", x, y - 2, VenusTheme.WARNING) +
                6
        }
        val caption =
            when {
                !info.canInstall -> "Browsing only: installing is off in Venus's config.yml (addons.install)"
                tab == Tab.BROWSE -> browseCaption()
                else -> AddonState.installed.notice ?: installedCaption()
            }
        VenusDraw.textTruncated(g, font, caption, x, y + 1, inner.right - x, VenusTheme.TEXT_DISABLED)
    }

    private fun browseCaption(): String {
        val info = AddonState.info ?: return ""
        val search = AddonState.search
        val what = "${info.loaders.firstOrNull()?.replaceFirstChar { it.uppercase() } ?: ""} ${noun(plural = true)}"
        val where = if (allVersions) "any version" else info.gameVersion
        return when {
            search.loading && search.hits.isEmpty() -> "Searching ${sourceName()}..."
            search.error != null -> search.error
            else -> "$what for $where on ${sourceName()} - ${formatCount(search.total.toLong())} found"
        }
    }

    private fun installedCaption(): String {
        val view = AddonState.installed
        val updates = view.entries.count { it.updateVersionId != null }
        return when {
            view.error != null -> view.error
            !view.loaded -> "Reading the ${noun(plural = true)} folder..."
            updates > 0 -> "${view.entries.size} installed, $updates with updates"
            else -> "${view.entries.size} installed"
        }
    }

    private fun switchSource(next: String) {
        if (source == next) return
        source = next
        runSearch(append = false)
    }

    private fun sourceName(id: String = source): String = if (id == ADDON_SOURCE_HANGAR) "Hangar" else "Modrinth"

    private fun switchTab(next: Tab) {
        if (tab == next) return
        tab = next
        list?.scrollOffset = 0
        if (next == Tab.INSTALLED) services.requestInstalled(false)
    }

    // ---- Browse ----

    private fun searchIfQueryChanged() {
        val search = AddonState.search
        if (query.trim() == search.query.trim()) return
        if (System.currentTimeMillis() - queryChangedAt < SEARCH_DEBOUNCE_MS) return
        runSearch(append = false)
    }

    private fun runSearch(append: Boolean) {
        if (!append) list?.scrollOffset = 0
        services.search(query.trim(), sort, allVersions, source, append)
    }

    private fun renderBrowse(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val list = this.list ?: return
        val search = AddonState.search
        val hits = search.hits
        val more = search.nextOffset != null
        val count = hits.size + if (more) 1 else 0
        val empty =
            when {
                search.loading -> "Searching..."
                search.error != null -> search.error
                query.isNotBlank() -> "Nothing on ${sourceName()} matches \"${query.trim()}\""
                else -> "Nothing found"
            }
        list.render(g, mouseX, mouseY, count, scrollbarForList(list) { count }, empty) { index, row, hovered ->
            if (index >= hits.size) {
                // Reaching the end of the results asks for the next page.
                if (!search.loading && search.error == null) runSearch(append = true)
                VenusDraw.textCentered(g, font, "Loading more...", row, VenusTheme.TEXT_DISABLED, false)
                return@render
            }
            renderProjectRow(g, font, row.inset(0, 1), hits[index], hovered, mouseX, mouseY)
        }
    }

    private fun renderProjectRow(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        project: AddonProjectPacket,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        tile(g, font, rb.x + 6, rb.y + (rb.height - TILE) / 2, project.projectId, project.title, project.iconUrl)
        val buttonW = 62
        val buttonBounds = Bounds(rb.right - buttonW - 6, rb.centerY - BUTTON_H / 2, buttonW, BUTTON_H)
        val textX = rb.x + TILE + 14
        val textW = buttonBounds.x - textX - 8
        val top = rb.y + 5
        val titleW = font.width(project.title).coerceAtMost(textW)
        VenusDraw.textTruncated(g, font, project.title, textX, top, textW, VenusTheme.TEXT)
        val byline =
            buildString {
                if (project.author.isNotBlank()) append("by ${project.author}  ")
                append("${formatCount(project.downloads)} downloads")
            }
        if (titleW + 8 <
            textW
        ) {
            VenusDraw.textTruncated(g, font, byline, textX + titleW + 8, top, textW - titleW - 8, VenusTheme.TEXT_DISABLED)
        }
        VenusDraw.textTruncated(g, font, project.description, textX, top + font.lineHeight + 3, textW, VenusTheme.TEXT_MUTED)

        if (!listArea.contains(buttonBounds.centerX, buttonBounds.centerY)) return
        val canInstall = AddonState.info?.canInstall == true
        when {
            project.installed -> VenusDraw.chip(g, font, "Installed", buttonBounds.x + 2, buttonBounds.centerY - 7, VenusTheme.SUCCESS)
            allVersions || !canInstall ->
                button(g, font, buttonBounds, "View", "view:${project.projectId}", mouseX, mouseY) { openProject(project) }
            else ->
                actionButton(
                    g,
                    font,
                    buttonBounds,
                    "Install",
                    "install:${project.projectId}",
                    mouseX,
                    mouseY,
                    VenusControls.Style.PRIMARY,
                ) {
                    sendAction("install:${project.projectId}", "install", project.projectId, null, null, project.source)
                }
        }
        // The rest of the row opens the project.
        buttons += Bounds(rb.x, rb.y, buttonBounds.x - rb.x - 4, rb.height).clipTo(listArea) to { openProject(project) }
    }

    private fun openProject(project: AddonProjectPacket) {
        detailScroll = 0
        galleryOffset = 0
        lightbox = null
        services.requestVersions(project, allVersions)
    }

    // ---- Project detail ----

    private fun renderDetail(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
        view: AddonVersionsView,
        mouseX: Int,
        mouseY: Int,
    ) {
        val project = view.project
        VenusDraw.glassCard(g, inner, VenusTheme.SURFACE, VenusTheme.BORDER)
        val back = Bounds(inner.right - 12 - 64, inner.y + 12, 64, VenusDimensions.BUTTON_HEIGHT)
        button(g, font, back, "Back", "back", mouseX, mouseY, VenusControls.Style.GHOST, icon = "back") {
            AddonState.closeVersions()
            searchField.setVisible(true)
        }

        tile(g, font, inner.x + 14, inner.y + 14, project.projectId, project.title, project.iconUrl, size = 32)
        val textX = inner.x + 58
        VenusDraw.scaledText(g, font, project.title, textX, inner.y + 15, 1.5f, VenusTheme.TEXT)
        val byline =
            listOfNotNull(
                project.author.takeIf { it.isNotBlank() }?.let { "by $it" },
                "${formatCount(project.downloads)} downloads",
                "${formatCount(project.follows)} followers",
            ).joinToString("  ·  ")
        VenusDraw.textTruncated(g, font, byline, textX, inner.y + 31, back.x - textX - 8, VenusTheme.TEXT_MUTED)
        var chipX = textX
        project.categories.forEach { category ->
            val label = category.replace('-', ' ').replaceFirstChar { it.uppercase() }
            if (chipX + VenusDraw.chipWidth(font, label) < inner.right - 12) {
                chipX += VenusDraw.chip(g, font, label, chipX, inner.y + 43, VenusTheme.ACCENT_2) + 4
            }
        }

        val descTop = inner.y + 64
        val descLines = TextRenderUtil.split(font, project.description, inner.width - 28).take(3)
        descLines.forEachIndexed { i, line ->
            VenusDraw.text(g, font, line, inner.x + 14, descTop + i * (font.lineHeight + 2), VenusTheme.TEXT)
        }
        var sectionY = descTop + descLines.size * (font.lineHeight + 2) + 8
        if (view.gallery.isNotEmpty() && inner.bottom - sectionY >= GALLERY_MIN_SPACE) {
            renderGalleryStrip(g, font, Bounds(inner.x + 14, sectionY, inner.width - 28, GALLERY_H), view.gallery, mouseX, mouseY)
            sectionY += GALLERY_H + 10
        }
        VenusDraw.fadedSeparator(g, inner.x + 8, sectionY - 4, inner.width - 16)
        val info = AddonState.info
        val versionsTitle = if (view.allVersions) "All versions" else "Versions for ${info?.gameVersion ?: ""}"
        VenusControls.sectionHeader(g, font, versionsTitle, inner.x + 14, sectionY + 4)
        val toggleLabel = if (view.allVersions) "Only ${info?.gameVersion ?: ""}" else "Show all"
        val toggleW = font.width(toggleLabel) + 18
        val toggle = Bounds(inner.right - 14 - toggleW, sectionY, toggleW, BUTTON_H)
        button(g, font, toggle, toggleLabel, "allversions", mouseX, mouseY, VenusControls.Style.GHOST) {
            services.requestVersions(project, !view.allVersions)
        }
        if (project.installed) {
            VenusDraw.chip(g, font, "Installed", toggle.x - 66, sectionY + 2, VenusTheme.SUCCESS)
        }

        val listBounds = Bounds(inner.x + 10, sectionY + BUTTON_H + 6, inner.width - 20, inner.bottom - sectionY - BUTTON_H - 16)
        if (versionList?.bounds != listBounds) versionList = VenusList(listBounds, rowHeight = VERSION_ROW_HEIGHT)
        val rows = versionList ?: return
        val versions = view.versions
        val empty =
            when {
                view.loading -> "Loading versions..."
                view.error != null -> view.error
                view.allVersions -> "No ${info?.loaders?.firstOrNull() ?: ""} versions on ${sourceName(project.source)}"
                else -> "Nothing for ${info?.gameVersion ?: "this version"} yet; try Show all"
            }
        val saveArea = listArea
        listArea = listBounds
        rows.render(g, mouseX, mouseY, versions.size, scrollbarForList(rows) { versions.size }, empty) { index, row, hovered ->
            renderVersionRow(g, font, row.inset(0, 1), project, versions[index], hovered, mouseX, mouseY)
        }
        listArea = saveArea
        if (lightbox != null) renderLightbox(g, font, inner, view.gallery, mouseX, mouseY)
    }

    /** A row of gallery thumbnails, with arrows when they don't all fit. Clicking one opens it large. */
    private fun renderGalleryStrip(
        g: GuiGraphicsExtractor,
        font: Font,
        area: Bounds,
        gallery: List<AddonGalleryImagePacket>,
        mouseX: Int,
        mouseY: Int,
    ) {
        val step = GALLERY_W + GALLERY_GAP
        val arrows = gallery.size > (area.width + GALLERY_GAP) / step
        val arrowSpace = if (arrows) GALLERY_ARROW_W + 4 else 0
        val stripX = area.x + arrowSpace
        val visible = ((area.width - 2 * arrowSpace + GALLERY_GAP) / step).coerceAtLeast(1)
        galleryOffset = galleryOffset.coerceIn(0, (gallery.size - visible).coerceAtLeast(0))
        if (arrows) {
            val arrowY = area.y + (area.height - BUTTON_H) / 2
            val prev = Bounds(area.x, arrowY, GALLERY_ARROW_W, BUTTON_H)
            button(g, font, prev, "<", "gallery-prev", mouseX, mouseY, VenusControls.Style.GHOST, enabled = galleryOffset > 0) {
                galleryOffset--
            }
            val next = Bounds(area.right - GALLERY_ARROW_W, arrowY, GALLERY_ARROW_W, BUTTON_H)
            val more = galleryOffset + visible < gallery.size
            button(g, font, next, ">", "gallery-next", mouseX, mouseY, VenusControls.Style.GHOST, enabled = more) {
                galleryOffset++
            }
        }
        gallery.drop(galleryOffset).take(visible).forEachIndexed { i, image ->
            val thumb = Bounds(stripX + i * step, area.y, GALLERY_W, area.height)
            if (!RemoteImages.draw(g, image.url, thumb.x, thumb.y, thumb.width, thumb.height, radius = GALLERY_RADIUS)) {
                VenusDraw.roundRect(g, thumb, VenusTheme.RAISED, GALLERY_RADIUS)
            }
            val hovered = lightbox == null && thumb.contains(mouseX, mouseY)
            if (hovered) VenusDraw.roundOutline(g, thumb.x, thumb.y, thumb.width, thumb.height, VenusTheme.ACCENT, GALLERY_RADIUS)
            val index = galleryOffset + i
            buttons += thumb to { lightbox = index }
        }
    }

    /** One gallery image filling the detail card. Clicking anywhere but the arrows closes it. */
    private fun renderLightbox(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
        gallery: List<AddonGalleryImagePacket>,
        mouseX: Int,
        mouseY: Int,
    ) {
        val index = lightbox?.takeIf { it in gallery.indices }
        if (index == null) {
            lightbox = null
            return
        }
        VenusDraw.roundRect(g, inner, VenusTheme.MODAL_SCRIM, VenusTheme.RADIUS)
        buttons += inner to { lightbox = null }
        // Rounded down to a 16 px grid, so resizing the window doesn't bake a texture per frame.
        val boxW = ((inner.width - 2 * (GALLERY_ARROW_W + 16)) / 16 * 16).coerceAtLeast(16)
        val boxH = ((inner.height - 40 - font.lineHeight) / 16 * 16).coerceAtLeast(16)
        val box = Bounds(inner.x + (inner.width - boxW) / 2, inner.y + 26, boxW, boxH)
        val image = gallery[index]
        val drawn = RemoteImages.draw(g, image.url, box.x, box.y, box.width, box.height, radius = 6, fit = ImageDecoding.Fit.CONTAIN)
        if (!drawn) VenusDraw.textCentered(g, font, "Loading image...", box, VenusTheme.TEXT_MUTED)
        val caption = listOf(image.title, "${index + 1} / ${gallery.size}").filter { it.isNotBlank() }.joinToString("  ·  ")
        val captionBounds = Bounds(inner.x + 12, box.bottom + 6, inner.width - 24, font.lineHeight)
        VenusDraw.textCentered(g, font, TextRenderUtil.truncate(font, caption, captionBounds.width), captionBounds, VenusTheme.TEXT_MUTED)
        val close = Bounds(inner.right - 12 - 64, inner.y + 4, 64, BUTTON_H)
        button(g, font, close, "Close", "lightbox-close", mouseX, mouseY, VenusControls.Style.GHOST, icon = "close") { lightbox = null }
        if (gallery.size > 1) {
            val arrowY = box.y + (box.height - BUTTON_H) / 2
            button(g, font, Bounds(inner.x + 8, arrowY, GALLERY_ARROW_W, BUTTON_H), "<", "lightbox-prev", mouseX, mouseY) {
                lightbox = (index - 1 + gallery.size) % gallery.size
            }
            button(
                g,
                font,
                Bounds(inner.right - 8 - GALLERY_ARROW_W, arrowY, GALLERY_ARROW_W, BUTTON_H),
                ">",
                "lightbox-next",
                mouseX,
                mouseY,
            ) {
                lightbox = (index + 1) % gallery.size
            }
        }
    }

    private fun renderVersionRow(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        project: AddonProjectPacket,
        version: AddonVersionPacket,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        val textY = rb.y + (rb.height - font.lineHeight) / 2 + 1
        var x = rb.x + 8
        val number = TextRenderUtil.truncate(font, version.number, 110)
        VenusDraw.text(g, font, number, x, textY, VenusTheme.TEXT)
        x += font.width(number) + 8
        val channelColor =
            when (version.channel) {
                "release" -> VenusTheme.SUCCESS
                "beta" -> VenusTheme.WARNING
                else -> VenusTheme.DANGER
            }
        x += VenusDraw.chip(g, font, version.channel.replaceFirstChar { it.uppercase() }, x, rb.centerY - 7, channelColor) + 8
        val buttonBounds = Bounds(rb.right - 62 - 6, rb.centerY - BUTTON_H / 2, 62, BUTTON_H)
        val details =
            buildList {
                add(version.published)
                if (version.gameVersions.isNotEmpty()) add(version.gameVersions.joinToString(", "))
                if (version.requiredDependencies > 0) {
                    add("needs ${version.requiredDependencies} more")
                }
                add(formatBytes(version.sizeBytes))
            }.joinToString("  ·  ")
        VenusDraw.textTruncated(g, font, details, x, textY, buttonBounds.x - x - 8, VenusTheme.TEXT_DISABLED)

        if (!listArea.contains(buttonBounds.centerX, buttonBounds.centerY)) return
        val externalHost = version.externalHost
        if (externalHost != null) {
            // Hangar only links to it, so there is nothing for the server to download.
            val label = TextRenderUtil.truncate(font, "On $externalHost", 120)
            val w = font.width(label)
            VenusDraw.text(g, font, label, buttonBounds.right - w, textY, VenusTheme.TEXT_MUTED)
            return
        }
        val canInstall = AddonState.info?.canInstall == true && !project.installed
        actionButton(
            g,
            font,
            buttonBounds,
            "Install",
            "install:${version.id}",
            mouseX,
            mouseY,
            VenusControls.Style.PRIMARY,
            enabled = canInstall,
        ) {
            sendAction("install:${version.id}", "install", project.projectId, version.id, null, project.source)
        }
    }

    // ---- Installed ----

    private fun renderInstalled(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val list = this.list ?: return
        val view = AddonState.installed
        val entries = installedEntries()
        val empty =
            when {
                !view.loaded && view.error == null -> "Reading the ${noun(plural = true)} folder..."
                view.error != null -> view.error
                query.isNotBlank() -> "No installed ${noun(plural = true)} match \"${query.trim()}\""
                else -> "No ${noun(plural = true)} installed yet"
            }
        list.render(g, mouseX, mouseY, entries.size, scrollbarForList(list) { entries.size }, empty) { index, row, hovered ->
            renderInstalledRow(g, font, row.inset(0, 1), entries[index], hovered, mouseX, mouseY)
        }
    }

    private fun installedEntries(): List<AddonInstalledEntryPacket> =
        SearchFilter.apply(AddonState.installed.entries, query) { "${it.name} ${it.file} ${it.projectTitle.orEmpty()}" }

    private fun renderInstalledRow(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        entry: AddonInstalledEntryPacket,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        tile(
            g,
            font,
            rb.x + 6,
            rb.y + (rb.height - TILE) / 2,
            entry.projectId ?: entry.file,
            entry.projectTitle ?: entry.name,
            entry.iconUrl,
        )
        val removeBounds = Bounds(rb.right - 62 - 6, rb.centerY - BUTTON_H / 2, 62, BUTTON_H)
        val updateLabel = entry.updateVersion?.let { "Update to ${TextRenderUtil.truncate(font, it, 60)}" }
        val updateW = updateLabel?.let { font.width(it) + 18 } ?: 0
        val updateBounds = Bounds(removeBounds.x - updateW - 6, removeBounds.y, updateW, BUTTON_H)
        val textX = rb.x + TILE + 14
        val textRight = (if (updateLabel != null) updateBounds.x else removeBounds.x) - 8
        val top = rb.y + 5

        var x = textX
        val name = TextRenderUtil.truncate(font, entry.name, (textRight - x) / 2)
        VenusDraw.text(g, font, name, x, top, VenusTheme.TEXT)
        x += font.width(name) + 6
        if (entry.version.isNotBlank()) {
            val version = TextRenderUtil.truncate(font, entry.version, 70)
            VenusDraw.text(g, font, version, x, top, VenusTheme.TEXT_MUTED)
            x += font.width(version) + 6
        }
        pendingLabel(entry.pending)?.let { label ->
            if (x + VenusDraw.chipWidth(font, label) < textRight) VenusDraw.chip(g, font, label, x, top - 3, VenusTheme.WARNING)
        }
        val source =
            entry.projectTitle?.let { "${sourceName(entry.source ?: ADDON_SOURCE_MODRINTH)}: $it" }
                ?: if (AddonState.info
                        ?.sources
                        .orEmpty()
                        .size > 1
                ) {
                    "Not on Modrinth or Hangar"
                } else {
                    "Not from Modrinth"
                }
        VenusDraw.textTruncated(
            g,
            font,
            "${entry.file}  ·  $source",
            textX,
            top + font.lineHeight + 3,
            textRight - textX,
            VenusTheme.TEXT_DISABLED,
        )

        if (!listArea.contains(removeBounds.centerX, removeBounds.centerY)) return
        val canChange = AddonState.info?.canInstall == true
        if (updateLabel != null) {
            actionButton(
                g,
                font,
                updateBounds,
                updateLabel,
                "update:${entry.file}",
                mouseX,
                mouseY,
                VenusControls.Style.PRIMARY,
                canChange,
            ) {
                sendAction("update:${entry.file}", "update", entry.projectId, null, entry.file)
            }
        }
        actionButton(
            g,
            font,
            removeBounds,
            "Remove",
            "remove:${entry.file}",
            mouseX,
            mouseY,
            VenusControls.Style.DANGER,
            canChange && !entry.protected,
        ) {
            confirm(
                "Remove ${entry.name}?",
                "${entry.file} is deleted now. It keeps running until the server restarts.",
                { sendAction("remove:${entry.file}", "remove", entry.projectId, null, entry.file) },
                ModalKind.DANGER,
            )
        }
    }

    private fun pendingLabel(pending: String?): String? =
        when (pending) {
            "installed" -> "Loads on restart"
            "updated" -> "Updates on restart"
            "removed" -> "Removed on restart"
            else -> null
        }

    // ---- Actions ----

    private fun sendAction(
        key: String,
        action: String,
        projectId: String?,
        versionId: String?,
        file: String?,
        source: String = ADDON_SOURCE_MODRINTH,
    ) {
        if (pendingRequestId != null) return
        pendingKey = key
        pendingProjectId = projectId
        pendingRequestId = services.action(action, projectId, versionId, file, source)
    }

    private fun resolveActionResult() {
        val requestId = pendingRequestId ?: return
        val result = AddonState.actionResult?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        pendingKey = null
        if (result.success) {
            if (result.action == "install") pendingProjectId?.let(AddonState::markInstalled)
            toast(ToastKind.SUCCESS, "Restart to apply", result.message)
            services.requestInstalled(false)
        } else {
            toast(ToastKind.DANGER, "Couldn't ${result.action}", result.message)
        }
        pendingProjectId = null
    }

    // ---- Drawing helpers ----

    private fun emptyCard(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        VenusDraw.card(g, bounds, VenusTheme.SURFACE, VenusTheme.BORDER)
        VenusEmptyState(bounds)
            .apply {
                this.icon = icon
                this.message = message
                this.subtext = subtext
            }.render(g, font)
    }

    /** The project's Modrinth icon, or a colored square with its first letter until the icon loads. */
    private fun tile(
        g: GuiGraphicsExtractor,
        font: Font,
        x: Int,
        y: Int,
        seed: String,
        title: String,
        iconUrl: String?,
        size: Int = TILE,
    ) {
        if (RemoteImages.draw(g, iconUrl, x, y, size, size, radius = (size / 4).coerceAtLeast(2))) return
        VenusPlayerHead(x, y, seed, size).render(g)
        val letter = title.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        VenusDraw.textCentered(g, font, letter, Bounds(x, y, size, size), VenusTheme.WINDOW, false)
    }

    private fun button(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style = VenusControls.Style.SECONDARY,
        enabled: Boolean = true,
        icon: String? = null,
        onClick: () -> Unit,
    ) {
        VenusControls.button(g, font, bounds, label, hovers.value(key, bounds.contains(mouseX, mouseY)), style, enabled, icon)
        if (enabled) buttons += bounds to onClick
    }

    /** A button for a server action: disabled while another action runs, "..." while its own does. */
    private fun actionButton(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) {
        val running = pendingKey == key
        button(
            g,
            font,
            bounds,
            if (running) "..." else label,
            key,
            mouseX,
            mouseY,
            style,
            enabled && pendingRequestId == null,
            onClick = onClick,
        )
    }

    private fun noun(plural: Boolean): String {
        val base = if (AddonState.info?.kind == "mod") "mod" else "plugin"
        return if (plural) "${base}s" else base
    }

    // ---- Input ----

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        // Buttons drawn later sit on top (row buttons over the row itself).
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
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        val versions = AddonState.versions
        if (versions != null) {
            val rows = versionList ?: return false
            if (!rows.bounds.contains(x, y)) return false
            rows.scroll(-scrollY.toInt(), versions.versions.size)
            return true
        }
        val list = this.list ?: return false
        if (!list.bounds.contains(x, y)) return false
        val count =
            if (tab == Tab.BROWSE) {
                AddonState.search.hits.size + if (AddonState.search.nextOffset != null) 1 else 0
            } else {
                installedEntries().size
            }
        list.scroll(-scrollY.toInt(), count)
        return true
    }

    internal fun currentTab(): Tab = tab

    private fun Bounds.clipTo(area: Bounds): Bounds {
        val top = maxOf(y, area.y)
        val bottom = minOf(this.bottom, area.bottom)
        return Bounds(x, top, width, (bottom - top).coerceAtLeast(0))
    }

    private companion object {
        const val HEADER_HEIGHT = 22
        const val LINE_HEIGHT = 12
        const val ROW_HEIGHT = 32
        const val VERSION_ROW_HEIGHT = 24
        const val TILE = 22
        const val GALLERY_W = 96
        const val GALLERY_H = 54
        const val GALLERY_GAP = 6
        const val GALLERY_RADIUS = 4
        const val GALLERY_ARROW_W = 16

        /** Room the detail card needs below the description to show the gallery and still list versions. */
        const val GALLERY_MIN_SPACE = 170
        const val BUTTON_H = 18
        const val SEARCH_DEBOUNCE_MS = 350L
        const val INFO_TIMEOUT_MS = 6_000L
        val SORTS = listOf("relevance", "downloads", "follows", "newest", "updated")
        val SORT_LABELS =
            mapOf(
                "relevance" to "Relevance",
                "downloads" to "Downloads",
                "follows" to "Follows",
                "newest" to "Newest",
                "updated" to "Updated",
            )

        fun formatCount(value: Long): String =
            when {
                value >= 1_000_000 -> String.format("%.1fM", value / 1_000_000.0)
                value >= 1_000 -> String.format("%.1fk", value / 1_000.0)
                else -> value.toString()
            }

        fun formatBytes(bytes: Long): String =
            when {
                bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
                bytes >= 1024 -> "${bytes / 1024} KB"
                else -> "$bytes B"
            }
    }
}
