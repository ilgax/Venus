package dev.ilgax.venus.client.ui.page.console

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.eyebrowWidth
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.fillHeight
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.foundLabel
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.onDrag
import dev.ilgax.venus.client.ui.compose.ui.onKey
import dev.ilgax.venus.client.ui.compose.ui.onMouseDown
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme

/** The name of the page's native command box: what `TextField` asks for and what the page declares. */
object ConsoleFields {
    const val INPUT = "command"
    const val SEARCH = "console_search"
}

/** Space between the header row and the log card. */
private const val HEADER_GAP = Space.SM

/** Height of the fade at the top of the log, where lines dissolve as they scroll away. */
private const val FADE_HEIGHT = 8
private const val LEFT_BUTTON = 0

/**
 * The Console page as Compose: a header with the live dot and the Auto, Pause and Clear buttons,
 * the log (a lazy list, so only the lines in view are composed) and the command box. It looks and
 * behaves like the classic `ConsolePage`; every decision comes from [state]. [lineHeight] is one
 * log line's height in GUI pixels (see [ConsoleModel.lineHeight]). The state's `parts` pick the
 * whole page, just the log card, or just the command box.
 */
@Composable
fun ConsoleContent(
    state: ConsoleState,
    lineHeight: Int,
    /** The Live, Chat and Logs tabs, which then stand in for the header's title. */
    tabs: (@Composable () -> Unit)? = null,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    val inputOnly = !state.hasLog
    // As its own card the command box keeps the side padding (so it lines up with the log) but
    // drops the vertical one, since the grid already spaces cards apart.
    val fill = Mod.fillMaxSize()
    Box(
        (if (inputOnly) fill.padding(pad, 0) else fill.padding(pad))
            .onKey(global = true) { key, modifiers -> state.onKey(key, modifiers) },
        justify = if (inputOnly) Justify.Center else Justify.Start,
    ) {
        if (state.hasLog) {
            Header(state, tabs)
            Spacer(Mod.height(HEADER_GAP))
            FilterRow(state)
            Spacer(Mod.height(HEADER_GAP))
            LogCard(state, lineHeight, Mod.fillWidth().weight(1f))
        }
        if (state.hasInput) {
            if (state.hasLog) Spacer(Mod.height(VenusSpacing.SM))
            Completions(state)
            TextField(ConsoleFields.INPUT, state.input, state::updateInput, Mod.fillWidth().height(VenusDimensions.INPUT_HEIGHT))
        }
    }
}

// ---- Header ----

@Composable
private fun Header(
    state: ConsoleState,
    tabs: (@Composable () -> Unit)?,
) {
    Row(Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT), gap = VenusSpacing.SM) {
        tabs?.invoke()
        val live = state.sessionActive && !state.paused
        val color =
            when {
                !state.sessionActive -> VenusTheme.TEXT_DISABLED
                state.paused -> VenusTheme.WARNING
                else -> VenusTheme.SUCCESS
            }
        val hint = ConsoleModel.statusHint(state.sessionActive, state.paused)
        Canvas(
            mod = Mod.weight(1f).fillHeight(),
            onDraw = { scope ->
                val b = scope.bounds
                val canvas = scope.canvas
                val y = b.y + (b.height - canvas.lineHeight) / 2 + 1
                if (tabs == null) canvas.eyebrow(TITLE, b.x, y, VenusTheme.TEXT)
                val dotX = if (tabs == null) b.x + canvas.eyebrowWidth(TITLE) + 12 else b.x + Space.SM
                canvas.pulseDot(dotX, y + canvas.lineHeight / 2 - 1, color, live)
                // The hint gives way to the buttons when the panel is narrow.
                val room = b.right + VenusSpacing.SM - dotX - 16
                if (room > MIN_HINT_ROOM) canvas.text(hint, dotX + 8, y, VenusTheme.TEXT_MUTED, room)
            },
        )
        // Reading the lines keeps the count fresh as they arrive.
        val below = if (state.shown.isNotEmpty() && !state.list.follow) state.list.itemsBelow else 0
        if (below > 0) {
            Button(ConsoleModel.newerLabel(below), state::jumpToNewest, style = ButtonStyle.Primary, horizontalPadding = BUTTON_PAD)
        }
        ToggleButton(ConsoleModel.autoLabel(state.autoScroll), state.autoScroll, state::toggleAuto)
        ToggleButton(ConsoleModel.pauseLabel(state.paused), state.paused, state::togglePause)
        if (state.selection != null) ToggleButton("Copy", false, state::copySelection)
        ToggleButton("Clear", false, state::clear)
    }
}

/** The level chips and the search box over the log. */
@Composable
private fun FilterRow(state: ConsoleState) {
    Row(Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        SegmentedControl(
            labels = ConsoleLevel.entries.map { it.label },
            selected = state.level.ordinal,
            onSelect = { state.selectLevel(ConsoleLevel.entries[it]) },
            mod = Mod.shrink(1f),
        )
        TextField(
            ConsoleFields.SEARCH,
            state.search,
            state::updateSearch,
            Mod.weight(1f).height(VenusDimensions.BUTTON_HEIGHT),
            status = foundLabel(state.search, state.shown.size),
        )
    }
}

/** The other suggestions from the last Tab, the one in the box lit; Tab again steps through them. */
@Composable
private fun Completions(state: ConsoleState) {
    val query = state.historyQuery
    if (query != null) {
        val hint = if (state.historyMissed) "No older command with \"$query\"" else "History: \"$query\" · Ctrl+R for older"
        Text(hint, Mod.fillWidth().height(COMPLETION_ROW), if (state.historyMissed) VenusTheme.WARNING else VenusTheme.TEXT_MUTED)
        Spacer(Mod.height(Space.XXS))
        return
    }
    val all = state.completions
    if (all.size < 2) return
    Row(Mod.fillWidth().height(COMPLETION_ROW).clip(), gap = Space.SM, align = Align.Center) {
        val start = (state.completionIndex - 1).coerceAtLeast(0)
        for (i in start until all.size) {
            val word = all[i].substringAfterLast(' ').ifEmpty { all[i] }
            Text(word, Mod, if (i == state.completionIndex) VenusTheme.TEXT else VenusTheme.TEXT_DISABLED)
        }
    }
    Spacer(Mod.height(Space.XXS))
}

private const val COMPLETION_ROW = 11

private const val TITLE = "Console"
private const val MIN_HINT_ROOM = 20

/** A header button that is plain when off and raised with a brighter outline when on. */
@Composable
private fun ToggleButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Button(
        label,
        onClick,
        style = if (active) ButtonStyle.Secondary else ButtonStyle.Ghost,
        horizontalPadding = BUTTON_PAD,
        outline = if (active) VenusTheme.BORDER_BRIGHT else 0,
    )
}

private const val BUTTON_PAD = Space.SM

// ---- Log ----

@Composable
private fun LogCard(
    state: ConsoleState,
    lineHeight: Int,
    mod: Mod,
) {
    Card(
        mod.padding(1).clickable { if (it == LEFT_BUTTON) state.clickLog() },
        fill = Colors.blend(VenusTheme.WINDOW, VenusTheme.BACKGROUND, 0.5f),
        border = VenusTheme.BORDER,
    ) {
        val lines = state.lines
        if (lines.isEmpty() && !state.sessionActive) {
            // The screen's banner says why there are no logs yet.
            Spacer(Mod.fillMaxSize())
        } else if (lines.isEmpty()) {
            EmptyState(ConsoleModel.emptyMessage(state.sessionActive), Mod.fillMaxSize(), icon = "console")
        } else if (state.shown.isEmpty()) {
            EmptyState(ConsoleModel.NO_MATCH, Mod.fillMaxSize(), icon = "console", action = "Show all", onAction = state::showAll)
        } else {
            LogList(state, state.shown, lineHeight)
        }
    }
}

@Composable
private fun LogList(
    state: ConsoleState,
    lines: List<String>,
    lineHeight: Int,
) {
    // Lines sit 1 px in from the left, 3 below the top and leave room on the right for the scrollbar.
    LazyColumn(
        count = lines.size,
        itemHeight = lineHeight,
        mod = Mod.fillMaxSize().padding(1, Space.XS, Space.SM, 1),
        state = state.list,
        scrollStep = lineHeight * VenusDimensions.SCROLL_LINES,
        drawOver = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val bg = Colors.blend(VenusTheme.WINDOW, VenusTheme.BACKGROUND, 0.5f)
            canvas.box(b.x, b.y, b.width, FADE_HEIGHT, 0, bg, Colors.withAlpha(bg, 0f))
        },
    ) { index ->
        lines.getOrNull(index)?.let { LogRow(state, index, it, lineHeight) }
    }
}

@Composable
private fun LogRow(
    state: ConsoleState,
    index: Int,
    raw: String,
    lineHeight: Int,
) {
    val parsed = remember(raw) { ConsoleLineParser.parse(raw) }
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
