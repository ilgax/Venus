package dev.ilgax.venus.client.ui.page.addons

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.ImageFit
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.TextAlign
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Chip
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Dropdown
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.MenuItem
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Overlay
import dev.ilgax.venus.client.ui.compose.ui.RemoteImage
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Separator
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.SortHeader
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.StatusButton
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.Title
import dev.ilgax.venus.client.ui.compose.ui.WAIT_REASON
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.foundLabel
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.maxWidth
import dev.ilgax.venus.client.ui.compose.ui.minHeight
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.reveal
import dev.ilgax.venus.client.ui.compose.ui.revealScope
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.ADDON_SOURCE_HANGAR
import dev.ilgax.venus.protocol.AddonGalleryImagePacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledEntryPacket
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.AddonVersionPacket
import dev.ilgax.venus.state.AddonVersionsView

/** The names of the page's native text boxes: what `TextField` asks for and what the page declares. */
object AddonsFields {
    /** The search box that filters the installed jars. */
    const val SEARCH_INSTALLED = "search_installed"

    /** The search box while Browse looks at Modrinth. */
    const val SEARCH_MODRINTH = "search_modrinth"

    /** The search box while Browse looks at Hangar; a second box only so its placeholder can differ. */
    const val SEARCH_HANGAR = "search_hangar"

    /** The search box that belongs to [source]. */
    fun search(source: String): String = if (source == ADDON_SOURCE_HANGAR) SEARCH_HANGAR else SEARCH_MODRINTH
}

private const val LEFT_BUTTON = 0
private const val HEADER_HEIGHT = 22
private const val STATUS_HEIGHT = 14
private val ROW_HEIGHT: Int get() = 32 + VenusDimensions.GROW
private val VERSION_ROW_HEIGHT: Int get() = 24 + VenusDimensions.GROW
private const val TILE = 22
private const val DETAIL_TILE = 32
private val BUTTON_H: Int get() = 18 + VenusDimensions.GROW
private const val ROW_BUTTON_WIDTH = 62
private const val BACK_WIDTH = 64
private const val REFRESH_WIDTH = 70
private const val GALLERY_RADIUS = 4
private const val LIGHTBOX_RADIUS = 6
private const val MAX_VERSION_NUMBER_WIDTH = 110
private const val MAX_VERSION_TEXT_WIDTH = 70
private const val MAX_EXTERNAL_HOST_WIDTH = 120

/**
 * The Plugins / Mods page as Compose: the Browse and Installed lists with their tabs, source,
 * sort and search, a project's detail card with its gallery, large image and versions, and the
 * empty, loading and signed-out states. It looks and behaves like the classic `AddonsPage`;
 * every decision comes from [state]. [width] and [height] are the page's size in GUI pixels and
 * [lineHeight] the font's, which decide how a description wraps and whether the gallery fits.
 */
@Composable
fun AddonsContent(
    state: AddonsState,
    width: Int,
    height: Int,
    lineHeight: Int,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Box(Mod.fillMaxSize().padding(pad)) {
        val noun = AddonsModel.noun(state.info?.kind, plural = true)
        when (state.view) {
            AddonsView.INACTIVE -> Spacer(Mod.fillMaxSize())
            AddonsView.ERROR -> MessageCard(state.infoError.orEmpty(), "plugins", null)
            AddonsView.UNSUPPORTED ->
                MessageCard(
                    "This server's Venus doesn't have this page",
                    "plugins",
                    "Update Venus on the server to browse Modrinth",
                )
            AddonsView.LOADING -> Card(Mod.fillMaxSize()) { SkeletonList(ROW_HEIGHT, listInset().padding(0, Space.SM, 0, 0)) }
            AddonsView.LIST -> state.info?.let { ListView(state, it) }
            AddonsView.DETAIL -> state.versions?.let { DetailView(state, it, width - pad * 2, height - pad * 2, lineHeight) }
        }
    }
}

@Composable
private fun MessageCard(
    message: String,
    icon: String,
    subtext: String?,
) {
    Card(Mod.fillMaxSize()) { EmptyState(message, Mod.fillMaxSize(), icon = icon, subtext = subtext) }
}

// ---- List ----

@Composable
private fun ListView(
    state: AddonsState,
    info: AddonInfoPacket,
) {
    Column(Mod.fillMaxSize()) {
        RestartBanner(state)
        HeaderRow(state, info)
        Spacer(Mod.height(VenusSpacing.SM))
        val found =
            if (state.tab == AddonsTab.BROWSE) {
                foundLabel(state.query, state.search.hits.size, more = state.hasMore)
            } else {
                foundLabel(state.query, state.installedEntries.size)
            }
        val field = if (state.tab == AddonsTab.INSTALLED) AddonsFields.SEARCH_INSTALLED else AddonsFields.search(state.source)
        TextField(field, state.query, state::updateQuery, Mod.fillWidth(), status = found)
        Spacer(Mod.height(VenusSpacing.SM))
        StatusRow(state, info)
        Spacer(Mod.height(VenusSpacing.SM))
        Card(Mod.fillWidth().weight(1f).padding(1)) {
            if (state.tab == AddonsTab.BROWSE) BrowseRows(state, info) else InstalledRows(state, info)
        }
    }
}

@Composable
private fun HeaderRow(
    state: AddonsState,
    info: AddonInfoPacket,
) {
    Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        SegmentedControl(
            labels = AddonsModel.tabLabels(state.installed.entries.size),
            selected = state.tab.ordinal,
            onSelect = { state.switchTab(AddonsTab.entries[it]) },
            mod = Mod.shrink(1f),
        )
        val sources = info.sources
        if (state.tab == AddonsTab.BROWSE && sources.size > 1) {
            SegmentedControl(
                labels = sources.map(AddonsModel::sourceName),
                selected = sources.indexOf(state.source).coerceAtLeast(0),
                onSelect = { state.switchSource(sources[it]) },
                mod = Mod.shrink(1f),
            )
        }
        Spacer(Mod.weight(1f))
        if (state.tab == AddonsTab.BROWSE) {
            Dropdown(
                AddonsModel.SORTS.map(AddonsModel.SORT_LABELS::getValue),
                AddonsModel.SORTS.indexOf(state.sort),
                { state.pickSort(AddonsModel.SORTS[it]) },
                Mod.height(HEADER_HEIGHT),
                label = AddonsModel.sortLabel(state.sort),
            )
            VersionFilter(state.allVersions, info.gameVersion, state::pickAllVersions, HEADER_HEIGHT)
        } else {
            Button("Refresh", state::refreshInstalled, Mod.size(REFRESH_WIDTH, HEADER_HEIGHT), ButtonStyle.Ghost)
        }
    }
}

/** Picks between the server's Minecraft version and every version. */
@Composable
private fun VersionFilter(
    all: Boolean,
    gameVersion: String?,
    onPick: (Boolean) -> Unit,
    height: Int,
) {
    Dropdown(
        listOf(false, true).map { AddonsModel.versionFilterLabel(it, gameVersion) },
        if (all) 1 else 0,
        { onPick(it == 1) },
        Mod.height(height),
    )
}

/** A band across the page while changes wait for a restart, with a way to see them. */
@Composable
private fun RestartBanner(state: AddonsState) {
    val label = AddonsModel.restartLabel(state.pendingChanges) ?: return
    Card(
        Mod.fillWidth().height(BANNER_HEIGHT),
        fill = Colors.withAlpha(VenusTheme.WARNING, BANNER_FILL),
        border = Colors.withAlpha(VenusTheme.WARNING, BANNER_BORDER),
    ) {
        Row(Mod.fillMaxSize().padding(Space.MD, 0), gap = Space.SM, align = Align.Center) {
            Text(label, Mod.weight(1f), VenusTheme.WARNING)
            if (state.tab != AddonsTab.INSTALLED) {
                Button("Show", { state.switchTab(AddonsTab.INSTALLED) }, style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
            }
        }
    }
    Spacer(Mod.height(VenusSpacing.SM))
}

private const val BANNER_HEIGHT = 22
private const val BANNER_FILL = 0.12f
private const val BANNER_BORDER = 0.4f

/** What is browsed or installed, or why installing is off. */
@Composable
private fun StatusRow(
    state: AddonsState,
    info: AddonInfoPacket,
) {
    Row(Mod.fillWidth().height(STATUS_HEIGHT), gap = Space.SM, align = Align.Center) {
        val caption = AddonsModel.statusCaption(info, state.tab, state.search, state.installed, state.source, state.allVersions)
        Text(caption, Mod.weight(1f), VenusTheme.TEXT_DISABLED)
    }
}

@Composable
private fun BrowseRows(
    state: AddonsState,
    info: AddonInfoPacket,
) {
    val search = state.search
    val hits = search.hits
    val count = hits.size + if (state.hasMore) 1 else 0
    if (count == 0) {
        when {
            search.loading -> SkeletonList(ROW_HEIGHT, listInset())
            state.query.isNotBlank() && search.error == null ->
                EmptyState(
                    AddonsModel.browseEmptyText(search, state.query, state.source),
                    Mod.fillMaxSize(),
                    action = "Clear search",
                    onAction = { state.updateQuery("") },
                )
            else -> EmptyState(AddonsModel.browseEmptyText(search, state.query, state.source), Mod.fillMaxSize())
        }
        return
    }
    LazyColumn(count, ROW_HEIGHT, listInset(), state.list, ROW_HEIGHT * VenusDimensions.SCROLL_LINES) { index ->
        if (index >= hits.size) {
            // Reaching this row asks for the next page (see AddonsState.poll).
            Text("Loading more...", Mod.fillWidth().padding(0, (ROW_HEIGHT - 9) / 2), VenusTheme.TEXT_DISABLED, TextAlign.Center)
        } else {
            ProjectRow(state, hits[index], info.canInstall)
        }
    }
}

/** Rows sit inside a little inset, leaving room on the right for the scrollbar. */
private fun listInset(): Mod = Mod.fillMaxSize().padding(Space.XXS, 0, Space.SM, 0)

@Composable
private fun InstalledRows(
    state: AddonsState,
    info: AddonInfoPacket,
) {
    val entries = state.installedEntries
    if (entries.isEmpty()) {
        val installed = state.installed
        val text = AddonsModel.installedEmptyText(installed, state.query, info.kind)
        when {
            !installed.loaded && installed.error == null -> SkeletonList(ROW_HEIGHT, listInset())
            installed.error != null -> EmptyState(text, Mod.fillMaxSize())
            state.query.isNotBlank() -> EmptyState(text, Mod.fillMaxSize(), action = "Clear search", onAction = { state.updateQuery("") })
            else -> EmptyState(text, Mod.fillMaxSize(), action = "Browse", onAction = { state.switchTab(AddonsTab.BROWSE) })
        }
        return
    }
    val manySources = info.sources.size > 1
    Column(Mod.fillMaxSize()) {
        SortHeader(
            listOf(AddonsModel.INSTALLED_NAME),
            state.installedSort,
            { state.installedSort = it },
            Mod.padding(Space.XS, Space.XXS, Space.SM, 0),
            trailing = listOf(AddonsModel.INSTALLED_UPDATES),
            // The Update buttons end before each row's Remove button.
            trailingInset = ROW_BUTTON_WIDTH + Space.SM,
        )
        val inset = Mod.fillWidth().weight(1f).padding(Space.XXS, 0, Space.SM, 0)
        LazyColumn(entries.size, ROW_HEIGHT, inset, state.installedList, ROW_HEIGHT * VenusDimensions.SCROLL_LINES) { index ->
            InstalledRow(state, entries[index], manySources)
        }
    }
}

/** One row of a list: a hover wash behind [content], laid out left to right. A click runs [onClick] when there is one. */
@Composable
private fun RowFrame(
    onClick: (() -> Unit)?,
    menu: (() -> List<MenuItem>)? = null,
    content: @Composable () -> Unit,
) {
    val frame = Mod.fillMaxSize().padding(Space.SM, 0, Space.SM, 0).revealScope()
    val base = if (menu != null) frame.contextMenu(menu) else frame
    val mod = if (onClick != null) base.clickable { if (it == LEFT_BUTTON) onClick() }.hoverable() else base.hoverable()
    Canvas(
        mod = mod,
        direction = Direction.Row,
        gap = Space.SM,
        align = Align.Center,
        onDraw = { scope ->
            if (scope.hoveredWithin) {
                val b = scope.bounds.inset(0, 1)
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
        content = content,
    )
}

@Composable
private fun ProjectRow(
    state: AddonsState,
    project: AddonProjectPacket,
    canInstall: Boolean,
) {
    val copy = LocalCopy.current
    val menu = {
        buildList {
            add(MenuItem("View") { state.openProject(project) })
            if (canInstall && !project.installed && !state.allVersions && state.pendingRequestId == null) {
                add(MenuItem("Install") { state.install(project) })
            }
            add(MenuItem("Copy name") { copy(project.title) })
        }
    }
    RowFrame({ state.openProject(project) }, menu) {
        ProjectTile(project.projectId, project.title, project.iconUrl, TILE)
        Column(Mod.weight(1f).clip(), gap = Space.XS) {
            Row(Mod.fillWidth(), gap = Space.SM) {
                Text(project.title, Mod.shrink(1f))
                Text(AddonsModel.projectByline(project.author, project.downloads), Mod.shrink(1f), VenusTheme.TEXT_DISABLED)
            }
            Text(AddonsModel.oneLine(project.description), Mod.fillWidth(), VenusTheme.TEXT_MUTED)
        }
        // The button area takes clicks even while its button is disabled, so they do not open the project.
        Row(Mod.width(ROW_BUTTON_WIDTH).clickable { }, justify = Justify.Center) {
            when {
                project.installed ->
                    StatusButton("Installed", VenusTheme.SUCCESS, Mod.size(ROW_BUTTON_WIDTH, BUTTON_H), horizontalPadding = 0)
                state.allVersions || !canInstall ->
                    Button("View", { state.openProject(project) }, Mod.size(ROW_BUTTON_WIDTH, BUTTON_H).reveal(), horizontalPadding = 0)
                else ->
                    ActionButton(
                        state,
                        "install:${project.projectId}",
                        "Install",
                        ButtonStyle.Outline,
                        true,
                        { state.install(project) },
                        Mod.size(ROW_BUTTON_WIDTH, BUTTON_H).reveal { state.inUse("install:${project.projectId}") },
                    )
            }
        }
    }
}

@Composable
private fun InstalledRow(
    state: AddonsState,
    entry: AddonInstalledEntryPacket,
    manySources: Boolean,
) {
    val copy = LocalCopy.current
    val menu = {
        buildList {
            if (state.canChange && state.pendingRequestId == null) {
                entry.updateVersion?.let { add(MenuItem(AddonsModel.updateLabel(it)) { state.update(entry) }) }
                if (!entry.protected) add(MenuItem("Remove", danger = true) { state.remove(entry) })
            }
            add(MenuItem("Copy name") { copy(entry.name) })
            add(MenuItem("Copy file name") { copy(entry.file) })
        }
    }
    RowFrame(null, menu) {
        ProjectTile(entry.projectId ?: entry.file, entry.projectTitle ?: entry.name, entry.iconUrl, TILE)
        Column(Mod.weight(1f).clip(), gap = Space.XS) {
            Row(Mod.fillWidth(), gap = Space.SM, align = Align.Center) {
                Text(entry.name, Mod.shrink(1f))
                if (entry.version.isNotBlank()) Text(entry.version, Mod.maxWidth(MAX_VERSION_TEXT_WIDTH).shrink(1f), VenusTheme.TEXT_MUTED)
                AddonsModel.pendingLabel(entry.pending)?.let { Chip(it, VenusTheme.WARNING) }
            }
            Text(AddonsModel.installedSubtitle(entry, manySources), Mod.fillWidth(), VenusTheme.TEXT_DISABLED)
        }
        // Always there: that an update is waiting is news, not just something to click.
        entry.updateVersion?.let { version ->
            ActionButton(
                state,
                "update:${entry.file}",
                AddonsModel.updateLabel(version),
                ButtonStyle.Outline,
                state.canChange,
                { state.update(entry) },
                Mod.height(BUTTON_H),
                reason = lockedReason(state),
                horizontalPadding = 9,
            )
        }
        ActionButton(
            state,
            "remove:${entry.file}",
            "Remove",
            ButtonStyle.Danger,
            state.canChange && !entry.protected,
            { state.remove(entry) },
            Mod.size(ROW_BUTTON_WIDTH, BUTTON_H).reveal { state.inUse("remove:${entry.file}") },
            reason = if (entry.protected) "Venus can't remove itself" else lockedReason(state),
        )
    }
}

/** A button for a server action: disabled while another action runs, a spinner while its own does, then a ✓ or ✗. */
@Composable
private fun ActionButton(
    state: AddonsState,
    key: String,
    label: String,
    style: ButtonStyle,
    enabled: Boolean,
    onClick: () -> Unit,
    mod: Mod,
    horizontalPadding: Int = 0,
    reason: String? = null,
) {
    val running = state.pendingKey == key
    val waiting = !running && state.pendingRequestId != null
    Button(
        label = label,
        onClick = onClick,
        mod = mod,
        style = style,
        enabled = enabled && !waiting,
        horizontalPadding = horizontalPadding,
        disabledReason =
            if (!enabled) {
                reason
            } else if (waiting) {
                WAIT_REASON
            } else {
                null
            },
        busy = running,
        result = state.lastResult?.forKey(key),
    )
}

/** Whether the button with [key] is busy or still flashing how it went, so it stays in view. */
private fun AddonsState.inUse(key: String): Boolean = pendingKey == key || lastResult?.forKey(key)?.flash() != null

/** Why a change button is greyed out on a server that doesn't let this player change its add-ons. */
private fun lockedReason(state: AddonsState): String =
    "You can't change ${AddonsModel.noun(state.info?.kind, plural = true)} on this server"

/** The project's icon, or a colored square with its first letter until the icon loads. */
@Composable
private fun ProjectTile(
    seed: String,
    title: String,
    iconUrl: String?,
    size: Int,
) {
    RemoteImage(iconUrl, Mod.size(size, size), radius = (size / 4).coerceAtLeast(2)) { scope ->
        val b = scope.bounds
        val canvas = scope.canvas
        canvas.playerHead(b.x, b.y, size, seed, true)
        val letter = AddonsModel.tileLetter(title)
        canvas.text(letter, b.x + (size - canvas.width(letter)) / 2, b.y + (size - canvas.lineHeight) / 2 + 1, VenusTheme.WINDOW, size)
    }
}

// ---- Project detail ----

@Composable
private fun DetailView(
    state: AddonsState,
    view: AddonVersionsView,
    innerWidth: Int,
    innerHeight: Int,
    lineHeight: Int,
) {
    val project = view.project
    val info = state.info
    val bodyWidth = innerWidth - 28
    Card(Mod.fillMaxSize()) {
        DetailHead(state, project)
        if (project.description.isNotEmpty()) Description(project.description, bodyWidth)
        if (view.gallery.isNotEmpty() && AddonsModel.galleryFits(innerHeight, lineHeight)) {
            GalleryStrip(state, view.gallery, bodyWidth)
        }
        Separator(Mod.fillWidth().padding(Space.SM, Space.SM))
        Row(Mod.fillWidth().height(BUTTON_H).padding(Space.MD, 0, Space.MD, 0), gap = Space.SM, align = Align.Center) {
            Eyebrow(AddonsModel.versionsTitle(view, info))
            Spacer(Mod.weight(1f))
            if (project.installed) StatusButton("Installed", VenusTheme.SUCCESS, Mod.height(BUTTON_H), horizontalPadding = 9)
            VersionFilter(view.allVersions, info?.gameVersion, state::pickProjectVersions, BUTTON_H)
        }
        Box(
            Mod
                .fillWidth()
                .weight(1f)
                .minHeight(VERSION_ROW_HEIGHT)
                .padding(Space.MD, Space.SM, Space.MD, Space.MD),
        ) {
            VersionRows(state, view)
        }
        val index = state.lightbox?.takeIf { it in view.gallery.indices }
        if (index != null) Lightbox(state, view.gallery, index, innerWidth, innerHeight, lineHeight)
    }
}

/** The tile, title, byline and categories, with the Back button at the right. */
@Composable
private fun DetailHead(
    state: AddonsState,
    project: AddonProjectPacket,
) {
    Row(Mod.fillWidth().padding(Space.MD, Space.MD, Space.MD, 0), gap = Space.MD) {
        ProjectTile(project.projectId, project.title, project.iconUrl, DETAIL_TILE)
        Column(Mod.weight(1f).clip(), gap = Space.XXS) {
            Title(project.title)
            Text(AddonsModel.detailByline(project.author, project.downloads, project.follows), Mod.fillWidth(), VenusTheme.TEXT_MUTED)
            CategoryChips(project.categories)
        }
        if (!state.pathShown) {
            Button("Back", state::closeProject, Mod.size(BACK_WIDTH, VenusDimensions.BUTTON_HEIGHT), ButtonStyle.Ghost, icon = "back")
        }
    }
}

/** The project's categories as chips, as many as fit the width. */
@Composable
private fun CategoryChips(categories: List<String>) {
    Canvas(
        mod = Mod.fillWidth(),
        layoutKey = categories,
        measureHeight = { it.lineHeight + 5 },
        onDraw = { scope ->
            val b = scope.bounds
            var x = b.x
            for (category in categories) {
                val label = AddonsModel.categoryLabel(category)
                val w = scope.canvas.width(label) + 12
                if (x + w >= b.right) break
                scope.canvas.chip(label, x, b.y, VenusTheme.ACCENT_2)
                x += w + 4
            }
        },
    )
}

/** The project's description, wrapped to [textWidth] and cut after three lines. */
@Composable
private fun Description(
    text: String,
    textWidth: Int,
) {
    Canvas(
        mod = Mod.fillWidth().padding(Space.MD, Space.SM, Space.MD, 0),
        layoutKey = text to textWidth,
        measureHeight = { m -> AddonsModel.wrap(text, textWidth, width = m::width).size * (m.lineHeight + 2) },
        onDraw = { scope ->
            val canvas = scope.canvas
            AddonsModel.wrap(text, textWidth, width = canvas::width).forEachIndexed { i, line ->
                canvas.text(line, scope.inner.x, scope.inner.y + i * (canvas.lineHeight + 2), VenusTheme.TEXT, textWidth)
            }
        },
    )
}

/** A row of gallery thumbnails, with arrows when they don't all fit. Clicking one opens it large. */
@Composable
private fun GalleryStrip(
    state: AddonsState,
    gallery: List<AddonGalleryImagePacket>,
    areaWidth: Int,
) {
    val arrows = AddonsModel.galleryHasArrows(gallery.size, areaWidth)
    val visible = AddonsModel.galleryVisible(areaWidth, arrows)
    val offset = AddonsModel.clampGalleryOffset(state.galleryOffset, gallery.size, visible)
    Box(Mod.fillWidth().padding(Space.MD, Space.SM, Space.MD, 0)) {
        Row(Mod.fillWidth().height(AddonsModel.GALLERY_H), align = Align.Center) {
            if (arrows) {
                Button(
                    "<",
                    { state.scrollGallery(-1, gallery.size, visible) },
                    Mod.size(AddonsModel.GALLERY_ARROW_W, BUTTON_H),
                    ButtonStyle.Ghost,
                    enabled = offset > 0,
                    horizontalPadding = 0,
                )
                Spacer(Mod.width(Space.XS))
            }
            gallery.drop(offset).take(visible).forEachIndexed { i, image ->
                if (i > 0) Spacer(Mod.width(AddonsModel.GALLERY_GAP))
                GalleryThumb(state, image, offset + i)
            }
            Spacer(Mod.weight(1f))
            if (arrows) {
                Button(
                    ">",
                    { state.scrollGallery(1, gallery.size, visible) },
                    Mod.size(AddonsModel.GALLERY_ARROW_W, BUTTON_H),
                    ButtonStyle.Ghost,
                    enabled = offset + visible < gallery.size,
                    horizontalPadding = 0,
                )
            }
        }
    }
}

@Composable
private fun GalleryThumb(
    state: AddonsState,
    image: AddonGalleryImagePacket,
    index: Int,
) {
    Canvas(
        mod =
            Mod
                .size(AddonsModel.GALLERY_W, AddonsModel.GALLERY_H)
                .clickable { if (it == LEFT_BUTTON) state.openLightbox(index) }
                .hoverable(),
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            if (!canvas.remoteImage(image.url, b.x, b.y, b.width, b.height, GALLERY_RADIUS, ImageFit.Cover)) {
                canvas.box(b.x, b.y, b.width, b.height, GALLERY_RADIUS, VenusTheme.RAISED)
            }
            if (scope.hovered && state.lightbox == null) {
                canvas.box(b.x, b.y, b.width, b.height, GALLERY_RADIUS, 0, 0, VenusTheme.ACCENT)
            }
        },
    )
}

/** One gallery image filling the detail card. A click anywhere but on a button closes it. */
@Composable
private fun Lightbox(
    state: AddonsState,
    gallery: List<AddonGalleryImagePacket>,
    index: Int,
    innerWidth: Int,
    innerHeight: Int,
    lineHeight: Int,
) {
    val image = gallery[index]
    val (boxWidth, boxHeight) = AddonsModel.lightboxSize(innerWidth, innerHeight, lineHeight)
    Overlay(onClick = state::closeLightbox) {
        Column(Mod.fillMaxSize()) {
            Row(Mod.fillWidth().padding(0, Space.XS, Space.XS, 0), justify = Justify.End) {
                Button("Close", state::closeLightbox, Mod.size(BACK_WIDTH, BUTTON_H), ButtonStyle.Ghost, icon = "close")
            }
            Row(Mod.fillWidth().weight(1f), gap = Space.SM, justify = Justify.Center, align = Align.Center) {
                if (gallery.size > 1) {
                    Button("<", { state.stepLightbox(-1) }, Mod.size(AddonsModel.GALLERY_ARROW_W, BUTTON_H), horizontalPadding = 0)
                }
                RemoteImage(image.url, Mod.size(boxWidth, boxHeight), LIGHTBOX_RADIUS, ImageFit.Contain) { scope ->
                    val b = scope.bounds
                    scope.canvas.spinner(b.centerX, b.centerY, VenusTheme.TEXT_MUTED)
                }
                if (gallery.size > 1) {
                    Button(">", { state.stepLightbox(1) }, Mod.size(AddonsModel.GALLERY_ARROW_W, BUTTON_H), horizontalPadding = 0)
                }
            }
            Text(
                AddonsModel.lightboxCaption(image, index, gallery.size),
                Mod.fillWidth().padding(Space.MD, 0, Space.MD, Space.SM),
                VenusTheme.TEXT_MUTED,
                TextAlign.Center,
            )
        }
    }
}

@Composable
private fun VersionRows(
    state: AddonsState,
    view: AddonVersionsView,
) {
    val versions = view.versions
    if (versions.isEmpty()) {
        if (view.loading) {
            SkeletonList(ROW_HEIGHT, Mod.fillMaxSize(), leading = false)
        } else {
            EmptyState(AddonsModel.versionsEmptyText(view, state.info), Mod.fillMaxSize())
        }
        return
    }
    LazyColumn(
        versions.size,
        VERSION_ROW_HEIGHT,
        Mod.fillMaxSize().padding(0, 0, Space.SM, 0),
        state.versionList,
        VERSION_ROW_HEIGHT * VenusDimensions.SCROLL_LINES,
    ) { index ->
        VersionRow(state, view.project, versions[index])
    }
}

@Composable
private fun VersionRow(
    state: AddonsState,
    project: AddonProjectPacket,
    version: AddonVersionPacket,
) {
    val channelColor =
        when (version.channel) {
            "release" -> VenusTheme.SUCCESS
            "beta" -> VenusTheme.WARNING
            else -> VenusTheme.DANGER
        }
    RowFrame(null) {
        Text(version.number, Mod.maxWidth(MAX_VERSION_NUMBER_WIDTH).shrink(1f))
        Chip(AddonsModel.channelLabel(version.channel), channelColor)
        Text(AddonsModel.versionDetails(version), Mod.weight(1f), VenusTheme.TEXT_DISABLED)
        val externalHost = version.externalHost
        if (externalHost != null) {
            // Hangar only links to it, so there is nothing for the server to download.
            Text("On $externalHost", Mod.maxWidth(MAX_EXTERNAL_HOST_WIDTH), VenusTheme.TEXT_MUTED)
        } else {
            ActionButton(
                state,
                "install:${version.id}",
                "Install",
                ButtonStyle.Outline,
                state.canChange && !project.installed,
                { state.installVersion(project, version) },
                Mod.size(ROW_BUTTON_WIDTH, BUTTON_H).reveal { state.inUse("install:${version.id}") },
                reason = if (project.installed) "Already installed" else lockedReason(state),
            )
        }
    }
}
