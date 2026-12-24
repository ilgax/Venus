package dev.ilgax.venus.client.ui.page.players

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.TextAlign
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.MenuItem
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Notice
import dev.ilgax.venus.client.ui.compose.ui.Overlay
import dev.ilgax.venus.client.ui.compose.ui.PlayerHead
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.SortHeader
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.TABLE_HEADER_HEIGHT
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.foundLabel
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.maxWidth
import dev.ilgax.venus.client.ui.compose.ui.minWidth
import dev.ilgax.venus.client.ui.compose.ui.onMouseDown
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.reveal
import dev.ilgax.venus.client.ui.compose.ui.revealScope
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.LIST_BANS
import dev.ilgax.venus.protocol.LIST_IP_BANS
import dev.ilgax.venus.protocol.LIST_OPERATORS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.ServerListEntry

/** The names of the list tabs' native text boxes. */
object ServerListFields {
    const val SEARCH = "list_search"
    const val NAME = "list_name"
    const val IP = "list_ip"
    const val REASON = "list_reason"
}

private const val HEADER_HEIGHT = 22
private const val NARROW_WIDTH = 360
private const val MAX_SEARCH_WIDTH = 260
private const val MIN_SEARCH_WIDTH = 80
private const val MODAL_WIDTH = 300
private const val ACTION_WIDTH = 56
private const val ADD_PADDING = 11

/** The Players page under its tabs: the player list as before, or one of the server's own lists. */
@Composable
fun PlayersTabs(
    players: PlayersState,
    lists: ServerListsState,
    width: Int,
) {
    // A profile is a level below any tab, so it has the whole page.
    if (players.selectedUuid != null) {
        PlayersContent(players, width)
        return
    }
    val pad = VenusDimensions.CONTENT_PADDING
    Box(Mod.fillMaxSize()) {
        Column(Mod.fillMaxSize()) {
            Row(Mod.fillWidth().padding(pad, pad, pad, 0)) {
                val tabs = PlayersTab.entries
                SegmentedControl(
                    tabs.map { it.label },
                    lists.tab.ordinal,
                    { lists.selectTab(tabs[it]) },
                    Mod.shrink(1f),
                )
            }
            Box(Mod.fillWidth().weight(1f)) {
                if (lists.tab == PlayersTab.PLAYERS) {
                    PlayersContent(players, width, ownDialog = false)
                } else {
                    ServerListsContent(players, lists, width)
                }
            }
        }
        // The dialogs sit here, not under the tabs, so they dim the whole page.
        val list = lists.listId
        if (list == null) {
            PlayersDialogLayer(players)
        } else if (lists.dialogOpen) {
            AddDialog(lists, list)
        }
    }
}

@Composable
private fun ServerListsContent(
    players: PlayersState,
    state: ServerListsState,
    width: Int,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    val list = state.listId ?: return
    val narrow = width - pad * 2 < NARROW_WIDTH
    Box(Mod.fillMaxSize().padding(pad)) {
        when {
            !state.active -> Spacer(Mod.fillMaxSize())
            !state.supported ->
                Card(Mod.fillMaxSize()) {
                    EmptyState(
                        "This server's Venus doesn't have these lists",
                        Mod.fillMaxSize(),
                        icon = "players",
                        subtext = "Update Venus on the server to manage them",
                    )
                }
            else ->
                Column(Mod.fillMaxSize()) {
                    Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.MD, justify = Justify.SpaceBetween) {
                        TextField(
                            ServerListFields.SEARCH,
                            state.query,
                            state::updateQuery,
                            Mod
                                .weight(1f)
                                .minWidth(MIN_SEARCH_WIDTH)
                                .maxWidth(MAX_SEARCH_WIDTH)
                                .height(HEADER_HEIGHT),
                            status = if (state.loaded) foundLabel(state.query, state.total) else null,
                        )
                        Button(
                            if (narrow) "Add" else ServerListsModel.addLabel(list),
                            state::openDialog,
                            Mod.height(HEADER_HEIGHT),
                            style = ButtonStyle.Primary,
                            horizontalPadding = ADD_PADDING,
                        )
                    }
                    Spacer(Mod.height(VenusSpacing.SM))
                    Row(Mod.fillWidth().height(HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
                        if (state.tab == PlayersTab.BANS) {
                            SegmentedControl(
                                ServerListsModel.BAN_KINDS,
                                if (state.ips) 1 else 0,
                                state::selectBanKind,
                                Mod.shrink(1f),
                            )
                        }
                        if (list == LIST_WHITELIST) {
                            Switch(
                                state.whitelistOn,
                                state::setWhitelist,
                                label = if (state.whitelistOn) "Whitelist on" else "Whitelist off",
                                enabled = state.loaded,
                                busy = state.togglePending,
                            )
                        }
                        val notice = state.notice
                        if (notice != null) {
                            Notice(notice, Mod.weight(1f))
                        } else {
                            Text(
                                if (state.loaded && state.query.isBlank()) "${state.total} listed" else "",
                                Mod.weight(1f),
                                VenusTheme.TEXT_MUTED,
                                TextAlign.End,
                            )
                        }
                    }
                    Spacer(Mod.height(VenusSpacing.SM))
                    ListCard(players, state, list, narrow, Mod.fillWidth().weight(1f))
                }
        }
    }
}

private fun rowHeight(list: String): Int =
    if (list == LIST_BANS || list == LIST_IP_BANS) VenusDimensions.ROW_HEIGHT * 2 else VenusDimensions.ROW_HEIGHT + 4

@Composable
private fun ListCard(
    players: PlayersState,
    state: ServerListsState,
    list: String,
    narrow: Boolean,
    mod: Mod,
) {
    Card(mod.padding(1)) {
        val entries = state.entries
        val error = state.error
        val height = rowHeight(list)
        when {
            !state.loaded && error == null -> SkeletonList(height, Mod.fillMaxSize().padding(Space.XS))
            entries.isEmpty() && error != null -> EmptyState(error, Mod.fillMaxSize(), icon = "players")
            entries.isEmpty() && state.query.isNotBlank() ->
                EmptyState(
                    ServerListsModel.emptyText(list, state.query),
                    Mod.fillMaxSize(),
                    action = "Clear search",
                    onAction = { state.updateQuery("") },
                )
            entries.isEmpty() -> EmptyState(ServerListsModel.emptyText(list, ""), Mod.fillMaxSize(), icon = "players")
            else ->
                Column(Mod.fillMaxSize()) {
                    val header = Mod.padding(Space.XS, Space.XXS, Space.SM, 0)
                    if (state.picked.isEmpty) {
                        SortHeader(
                            listOf(ServerListsModel.nameColumn(list)),
                            state.sort,
                            state::updateSort,
                            header,
                            trailing = ServerListsModel.trailingColumns(list, narrow),
                        )
                    } else {
                        BulkBar(state, list, header)
                    }
                    LazyColumn(
                        count = entries.size,
                        itemHeight = height,
                        mod = Mod.fillWidth().weight(1f).padding(Space.XXS, 0, Space.SM, 0),
                        scrollStep = height * VenusDimensions.SCROLL_LINES,
                    ) { index ->
                        if (index == entries.lastIndex) state.reachedEnd()
                        entries.getOrNull(index)?.let { EntryRow(players, state, list, it) }
                    }
                }
        }
    }
}

@Composable
private fun BulkBar(
    state: ServerListsState,
    list: String,
    mod: Mod,
) {
    Row(mod.fillWidth().height(TABLE_HEADER_HEIGHT), gap = Space.XS, align = Align.Center) {
        val chosen = state.pickedEntries()
        Text("${chosen.size} selected", Mod.weight(1f), VenusTheme.TEXT_MUTED)
        Button(
            "${ServerListsModel.removeLabel(list)} ${chosen.size}",
            { state.remove(state.pickedEntries()) },
            Mod.height(TABLE_HEADER_HEIGHT),
            style = ButtonStyle.Danger,
            horizontalPadding = Space.SM,
        )
        Button("Clear", state.picked::clear, Mod.height(TABLE_HEADER_HEIGHT), style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
    }
}

@Composable
private fun EntryRow(
    players: PlayersState,
    state: ServerListsState,
    list: String,
    entry: ServerListEntry,
) {
    val copy = LocalCopy.current
    val banned = list == LIST_BANS || list == LIST_IP_BANS
    val selected = state.keyOf(entry) in state.picked.selected
    val label = ServerListsModel.removeLabel(list)
    val open = { if (entry.uuid.isNotEmpty()) players.select(entry.uuid) }
    Canvas(
        mod =
            Mod
                .fillMaxSize()
                .padding(Space.SM, 0, Space.SM, 0)
                .onMouseDown { _, _, button, modifiers -> if (button == 0 && !state.pick(entry, modifiers)) open() }
                .hoverable()
                .revealScope()
                .contextMenu {
                    buildList {
                        if (entry.uuid.isNotEmpty()) add(MenuItem("Open profile") { players.select(entry.uuid) })
                        add(MenuItem(label, danger = true) { state.remove(listOf(entry)) })
                        add(MenuItem(if (entry.uuid.isEmpty()) "Copy address" else "Copy name") { copy(entry.name) })
                        if (entry.uuid.isNotEmpty()) add(MenuItem("Copy UUID") { copy(entry.uuid) })
                    }
                },
        direction = Direction.Row,
        gap = Space.SM,
        align = Align.Center,
        onDraw = { scope ->
            val b = scope.bounds.inset(0, 1)
            if (selected) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.ACTIVE)
                scope.canvas.box(b.x + 1, b.y + 4, 2, b.height - 8, 1, VenusTheme.ACCENT)
            } else if (scope.hoveredWithin) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        if (list != LIST_IP_BANS) PlayerHead(entry.uuid, players.showHeads)
        val name = if (entry.self) "${entry.name} (you)" else entry.name
        if (banned) {
            val now = state.clockMinutes * 60_000
            Column(Mod.weight(1f).clip(), gap = Space.XXS) {
                Row(Mod.fillWidth(), gap = Space.SM) {
                    Text(name, Mod.weight(1f))
                    Text(ServerListsModel.expiryText(entry, now), Mod, VenusTheme.TEXT_MUTED)
                }
                Row(Mod.fillWidth(), gap = Space.SM) {
                    Text(ServerListsModel.banLine(entry), Mod.weight(1f), VenusTheme.TEXT_MUTED)
                    Text(ServerListsModel.madeText(entry, now), Mod, VenusTheme.TEXT_DISABLED)
                }
            }
        } else {
            Text(name, Mod.weight(1f))
            if (list == LIST_OPERATORS) Text(entry.level?.let { "Level $it" } ?: "Level unknown", Mod, VenusTheme.TEXT_MUTED)
        }
        Button(
            label,
            { state.remove(listOf(entry)) },
            Mod.minWidth(ACTION_WIDTH).height(TABLE_HEADER_HEIGHT).reveal { selected },
            style = ButtonStyle.Danger,
            horizontalPadding = Space.SM,
        )
    }
}

@Composable
private fun AddDialog(
    state: ServerListsState,
    list: String,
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
    val banning = list == LIST_BANS || list == LIST_IP_BANS
    Overlay(onKey) {
        Card(
            Mod
                .fillWidth()
                .minWidth(160)
                .maxWidth(MODAL_WIDTH)
                .padding(Space.MD),
            fill = VenusTheme.OVERLAY,
            border = VenusTheme.BORDER_BRIGHT,
            floating = true,
        ) {
            Eyebrow(ServerListsModel.addLabel(list), VenusTheme.TEXT)
            Spacer(Mod.height(Space.MD))
            val ip = list == LIST_IP_BANS
            Caption(if (ip) "IP address" else "Name")
            TextField(
                if (ip) ServerListFields.IP else ServerListFields.NAME,
                state.targetInput,
                state::updateTarget,
                Mod.fillWidth(),
            )
            Spacer(Mod.height(Space.SM))
            if (banning) {
                Caption("Reason (optional)")
                TextField(ServerListFields.REASON, state.reasonInput, state::updateReason, Mod.fillWidth())
                Spacer(Mod.height(Space.SM))
                Caption("Length")
                SegmentedControl(
                    labels = PlayersModel.BAN_DURATIONS.map { it.label },
                    selected = state.durationIndex,
                    onSelect = state::chooseDuration,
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
                    label = if (banning) "Ban" else "Add",
                    onClick = state::submitDialog,
                    mod = Mod.height(VenusDimensions.BUTTON_HEIGHT + 2),
                    style = if (banning) ButtonStyle.Danger else ButtonStyle.Primary,
                    busy = state.addPending,
                )
            }
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, Mod.padding(0, 0, 0, Space.XS), VenusTheme.TEXT_MUTED)
}
