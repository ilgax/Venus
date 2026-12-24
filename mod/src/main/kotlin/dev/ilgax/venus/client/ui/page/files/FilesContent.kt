package dev.ilgax.venus.client.ui.page.files

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.CodeEditor
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Dropdown
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.MenuItem
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Spinner
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.fillHeight
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.fullText
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.keepClear
import dev.ilgax.venus.client.ui.compose.ui.minHeight
import dev.ilgax.venus.client.ui.compose.ui.minWidth
import dev.ilgax.venus.client.ui.compose.ui.onKey
import dev.ilgax.venus.client.ui.compose.ui.onMouseDown
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.saveShortcut
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.tooltip
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.compose.ui.widthPercent
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.FILE_TASK_COPY
import dev.ilgax.venus.protocol.FILE_TASK_MOVE
import dev.ilgax.venus.protocol.FILE_TASK_UNZIP
import dev.ilgax.venus.protocol.FILE_TASK_ZIP
import dev.ilgax.venus.protocol.FileEntryPacket
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.state.FileTransferView

/** The names of the page's native text boxes: what `TextField` asks for and what the page declares. */
object FilesFields {
    const val PATH = "path"
    const val DESTINATION = "destination"
    const val LOCAL = "local"
    const val ROOT_NAME = "root_name"
    const val ROOT_PATH = "root_path"
    const val TOOL_TARGET = "file_target"
    const val SEARCH = "file_search"
}

private const val LEFT_BUTTON = 0

/** Height of the title row; the controls start 4 px under it. */
private const val HEADER_HEIGHT = 20
private const val HEADER_GAP = Space.XS
private val ACTION_HEIGHT: Int get() = 22 + VenusDimensions.GROW
private const val ACTION_GAP = Space.XS
private const val MIN_ACTION_WIDTH = 42
private const val ROOT_BUTTON_WIDTH = 90
private const val SMALL_BUTTON_WIDTH = 54
private const val MIN_LIST_HEIGHT = 60
private const val PREVIEW_HEIGHT = 12

/** Longest root label that still leaves room for the folder icon on the root button. */
private const val ROOT_ICON_MAX_LABEL = 10

/** Room under the editor for its character counter. */
private const val EDITOR_FOOTER = 18
private const val MIN_EDITOR_HEIGHT = 80
private const val FORM_LABEL_HEIGHT = 9
private const val FORM_GAP = Space.SM

/** Rows sit inside a little inset, leaving room on the right for the scrollbar. */
private const val LIST_PAD_LEFT = Space.XXS
private const val LIST_PAD_RIGHT = Space.SM

/**
 * The Files page as Compose: the folder list with its breadcrumb, root button, path, destination
 * and local boxes and action buttons, the editor, the root setup, and the empty and signed-out
 * states. It looks and behaves like the classic `FilesPage`; every decision comes from [state].
 * The text boxes are native widgets the page lays over their `TextField` nodes; the file editor is
 * Venus's own `CodeEditor`.
 */
@Composable
fun FilesContent(state: FilesState) {
    Box(Mod.fillMaxSize().padding(VenusDimensions.CONTENT_PADDING)) {
        when (state.view) {
            FilesView.EDITOR -> EditorView(state)
            FilesView.SETUP -> SetupView(state)
            FilesView.BROWSER -> BrowserView(state)
            FilesView.INACTIVE -> Spacer(Mod.fillMaxSize())
            FilesView.UNAVAILABLE ->
                if (state.rootsLoaded) {
                    MessageView("File access is disabled", "folder", "Add a root under files.roots in the server's config.yml")
                } else {
                    Spinner("Loading file roots", Mod.fillMaxSize())
                }
        }
    }
}

/** Why Remove and New wait in the roots setup. */
private const val PICK_ROOT = "Pick a root in the list first"

// ---- Empty states ----

@Composable
private fun MessageView(
    message: String,
    icon: String,
    subtext: String?,
) {
    Column(Mod.fillMaxSize()) {
        Row(Mod.fillWidth().height(HEADER_HEIGHT), align = Align.Center) { Eyebrow(TITLE, VenusTheme.TEXT) }
        EmptyState(message, Mod.fillWidth().weight(1f), icon = icon, subtext = subtext)
    }
}

private const val TITLE = "Files"

// ---- Browser ----

@Composable
private fun BrowserView(state: FilesState) {
    val tools = state.fileTools
    Column(Mod.fillMaxSize().onKey(global = true, tools::key)) {
        Header(state)
        Spacer(Mod.height(HEADER_GAP))
        if (tools.searchOpen) {
            SearchView(state, Mod.fillWidth().weight(1f))
            return@Column
        }
        ControlsRow(state)
        state.pathError?.let { Text(it, Mod.fillWidth().padding(0, Space.XXS, 0, 0), VenusTheme.DANGER) }
        Spacer(Mod.height(Space.XS))
        ToolsRow(state)
        Spacer(Mod.height(Space.XS))
        val prompt = tools.conflict
        val panel = tools.panel
        val card = Mod.fillWidth().weight(1f)
        when {
            prompt != null -> ConflictCard(state, prompt, card.minHeight(TOOL_CARD_MIN_HEIGHT))
            panel != null -> ToolPanelCard(state, panel, card.minHeight(TOOL_CARD_MIN_HEIGHT))
            else -> EntriesCard(state, card.minHeight(MIN_LIST_HEIGHT))
        }
        Spacer(Mod.height(VenusSpacing.SM))
        Row(Mod.fillWidth().height(VenusDimensions.INPUT_HEIGHT), gap = VenusSpacing.SM) {
            TextField(
                FilesFields.DESTINATION,
                state.destinationInput,
                state::updateDestination,
                Mod.weight(1f).height(VenusDimensions.INPUT_HEIGHT),
            )
            TextField(FilesFields.LOCAL, state.localInput, state::updateLocal, Mod.weight(1f).height(VenusDimensions.INPUT_HEIGHT))
        }
        val preview = state.localPreview
        Text(
            if (preview.isEmpty()) "" else "Local: $preview",
            Mod.fillWidth().height(PREVIEW_HEIGHT).padding(0, Space.XXS, 0, 0),
            VenusTheme.TEXT_DISABLED,
        )
        Spacer(Mod.height(HEADER_GAP))
        ActionRow(state)
        Spacer(Mod.height(VenusSpacing.SM))
    }
}

/** The title, the breadcrumb (each folder in it opens that folder) and the transfer status. */
@Composable
private fun Header(state: FilesState) {
    Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        Eyebrow(TITLE, VenusTheme.TEXT)
        val crumbs = state.crumbs
        Row(Mod.weight(1f).clip(), gap = Space.XS, align = Align.Center) {
            crumbs.forEachIndexed { index, crumb ->
                if (index > 0) Text("/", color = VenusTheme.TEXT_DISABLED)
                CrumbLabel(crumb, index == crumbs.lastIndex) { state.navigate(crumb.path) }
            }
        }
        val picked = state.fileTools.picked.selected.size
        if (picked > 1) Text("$picked selected", color = VenusTheme.TEXT_MUTED)
        if (state.fileTools.running != null) {
            TaskStatus(state)
        } else {
            state.transfer?.let { TransferStatus(it, state::cancelRunningTransfer) }
        }
    }
}

@Composable
private fun CrumbLabel(
    crumb: Crumb,
    last: Boolean,
    onClick: () -> Unit,
) {
    val mod = if (last) Mod else Mod.clickable { if (it == LEFT_BUTTON) onClick() }.hoverable()
    Canvas(
        mod = mod,
        layoutKey = crumb.label,
        measureWidth = { it.width(crumb.label) },
        measureHeight = { it.lineHeight },
        onDraw = { scope ->
            val b = scope.bounds
            val base = if (last) VenusTheme.TEXT_MUTED else VenusTheme.TEXT_DISABLED
            scope.canvas.text(crumb.label, b.x, b.y, if (scope.hovered) VenusTheme.TEXT else base, b.width)
        },
    )
}

@Composable
private fun TransferStatus(
    transfer: FileTransferView,
    onCancel: () -> Unit,
) {
    val text = FilesModel.transferSummary(transfer)
    val progress = FilesModel.transferProgress(transfer)
    Canvas(
        mod = Mod.fillHeight().shrink(1f),
        layoutKey = text,
        measureWidth = { it.width(text) },
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val w = minOf(canvas.width(text), b.width)
            canvas.text(text, b.right - w, b.y + 2, VenusTheme.TEXT_MUTED, w)
            if (progress != null) canvas.progress(b.right - w, b.y + canvas.lineHeight + 3, w, 2, progress, VenusTheme.ACCENT)
        },
    )
    if (transfer.status == "running") {
        Button("Cancel", onCancel, Mod.height(CANCEL_HEIGHT), style = ButtonStyle.Danger, horizontalPadding = 8)
    }
}

private val CANCEL_HEIGHT: Int get() = 18 + VenusDimensions.GROW

@Composable
private fun ControlsRow(state: FilesState) {
    val inputHeight = VenusDimensions.INPUT_HEIGHT
    Row(Mod.fillWidth().height(inputHeight), gap = Space.XS) {
        val roots = state.roots
        val label = state.selectedRoot?.label ?: "Root"
        Dropdown(
            roots.map { it.label },
            roots.indexOf(state.selectedRoot),
            { state.pickRoot(roots[it].id) },
            Mod.width(ROOT_BUTTON_WIDTH).height(inputHeight),
            label = label,
            icon = if (label.length <= ROOT_ICON_MAX_LABEL) "folder" else null,
        )
        TextField(
            FilesFields.PATH,
            state.pathInput,
            state::updatePath,
            Mod.weight(1f).height(inputHeight),
            error = state.pathError != null,
        )
        val small = Mod.width(SMALL_BUTTON_WIDTH).height(inputHeight)
        Button(
            "Roots",
            state::openRootSetup,
            small,
            ButtonStyle.Ghost,
            enabled = state.canManage,
            disabledReason = "You can't manage roots on this server",
        )
        Button("Refresh", state::refresh, small, ButtonStyle.Ghost)
        Button("Up", state::up, small, ButtonStyle.Ghost)
    }
}

@Composable
private fun EntriesCard(
    state: FilesState,
    mod: Mod,
) {
    Card(mod.padding(1)) {
        val entries = state.entries
        if (entries.isEmpty()) {
            EmptyState("Directory is empty", Mod.fillMaxSize(), icon = "folder")
        } else {
            val rowHeight = VenusDimensions.ROW_HEIGHT
            val copy = LocalCopy.current
            LazyColumn(
                count = entries.size,
                itemHeight = rowHeight,
                mod = Mod.fillMaxSize().padding(LIST_PAD_LEFT, 0, LIST_PAD_RIGHT, 0),
                state = state.list,
                scrollStep = rowHeight * VenusDimensions.SCROLL_LINES,
            ) { index ->
                entries.getOrNull(index)?.let { entry ->
                    val selected = entry.path == state.selectedPath || entry.path in state.fileTools.picked.selected
                    EntryRow(entry, selected, { entryMenu(state, entry, copy) }) { state.click(entry, it) }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(
    entry: FileEntryPacket,
    selected: Boolean,
    menu: () -> List<MenuItem>,
    onClick: (modifiers: Int) -> Unit,
) {
    Canvas(
        mod =
            Mod
                .fillMaxSize()
                .onMouseDown { _, _, button, modifiers -> if (button == LEFT_BUTTON) onClick(modifiers) }
                .hoverable()
                .contextMenu(menu)
                .fullText { measurer, b -> entry.name.takeIf { measurer.width(it) > entryNameWidth(b, measurer, entry) } },
        onDraw = { scope -> drawEntry(scope, entry, selected) },
    )
}

/** The room a row of [b]'s width leaves for the entry's name beside its icon and size. */
private fun entryNameWidth(
    b: Bounds,
    measurer: TextMeasurer,
    entry: FileEntryPacket,
): Int = (b.width - 40 - measurer.width(FilesModel.sizeLabel(entry))).coerceAtLeast(0)

/** The right-click menu of [entry]; opening it chooses the entry, since the actions work on the chosen one. */
private fun entryMenu(
    state: FilesState,
    entry: FileEntryPacket,
    copy: (String) -> Unit,
): List<MenuItem> {
    val tools = state.fileTools
    val picked = tools.picked.selected
    if (entry.path in picked && picked.size > 1) return bulkMenu(state)
    if (entry.path != state.selectedPath) tools.picked.clear()
    // Choosing it again would clear the destination typed for Move.
    val chosen = entry.path == state.selectedPath
    if (!chosen) state.select(entry)
    val folder = entry.kind == "directory"
    return buildList {
        if (folder || entry.editable) add(MenuItem("Open", onClick = state::open))
        if (!folder) add(MenuItem("Download", onClick = state::download))
        if (chosen) add(MenuItem("Move to destination", onClick = state::move))
        if (tools.supported) {
            val writable = state.selectedRoot?.writable == true
            add(MenuItem("Copy", onClick = tools::copy))
            if (writable) add(MenuItem("Cut", onClick = tools::cut))
            if (writable && tools.clipboard != null) add(MenuItem("Paste", onClick = tools::paste))
            add(MenuItem("Copy to…") { tools.openPanel(FILE_TASK_COPY) })
            if (writable) add(MenuItem("Move to…") { tools.openPanel(FILE_TASK_MOVE) })
            if (writable) add(MenuItem("Zip") { tools.openPanel(FILE_TASK_ZIP) })
            if (writable && !folder && entry.name.endsWith(".zip", ignoreCase = true)) {
                add(MenuItem("Unzip") { tools.openPanel(FILE_TASK_UNZIP) })
            }
        }
        add(MenuItem("Delete", danger = true, onClick = state::delete))
        add(MenuItem("Copy name") { copy(entry.name) })
        add(MenuItem("Copy path") { copy(entry.path) })
    }
}

/** The right-click menu of several picked entries. */
private fun bulkMenu(state: FilesState): List<MenuItem> {
    val tools = state.fileTools
    if (!tools.supported) return listOf(MenuItem(FileToolsState.NEEDS_NEWER, enabled = false) {})
    val writable = state.selectedRoot?.writable == true
    return buildList {
        add(MenuItem("Copy", onClick = tools::copy))
        if (writable) add(MenuItem("Cut", onClick = tools::cut))
        add(MenuItem("Copy to…") { tools.openPanel(FILE_TASK_COPY) })
        if (writable) {
            add(MenuItem("Move to…") { tools.openPanel(FILE_TASK_MOVE) })
            add(MenuItem("Zip") { tools.openPanel(FILE_TASK_ZIP) })
            add(MenuItem("Delete", danger = true, onClick = tools::delete))
        }
    }
}

private fun drawEntry(
    scope: DrawScope,
    entry: FileEntryPacket,
    selected: Boolean,
) {
    val canvas = scope.canvas
    val b = scope.bounds.inset(0, 1)
    if (selected) {
        canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, Colors.withAlpha(VenusTheme.ACTIVE, 0.8f))
        canvas.box(b.x + 1, b.y + 4, 2, b.height - 8, 1, VenusTheme.ACCENT)
    } else if (scope.hovered) {
        canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
    }
    val iconColor =
        when (entry.kind) {
            "directory" -> VenusTheme.ACCENT
            "symlink" -> VenusTheme.ACCENT_2
            else -> VenusTheme.TEXT_MUTED
        }
    canvas.icon(FilesModel.iconFor(entry.kind), b.x + 8, b.centerY - NodeCanvas.ICON_SIZE / 2, iconColor)
    val textY = b.y + (b.height - canvas.lineHeight) / 2 + 1
    val size = FilesModel.sizeLabel(entry)
    val sizeWidth = canvas.width(size)
    val nameColor = if (entry.kind == "directory") VenusTheme.TEXT else Colors.blend(VenusTheme.TEXT, VenusTheme.TEXT_MUTED, 0.15f)
    canvas.text(entry.name, b.x + 22, textY, nameColor, entryNameWidth(b, canvas, entry))
    if (size.isNotEmpty()) canvas.text(size, b.right - 8 - sizeWidth, textY, VenusTheme.TEXT_DISABLED, sizeWidth)
}

/** Open, Upload, Download, New File, New Folder, Move and Delete, and the two page buttons sharing the last slot. */
@Composable
private fun ActionRow(state: FilesState) {
    Row(Mod.fillWidth().height(ACTION_HEIGHT).keepClear(), gap = ACTION_GAP) {
        ActionButton("Open", state::open, ButtonStyle.Primary)
        ActionButton("Upload", state::upload)
        ActionButton("Download", state::download)
        ActionButton("New File", state::newFile)
        ActionButton("New Folder", state::newFolder)
        ActionButton("Move", state::move)
        ActionButton("Delete", state::delete, ButtonStyle.Danger)
        Row(Mod.weight(1f).minWidth(MIN_ACTION_WIDTH), gap = ACTION_GAP) {
            val half = Mod.weight(1f).height(ACTION_HEIGHT)
            Button(
                "<",
                state::previousPage,
                half,
                horizontalPadding = 0,
                enabled = state.hasPreviousPage,
                disabledReason = "Already on the first page",
            )
            Button(
                ">",
                state::nextPage,
                half,
                horizontalPadding = 0,
                enabled = state.hasNextPage,
                disabledReason = "Already on the last page",
            )
        }
    }
}

@Composable
private fun ActionButton(
    label: String,
    onClick: () -> Unit,
    style: ButtonStyle = ButtonStyle.Secondary,
) {
    Button(label, onClick, Mod.weight(1f).minWidth(MIN_ACTION_WIDTH).height(ACTION_HEIGHT), style, horizontalPadding = 4)
}

// ---- Editor ----

@Composable
private fun EditorView(state: FilesState) {
    Column(Mod.fillMaxSize()) {
        Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
            Eyebrow("Editing", VenusTheme.ACCENT)
            if (state.code.dirty) {
                // A dot like an editor tab's: there are edits the server does not have yet.
                Canvas(
                    mod = Mod.size(UNSAVED_DOT, UNSAVED_DOT).tooltip(listOf("Unsaved changes")),
                    onDraw = { scope ->
                        val b = scope.bounds
                        scope.canvas.box(b.x, b.y, UNSAVED_DOT, UNSAVED_DOT, UNSAVED_DOT / 2, VenusTheme.WARNING)
                    },
                )
            }
            Text(state.editor?.path.orEmpty(), Mod.weight(1f))
        }
        Spacer(Mod.height(HEADER_GAP))
        // The editor sits in this frame; the 2 px around it is for the focus outline.
        val frame =
            Mod
                .fillWidth()
                .weight(1f)
                .minHeight(MIN_EDITOR_HEIGHT)
                .padding(Space.XXS)
        Box(frame) {
            CodeEditor(state.code, Mod.fillMaxSize())
        }
        EditorStatus(state)
        Row(
            Mod
                .fillWidth()
                .height(ACTION_HEIGHT)
                .saveShortcut(true, state::saveEditor)
                .keepClear(),
            gap = Space.XS,
        ) {
            Button("Close", state::requestCloseEditor, Mod.width(CLOSE_WIDTH).height(ACTION_HEIGHT), ButtonStyle.Ghost)
            Spacer(Mod.weight(1f))
            Button("Save", state::saveEditor, Mod.width(SAVE_WIDTH).height(ACTION_HEIGHT), ButtonStyle.Primary, shortcut = "Ctrl+S")
            Button("Force Save", state::forceSaveEditor, Mod.width(FORCE_WIDTH).height(ACTION_HEIGHT), ButtonStyle.Danger)
        }
        Spacer(Mod.height(HEADER_GAP))
    }
}

/** Under the code editor: the language and caret position on the left, the character count against the limit on the right. */
@Composable
private fun EditorStatus(state: FilesState) {
    Canvas(
        mod = Mod.fillWidth().height(EDITOR_FOOTER),
        onDraw = { scope ->
            val code = state.code
            val b = scope.bounds
            val y = b.y + (b.height - scope.canvas.lineHeight) / 2 + 1
            val where = "Ln ${code.head.line + 1}, Col ${code.head.col + 1}"
            val left = "${code.language.label}  $where" + if (code.dirty) "  Modified" else ""
            scope.canvas.text(left, b.x + 2, y, VenusTheme.TEXT_MUTED, b.width / 2)
            val count = "${code.charCount}/${FilesEditorLimits.CHARACTERS}"
            val color = if (code.charCount >= FilesEditorLimits.CHARACTERS) VenusTheme.DANGER else VenusTheme.TEXT_MUTED
            scope.canvas.text(count, b.right - scope.canvas.width(count) - 2, y, color, b.width / 2)
        },
    )
}

private const val CLOSE_WIDTH = 64
private const val UNSAVED_DOT = 6
private const val SAVE_WIDTH = 76
private const val FORCE_WIDTH = 78

// ---- Root setup ----

@Composable
private fun SetupView(state: FilesState) {
    val setup = state.setup
    val roots = state.allRoots
    Column(Mod.fillMaxSize()) {
        Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
            Eyebrow("File roots", VenusTheme.TEXT)
            Text("Folders inside the server folder that the panel can open", Mod.weight(1f), VenusTheme.TEXT_MUTED)
        }
        Spacer(Mod.height(VenusSpacing.SM))
        RootsCard(setup, roots, Mod.fillWidth().weight(1f).minHeight(MIN_SETUP_LIST))
        Spacer(Mod.height(VenusSpacing.SM))
        Row(Mod.fillWidth(), gap = FORM_GAP) {
            Column(Mod.widthPercent(NAME_SHARE), gap = Space.XXS) {
                Text(setup.formTitle, Mod.height(FORM_LABEL_HEIGHT), VenusTheme.TEXT_MUTED)
                TextField(
                    FilesFields.ROOT_NAME,
                    setup.nameInput,
                    setup::updateName,
                    Mod.fillWidth().height(VenusDimensions.INPUT_HEIGHT),
                )
            }
            Column(Mod.weight(1f), gap = Space.XXS) {
                Text("Folder", Mod.height(FORM_LABEL_HEIGHT), VenusTheme.TEXT_MUTED)
                TextField(
                    FilesFields.ROOT_PATH,
                    setup.pathInput,
                    setup::updatePath,
                    Mod.fillWidth().height(VenusDimensions.INPUT_HEIGHT),
                )
            }
            Column(gap = Space.XXS) {
                Spacer(Mod.height(FORM_LABEL_HEIGHT))
                SegmentedControl(FileRootsState.MODES, if (setup.writable) 1 else 0, setup::selectMode)
            }
        }
        Spacer(Mod.height(VenusSpacing.SM))
        Row(Mod.fillWidth().height(ACTION_HEIGHT), gap = Space.XS) {
            if (roots.any { it.available }) Button("Done", setup::done, Mod.width(CLOSE_WIDTH).height(ACTION_HEIGHT), ButtonStyle.Ghost)
            Spacer(Mod.weight(1f))
            val editing = setup.editingId != null
            Button("Remove", {
                setup.remove(roots)
            }, Mod.width(REMOVE_WIDTH).height(ACTION_HEIGHT), ButtonStyle.Danger, enabled = editing, disabledReason = PICK_ROOT)
            Button("New", setup::startNew, Mod.width(NEW_WIDTH).height(ACTION_HEIGHT), enabled = editing, disabledReason = PICK_ROOT)
            Button(setup.saveLabel, { setup.save(roots) }, Mod.width(SAVE_WIDTH).height(ACTION_HEIGHT), ButtonStyle.Primary)
        }
        Spacer(Mod.height(Space.XXS))
    }
}

private const val NAME_SHARE = 0.3f
private const val MIN_SETUP_LIST = 40
private const val REMOVE_WIDTH = 72
private const val NEW_WIDTH = 60

@Composable
private fun RootsCard(
    setup: FileRootsState,
    roots: List<FileRootPacket>,
    mod: Mod,
) {
    Card(mod.padding(1)) {
        if (roots.isEmpty()) {
            EmptyState("No roots yet. Add the first one below.", Mod.fillMaxSize(), icon = "folder")
        } else {
            val rowHeight = VenusDimensions.ROW_HEIGHT
            LazyColumn(
                count = roots.size,
                itemHeight = rowHeight,
                mod = Mod.fillMaxSize().padding(LIST_PAD_LEFT, 0, LIST_PAD_RIGHT, 0),
                state = setup.list,
                scrollStep = rowHeight * VenusDimensions.SCROLL_LINES,
            ) { index ->
                roots.getOrNull(index)?.let { root ->
                    RootRow(root, root.id == setup.editingId) { setup.select(root) }
                }
            }
        }
    }
}

@Composable
private fun RootRow(
    root: FileRootPacket,
    editing: Boolean,
    onClick: () -> Unit,
) {
    Canvas(
        mod = Mod.fillMaxSize().clickable { if (it == LEFT_BUTTON) onClick() }.hoverable(),
        onDraw = { scope -> drawRoot(scope, root, editing) },
    )
}

private fun drawRoot(
    scope: DrawScope,
    root: FileRootPacket,
    editing: Boolean,
) {
    val canvas = scope.canvas
    val b = scope.bounds.inset(0, 1)
    if (editing) {
        canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, Colors.withAlpha(VenusTheme.ACTIVE, 0.8f))
        canvas.box(b.x + 1, b.y + 4, 2, b.height - 8, 1, VenusTheme.ACCENT)
    } else if (scope.hovered) {
        canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
    }
    canvas.icon("folder", b.x + 8, b.centerY - NodeCanvas.ICON_SIZE / 2, if (root.available) VenusTheme.ACCENT else VenusTheme.DANGER)
    val textY = b.y + (b.height - canvas.lineHeight) / 2 + 1
    val mode = FilesModel.rootModeLabel(root.available, root.writable)
    val modeWidth = canvas.width(mode)
    val labelWidth = minOf(canvas.width(root.label), b.width / 3)
    canvas.text(root.label, b.x + 22, textY, VenusTheme.TEXT, labelWidth)
    val pathX = b.x + 22 + labelWidth + 8
    canvas.text(root.path.orEmpty(), pathX, textY, VenusTheme.TEXT_DISABLED, (b.right - 8 - modeWidth - 8 - pathX).coerceAtLeast(0))
    val modeColor =
        when {
            !root.available -> VenusTheme.DANGER
            root.writable -> VenusTheme.ACCENT_2
            else -> VenusTheme.TEXT_MUTED
        }
    canvas.text(mode, b.right - 8 - modeWidth, textY, modeColor, modeWidth)
}
