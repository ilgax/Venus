package dev.ilgax.venus.client.ui.page.players

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Chip
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.MenuItem
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Notice
import dev.ilgax.venus.client.ui.compose.ui.Overlay
import dev.ilgax.venus.client.ui.compose.ui.PLAYER_STATUS_W
import dev.ilgax.venus.client.ui.compose.ui.PlayerHead
import dev.ilgax.venus.client.ui.compose.ui.PlayerRow
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.ScrollColumn
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Separator
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.SortHeader
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.TABLE_HEADER_HEIGHT
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.Tile
import dev.ilgax.venus.client.ui.compose.ui.Title
import dev.ilgax.venus.client.ui.compose.ui.WAIT_REASON
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.foundLabel
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.maxWidth
import dev.ilgax.venus.client.ui.compose.ui.minWidth
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerSummaryPacket

/** The names of the page's native text boxes: what `TextField` asks for and what the page declares. */
object PlayersFields {
    const val SEARCH = "search"
    const val NAME = "name"
    const val REASON = "reason"
}

/** Height of the header controls (search, filters, Add player). */
private const val HEADER_HEIGHT = 22

/** The profile's header band with the avatar, name and Back button. */
private const val HERO_HEIGHT = 60
private const val BACK_WIDTH = 64
private const val MIN_ACTION_WIDTH = 64
private const val MAX_ACTION_WIDTH = 120
private const val DETAIL_SCROLL_STEP = 12
private const val COMPACT_HEADER_WIDTH = 300
private const val WIDE_TILES_WIDTH = 420
private const val MAX_SEARCH_WIDTH = 260
private const val MIN_SEARCH_WIDTH = 80
private const val MODAL_WIDTH = 300
private const val MODAL_PAD = Space.MD

/** The status header's width: a row's status and the gap before it, less the header's narrower gap. */
private const val STATUS_COLUMN = PLAYER_STATUS_W + Space.SM * 2 - Space.XXS

/**
 * The Players page as Compose: the player list with search and filters, a profile with its tiles
 * and actions, and the Ban and Add player dialogs. It looks and behaves like the classic
 * `PlayersPage`; every decision comes from [state]. [width] is the page's width in GUI pixels,
 * which picks the compact header and the number of tile columns.
 */
@Composable
fun PlayersContent(
    state: PlayersState,
    width: Int,
    /** False when the caller draws the dialog itself, to cover more than this page (see [PlayersDialogLayer]). */
    ownDialog: Boolean = true,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    val innerWidth = width - pad * 2
    Box(Mod.fillMaxSize().padding(pad)) {
        val uuid = state.selectedUuid
        if (uuid == null) {
            PlayerListView(state, innerWidth)
        } else {
            // A new profile starts scrolled to the top.
            key(uuid) { PlayerDetailView(state, uuid, innerWidth) }
        }
        if (ownDialog) PlayersDialogLayer(state)
    }
}

/** The open Ban or Add player dialog, dimming whatever it is placed in. */
@Composable
internal fun PlayersDialogLayer(state: PlayersState) {
    val dialog = state.dialog
    if (dialog != null) DialogOverlay(state, dialog)
}

// ---- List ----

@Composable
private fun PlayerListView(
    state: PlayersState,
    innerWidth: Int,
) {
    val history = state.history
    Column(Mod.fillMaxSize()) {
        Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.MD, justify = Justify.SpaceBetween) {
            TextField(
                PlayersFields.SEARCH,
                state.query,
                state::updateQuery,
                Mod
                    .weight(1f)
                    .minWidth(MIN_SEARCH_WIDTH)
                    .maxWidth(MAX_SEARCH_WIDTH)
                    .height(HEADER_HEIGHT),
                status = foundLabel(state.query, state.visiblePlayers.size),
            )
            if (history) {
                val label = if (innerWidth < COMPACT_HEADER_WIDTH) "Add" else "Add player"
                Button(
                    label,
                    { state.openDialog(PlayersDialog.ADD) },
                    Mod.height(HEADER_HEIGHT),
                    style = ButtonStyle.Primary,
                    horizontalPadding = 11,
                )
            } else {
                Filters(state, Mod.shrink(1f))
            }
        }
        if (history) {
            // With history the filters get their own row so six of them still fit a narrow panel.
            Spacer(Mod.height(VenusSpacing.SM))
            Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
                Filters(state, Mod.shrink(1f))
                state.notice?.let { Notice(it, Mod.weight(1f)) }
            }
        }
        Spacer(Mod.height(VenusSpacing.SM))
        PlayerListCard(state, Mod.fillWidth().weight(1f))
    }
}

@Composable
private fun Filters(
    state: PlayersState,
    mod: Mod,
) {
    val filters = state.filters
    SegmentedControl(
        labels = filters.map { it.label },
        selected = filters.indexOf(state.activeFilter).coerceAtLeast(0),
        onSelect = { state.selectFilter(filters[it]) },
        mod = mod,
    )
}

/** How tall each placeholder line of a player's details is while they load. */
private const val DETAIL_SKELETON_ROW = 18

@Composable
private fun PlayerListCard(
    state: PlayersState,
    mod: Mod,
) {
    Card(mod.padding(1)) {
        val players = state.visiblePlayers
        val emptyText = PlayersModel.emptyListText(players, state.playerListError, state.query)
        when {
            !state.sessionActive && players.isEmpty() -> Spacer(Mod.fillMaxSize())
            emptyText != null && state.query.isNotBlank() && state.playerListError == null ->
                EmptyState(emptyText, Mod.fillMaxSize(), action = "Clear search", onAction = { state.updateQuery("") })
            emptyText != null -> EmptyState(emptyText, Mod.fillMaxSize())
            else ->
                Column(Mod.fillMaxSize()) {
                    if (state.picked.isEmpty) {
                        SortHeader(
                            listOf(PlayersSort.NAME),
                            state.sort,
                            { state.sort = it },
                            Mod.padding(Space.XS, Space.XXS, Space.SM, 0),
                            // As wide as a row's status, so Op sits over the OP chips.
                            trailing = listOf(PlayersSort.ROLE, PlayersSort.STATUS.copy(width = STATUS_COLUMN)),
                        )
                    } else {
                        BulkBar(state, Mod.padding(Space.XS, Space.XXS, Space.SM, 0))
                    }
                    PlayerRows(state, players)
                }
        }
    }
}

/** What the picked players can have done to all of them at once. */
@Composable
private fun BulkBar(
    state: PlayersState,
    mod: Mod,
) {
    Row(mod.fillWidth().height(TABLE_HEADER_HEIGHT), gap = Space.XS, align = Align.Center) {
        Text("${state.picked.selected.size} selected", Mod.weight(1f), VenusTheme.TEXT_MUTED)
        val kick = state.bulkTargets(PlayersState.BULK_KICK).size
        Button(
            if (kick > 0) "Kick $kick" else "Kick",
            { state.runBulk(PlayersState.BULK_KICK) },
            Mod.height(TABLE_HEADER_HEIGHT),
            style = ButtonStyle.Danger,
            horizontalPadding = Space.SM,
            enabled = kick > 0,
            disabledReason = "None of them is online",
        )
        Button(
            "Whitelist",
            { state.runBulk(PlayersState.BULK_WHITELIST) },
            Mod.height(TABLE_HEADER_HEIGHT),
            horizontalPadding = Space.SM,
        )
        Button("Clear", state.picked::clear, Mod.height(TABLE_HEADER_HEIGHT), style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
    }
}

@Composable
private fun PlayerRows(
    state: PlayersState,
    players: List<PlayerSummaryPacket>,
) {
    val rowHeight = VenusDimensions.ROW_HEIGHT + 4
    val copy = LocalCopy.current
    val now = state.clockMinutes * 60_000
    // Rows sit inside a little inset, leaving room on the right for the scrollbar.
    ScrollColumn(Mod.fillWidth().weight(1f).padding(Space.XXS, 0, Space.SM, 0), scrollStep = rowHeight * VenusDimensions.SCROLL_LINES) {
        for (player in players) {
            key(player.uuid) {
                PlayerRow(
                    player.displayName,
                    player.uuid,
                    player.online,
                    player.operator,
                    state.showHeads,
                    { state.select(player.uuid) },
                    Mod.fillWidth().height(rowHeight).contextMenu { playerMenu(state, player, copy) },
                    selected = player.uuid in state.picked.selected,
                    status = PlayersModel.statusText(player.online, player.lastSeen, now),
                    statusTip = PlayersModel.lastSeenExact(player.online, player.lastSeen),
                    onPick = { state.pick(player.uuid, it) },
                )
            }
        }
    }
}

private fun playerMenu(
    state: PlayersState,
    player: PlayerSummaryPacket,
    copy: (String) -> Unit,
): List<MenuItem> =
    buildList {
        add(MenuItem("Open profile") { state.select(player.uuid) })
        if (state.pendingRequestId == null) {
            for (action in PlayersModel.rowActions(player, state.history)) {
                add(MenuItem(action.label, action.danger) { state.runRowAction(player, action) })
            }
        }
        add(MenuItem("Copy name") { copy(player.displayName) })
        add(MenuItem("Copy UUID") { copy(player.uuid) })
    }

// ---- Profile ----

@Composable
private fun PlayerDetailView(
    state: PlayersState,
    uuid: String,
    innerWidth: Int,
) {
    val summary = PlayersModel.findSummary(state.playerList, uuid)
    val detail = state.playerDetail?.takeIf { it.uuid == uuid }
    Card(Mod.fillMaxSize()) {
        Hero(state, uuid, summary, detail)
        Separator(Mod.fillWidth().padding(horizontal = 8))
        // The body sits 14 px in from the card's sides and bottom.
        Box(Mod.fillWidth().weight(1f).padding(Space.MD, Space.XS, Space.MD, Space.MD)) {
            if (detail == null) {
                val error = state.playerDetailError
                if (error == null) {
                    SkeletonList(DETAIL_SKELETON_ROW, Mod.fillMaxSize(), leading = false)
                } else {
                    EmptyState(error, Mod.fillMaxSize(), icon = "players")
                }
            } else {
                ScrollColumn(Mod.fillMaxSize(), scrollStep = DETAIL_SCROLL_STEP, scrollbar = false) {
                    DetailFields(state, detail, innerWidth - 28)
                }
            }
        }
    }
}

@Composable
private fun Hero(
    state: PlayersState,
    uuid: String,
    summary: PlayerSummaryPacket?,
    detail: PlayerDetail?,
) {
    val glow = state.glow
    Canvas(
        mod = Mod.fillWidth().height(HERO_HEIGHT).padding(Space.MD, Space.MD, Space.MD, 0),
        direction = Direction.Row,
        gap = Space.MD,
        onDraw = { scope ->
            // A soft accent wash behind the header.
            if (glow) {
                val b = scope.bounds
                val top = Colors.withAlpha(VenusTheme.ACCENT_2, 0.08f)
                val bottom = Colors.withAlpha(VenusTheme.ACCENT_2, 0f)
                scope.canvas.box(b.x + 1, b.y + 1, b.width - 2, b.height, VenusTheme.RADIUS - 1, top, bottom)
            }
        },
    ) {
        Box(Mod.padding(0, Space.XXS, 0, 0)) { PlayerHead(uuid, state.showHeads, size = 32, shadow = true) }
        Column(Mod.weight(1f).padding(0, Space.XXS, 0, 0).clip()) {
            val name = summary?.displayName ?: detail?.displayName ?: "Unknown"
            Box(Mod.height(17)) { Title(name, mod = Mod.padding(0, 1, 0, 0)) }
            Text(uuid, color = VenusTheme.TEXT_DISABLED)
            Spacer(Mod.height(Space.XS))
            Row(gap = Space.XS) {
                val online = detail?.online ?: summary?.online ?: false
                Chip(if (online) "Online" else "Offline", if (online) VenusTheme.SUCCESS else VenusTheme.TEXT_MUTED)
                if (detail?.operator == true || summary?.operator == true) Chip("Operator", VenusTheme.TEXT_MUTED)
                if (detail?.whitelisted == true || summary?.whitelisted == true) Chip("Whitelisted", VenusTheme.ACCENT_2)
                if (detail?.blocked == true || summary?.blocked == true) Chip("Banned", VenusTheme.DANGER)
            }
        }
        if (!state.pathShown) {
            Button("Back", state::back, Mod.size(BACK_WIDTH, VenusDimensions.BUTTON_HEIGHT), ButtonStyle.Ghost, icon = "back")
        }
    }
}

@Composable
private fun DetailFields(
    state: PlayersState,
    detail: PlayerDetail,
    bodyWidth: Int,
) {
    val tiles = PlayersModel.detailTiles(detail, state.history, state.clockSeconds * 1000)
    val gap = VenusSpacing.SM
    val columns = if (bodyWidth >= WIDE_TILES_WIDTH) 3 else 2
    Column(Mod.fillWidth(), gap = gap) {
        for (group in tiles.chunked(columns)) {
            Row(Mod.fillWidth(), gap = gap) {
                for (tile in group) {
                    val color = if (tile.meterKind == TileMeter.HEALTH) VenusTheme.DANGER else VenusTheme.WARNING
                    Tile(tile.label, tile.value, Mod.weight(1f), tile.meter, color)
                }
                // A short last row keeps its tiles the same width as the rows above.
                repeat(columns - group.size) { Spacer(Mod.weight(1f)) }
            }
        }
    }
    Spacer(Mod.height(gap + 6))
    Eyebrow("Actions", VenusTheme.TEXT_MUTED)
    Spacer(Mod.height(Space.SM))
    Actions(state, detail, bodyWidth, gap)
}

@Composable
private fun Actions(
    state: PlayersState,
    detail: PlayerDetail,
    bodyWidth: Int,
    gap: Int,
) {
    val actions = PlayersModel.availableActions(detail, state.history)
    // Wrap onto extra rows rather than squeezing labels like "Unwhitelist" past legibility.
    val perRow = ((bodyWidth + gap) / (MIN_ACTION_WIDTH + gap)).coerceIn(1, actions.size)
    val buttonWidth = ((bodyWidth - (perRow - 1) * gap) / perRow).coerceAtMost(MAX_ACTION_WIDTH)
    Column(gap = gap) {
        for (group in actions.chunked(perRow)) {
            Row(gap = gap) {
                for (action in group) {
                    val pending = action.id == state.pendingAction
                    Button(
                        label = action.label,
                        onClick = { state.runAction(action) },
                        mod = Mod.size(buttonWidth, VenusDimensions.BUTTON_HEIGHT + 2),
                        style = if (action.danger) ButtonStyle.Danger else ButtonStyle.Secondary,
                        enabled = state.pendingRequestId == null || pending,
                        disabledReason = WAIT_REASON,
                        hoverEffect = !pending,
                        busy = pending,
                        result = state.lastResult?.forKey(action.id),
                    )
                }
            }
        }
    }
}

// ---- Dialogs ----

@Composable
private fun DialogOverlay(
    state: PlayersState,
    kind: PlayersDialog,
) {
    val onKey: (Int, Int) -> Boolean = { key, _ ->
        when {
            key == Keys.ESCAPE -> {
                state.closeDialog()
                true
            }
            Keys.isEnter(key) -> {
                state.submitDialog()
                true
            }
            else -> false
        }
    }
    Overlay(onKey) {
        Card(
            Mod
                .fillWidth()
                .minWidth(160)
                .maxWidth(MODAL_WIDTH)
                .padding(MODAL_PAD),
            fill = VenusTheme.OVERLAY,
            border = VenusTheme.BORDER_BRIGHT,
            floating = true,
        ) {
            Eyebrow(state.dialogTitle(), VenusTheme.TEXT)
            Spacer(Mod.height(Space.MD))
            if (kind == PlayersDialog.ADD) {
                FieldLabel("Name")
                TextField(PlayersFields.NAME, state.nameInput, state::updateName, Mod.fillWidth())
                Spacer(Mod.height(Space.SM))
                Row(Mod.fillWidth()) {
                    SegmentedControl(
                        labels = PlayersModel.ADD_LISTS.map { it.label },
                        selected = state.addListIndex,
                        onSelect = state::chooseAddList,
                        mod = Mod.shrink(1f),
                    )
                }
                Spacer(Mod.height(Space.SM))
            }
            if (PlayersModel.showsReason(kind == PlayersDialog.BAN, state.addListIndex)) {
                FieldLabel("Reason (optional)")
                TextField(PlayersFields.REASON, state.reasonInput, state::updateReason, Mod.fillWidth())
                Spacer(Mod.height(Space.SM))
            }
            if (kind == PlayersDialog.BAN) {
                Text("Length", Mod.padding(0, 0, 0, Space.XS), VenusTheme.TEXT_MUTED)
                SegmentedControl(
                    labels = PlayersModel.BAN_DURATIONS.map { it.label },
                    selected = state.banDurationIndex,
                    onSelect = state::chooseBanDuration,
                    mod = Mod.fillWidth(),
                )
                Spacer(Mod.height(Space.SM))
            }
            // The error line keeps its height when empty so the dialog does not jump.
            Text(state.dialogError.orEmpty(), Mod.fillWidth(), VenusTheme.DANGER)
            Spacer(Mod.height(Space.SM))
            Row(Mod.fillWidth(), gap = Space.SM, justify = Justify.End) {
                Button(
                    "Cancel",
                    state::closeDialog,
                    Mod.height(VenusDimensions.BUTTON_HEIGHT + 2),
                    ButtonStyle.Ghost,
                    horizontalPadding = 14,
                )
                Button(
                    label =
                        if (kind == PlayersDialog.BAN) {
                            "Ban"
                        } else {
                            "Add"
                        },
                    onClick = state::submitDialog,
                    mod = Mod.height(VenusDimensions.BUTTON_HEIGHT + 2),
                    style = if (kind == PlayersDialog.BAN) ButtonStyle.Danger else ButtonStyle.Primary,
                    busy = state.addPending,
                )
            }
        }
    }
}

/** A dialog field's caption, with the 3 px gap to the field under it. */
@Composable
private fun FieldLabel(text: String) {
    Text(text, Mod.padding(0, 0, 0, Space.XS), VenusTheme.TEXT_MUTED)
}
