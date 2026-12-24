package dev.ilgax.venus.client.ui.page.files

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Dropdown
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Spinner
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.fullText
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.minHeight
import dev.ilgax.venus.client.ui.compose.ui.minWidth
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.FILE_CONFLICT_KEEP_BOTH
import dev.ilgax.venus.protocol.FILE_CONFLICT_REPLACE
import dev.ilgax.venus.protocol.FILE_CONFLICT_SKIP
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_CANCELLED
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_FILES
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_RESULTS
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_TIME
import dev.ilgax.venus.protocol.FILE_TASK_COPY
import dev.ilgax.venus.protocol.FILE_TASK_DELETE
import dev.ilgax.venus.protocol.FILE_TASK_MOVE
import dev.ilgax.venus.protocol.FILE_TASK_UNZIP
import dev.ilgax.venus.protocol.FILE_TASK_ZIP
import dev.ilgax.venus.protocol.FileSearchHit
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.state.FileSearchView

private val TOOL_HEIGHT: Int get() = 16 + VenusDimensions.GROW
private val FORM_BUTTON_HEIGHT: Int get() = 20 + VenusDimensions.GROW
private const val FORM_BUTTON_WIDTH = 66

/** The room the question or form needs in place of the folder list. */
internal const val TOOL_CARD_MIN_HEIGHT = 86

private const val NOTHING_PICKED = "Select something first"
private const val READ_ONLY = "This root is read-only"

/** Copy, Cut, Paste, Copy to, Move to, Zip, Unzip and Search. */
@Composable
internal fun ToolsRow(state: FilesState) {
    val tools = state.fileTools
    val targets = tools.targets()
    val writable = state.selectedRoot?.writable == true
    val some = targets.isNotEmpty()
    val zip = targets.singleOrNull()?.endsWith(".zip", ignoreCase = true) == true && state.selectedKind == "file"
    Row(Mod.fillWidth().height(TOOL_HEIGHT), gap = Space.XXS) {
        ToolButton(tools, "Copy", tools::copy, some, NOTHING_PICKED)
        ToolButton(tools, "Cut", tools::cut, some && writable, if (writable) NOTHING_PICKED else READ_ONLY)
        ToolButton(tools, "Paste", tools::paste, tools.clipboard != null && writable, if (writable) "Nothing copied" else READ_ONLY)
        val anyWritable = state.roots.any { it.writable }
        ToolButton(
            tools,
            "Copy to…",
            { tools.openPanel(FILE_TASK_COPY) },
            some && anyWritable,
            if (anyWritable) NOTHING_PICKED else "No root is writable",
        )
        ToolButton(tools, "Move to…", { tools.openPanel(FILE_TASK_MOVE) }, some && writable, if (writable) NOTHING_PICKED else READ_ONLY)
        ToolButton(tools, "Zip", { tools.openPanel(FILE_TASK_ZIP) }, some && writable, if (writable) NOTHING_PICKED else READ_ONLY)
        ToolButton(tools, "Unzip", { tools.openPanel(FILE_TASK_UNZIP) }, zip && writable, if (writable) "Select a zip file" else READ_ONLY)
        ToolButton(tools, "Search", tools::openSearch, true, "")
    }
}

@Composable
private fun ToolButton(
    tools: FileToolsState,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    reason: String,
) {
    Button(
        label,
        onClick,
        Mod.weight(1f).minWidth(24).height(TOOL_HEIGHT),
        ButtonStyle.Ghost,
        enabled = enabled && tools.supported,
        horizontalPadding = 2,
        disabledReason = if (tools.supported) reason else FileToolsState.NEEDS_NEWER,
    )
}

/** The running operation in the header: what it has done, a bar, and Cancel. */
@Composable
internal fun TaskStatus(state: FilesState) {
    val tools = state.fileTools
    val run = tools.running ?: return
    val packet = tools.progress
    val text = taskSummary(run.request.operation, packet)
    val fraction =
        packet?.let {
            when {
                it.totalBytes > 0 -> (it.bytes.toFloat() / it.totalBytes).coerceIn(0f, 1f)
                it.totalFiles > 0 -> (it.files.toFloat() / it.totalFiles).coerceIn(0f, 1f)
                else -> null
            }
        }
    Canvas(
        mod = Mod.weight(1f).height(TOOL_HEIGHT),
        layoutKey = text,
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val w = minOf(canvas.width(text), b.width)
            canvas.text(text, b.right - w, b.y + 2, VenusTheme.TEXT_MUTED, w)
            if (fraction != null) canvas.progress(b.right - w, b.y + canvas.lineHeight + 3, w, 2, fraction, VenusTheme.ACCENT)
        },
    )
    Button("Cancel", tools::cancelRunning, Mod.height(TOOL_HEIGHT), style = ButtonStyle.Danger, horizontalPadding = 8)
}

/** "Copying 3/10 files, 1.0 MiB of 4.0 MiB". */
internal fun taskSummary(
    operation: String,
    packet: FileTaskPacket?,
): String {
    val verb =
        when (operation) {
            FILE_TASK_COPY -> "Copying"
            FILE_TASK_MOVE -> "Moving"
            FILE_TASK_ZIP -> "Zipping"
            FILE_TASK_UNZIP -> "Unzipping"
            FILE_TASK_DELETE -> "Deleting"
            else -> "Working"
        }
    if (packet == null || packet.totalFiles == 0) return "$verb…"
    val size =
        if (packet.totalBytes >
            0
        ) {
            ", ${FilesModel.formatBytes(packet.bytes)} of ${FilesModel.formatBytes(packet.totalBytes)}"
        } else {
            ""
        }
    return "$verb ${packet.files}/${packet.totalFiles} files$size"
}

@Composable
internal fun ConflictCard(
    state: FilesState,
    prompt: ConflictPrompt,
    mod: Mod,
) {
    val tools = state.fileTools
    Card(mod.padding(Space.SM)) {
        Column(Mod.fillMaxSize(), gap = Space.XS) {
            Text("${prompt.name} already exists there. (${prompt.index + 1} of ${prompt.names.size})", Mod.fillWidth(), VenusTheme.TEXT)
            Text("Replacing a folder removes everything in it.", Mod.fillWidth(), VenusTheme.TEXT_MUTED)
            Switch(prompt.applyAll, tools::toggleApplyAll, label = "Apply to all")
            Spacer(Mod.weight(1f))
            Row(Mod.fillWidth().height(FORM_BUTTON_HEIGHT), gap = Space.XS) {
                val size = Mod.width(FORM_BUTTON_WIDTH).height(FORM_BUTTON_HEIGHT)
                Button("Cancel", tools::dropConflict, size, ButtonStyle.Ghost)
                Spacer(Mod.weight(1f))
                Button("Skip", { tools.answer(FILE_CONFLICT_SKIP) }, size)
                Button("Keep both", { tools.answer(FILE_CONFLICT_KEEP_BOTH) }, size, ButtonStyle.Primary)
                Button("Replace", { tools.answer(FILE_CONFLICT_REPLACE) }, size, ButtonStyle.Danger)
            }
        }
    }
}

@Composable
internal fun ToolPanelCard(
    state: FilesState,
    panel: ToolPanel,
    mod: Mod,
) {
    val tools = state.fileTools
    val what = FileToolsState.countLabel(panel.paths)
    val (title, action) =
        when (panel.operation) {
            FILE_TASK_COPY -> "Copy $what to this folder (empty = top of the root)" to "Copy"
            FILE_TASK_MOVE -> "Move $what to this folder (empty = top of the root)" to "Move"
            FILE_TASK_ZIP -> "Zip $what into a new file here" to "Zip"
            else -> "Unzip $what into a new folder" to "Unzip"
        }
    Card(mod.padding(Space.SM)) {
        Column(Mod.fillMaxSize(), gap = Space.XS) {
            Text(title, Mod.fillWidth(), VenusTheme.TEXT)
            Row(Mod.fillWidth().height(VenusDimensions.INPUT_HEIGHT), gap = Space.XS) {
                if (panel.roots.isNotEmpty()) {
                    Dropdown(
                        panel.roots.map { it.label },
                        panel.destinationRoot,
                        tools::pickDestinationRoot,
                        Mod.width(ROOT_PICK_WIDTH).height(VenusDimensions.INPUT_HEIGHT),
                    )
                }
                TextField(
                    FilesFields.TOOL_TARGET,
                    panel.input,
                    tools::updatePanel,
                    Mod.weight(1f).height(VenusDimensions.INPUT_HEIGHT),
                )
            }
            Spacer(Mod.weight(1f))
            Row(Mod.fillWidth().height(FORM_BUTTON_HEIGHT), gap = Space.XS) {
                val size = Mod.width(FORM_BUTTON_WIDTH).height(FORM_BUTTON_HEIGHT)
                Button("Cancel", tools::closePanel, size, ButtonStyle.Ghost)
                Spacer(Mod.weight(1f))
                Button(action, tools::submitPanel, size, ButtonStyle.Primary)
            }
        }
    }
}

private const val ROOT_PICK_WIDTH = 90

/** The search box, its Names / Contents choice and the matches. */
@Composable
internal fun SearchView(
    state: FilesState,
    mod: Mod,
) {
    val tools = state.fileTools
    val results = tools.results
    Column(mod, gap = VenusSpacing.SM) {
        val inputHeight = VenusDimensions.INPUT_HEIGHT
        Row(Mod.fillWidth().height(inputHeight), gap = Space.XS, align = Align.Center) {
            TextField(FilesFields.SEARCH, tools.query, tools::updateQuery, Mod.weight(1f).height(inputHeight))
            SegmentedControl(SEARCH_MODES, if (tools.searchContents) 1 else 0, tools::selectMode)
            val size = Mod.width(SEARCH_BUTTON_WIDTH).height(inputHeight)
            if (tools.searching) {
                Button("Stop", tools::stopSearch, size, ButtonStyle.Danger, horizontalPadding = 4)
            } else {
                Button("Search", tools::search, size, ButtonStyle.Primary, horizontalPadding = 4)
            }
            Button("Close", tools::closeSearch, size, ButtonStyle.Ghost, horizontalPadding = 4)
        }
        Text(searchStatus(results, state.currentPath), Mod.fillWidth(), VenusTheme.TEXT_MUTED)
        Card(
            Mod
                .fillWidth()
                .weight(1f)
                .minHeight(TOOL_CARD_MIN_HEIGHT)
                .padding(1),
        ) {
            when {
                results == null -> EmptyState("Searches this folder and the folders in it", Mod.fillMaxSize(), icon = "folder")
                results.hits.isEmpty() ->
                    if (results.done) {
                        EmptyState("No matches", Mod.fillMaxSize(), icon = "folder")
                    } else {
                        Spinner("Searching", Mod.fillMaxSize())
                    }
                else -> {
                    val rowHeight = VenusDimensions.ROW_HEIGHT
                    LazyColumn(
                        count = results.hits.size,
                        itemHeight = rowHeight,
                        mod = Mod.fillMaxSize().padding(Space.XXS, 0, Space.SM, 0),
                        state = tools.resultList,
                        scrollStep = rowHeight * VenusDimensions.SCROLL_LINES,
                    ) { index ->
                        results.hits.getOrNull(index)?.let { hit -> HitRow(hit) { tools.openHit(hit) } }
                    }
                }
            }
        }
    }
}

private val SEARCH_MODES = listOf("Names", "Contents")
private const val SEARCH_BUTTON_WIDTH = 46

/** What the search has done: how many matches, why it stopped early and what it passed over. */
internal fun searchStatus(
    results: FileSearchView?,
    folder: String,
): String {
    if (results == null) return "In /$folder"
    val count = results.hits.size
    val found = "$count match${if (count == 1) "" else "es"}"
    if (!results.done) return "Searching… $found"
    val stopped =
        when (results.stopped) {
            FILE_SEARCH_STOPPED_RESULTS -> ", stopped at the result limit"
            FILE_SEARCH_STOPPED_TIME -> ", stopped at the time limit"
            FILE_SEARCH_STOPPED_FILES -> ", stopped at the file limit"
            FILE_SEARCH_STOPPED_CANCELLED -> ", stopped"
            else -> ""
        }
    val skipped =
        listOf(results.skippedBinary to "binary", results.skippedLarge to "too large", results.skippedUnreadable to "unreadable")
            .filter { it.first > 0 }
            .joinToString(", ") { "${it.first} ${it.second}" }
    return found + stopped + if (skipped.isEmpty()) "" else ". Skipped $skipped"
}

@Composable
private fun HitRow(
    hit: FileSearchHit,
    onClick: () -> Unit,
) {
    val where = if (hit.line > 0) "${hit.path}:${hit.line}" else hit.path
    Canvas(
        mod =
            Mod
                .fillMaxSize()
                .clickable { if (it == 0) onClick() }
                .hoverable()
                .fullText { measurer, b ->
                    "$where  ${hit.snippet}".takeIf { measurer.width(it) > b.width - 30 }
                },
        onDraw = { scope -> drawHit(scope, hit, where) },
    )
}

private fun drawHit(
    scope: DrawScope,
    hit: FileSearchHit,
    where: String,
) {
    val canvas = scope.canvas
    val b = scope.bounds.inset(0, 1)
    if (scope.hovered) canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
    val color = if (hit.kind == "directory") VenusTheme.ACCENT else VenusTheme.TEXT_MUTED
    canvas.icon(FilesModel.iconFor(hit.kind), b.x + 8, b.centerY - NodeCanvas.ICON_SIZE / 2, color)
    val textY = b.y + (b.height - canvas.lineHeight) / 2 + 1
    val room = (b.width - 30).coerceAtLeast(0)
    // The path keeps at least half the row; a short one leaves the rest to the line it matched.
    val pathWidth = minOf(canvas.width(where), if (hit.snippet.isEmpty()) room else room / 2)
    canvas.text(where, b.x + 22, textY, Colors.blend(VenusTheme.TEXT, VenusTheme.TEXT_MUTED, 0.15f), pathWidth)
    if (hit.snippet.isNotEmpty()) {
        canvas.text(hit.snippet, b.x + 30 + pathWidth, textY, VenusTheme.TEXT_DISABLED, (room - pathWidth - 8).coerceAtLeast(0))
    }
}
