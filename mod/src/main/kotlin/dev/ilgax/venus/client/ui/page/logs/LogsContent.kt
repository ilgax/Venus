package dev.ilgax.venus.client.ui.page.logs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Chip
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Spinner
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.focusable
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverBackground
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.onDrag
import dev.ilgax.venus.client.ui.compose.ui.onKey
import dev.ilgax.venus.client.ui.compose.ui.onMouseDown
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.console.ConsoleLevel
import dev.ilgax.venus.protocol.LOG_KIND_CRASH
import dev.ilgax.venus.protocol.LogFileEntry

object LogsFields {
    const val SEARCH = "server_log_search"
}

private const val LEFT_BUTTON = 0
private const val BUTTON_PAD = Space.SM
private const val KIND_W = 44
private const val SIZE_W = 52
private const val DATE_W = 100

/** Below this width the file list leaves the size out. */
private const val NARROW = 340

/** The Logs tab: the tabs, then either the server's log files and crash reports or a page of the open one. */
@Composable
fun LogsContent(
    state: LogsPageState,
    width: Int,
    lineHeight: Int,
    tabs: @Composable () -> Unit,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Column(Mod.fillMaxSize().padding(pad).onKey(global = true, state::onKey)) {
        val file = state.open
        Row(Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
            tabs()
            Spacer(Mod.weight(1f))
            if (state.screen == LogsScreen.READY && file == null) {
                Button("Refresh", state::refresh, style = ButtonStyle.Ghost, horizontalPadding = BUTTON_PAD, enabled = !state.files.loading)
            }
        }
        Spacer(Mod.height(VenusSpacing.SM))
        when (state.screen) {
            LogsScreen.INACTIVE -> Spacer(Mod.fillMaxSize())
            LogsScreen.UNSUPPORTED ->
                Card(Mod.fillWidth().weight(1f)) {
                    EmptyState(
                        "This server's Venus can't show log files",
                        Mod.fillMaxSize(),
                        icon = "console",
                        subtext = "Update Venus on the server to read logs and crash reports",
                    )
                }
            LogsScreen.READY ->
                if (file == null) FileList(state, width - pad * 2) else Viewer(state, file, lineHeight)
        }
    }
}

// ---- The list ----

@Composable
private fun FileList(
    state: LogsPageState,
    width: Int,
) {
    val view = state.files
    val narrow = width < NARROW
    val rowHeight = VenusDimensions.BUTTON_HEIGHT
    Card(Mod.fillWidth().weight(1f).padding(1)) {
        when {
            view.error != null ->
                EmptyState(view.error, Mod.fillMaxSize(), icon = "console", action = "Retry", onAction = state::refresh)
            !view.loaded -> SkeletonList(rowHeight, Mod.fillMaxSize(), leading = false)
            view.files.isEmpty() -> EmptyState("The server has no log files", Mod.fillMaxSize(), icon = "console")
            else -> {
                Row(Mod.fillWidth().height(rowHeight).padding(Space.SM, 0), gap = Space.SM, align = Align.Center) {
                    Text("File", Mod.weight(1f), VenusTheme.TEXT_MUTED)
                    Text("Type", Mod.width(KIND_W), VenusTheme.TEXT_MUTED)
                    if (!narrow) Text("Size", Mod.width(SIZE_W), VenusTheme.TEXT_MUTED)
                    Text("Modified", Mod.width(DATE_W), VenusTheme.TEXT_MUTED)
                }
                LazyColumn(
                    count = view.files.size,
                    itemHeight = rowHeight,
                    mod = Mod.fillWidth().weight(1f),
                    state = state.fileList,
                ) { index ->
                    view.files.getOrNull(index)?.let { FileRow(state, it, narrow) }
                }
            }
        }
    }
}

@Composable
private fun FileRow(
    state: LogsPageState,
    file: LogFileEntry,
    narrow: Boolean,
) {
    val crash = file.kind == LOG_KIND_CRASH
    Row(
        Mod
            .fillMaxSize()
            .padding(Space.SM, 0)
            .focusable()
            .hoverBackground(VenusTheme.HOVER)
            .clickable { if (it == LEFT_BUTTON) state.openFile(file) },
        gap = Space.SM,
        align = Align.Center,
    ) {
        Text(file.name, Mod.weight(1f), VenusTheme.TEXT)
        Row(Mod.width(KIND_W), align = Align.Center) {
            if (crash) {
                Chip(LogsModel.kind(file.kind), VenusTheme.DANGER)
            } else {
                Text(LogsModel.kind(file.kind), Mod, VenusTheme.TEXT_MUTED)
            }
        }
        if (!narrow) Text(LogsModel.size(file.size), Mod.width(SIZE_W), VenusTheme.TEXT_MUTED)
        Text(LogsModel.date(file.modified), Mod.width(DATE_W), VenusTheme.TEXT_MUTED)
    }
}

// ---- One file ----

@Composable
private fun Viewer(
    state: LogsPageState,
    file: LogFileEntry,
    lineHeight: Int,
) {
    val page = state.page
    val crash = file.kind == LOG_KIND_CRASH
    Row(Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        if (!state.pathShown) Button("Back", { state.close() }, style = ButtonStyle.Ghost, horizontalPadding = BUTTON_PAD)
        Text(state.copyNote ?: file.name, Mod.weight(1f), VenusTheme.TEXT_MUTED)
        if (state.selection != null) Button("Copy", state::copySelection, style = ButtonStyle.Ghost, horizontalPadding = BUTTON_PAD)
        if (crash) Button("Copy report", state::copyReport, style = ButtonStyle.Secondary, horizontalPadding = BUTTON_PAD)
    }
    Spacer(Mod.height(Space.SM))
    Row(Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        SegmentedControl(
            labels = ConsoleLevel.entries.map { it.label },
            selected = state.level.ordinal,
            onSelect = { state.selectLevel(ConsoleLevel.entries[it]) },
            mod = Mod.shrink(1f),
        )
        TextField(
            LogsFields.SEARCH,
            state.search,
            state::updateSearch,
            Mod.weight(1f).height(VenusDimensions.BUTTON_HEIGHT),
            status = searchStatus(state),
        )
    }
    Spacer(Mod.height(Space.SM))
    if (crash && state.headline.isNotEmpty()) {
        state.headline.forEachIndexed { index, line ->
            Text(line, Mod.fillWidth(), if (index == 0) VenusTheme.TEXT else VenusTheme.DANGER)
        }
        Spacer(Mod.height(Space.SM))
    }
    Card(
        Mod.fillWidth().weight(1f).padding(1),
        fill = Colors.blend(VenusTheme.WINDOW, VenusTheme.BACKGROUND, 0.5f),
        border = VenusTheme.BORDER,
    ) {
        when {
            state.cancelled -> EmptyState("Search cancelled", Mod.fillMaxSize(), icon = "console")
            page.error != null -> EmptyState(page.error, Mod.fillMaxSize(), icon = "console")
            state.loading -> {
                Column(Mod.fillMaxSize(), gap = Space.SM, align = Align.Center) {
                    Spinner("Reading the file...", Mod.fillWidth().weight(1f))
                    Button("Cancel", state::cancel, style = ButtonStyle.Ghost, horizontalPadding = BUTTON_PAD)
                    Spacer(Mod.height(Space.SM))
                }
            }
            page.lines.isEmpty() && state.filtered ->
                EmptyState("No lines match", Mod.fillMaxSize(), icon = "console", action = "Show all", onAction = state::showAll)
            page.lines.isEmpty() -> EmptyState("The file is empty", Mod.fillMaxSize(), icon = "console")
            else -> Lines(state, lineHeight)
        }
    }
    Spacer(Mod.height(Space.SM))
    Row(Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT), gap = Space.SM, align = Align.Center) {
        val range =
            if (state.loading || state.cancelled) {
                ""
            } else {
                LogsModel.range(page.from, page.lines.size, page.total, state.filtered) + if (page.truncated) " (not all read)" else ""
            }
        Text(range, Mod.weight(1f), if (page.truncated) VenusTheme.WARNING else VenusTheme.TEXT_MUTED)
        PageButton("First", state.canGoOlder, state::first)
        PageButton("Older", state.canGoOlder, state::older)
        PageButton("Newer", state.canGoNewer, state::newer)
        PageButton("End", state.canGoNewer, state::latest)
    }
}

/** The match count beside the search box. */
private fun searchStatus(state: LogsPageState): String? =
    when {
        state.search.isBlank() || state.cancelled -> null
        state.loading -> "Searching"
        state.page.total == 0 -> "None"
        else -> "${state.page.total} found"
    }

@Composable
private fun PageButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(label, onClick, style = ButtonStyle.Ghost, enabled = enabled, horizontalPadding = BUTTON_PAD)
}

@Composable
private fun Lines(
    state: LogsPageState,
    lineHeight: Int,
) {
    val lines = state.page.lines
    LazyColumn(
        count = lines.size,
        itemHeight = lineHeight,
        mod = Mod.fillMaxSize().padding(1, Space.XS, Space.SM, 1),
        state = state.list,
        scrollStep = lineHeight * VenusDimensions.SCROLL_LINES,
    ) { index ->
        lines.getOrNull(index)?.let { raw ->
            val parsed = remember(raw) { LogsModel.parse(raw) }
            val selected = state.isSelected(index)
            Canvas(
                mod =
                    Mod
                        .fillMaxSize()
                        .onMouseDown { _, y, button, modifiers -> if (button == LEFT_BUTTON) state.pressLine(index, y, modifiers) }
                        .onDrag { _, y -> state.dragTo(y, lineHeight) }
                        .hoverable(),
                onDraw = { scope ->
                    val b = scope.bounds
                    scope.canvas.consoleLine(b.x, b.y, b.width, b.height, parsed, selected, scope.hovered)
                },
            )
        }
    }
}
