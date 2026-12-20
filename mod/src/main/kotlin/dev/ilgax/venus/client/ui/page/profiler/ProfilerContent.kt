package dev.ilgax.venus.client.ui.page.profiler

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SWITCH_LABEL_ROOM
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.WAIT_REASON
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.PROFILE_DURATIONS
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
import dev.ilgax.venus.protocol.ProfileRunPacket

private const val LEFT_BUTTON = 0
private const val DOT = 6
private const val CHIP_PAD = Space.MD
private const val ROW_PAD = Space.SM
private const val COPY_PATH_PAD = Space.SM
private const val ACTIVE_PAD_X = Space.MD

/** Space between the two options. */
private const val OPTION_GAP = Space.MD

/** Labels of the options that switch on or off. */
private const val SAVE_LABEL = "Save to file instead"

/**
 * The Profiler page as Compose: the length of the profile with Refresh, the two options with Start
 * profiler and Heap summary, the profile in progress with Stop and Cancel, and the recent profiles with
 * their viewer link. It looks and behaves like the classic `ProfilerPage`; every decision comes from
 * [state]. [width] is the page's width in GUI pixels and [measurer] the font's, which decide whether
 * Refresh fits and whether Start and Heap summary share a row with the options.
 */
@Composable
fun ProfilerContent(
    state: ProfilerPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Column(Mod.fillMaxSize().padding(pad)) {
        when (state.view) {
            ProfilerView.INACTIVE -> Spacer(Mod.fillMaxSize())
            ProfilerView.UNSUPPORTED ->
                MessageCard("profiler", "This server's Venus doesn't have the Profiler", "Update Venus on the server to use spark here")
            ProfilerView.READY -> {
                val inner = width - pad * 2
                LengthRow(state, inner, measurer)
                Spacer(Mod.height(VenusSpacing.SM))
                OptionsAndButtons(state, inner, measurer)
                Spacer(Mod.height(VenusSpacing.SM))
                val active = state.active
                if (active != null) {
                    ActiveCard(state, active, measurer)
                } else {
                    val caption = ProfilerModel.caption(state.status, state.waitedOut, state.saveToFile)
                    Row(Mod.fillWidth().height(ProfilerModel.LINE_HEIGHT), align = Align.Center) {
                        Text(caption.text, Mod.weight(1f), caption.color)
                    }
                }
                Spacer(Mod.height(VenusSpacing.SM))
                Card(Mod.fillWidth().weight(1f).padding(1)) { RecentRows(state) }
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

/** A button for a server request: disabled while another one runs, a spinner while its own does, then a ✓ or ✗. */
@Composable
private fun ActionButton(
    state: ProfilerPageState,
    key: String,
    label: String,
    style: ButtonStyle,
    onClick: () -> Unit,
    mod: Mod,
    enabled: Boolean = true,
) {
    val waiting = state.pendingKey != key && state.pendingRequestId != null
    val reason =
        when {
            !state.available -> "The profiler isn't available on this server"
            state.active != null -> "A profile is already running"
            else -> null
        }
    Button(
        label = label,
        onClick = onClick,
        mod = mod,
        style = style,
        enabled = enabled && !waiting,
        horizontalPadding = 0,
        disabledReason =
            if (!enabled) {
                reason
            } else if (waiting) {
                WAIT_REASON
            } else {
                null
            },
        busy = state.pendingKey == key,
        result = state.lastResult?.forKey(key),
    )
}

/** The length of the profile on the left, Refresh on the right when there is room for it. */
@Composable
private fun LengthRow(
    state: ProfilerPageState,
    innerWidth: Int,
    measurer: TextMeasurer,
) {
    val labels = PROFILE_DURATIONS.map(ProfilerModel::durationLabel)
    val segmentsWidth = SegmentMath.width(labels.map { measurer.width(it) })
    Row(Mod.fillWidth().height(ProfilerModel.HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        SegmentedControl(
            labels = labels,
            selected = PROFILE_DURATIONS.indexOf(state.duration).coerceAtLeast(0),
            onSelect = { state.pickDuration(PROFILE_DURATIONS[it]) },
            mod = Mod.shrink(1f),
        )
        Spacer(Mod.weight(1f))
        if (ProfilerModel.refreshFits(innerWidth, segmentsWidth)) {
            Button(
                "Refresh",
                state::refresh,
                Mod.size(ProfilerModel.REFRESH_W, ProfilerModel.HEADER_HEIGHT),
                ButtonStyle.Ghost,
                horizontalPadding = 0,
            )
        }
    }
}

/** The two options, then Start and Heap summary: on the same row when they fit, below otherwise. */
@Composable
private fun OptionsAndButtons(
    state: ProfilerPageState,
    innerWidth: Int,
    measurer: TextMeasurer,
) {
    val spikes = ProfilerModel.spikesLabel(PROFILE_SPIKE_MILLIS)
    val startWidth = ProfilerModel.buttonWidth(measurer.width("Start profiler"))
    val heapWidth = ProfilerModel.buttonWidth(measurer.width("Heap summary"))
    val optionsWidth = measurer.width(spikes) + measurer.width(SAVE_LABEL) + SWITCH_LABEL_ROOM * 2 + OPTION_GAP
    val shared = ProfilerModel.buttonsShareRow(innerWidth, optionsWidth, startWidth + ProfilerModel.CHIP_GAP + heapWidth)
    val rowMod = Mod.fillWidth().height(ProfilerModel.BUTTON_H)
    if (shared) {
        Row(rowMod, align = Align.Center) {
            Options(state, spikes)
            Spacer(Mod.weight(1f))
            StartButtons(state, startWidth, heapWidth)
        }
    } else {
        Row(rowMod, align = Align.Center) { Options(state, spikes) }
        Spacer(Mod.height(VenusSpacing.SM))
        Row(rowMod, justify = Justify.End, align = Align.Center) { StartButtons(state, startWidth, heapWidth) }
    }
}

@Composable
private fun Options(
    state: ProfilerPageState,
    spikes: String,
) {
    Switch(state.onlySpikes, { state.toggleSpikes() }, label = spikes)
    Spacer(Mod.width(OPTION_GAP))
    Switch(state.saveToFile, { state.toggleSaveToFile() }, label = SAVE_LABEL)
}

@Composable
private fun StartButtons(
    state: ProfilerPageState,
    startWidth: Int,
    heapWidth: Int,
) {
    ActionButton(
        state,
        "heap",
        "Heap summary",
        ButtonStyle.Secondary,
        state::heapSummary,
        Mod.size(heapWidth, ProfilerModel.BUTTON_H),
        enabled = state.canStart,
    )
    Spacer(Mod.width(ProfilerModel.CHIP_GAP))
    ActionButton(
        state,
        "start",
        "Start profiler",
        ButtonStyle.Primary,
        state::start,
        Mod.size(startWidth, ProfilerModel.BUTTON_H),
        enabled = state.canStart,
    )
}

private const val PROGRESS_H = 4

/** The profile in progress: what it is doing and who started it, with Stop and Cancel while it can be stopped. */
@Composable
private fun ActiveCard(
    state: ProfilerPageState,
    run: ProfileRunPacket,
    measurer: TextMeasurer,
) {
    val fraction = state.activeFraction
    val barRoom = if (fraction != null) PROGRESS_H + ProfilerModel.CHIP_GAP else 0
    Card(
        Mod.fillWidth().height(ProfilerModel.ACTIVE_HEIGHT + barRoom),
        border = Colors.withAlpha(VenusTheme.ACCENT, 0.45f),
    ) {
        Row(Mod.fillMaxSize().padding(ACTIVE_PAD_X, 0), gap = ROW_PAD, align = Align.Center) {
            Dot(VenusTheme.ACCENT)
            Column(Mod.weight(1f).clip(), gap = ProfilerModel.CHIP_GAP) {
                Text(state.activeHeadline, Mod.fillWidth())
                Text(ProfilerModel.details(run, withTime = true), Mod.fillWidth(), VenusTheme.TEXT_DISABLED)
                if (fraction != null) {
                    Canvas(
                        mod = Mod.fillWidth().height(PROGRESS_H),
                        layoutKey = fraction,
                        onDraw = { scope ->
                            val b = scope.bounds
                            scope.canvas.progress(b.x, b.y, b.width, PROGRESS_H, fraction, VenusTheme.ACCENT)
                        },
                    )
                }
            }
            if (ProfilerModel.stoppable(run)) {
                val stopLabel = ProfilerModel.stopLabel(run, state.saveToFile)
                ActionButton(
                    state,
                    "cancel",
                    "Cancel",
                    ButtonStyle.Danger,
                    state::cancel,
                    Mod.size(ProfilerModel.CANCEL_W, ProfilerModel.BUTTON_H),
                )
                ActionButton(
                    state,
                    "stop",
                    stopLabel,
                    ButtonStyle.Primary,
                    state::stop,
                    Mod.size(ProfilerModel.buttonWidth(measurer.width(stopLabel)), ProfilerModel.BUTTON_H),
                )
            }
        }
    }
}

@Composable
private fun Dot(color: Int) {
    Canvas(
        mod = Mod.size(DOT, DOT),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, DOT, DOT, DOT / 2, color)
        },
    )
}

@Composable
private fun RecentRows(state: ProfilerPageState) {
    val recent =
        state.status.packet
            ?.recent
            .orEmpty()
    if (recent.isEmpty()) {
        // Until the first answer there is nothing to say, as on the classic page.
        if (state.status.packet != null) EmptyState(ProfilerModel.NO_PROFILES, Mod.fillMaxSize())
        return
    }
    val rowHeight = ProfilerModel.ROW_HEIGHT
    // Rows sit inside a little inset, leaving room on the right for the scrollbar.
    val inset = Mod.fillMaxSize().padding(Space.XXS, 0, Space.SM, 0)
    LazyColumn(recent.size, rowHeight, inset, state.list, rowHeight * VenusDimensions.SCROLL_LINES) { index ->
        RecentRow(state, recent[index])
    }
}

/** A tick, a cross, a dash or a dot in [color], [MARK] pixels square. */
@Composable
private fun RunMarkIcon(
    mark: ProfilerModel.RunMark,
    color: Int,
) {
    Canvas(
        mod = Mod.size(MARK, MARK),
        layoutKey = mark,
        onDraw = { scope ->
            val b = scope.bounds
            val c = scope.canvas

            fun px(
                x: Int,
                y: Int,
                w: Int = 2,
                h: Int = 2,
            ) = c.box(b.x + x, b.y + y, w, h, 0, color)
            when (mark) {
                ProfilerModel.RunMark.DONE -> {
                    for (i in 0..2) px(i, 3 + i)
                    for (i in 0..4) px(2 + i, 5 - i)
                }
                ProfilerModel.RunMark.FAILED -> for (i in 0..5) {
                    px(i, i)
                    px(5 - i, i)
                }
                ProfilerModel.RunMark.CANCELLED -> px(1, 3, MARK - 2, 2)
                ProfilerModel.RunMark.RUNNING -> c.box(b.x + 1, b.y + 1, DOT, DOT, DOT / 2, color)
            }
        },
    )
}

private const val MARK = 8

@Composable
private fun RecentRow(
    state: ProfilerPageState,
    run: ProfileRunPacket,
) {
    val link = run.link
    val file = run.file
    Canvas(
        mod = Mod.fillMaxSize().padding(ROW_PAD, 0, ROW_PAD, 0).hoverable(),
        direction = Direction.Row,
        gap = ROW_PAD,
        align = Align.Center,
        onDraw = { scope ->
            if (scope.hovered) {
                val b = scope.bounds.inset(0, 1)
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        RunMarkIcon(ProfilerModel.mark(run), ProfilerModel.dotColor(run))
        Column(Mod.weight(1f).clip(), gap = Space.XS) {
            Row(Mod.fillWidth(), gap = ROW_PAD) {
                Text(ProfilerModel.recentTitle(run), Mod.weight(1f))
                Text(ProfilerModel.recentTime(run), Mod, VenusTheme.TEXT_DISABLED)
            }
            Text(ProfilerModel.recentDetails(run), Mod.fillWidth(), ProfilerModel.recentDetailsColor(run))
        }
        if (link != null) {
            val small = Mod.size(ProfilerModel.SMALL_W, ProfilerModel.BUTTON_H)
            Row(gap = ProfilerModel.CHIP_GAP) {
                Button("Open", { state.openLink(link) }, small, horizontalPadding = 0)
                Button("Copy", { state.copyLink(link) }, small, ButtonStyle.Ghost, horizontalPadding = 0)
            }
        } else if (file != null) {
            Button(
                "Copy path",
                { state.copyPath(file) },
                Mod.height(ProfilerModel.BUTTON_H),
                ButtonStyle.Ghost,
                horizontalPadding = COPY_PATH_PAD,
            )
        }
    }
}
