package dev.ilgax.venus.client.ui.page.backups

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Chip
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.MenuItem
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.ProgressBar
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SWITCH_LABEL_ROOM
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.SortHeader
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.TABLE_HEADER_HEIGHT
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.WAIT_REASON
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.onMouseDown
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.reveal
import dev.ilgax.venus.client.ui.compose.ui.revealScope
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.BackupEntry
import dev.ilgax.venus.protocol.BackupRunPacket
import dev.ilgax.venus.protocol.BackupStatusPacket

private const val LEFT_BUTTON = 0
private const val DOT = 6
private const val LABEL_GAP = Space.XS
private const val ROW_PAD = Space.SM

/** The names of the page's native text boxes: what `TextField` asks for and what the page declares. */
object BackupsFields {
    /** How many backups to keep. */
    const val KEEP = "backups_keep"

    /** The size cap in megabytes. */
    const val CAP = "backups_cap"
}

/**
 * The Backups page as Compose: Back up now and Refresh with the totals, the chips that pick what
 * goes in, jars, Keep and Cap with Save and the nightly rule, the backup being made and the list of
 * backups with Keep and Delete. It looks and behaves like the classic `BackupsPage`; every decision
 * comes from [state]. [width] and [height] are the page's size in GUI pixels and [measurer] the
 * font's, which decide how the chips wrap and whether the nightly button fits. Keep and Cap are
 * native text boxes the page lays over their `TextField` nodes.
 */
@Composable
fun BackupsContent(
    state: BackupsState,
    width: Int,
    height: Int,
    measurer: TextMeasurer,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Column(Mod.fillMaxSize().padding(pad)) {
        when (state.view) {
            BackupsView.INACTIVE -> Spacer(Mod.fillMaxSize())
            BackupsView.UNSUPPORTED ->
                MessageCard("backups", "This server's Venus doesn't have Backups", "Update Venus on the server to back up here")
            BackupsView.LOADING -> {
                Header(state, measurer)
                Card(Mod.fillMaxSize()) { SkeletonList(BackupsModel.ROW_HEIGHT, Mod.fillMaxSize().padding(Space.XS)) }
            }
            BackupsView.READY -> {
                Header(state, measurer)
                state.status.packet?.let { Body(state, it, width - pad * 2, height - pad * 2, measurer) }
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
    state: BackupsState,
    key: String,
    label: String,
    style: ButtonStyle,
    onClick: () -> Unit,
    mod: Mod,
    enabled: Boolean = true,
    reason: String? = null,
) {
    val waiting = state.pendingKey != key && state.pendingRequestId != null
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

/** Totals or what went wrong on the left; Refresh and Back up now on the right. */
@Composable
private fun Header(
    state: BackupsState,
    measurer: TextMeasurer,
) {
    val packet = state.status.packet
    val caption = BackupsModel.caption(state.status, state.waitedOut)
    Row(Mod.fillWidth().height(BackupsModel.BUTTON_H), gap = LABEL_GAP, align = Align.Center) {
        Text(caption.text, Mod.weight(1f).padding(0, 0, LABEL_GAP, 0), caption.color)
        Button(
            "Refresh",
            state::refresh,
            Mod.size(BackupsModel.REFRESH_W, BackupsModel.BUTTON_H),
            ButtonStyle.Ghost,
            horizontalPadding = 0,
        )
        ActionButton(
            state,
            "start",
            "Back up now",
            ButtonStyle.Primary,
            state::start,
            Mod.size(BackupsModel.buttonWidth(measurer.width("Back up now")), BackupsModel.BUTTON_H),
            enabled = packet != null && packet.active == null,
            reason = if (packet == null) "Waiting for the server's backup status" else "A backup is already running",
        )
    }
    val fraction = packet?.let(BackupsModel::spaceFraction)
    val next = state.nextBackup
    if (fraction != null || next != null) {
        Spacer(Mod.height(Space.XS))
        Row(Mod.fillWidth().height(SPACE_ROW), gap = LABEL_GAP, align = Align.Center) {
            Text(next.orEmpty(), Mod.weight(1f), VenusTheme.TEXT_MUTED)
            if (fraction != null) {
                Canvas(
                    mod = Mod.size(SPACE_BAR_W, SPACE_ROW),
                    layoutKey = fraction,
                    onDraw = { scope ->
                        val b = scope.bounds
                        scope.canvas.progress(b.x, b.centerY - 2, b.width, 4, fraction, BackupsModel.spaceColor(fraction))
                    },
                )
                Text("${Math.round(fraction * 100)}% used", color = VenusTheme.TEXT_DISABLED)
            }
        }
    }
    Spacer(Mod.height(VenusSpacing.SM))
}

private const val SPACE_ROW = 10
private const val SPACE_BAR_W = 90

@Composable
private fun Body(
    state: BackupsState,
    packet: BackupStatusPacket,
    innerWidth: Int,
    innerHeight: Int,
    measurer: TextMeasurer,
) {
    packet.restore?.let {
        RestoreBanner(state, it, innerWidth, measurer)
        Spacer(Mod.height(VenusSpacing.SM))
    }
    Picks(state, packet, innerWidth, innerHeight, measurer)
    SettingsRow(state, innerWidth, measurer)
    Spacer(Mod.height(BackupsModel.CHIP_GAP))
    val notNumbers = BackupsModel.notWhole(state.keepText) || BackupsModel.notWhole(state.capText)
    val hint = BackupsModel.hint(state.dirty, if (notNumbers) BackupsModel.ENTER_NUMBERS else state.draftProblem)
    TextLine(hint.text, hint.color)
    Spacer(Mod.height(VenusSpacing.SM))
    val active = packet.active
    if (active != null) {
        ActiveCard(active)
        Spacer(Mod.height(VenusSpacing.SM))
    } else {
        packet.lastFailure?.let {
            TextLine("Last backup failed: $it", VenusTheme.DANGER)
            Spacer(Mod.height(VenusSpacing.SM))
        }
    }
    Card(Mod.fillWidth().weight(1f).padding(1)) { BackupRows(state, packet.backups) }
}

/** One line of text in a strip as tall as a line of the classic page. */
@Composable
private fun TextLine(
    text: String,
    color: Int,
) {
    Row(Mod.fillWidth().height(BackupsModel.LINE_HEIGHT), align = Align.Center) { Text(text, Mod.weight(1f), color) }
}

/** "What goes in": one chip per thing at the top of the server folder, lit when picked. */
@Composable
private fun Picks(
    state: BackupsState,
    packet: BackupStatusPacket,
    innerWidth: Int,
    innerHeight: Int,
    measurer: TextMeasurer,
) {
    Text("What goes in", Mod.fillWidth(), VenusTheme.TEXT_MUTED)
    Spacer(Mod.height(BackupsModel.CHIP_GAP))
    val missing = state.selection.filter { picked -> packet.items.none { it.path == picked } }
    val chips =
        packet.items.map { Triple(it.path, false, BackupsModel.itemColor(it)) } + missing.map { Triple(it, true, VenusTheme.WARNING) }
    if (chips.isEmpty()) {
        Row(Mod.fillWidth().height(BackupsModel.CHIP_H), align = Align.Center) {
            Text(BackupsModel.NO_ITEMS, Mod.weight(1f), VenusTheme.TEXT_DISABLED)
        }
    } else {
        val labels = chips.map { BackupsModel.chipLabel(it.first, it.second) }
        val rows =
            BackupsModel.chipRows(
                labels.map { measurer.width(it) + CHIP_PAD },
                innerWidth,
                BackupsModel.maxChipRows(innerHeight, measurer.lineHeight),
            )
        Column(Mod.fillWidth(), gap = BackupsModel.CHIP_GAP) {
            for (row in rows) {
                Row(Mod.fillWidth().height(BackupsModel.CHIP_H), gap = BackupsModel.CHIP_GAP) {
                    for (index in row) {
                        val (path, _, color) = chips[index]
                        val on = path in state.selection
                        Chip(
                            labels[index],
                            if (on) color else VenusTheme.TEXT_DISABLED,
                            Mod.clickable { if (it == LEFT_BUTTON) state.togglePick(path) },
                        )
                    }
                }
            }
        }
    }
    Spacer(Mod.height(VenusSpacing.SM))
}

/** Space a chip adds to its label's width: what [Chip] measures itself with. */
private const val CHIP_PAD = Space.SM * 2

/** Jars, how many to keep, the size cap and Save; the nightly rule on the right. */
@Composable
private fun SettingsRow(
    state: BackupsState,
    innerWidth: Int,
    measurer: TextMeasurer,
) {
    val jarsLabel = "Include jars"
    val saveWidth = BackupsModel.buttonWidth(measurer.width("Save"))
    val nightlyWidth = BackupsModel.buttonWidth(measurer.width("Add nightly backup"))
    val used =
        BackupsModel.settingsRowWidth(
            measurer.width(jarsLabel) + SWITCH_LABEL_ROOM,
            measurer.width("Keep"),
            measurer.width("Cap MB"),
            saveWidth,
        )
    Row(Mod.fillWidth().height(BackupsModel.BUTTON_H), align = Align.Center) {
        Switch(state.includeJars, { state.toggleJars() }, label = jarsLabel)
        Spacer(Mod.width(VenusSpacing.SM))
        Labelled("Keep", BackupsFields.KEEP, state.keepText, state::updateKeep, BackupsModel.KEEP_W, BackupsModel.notWhole(state.keepText))
        Spacer(Mod.width(VenusSpacing.SM))
        Labelled("Cap MB", BackupsFields.CAP, state.capText, state::updateCap, BackupsModel.CAP_W, BackupsModel.notWhole(state.capText))
        Spacer(Mod.width(VenusSpacing.SM))
        ActionButton(
            state,
            "save",
            "Save",
            ButtonStyle.Secondary,
            state::save,
            Mod.size(saveWidth, BackupsModel.BUTTON_H),
            enabled = state.dirty,
            reason = "Nothing has changed",
        )
        Spacer(Mod.weight(1f))
        if (state.eventsSupported && BackupsModel.nightlyFits(innerWidth, nightlyWidth, used)) {
            Button(
                "Add nightly backup",
                state::addNightly,
                Mod.size(nightlyWidth, BackupsModel.BUTTON_H),
                ButtonStyle.Ghost,
                horizontalPadding = 0,
                busy = state.ruleRunning,
            )
        }
    }
}

/** A small number box with its label in front, red while what it holds is [wrong]. */
@Composable
private fun Labelled(
    label: String,
    key: String,
    value: String,
    onValueChange: (String) -> Unit,
    fieldWidth: Int,
    wrong: Boolean,
) {
    Text(label, Mod, VenusTheme.TEXT_MUTED)
    Spacer(Mod.width(LABEL_GAP))
    TextField(key, value, onValueChange, Mod.size(fieldWidth, BackupsModel.BUTTON_H), error = wrong)
}

/** The backup being made: what it is doing, a bar for the bytes zipped and who started it. */
@Composable
private fun ActiveCard(run: BackupRunPacket) {
    Card(
        Mod.fillWidth().height(BackupsModel.ACTIVE_HEIGHT).padding(ACTIVE_PAD_X, ACTIVE_PAD_TOP, ACTIVE_PAD_X, ACTIVE_PAD_BOTTOM),
        border = Colors.withAlpha(VenusTheme.ACCENT, 0.45f),
        gap = BackupsModel.CHIP_GAP,
    ) {
        Text(BackupsModel.activeHeadline(run), Mod.fillWidth())
        ProgressBar(BackupsModel.progress(run), Mod.fillWidth().height(PROGRESS_H))
        Text(BackupsModel.activeDetails(run), Mod.fillWidth(), VenusTheme.TEXT_DISABLED)
    }
}

private const val ACTIVE_PAD_X = Space.MD
private const val ACTIVE_PAD_TOP = 7
private const val ACTIVE_PAD_BOTTOM = Space.XS
private const val PROGRESS_H = 4

@Composable
private fun BackupRows(
    state: BackupsState,
    backups: List<BackupEntry>,
) {
    if (backups.isEmpty()) {
        val canStart = state.status.packet?.active == null && state.pendingRequestId == null
        EmptyState(BackupsModel.NO_BACKUPS, Mod.fillMaxSize(), action = "Back up now".takeIf { canStart }, onAction = state::start)
        return
    }
    val rowHeight = BackupsModel.ROW_HEIGHT
    val sorted = state.sortedBackups(backups)
    state.picked.retain(sorted.map { it.name })
    Column(Mod.fillMaxSize()) {
        val header = Mod.padding(Space.XS, Space.XXS, Space.SM, 0)
        if (state.picked.isEmpty) {
            SortHeader(
                listOf(BackupsModel.SORT_DATE, BackupsModel.SORT_NAME),
                state.sort,
                { state.sort = it },
                header,
                trailing = listOf(BackupsModel.SORT_SIZE),
                // The sizes end before each row's Restore, Keep and Delete buttons.
                trailingInset = BackupsModel.RESTORE_W + BackupsModel.KEEP_BUTTON_W + BackupsModel.DELETE_W + ROW_PAD * 3,
            )
        } else {
            Row(header.fillWidth().height(TABLE_HEADER_HEIGHT), gap = Space.XS, align = Align.Center) {
                Text("${state.picked.selected.size} selected", Mod.weight(1f), VenusTheme.TEXT_MUTED)
                Button(
                    "Delete ${state.picked.selected.size}",
                    state::deletePicked,
                    Mod.height(TABLE_HEADER_HEIGHT),
                    style = ButtonStyle.Danger,
                    horizontalPadding = Space.SM,
                    enabled = !state.bulkRunning && state.pendingRequestId == null,
                    disabledReason = WAIT_REASON,
                )
                Button(
                    "Clear",
                    state.picked::clear,
                    Mod.height(TABLE_HEADER_HEIGHT),
                    style = ButtonStyle.Ghost,
                    horizontalPadding = Space.SM,
                )
            }
        }
        // Rows sit inside a little inset, leaving room on the right for the scrollbar.
        val inset = Mod.fillWidth().weight(1f).padding(Space.XXS, 0, Space.SM, 0)
        LazyColumn(sorted.size, rowHeight, inset, state.list, rowHeight * VenusDimensions.SCROLL_LINES) { index ->
            BackupRow(state, sorted[index])
        }
    }
}

/** Whether the button with [key] is busy or still flashing how it went, so it stays in view. */
private fun BackupsState.inUse(key: String): Boolean = pendingKey == key || lastResult?.forKey(key)?.flash() != null

@Composable
private fun BackupRow(
    state: BackupsState,
    backup: BackupEntry,
) {
    val picked = backup.name in state.picked.selected
    val copy = LocalCopy.current
    val keepAction = BackupsModel.keepAction(backup)
    val keepLabel = if (backup.kept) "Unkeep" else "Keep"
    val restore = state.status.packet?.restore
    val needed = RestoreModel.needs(restore, backup.name)
    val restoreBlocked =
        when {
            !state.restoreSupported -> RestoreModel.UPDATE_SERVER
            RestoreModel.waiting(restore) -> RestoreModel.ALREADY_WAITING
            state.status.packet?.active != null -> "A backup is running"
            else -> null
        }
    val menu = {
        buildList {
            if (state.pendingRequestId == null) {
                if (restoreBlocked == null) add(MenuItem("Restore") { state.restore(backup) })
                add(MenuItem(keepLabel) { state.toggleKept(backup) })
                if (!needed) add(MenuItem("Delete", danger = true) { state.delete(backup) })
            }
            add(MenuItem("Copy name") { copy(backup.name) })
        }
    }
    Canvas(
        mod =
            Mod
                .fillMaxSize()
                .padding(ROW_PAD, 0, ROW_PAD, 0)
                .onMouseDown { _, _, button, modifiers -> if (button == 0) state.pick(backup, modifiers) }
                .hoverable()
                .revealScope()
                .contextMenu(menu),
        direction = Direction.Row,
        gap = ROW_PAD,
        align = Align.Center,
        onDraw = { scope ->
            val b = scope.bounds.inset(0, 1)
            if (picked) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.ACTIVE)
                scope.canvas.box(b.x + 1, b.y + 5, 2, b.height - 10, 1, VenusTheme.ACCENT)
            } else if (scope.hoveredWithin) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        val restoring = needed && restore?.name == backup.name
        val dotColor = if (needed) VenusTheme.WARNING else BackupsModel.backupDotColor(backup)
        Canvas(
            mod = Mod.size(DOT, DOT),
            onDraw = { scope ->
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, DOT, DOT, DOT / 2, dotColor)
            },
        )
        Column(Mod.weight(1f).clip(), gap = Space.XS) {
            Row(Mod.fillWidth(), gap = ROW_PAD) {
                Text(BackupsModel.backupTitle(backup), Mod.weight(1f))
                Text(BackupsModel.formatBytes(backup.sizeBytes), Mod, VenusTheme.TEXT_MUTED)
            }
            Text(
                (if (restoring) "restore waiting  ·  " else "") + BackupsModel.backupDetails(backup),
                Mod.fillWidth(),
                if (restoring) VenusTheme.WARNING else BackupsModel.backupDetailsColor(backup),
            )
        }
        ActionButton(
            state,
            "restore-preview:${backup.name}",
            "Restore",
            ButtonStyle.Ghost,
            { state.restore(backup) },
            Mod.size(BackupsModel.RESTORE_W, BackupsModel.BUTTON_H).reveal {
                picked || state.inUse("restore-preview:${backup.name}")
            },
            enabled = restoreBlocked == null,
            reason = restoreBlocked,
        )
        ActionButton(
            state,
            "$keepAction:${backup.name}",
            keepLabel,
            ButtonStyle.Ghost,
            { state.toggleKept(backup) },
            Mod.size(BackupsModel.KEEP_BUTTON_W, BackupsModel.BUTTON_H).reveal { picked || state.inUse("$keepAction:${backup.name}") },
        )
        ActionButton(
            state,
            "delete:${backup.name}",
            "Delete",
            ButtonStyle.Danger,
            { state.delete(backup) },
            Mod.size(BackupsModel.DELETE_W, BackupsModel.BUTTON_H).reveal { picked || state.inUse("delete:${backup.name}") },
            enabled = !needed,
            reason = RestoreModel.NEEDED,
        )
    }
}
