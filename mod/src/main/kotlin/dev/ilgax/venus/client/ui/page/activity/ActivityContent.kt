package dev.ilgax.venus.client.ui.page.activity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Chip
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Dropdown
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.PlayerHead
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.foundLabel
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.ActivityEntry

/** The name of the page's native search box: what `TextField` asks for and what the page declares. */
object ActivityFields {
    const val SEARCH = "search"
}

private const val ROW_PAD = Space.SM
private const val ROW_TEXT_GAP = Space.XS
private const val SCROLLBAR_ROOM = 8
private const val AGE_GAP = Space.SM
private const val TOOLTIP_OFFSET = 8
private const val CHIP_PAD = Space.MD

/**
 * The Activity page as Compose: Refresh and the search, the category filter, and the log (a lazy
 * list, so only the rows in view are composed) with a tooltip carrying the full date and the key of
 * the entry under the pointer. It looks and behaves like the classic `ActivityPage`; every decision
 * comes from [state]. [width] is the page's width in GUI pixels and [measurer] the font's, which
 * decide whether the filter fits as segments and whether a row has room for its category chip.
 */
@Composable
fun ActivityContent(
    state: ActivityPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Column(Mod.fillMaxSize().padding(pad)) {
        when (state.screen) {
            ActivityScreen.INACTIVE -> Spacer(Mod.fillMaxSize())
            ActivityScreen.UNSUPPORTED ->
                MessageCard("This server's Venus doesn't have Activity", "Update Venus on the server to see who did what")
            ActivityScreen.READY -> {
                val inner = width - pad * 2
                SearchRow(state)
                Spacer(Mod.height(VenusSpacing.SM))
                FilterRow(state, inner, measurer)
                Spacer(Mod.height(VenusSpacing.SM))
                Log(state, inner, measurer)
            }
        }
    }
}

@Composable
private fun MessageCard(
    message: String,
    subtext: String,
) {
    Card(Mod.fillMaxSize()) { EmptyState(message, Mod.fillMaxSize(), icon = "activity", subtext = subtext) }
}

/** The search box with Refresh at its right. */
@Composable
private fun SearchRow(state: ActivityPageState) {
    Row(Mod.fillWidth().height(ActivityModel.HEADER_H), gap = VenusSpacing.SM, align = Align.Center) {
        val view = state.view
        TextField(
            ActivityFields.SEARCH,
            state.queryText,
            state::updateQuery,
            Mod.weight(1f),
            status = if (view.loaded) foundLabel(state.queryText, view.entries.size, more = view.nextBeforeId != null) else null,
        )
        Button(
            "Refresh",
            state::requestFresh,
            Mod.size(ActivityModel.REFRESH_W, ActivityModel.HEADER_H),
            ButtonStyle.Ghost,
            horizontalPadding = 0,
        )
    }
}

/** The category filter: segments when they fit, otherwise a dropdown. */
@Composable
private fun FilterRow(
    state: ActivityPageState,
    inner: Int,
    measurer: TextMeasurer,
) {
    val labels = ActivityModel.FILTER_LABELS
    val segmentsWidth = SegmentMath.width(labels.map { measurer.width(it) })
    Row(Mod.fillWidth().height(ActivityModel.HEADER_H + 2), align = Align.Center) {
        if (ActivityModel.segmentsFit(segmentsWidth, inner)) {
            SegmentedControl(labels, state.filter, state::pick)
        } else {
            Dropdown(
                labels,
                state.filter,
                state::pick,
                Mod.size(minOf(inner, ActivityModel.MENU_W), ActivityModel.HEADER_H),
                label = ActivityModel.menuLabel(state.filter),
            )
        }
    }
}

// ---- Log ----

@Composable
private fun Log(
    state: ActivityPageState,
    inner: Int,
    measurer: TextMeasurer,
) {
    val entries = state.view.entries
    if (entries.isEmpty()) {
        val view = state.view
        if (!view.loaded && view.error == null && !state.waitedOut) {
            Card(Mod.fillWidth().weight(1f)) { SkeletonList(ActivityModel.ROW_HEIGHT, Mod.fillMaxSize().padding(Space.XS)) }
        } else {
            EmptyState(state.emptyText, Mod.fillWidth().weight(1f), icon = "activity")
        }
        return
    }
    // Headings change only when the entries or the day do.
    val today = java.time.LocalDate.ofInstant(java.time.Instant.ofEpochSecond(state.nowSeconds), java.time.ZoneId.systemDefault())
    val rows = remember(entries, today) { ActivityModel.rows(entries, state.nowSeconds * 1000) }
    LazyColumn(
        count = rows.size,
        itemHeight = ActivityModel.ROW_HEIGHT,
        mod = Mod.fillWidth().weight(1f).padding(0, 0, SCROLLBAR_ROOM, 0),
        state = state.list,
        scrollStep = ActivityModel.ROW_HEIGHT,
        drawOver = { scope ->
            val hovered = state.tooltipEntry
            if (hovered != null) {
                scope.canvas.tooltip(ActivityModel.tooltipLines(hovered), state.tooltipX + TOOLTIP_OFFSET, state.tooltipY)
                state.tooltipEntry = null
            }
        },
    ) { index ->
        when (val row = rows.getOrNull(index)) {
            is ActivityRow.Day -> DayRow(row.label)
            is ActivityRow.Entry -> EntryRow(state, row.entry, inner, measurer)
            null -> Unit
        }
    }
}

/** The heading over a day's entries, sitting low in its row so it reads with what follows. */
@Composable
private fun DayRow(label: String) {
    Canvas(
        mod = Mod.fillMaxSize().padding(ROW_PAD, 0),
        layoutKey = label,
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val y = b.bottom - canvas.lineHeight - Space.XS
            canvas.text(label, b.x, y, VenusTheme.TEXT_MUTED, b.width)
            val lineX = b.x + canvas.width(label) + Space.SM
            if (lineX < b.right) canvas.box(lineX, y + canvas.lineHeight / 2, b.right - lineX, 1, 0, VenusTheme.BORDER)
        },
    )
}

@Composable
private fun EntryRow(
    state: ActivityPageState,
    entry: ActivityEntry,
    inner: Int,
    measurer: TextMeasurer,
) {
    // Seconds tick over in state, so ages keep counting while nothing else changes.
    val age = ActivityModel.relativeTime(state.nowSeconds * 1000, entry.time)
    val textRoom = inner - SCROLLBAR_ROOM - ROW_PAD * 2 - ActivityModel.HEAD_SIZE - ROW_PAD
    val chipWidth = measurer.width(entry.category) + CHIP_PAD
    val showChip = ActivityModel.chipFits(textRoom - measurer.width(age) - AGE_GAP, measurer.width(entry.actor), chipWidth)
    Canvas(
        mod = Mod.fillMaxSize().padding(ROW_PAD, 1).hoverable(),
        direction = Direction.Row,
        gap = ROW_PAD,
        align = Align.Center,
        onDraw = { scope ->
            if (scope.hovered) {
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
                state.tooltipEntry = entry
                state.tooltipX = scope.pointerX
                state.tooltipY = scope.pointerY
            }
        },
    ) {
        PlayerHead(entry.actorUuid ?: entry.actor, state.showHeads, ActivityModel.HEAD_SIZE)
        Column(Mod.weight(1f), gap = ROW_TEXT_GAP) {
            Row(Mod.fillWidth(), gap = ActivityModel.CHIP_GAP, align = Align.Center) {
                if (showChip) {
                    Text(entry.actor)
                    Chip(entry.category, ActivityModel.categoryColor(entry.category))
                    Spacer(Mod.weight(1f))
                } else {
                    Text(entry.actor, Mod.weight(1f))
                }
                Text(age, Mod, VenusTheme.TEXT_DISABLED)
            }
            Text(entry.summary, Mod.fillWidth(), VenusTheme.TEXT_MUTED)
        }
    }
}
