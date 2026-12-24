package dev.ilgax.venus.client.ui.page.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.TextAlign
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Dropdown
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.SkeletonForm
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.background
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.fillHeight
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.keepClear
import dev.ilgax.venus.client.ui.compose.ui.minHeight
import dev.ilgax.venus.client.ui.compose.ui.minWidth
import dev.ilgax.venus.client.ui.compose.ui.onHover
import dev.ilgax.venus.client.ui.compose.ui.onPointerDown
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.saveShortcut
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.ConfigFile
import dev.ilgax.venus.protocol.ServerPropertySpec

private const val LEFT_BUTTON = 0
private const val HEADER_HEIGHT = 22
private const val REFRESH_W = 60
private const val MIN_SEARCH_W = 90
private const val BAR_HEIGHT = 30
private const val BUTTON_H = 18
private const val CONTROL_H = 18
private const val ROW_HEIGHT = 24
private const val FORM_ROW = 30
private const val FILE_ROW = 18
private const val MIN_CONTROL_W = 110
private const val MAX_CONTROL_W = 260
private const val NUMBER_W = 70
private const val STEP_W = 16

/** Rows composed beyond the viewport on each side; the text box pools are sized for the viewport plus these. */
private const val LIST_BUFFER = 2

/** Room kept right of a row for the scrollbar. */
private const val ROW_PAD_RIGHT = Space.MD
private const val DOT_COLUMN = 14
private const val CONFIG_CONTROL_MIN_W = 100
private const val CONFIG_CONTROL_MAX_W = 240
private const val CONFIG_NUMBER_W = 80
private const val INDENT = 10
private const val MAX_INDENT = 60
private const val WIDE_W = 440
private const val MIN_LIST_W = 140
private const val MAX_LIST_W = 220
private const val MIN_TRACK_W = 20

/** From this many choices on, a setting is a dropdown even when segments would fit. */
private const val DROPDOWN_FROM = 5

/**
 * The Server Settings page as Compose: the tab strip with search and Refresh, the server.properties
 * form with its bar of changes, and the Plugins / Mods tab. It looks and behaves like the classic
 * `ServerSettingsPage`; every decision comes from [state]. [width] is the page's width in GUI pixels
 * and [measurer] the font's, which decide whether the search drops below the tabs, whether a choice
 * fits as segments and how wide the controls are. Text and number boxes are native widgets the page
 * lays over their `TextField` nodes, from the pools named in [SettingsFields].
 */
@Composable
fun SettingsContent(
    state: ServerSettingsFormState,
    width: Int,
    measurer: TextMeasurer,
) {
    val inner = width - VenusDimensions.CONTENT_PADDING * 2
    Box(Mod.fillMaxSize().padding(VenusDimensions.CONTENT_PADDING)) {
        when (state.view) {
            SettingsView.INACTIVE -> Spacer(Mod.fillMaxSize())
            SettingsView.UNSUPPORTED ->
                MessageCard(
                    "server",
                    "This server's Venus doesn't have Server Settings",
                    "Update Venus on the server to edit server.properties here",
                )
            else ->
                Column(Mod.fillMaxSize()) {
                    Header(state, inner, measurer)
                    Spacer(Mod.height(VenusSpacing.SM))
                    Box(Mod.fillWidth().weight(1f)) {
                        when (state.view) {
                            SettingsView.CONFIGS -> ConfigFormsBody(state.configs, inner, measurer)
                            SettingsView.FORM -> SettingsForm(state, inner, measurer)
                            SettingsView.LOADING -> SkeletonForm(Mod.fillMaxSize())
                            else -> NoticeLine(state)
                        }
                    }
                }
        }
    }
}

@Composable
private fun MessageCard(
    icon: String,
    message: String,
    subtext: String,
) {
    Card(Mod.fillMaxSize()) { EmptyState(message, Mod.fillMaxSize(), icon = icon, subtext = subtext) }
}

@Composable
private fun NoticeLine(state: ServerSettingsFormState) {
    val color =
        when (state.view) {
            SettingsView.WARNING -> VenusTheme.WARNING
            SettingsView.ERROR -> VenusTheme.DANGER
            else -> VenusTheme.TEXT_MUTED
        }
    Text(state.notice, Mod.fillWidth().padding(0, Space.XXS, 0, 0), color)
}

// ---- Header ----

/** The tabs, then search and Refresh on the right; the search drops below when they don't fit. */
@Composable
private fun Header(
    state: ServerSettingsFormState,
    inner: Int,
    measurer: TextMeasurer,
) {
    val labels = state.tabLabels
    val tabsWidth = SegmentMath.width(labels.map(measurer::width))
    val wrapSearch = inner - REFRESH_W - tabsWidth - VenusSpacing.SM * 2 < MIN_SEARCH_W
    Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        SegmentedControl(labels, state.selectedTab, state::selectTab)
        if (wrapSearch) Spacer(Mod.weight(1f)) else SearchBox(state, Mod.weight(1f))
        Button("Refresh", state::refresh, Mod.width(REFRESH_W).height(HEADER_HEIGHT), ButtonStyle.Ghost, state.canRefresh)
    }
    if (wrapSearch) {
        Spacer(Mod.height(VenusSpacing.SM))
        SearchBox(state, Mod.fillWidth())
    }
}

@Composable
private fun SearchBox(
    state: ServerSettingsFormState,
    mod: Mod,
) {
    TextField(SettingsFields.SEARCH, state.searchText, state::updateSearch, mod.height(HEADER_HEIGHT))
}

// ---- server.properties ----

@Composable
private fun SettingsForm(
    state: ServerSettingsFormState,
    inner: Int,
    measurer: TextMeasurer,
) {
    val rows = state.rows
    val controlWidth = (inner * 0.48f).toInt().coerceIn(MIN_CONTROL_W, MAX_CONTROL_W)
    Column(Mod.fillMaxSize()) {
        Box(Mod.fillWidth().weight(1f).minHeight(ROW_HEIGHT)) {
            if (rows.isEmpty()) {
                Text(state.emptyText, Mod.fillWidth().padding(0, Space.XXS, 0, 0), VenusTheme.TEXT_MUTED)
            } else {
                LazyColumn(
                    count = rows.size,
                    itemHeight = ROW_HEIGHT,
                    mod = Mod.fillMaxSize(),
                    state = state.list,
                    scrollStep = ROW_HEIGHT * VenusDimensions.SCROLL_LINES,
                    buffer = LIST_BUFFER,
                ) { index ->
                    rows.getOrNull(index)?.let { SettingRow(state, it, controlWidth, measurer) }
                }
            }
        }
        Spacer(Mod.height(VenusSpacing.SM))
        SettingsBar(
            dirty = state.dirty,
            problem = state.firstProblem != null,
            line = state.barLine,
            saving = state.saving,
            canSave = state.canSave,
            onSave = state::save,
            onDiscard = state::discard,
        )
    }
}

@Composable
private fun SettingRow(
    state: ServerSettingsFormState,
    row: SettingsRow,
    controlWidth: Int,
    measurer: TextMeasurer,
) {
    if (row.preview) {
        MotdPreview(state.value("motd"))
        return
    }
    if (row.error != null) {
        ErrorLine(row.error)
        return
    }
    val key = row.key
    val problem = state.problem(key)
    val hover = Mod.onHover { state.hover(key, ServerSettingsModel.hint(row), it) }
    val fill = if (state.hoveredKey == key) VenusTheme.HOVER else 0
    Row(
        hover.fillMaxSize().background(fill, VenusTheme.RADIUS).padding(0, 0, ROW_PAD_RIGHT, 0),
        align = Align.Center,
    ) {
        ChangeDot(state.isChanged(key), problem != null)
        SettingLabel(row, problem != null, state.isChanged(key) && row.spec?.live != true)
        Spacer(Mod.width(VenusSpacing.SM))
        Row(Mod.width(controlWidth), justify = Justify.End, align = Align.Center) {
            SettingControl(state, row, controlWidth, hover, measurer)
        }
    }
}

/** Why the value in the row above can't be saved, under its field. */
@Composable
private fun ErrorLine(message: String) {
    Text(message, Mod.fillMaxSize().padding(DOT_COLUMN, 0, ROW_PAD_RIGHT, 0), VenusTheme.DANGER, TextAlign.End)
}

/** The gold dot in front of a changed key; red while its value is wrong. */
@Composable
private fun ChangeDot(
    changed: Boolean,
    problem: Boolean,
) {
    Canvas(
        mod = Mod.size(DOT_COLUMN, ROW_HEIGHT),
        layoutKey = changed to problem,
        onDraw = { scope ->
            if (changed) {
                val b = scope.bounds
                scope.canvas.box(b.x + 5, b.centerY - 2, 4, 4, 2, if (problem) VenusTheme.DANGER else VenusTheme.ACCENT)
            }
        },
    )
}

/**
 * The key's label, and under it the raw key in a dim colour for those who know server.properties. A changed
 * key that only takes effect after a restart says so after its label.
 */
@Composable
private fun SettingLabel(
    row: SettingsRow,
    problem: Boolean,
    needsRestart: Boolean,
) {
    val label = row.label
    val key = row.key
    val showKey = row.spec != null
    Canvas(
        mod = Mod.weight(1f),
        layoutKey = Triple(label, problem, needsRestart),
        measureHeight = { if (showKey) it.lineHeight * 2 + 1 else it.lineHeight },
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val y = b.y + 1
            val labelWidth = canvas.width(label).coerceAtMost(b.width)
            canvas.text(label, b.x, y, if (problem) VenusTheme.DANGER else VenusTheme.TEXT, b.width)
            if (needsRestart) {
                val noteX = b.x + labelWidth + 6
                if (noteX + canvas.width(RESTART_NOTE) <=
                    b.right
                ) {
                    canvas.text(RESTART_NOTE, noteX, y, VenusTheme.WARNING, canvas.width(RESTART_NOTE))
                }
            }
            if (showKey) canvas.text(key, b.x, y + canvas.lineHeight + 1, VenusTheme.TEXT_DISABLED, b.width)
        },
    )
}

private const val RESTART_NOTE = "needs restart"

@Composable
private fun SettingControl(
    state: ServerSettingsFormState,
    row: SettingsRow,
    controlWidth: Int,
    hover: Mod,
    measurer: TextMeasurer,
) {
    val key = row.key
    when (row.control) {
        SettingsControl.READ_ONLY ->
            Text("too long, edit in Files", Mod.fillWidth(), VenusTheme.TEXT_MUTED, TextAlign.End)
        SettingsControl.BOOLEAN ->
            Switch(state.value(key) == "true", { state.edit(key, it.toString()) }, hover)
        SettingsControl.CHOICE -> row.spec?.let { ChoiceControl(state, key, it, controlWidth, hover, measurer) }
        SettingsControl.RANGE -> row.spec?.let { RangeControl(state, key, it, controlWidth, hover, measurer) }
        SettingsControl.NUMBER -> {
            val unit = row.spec?.unit.orEmpty()
            val unitWidth = if (unit.isEmpty()) 0 else measurer.width(unit) + 6
            val steps = STEP_W * 2 + Space.XXS + Space.SM
            row.field?.let { field ->
                TextField(
                    field,
                    state.shown(key),
                    { state.typed(key, it) },
                    Mod.width(NUMBER_W.coerceAtMost(controlWidth - unitWidth - steps)).height(CONTROL_H),
                    error = state.problem(key) != null,
                )
            }
            if (unit.isNotEmpty()) {
                Spacer(Mod.width(Space.SM))
                Text(unit, color = VenusTheme.TEXT_MUTED)
            }
            row.spec?.let { NumberSteps(state, key, it, hover) }
        }
        SettingsControl.TEXT ->
            row.field?.let {
                TextField(
                    it,
                    state.shown(key),
                    { text -> state.typed(key, text) },
                    Mod.width(controlWidth).height(CONTROL_H),
                    error = state.problem(key) != null,
                )
            }
    }
}

/** Minus and plus beside a number box: one step down or up, inside the key's limits. */
@Composable
private fun NumberSteps(
    state: ServerSettingsFormState,
    key: String,
    spec: ServerPropertySpec,
    hover: Mod,
) {
    val current = state.value(key).trim().toLongOrNull()
    Spacer(Mod.width(Space.SM))
    Button(
        "-",
        { current?.let { state.edit(key, ServerSettingsModel.step(it, -1, spec).toString()) } },
        hover.width(STEP_W).height(CONTROL_H),
        ButtonStyle.Ghost,
        current != null && current > spec.min,
        horizontalPadding = 0,
    )
    Spacer(Mod.width(Space.XXS))
    Button(
        "+",
        { current?.let { state.edit(key, ServerSettingsModel.step(it, 1, spec).toString()) } },
        hover.width(STEP_W).height(CONTROL_H),
        ButtonStyle.Ghost,
        current != null && current < spec.max,
        horizontalPadding = 0,
    )
}

/** Segments for a few choices, a dropdown for five or more or when they don't fit. */
@Composable
private fun ChoiceControl(
    state: ServerSettingsFormState,
    key: String,
    spec: ServerPropertySpec,
    controlWidth: Int,
    hover: Mod,
    measurer: TextMeasurer,
) {
    val labels = spec.choices.map(ServerSettingsModel::choiceLabel)
    val current = spec.choices.indexOf(state.value(key))
    if (labels.size < DROPDOWN_FROM && SegmentMath.width(labels.map(measurer::width)) <= controlWidth) {
        SegmentedControl(labels, current.coerceAtLeast(0), { state.edit(key, spec.choices[it]) }, hover)
    } else {
        Dropdown(
            labels,
            current,
            { state.edit(key, spec.choices[it]) },
            hover.width(controlWidth).height(CONTROL_H),
            label = if (current >= 0) labels[current] else state.value(key),
        )
    }
}

/** Where a range key's track was drawn last, for turning a click into a value. */
private class TrackBounds {
    var bounds: Bounds = Bounds(0, 0, 0, 0)
}

/** A track to click, the value, and minus and plus buttons. */
@Composable
private fun RangeControl(
    state: ServerSettingsFormState,
    key: String,
    spec: ServerPropertySpec,
    controlWidth: Int,
    hover: Mod,
    measurer: TextMeasurer,
) {
    val current = ServerSettingsModel.rangeValue(state.value(key), spec)
    val track = remember { TrackBounds() }
    val fraction = ServerSettingsModel.rangeFraction(current, spec)
    Row(Mod.width(controlWidth), align = Align.Center) {
        Canvas(
            mod =
                hover
                    .weight(1f)
                    .minWidth(MIN_TRACK_W)
                    .height(CONTROL_H)
                    .onPointerDown { x, _, button ->
                        if (button == LEFT_BUTTON && track.bounds.width > 0) {
                            val at = ((x - track.bounds.x).toFloat() / track.bounds.width)
                            state.edit(key, ServerSettingsModel.rangeAt(spec, at).toString())
                        }
                    },
            onDraw = { scope ->
                val b = scope.bounds
                track.bounds = b
                scope.canvas.progress(b.x, b.centerY - 2, b.width, 4, fraction, VenusTheme.ACCENT)
            },
        )
        Spacer(Mod.width(Space.MD))
        Text(
            ServerSettingsModel.rangeCaption(current, spec),
            Mod.width(measurer.width(ServerSettingsModel.rangeCaptionMax(spec))),
            VenusTheme.ACCENT,
            TextAlign.End,
        )
        Spacer(Mod.width(Space.SM))
        Button(
            "-",
            { state.edit(key, (current - 1).toString()) },
            hover.width(STEP_W).height(CONTROL_H),
            ButtonStyle.Ghost,
            current > spec.min,
            horizontalPadding = 0,
        )
        Spacer(Mod.width(Space.XXS))
        Button(
            "+",
            { state.edit(key, (current + 1).toString()) },
            hover.width(STEP_W).height(CONTROL_H),
            ButtonStyle.Ghost,
            current < spec.max,
            horizontalPadding = 0,
        )
    }
}

/** The MOTD as the server list shows it, colour codes and both lines. */
@Composable
private fun MotdPreview(motd: String) {
    Canvas(
        mod = Mod.fillMaxSize().padding(DOT_COLUMN, 1, ROW_PAD_RIGHT, 1),
        layoutKey = motd,
        onDraw = { scope ->
            val card = scope.inner
            val canvas = scope.canvas
            canvas.box(
                card.x,
                card.y,
                card.width,
                card.height,
                VenusTheme.RADIUS,
                Colors.withAlpha(VenusTheme.BACKGROUND, 0.7f),
                border = VenusTheme.BORDER,
            )
            val top = card.y + (card.height - canvas.lineHeight * 2 - 1) / 2 + 1
            motd.split('\n').take(2).forEachIndexed { i, line ->
                canvas.text(line, card.x + 6, top + i * (canvas.lineHeight + 1), VenusTheme.TEXT_MUTED, card.width - 12)
            }
            val caption = "server list preview"
            val captionWidth = canvas.width(caption)
            canvas.text(
                caption,
                card.right - 6 - captionWidth,
                card.centerY - canvas.lineHeight / 2 + 1,
                VenusTheme.TEXT_DISABLED,
                captionWidth,
            )
        },
    )
}

// ---- The bar ----

/** Unsaved changes with Discard and Save, or what the page does while there are none. */
@Composable
private fun SettingsBar(
    dirty: Boolean,
    problem: Boolean,
    line: BarLine,
    saving: Boolean,
    canSave: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    val color =
        when (line.tone) {
            BarTone.TEXT -> VenusTheme.TEXT
            BarTone.MUTED -> VenusTheme.TEXT_MUTED
            BarTone.DANGER -> VenusTheme.DANGER
        }
    Card(
        Mod
            .fillWidth()
            .height(BAR_HEIGHT)
            .saveShortcut(dirty && canSave && !saving, onSave)
            .keepClear(),
        fill = if (dirty) VenusTheme.RAISED else VenusTheme.SURFACE,
        border = if (dirty) VenusTheme.BORDER_BRIGHT else VenusTheme.BORDER,
    ) {
        Row(Mod.fillMaxSize().padding(Space.MD, 0, Space.SM, 0), gap = Space.XS, align = Align.Center) {
            if (dirty) {
                Canvas(
                    mod = Mod.size(8, 6),
                    layoutKey = problem,
                    onDraw = { scope ->
                        val b = scope.bounds
                        scope.canvas.box(b.x, b.y, 6, 6, 3, if (problem) VenusTheme.DANGER else VenusTheme.ACCENT)
                    },
                )
            }
            Text(line.text, Mod.weight(1f), color)
            if (dirty) {
                Button("Discard", onDiscard, Mod.height(BUTTON_H), ButtonStyle.Ghost, !saving, horizontalPadding = 10)
                Button(
                    "Save",
                    onSave,
                    Mod.height(BUTTON_H),
                    ButtonStyle.Primary,
                    canSave || saving,
                    horizontalPadding = 12,
                    busy = saving,
                    shortcut = "Ctrl+S",
                )
            }
        }
    }
}

// ---- Plugins / Mods ----

/** The file list and the open file as a form: side by side when wide, one at a time when not. */
@Composable
private fun ConfigFormsBody(
    configs: ConfigFormsState,
    inner: Int,
    measurer: TextMeasurer,
) {
    val wide = inner >= WIDE_W
    val listWidth = if (wide) (inner * 0.32f).toInt().coerceIn(MIN_LIST_W, MAX_LIST_W) else inner
    val formWidth = if (wide) inner - listWidth - VenusSpacing.SM else inner
    val open = configs.openPath
    Row(Mod.fillMaxSize(), gap = VenusSpacing.SM) {
        if (wide || open == null) ConfigFileList(configs, Mod.width(listWidth).fillHeight())
        if (open != null) {
            ConfigForm(configs, open, formWidth, !wide, measurer, Mod.weight(1f).fillHeight())
        } else if (wide) {
            Card(
                Mod.weight(1f).fillHeight().padding(Space.MD),
            ) { Text("Pick a config file to edit it here.", color = VenusTheme.TEXT_MUTED) }
        }
    }
}

@Composable
private fun ConfigFileList(
    configs: ConfigFormsState,
    mod: Mod,
) {
    val rows = configs.fileRows
    Box(mod) {
        if (rows.isEmpty()) {
            Text(configs.emptyFilesText, Mod.fillWidth().padding(0, Space.XXS, 0, 0), VenusTheme.TEXT_MUTED)
        } else {
            LazyColumn(
                count = rows.size,
                itemHeight = FILE_ROW,
                mod = Mod.fillMaxSize(),
                state = configs.fileList,
                scrollStep = FILE_ROW * VenusDimensions.SCROLL_LINES,
            ) { index ->
                when (val row = rows.getOrNull(index)) {
                    is ConfigFileRow.Owner ->
                        Row(Mod.fillMaxSize(), align = Align.Center) {
                            Spacer(Mod.width(Space.SM))
                            Eyebrow(row.name, VenusTheme.TEXT_MUTED)
                        }
                    is ConfigFileRow.Entry -> ConfigFileEntry(configs, row)
                    null -> {}
                }
            }
        }
    }
}

@Composable
private fun ConfigFileEntry(
    configs: ConfigFormsState,
    row: ConfigFileRow.Entry,
) {
    val file: ConfigFile = row.file
    val selected = file.path == configs.openPath
    Canvas(
        mod = Mod.fillMaxSize().clickable { if (it == LEFT_BUTTON) configs.open(file) }.hoverable(),
        layoutKey = row.name,
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            if (selected) {
                canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.ACTIVE)
                canvas.box(b.x + 1, b.y + 4, 2, b.height - 8, 1, VenusTheme.ACCENT)
            } else if (scope.hovered) {
                canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
            val color =
                when {
                    file.tooBig -> VenusTheme.TEXT_DISABLED
                    selected -> VenusTheme.TEXT
                    else -> VenusTheme.TEXT_MUTED
                }
            canvas.text(row.name, b.x + 14, b.centerY - canvas.lineHeight / 2 + 1, color, b.width - 20)
        },
    )
}

@Composable
private fun ConfigForm(
    configs: ConfigFormsState,
    path: String,
    formWidth: Int,
    withBack: Boolean,
    measurer: TextMeasurer,
    mod: Mod,
) {
    val rows = configs.formRows
    val controlWidth = (formWidth * 0.42f).toInt().coerceIn(CONFIG_CONTROL_MIN_W, CONFIG_CONTROL_MAX_W)
    Column(mod) {
        Row(Mod.fillWidth().height(CONTROL_H), gap = VenusSpacing.SM, align = Align.Center) {
            if (withBack) {
                Button("< Files", configs::close, Mod.height(CONTROL_H), ButtonStyle.Ghost, horizontalPadding = 8)
            }
            Text(path, Mod.weight(1f))
        }
        Spacer(Mod.height(VenusSpacing.SM))
        Box(Mod.fillWidth().weight(1f).minHeight(FORM_ROW)) {
            if (rows.isEmpty()) {
                Text(configs.emptyFormText, Mod.fillWidth().padding(0, Space.XXS, 0, 0), VenusTheme.TEXT_MUTED)
            } else {
                LazyColumn(
                    count = rows.size,
                    itemHeight = FORM_ROW,
                    mod = Mod.fillMaxSize(),
                    state = configs.formList,
                    scrollStep = FORM_ROW * VenusDimensions.SCROLL_LINES,
                    buffer = LIST_BUFFER,
                ) { index ->
                    rows.getOrNull(index)?.let { ConfigRow(configs, it, controlWidth, measurer) }
                }
            }
        }
        Spacer(Mod.height(VenusSpacing.SM))
        SettingsBar(
            dirty = configs.hasDraft,
            problem = configs.firstProblem != null,
            line = configs.barLine,
            saving = configs.saving,
            canSave = configs.canSave,
            onSave = configs::save,
            onDiscard = configs::discard,
        )
    }
}

@Composable
private fun ConfigRow(
    configs: ConfigFormsState,
    row: ConfigValueRow,
    controlWidth: Int,
    measurer: TextMeasurer,
) {
    if (row.error != null) {
        ErrorLine(row.error)
        return
    }
    val value = row.value
    val key = row.key
    val section = row.control == ConfigControl.SECTION
    val problem = configs.problem(value) != null
    val hover = Mod.onHover { configs.hover(key, ConfigFormsModel.hint(value), it) }
    val fill = if (!section && configs.hoveredKey == key) VenusTheme.HOVER else 0
    val indent = ((value.path.size - 1) * INDENT).coerceAtMost(MAX_INDENT)
    Row(
        hover.fillMaxSize().background(fill, VenusTheme.RADIUS).padding(0, 0, ROW_PAD_RIGHT, 0),
        align = Align.Center,
    ) {
        Canvas(
            mod = Mod.size(DOT_COLUMN, FORM_ROW),
            layoutKey = configs.isChanged(value) to problem,
            onDraw = { scope ->
                if (configs.isChanged(value)) {
                    val b = scope.bounds
                    scope.canvas.box(b.x + 5, b.y + 8, 4, 4, 2, if (problem) VenusTheme.DANGER else VenusTheme.ACCENT)
                }
            },
        )
        Spacer(Mod.width(indent))
        ConfigLabel(value, section, problem)
        Spacer(Mod.width(VenusSpacing.SM))
        if (!section) {
            Row(Mod.width(controlWidth), justify = Justify.End, align = Align.Center) {
                ConfigControlView(configs, row, controlWidth, hover)
            }
        }
    }
}

/** The key's label, the raw key after it, and the file's comment under it. */
@Composable
private fun ConfigLabel(
    value: dev.ilgax.venus.protocol.ConfigValue,
    section: Boolean,
    problem: Boolean,
) {
    val label = ConfigFormsModel.label(value)
    val raw = ConfigFormsModel.rawKey(value)
    val comment = value.comment
    Canvas(
        mod = Mod.weight(1f).fillHeight(),
        layoutKey = Triple(label, comment, problem),
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val y = b.y + 5
            val color =
                when {
                    problem -> VenusTheme.DANGER
                    section -> VenusTheme.ACCENT
                    else -> VenusTheme.TEXT
                }
            canvas.text(label, b.x, y, color, b.width)
            val rawX = b.x + canvas.width(label) + 6
            if (raw != null && rawX + canvas.width(raw) <= b.right) canvas.text(raw, rawX, y, VenusTheme.TEXT_DISABLED, canvas.width(raw))
            if (comment.isNotEmpty()) canvas.text(comment, b.x, y + canvas.lineHeight + 3, VenusTheme.TEXT_MUTED, b.width)
        },
    )
}

@Composable
private fun ConfigControlView(
    configs: ConfigFormsState,
    row: ConfigValueRow,
    controlWidth: Int,
    hover: Mod,
) {
    val value = row.value
    val wrong = configs.problem(value) != null
    when (row.control) {
        ConfigControl.SECTION -> {}
        ConfigControl.READ_ONLY -> Text("edit in Files", Mod.fillWidth(), VenusTheme.TEXT_MUTED, TextAlign.End)
        ConfigControl.BOOLEAN ->
            Switch(configs.shown(value).equals("true", ignoreCase = true), { configs.edit(value, it.toString()) }, hover)
        ConfigControl.NUMBER ->
            row.field?.let {
                TextField(
                    it,
                    configs.shown(value),
                    { text -> configs.typed(value, text) },
                    Mod.width(CONFIG_NUMBER_W.coerceAtMost(controlWidth)).height(CONTROL_H),
                    error = wrong,
                )
            }
        ConfigControl.TEXT, ConfigControl.LIST ->
            row.field?.let {
                TextField(
                    it,
                    configs.shown(value),
                    { text -> configs.typed(value, text) },
                    Mod.width(controlWidth).height(CONTROL_H),
                    error = wrong,
                )
            }
    }
}
