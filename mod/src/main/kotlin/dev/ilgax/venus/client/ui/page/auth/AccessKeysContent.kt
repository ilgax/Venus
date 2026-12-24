package dev.ilgax.venus.client.ui.page.auth

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Box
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
import dev.ilgax.venus.client.ui.compose.ui.PlayerHead
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.SortColumn
import dev.ilgax.venus.client.ui.compose.ui.SortHeader
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.activity.ActivityModel
import dev.ilgax.venus.protocol.AccessKeyEntry

private const val HEAD_SIZE = 16
private const val ROW_PAD = Space.SM
private const val REVOKE_W = 52
private val TAB_LABELS = listOf("Requests", "Approved keys")
private val COLUMNS_LEFT = listOf(SortColumn(AccessKeysModel.COLUMN_NAME, "Name"))
private val COLUMNS_RIGHT = listOf(SortColumn(AccessKeysModel.COLUMN_USED, "Last used", startAscending = false))

/** The Access page: the waiting requests, or the approved keys. */
@Composable
fun AccessContent(
    auth: AuthPageState,
    keys: AccessKeysPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Column(Mod.fillMaxSize()) {
        Row(Mod.fillWidth().padding(pad, pad, pad, 0)) {
            SegmentedControl(TAB_LABELS, keys.tab, keys::pickTab)
        }
        Box(Mod.fillWidth().weight(1f)) {
            if (keys.tab == AccessKeysPageState.TAB_REQUESTS) {
                AuthContent(auth, width, measurer)
            } else {
                KeyList(keys)
            }
        }
    }
}

@Composable
private fun KeyList(state: AccessKeysPageState) {
    Column(Mod.fillMaxSize().padding(VenusDimensions.CONTENT_PADDING)) {
        Card(Mod.fillWidth().weight(1f)) {
            when (state.screen) {
                AccessKeysScreen.INACTIVE -> EmptyState("No active session", Mod.fillMaxSize(), icon = "access")
                AccessKeysScreen.UNSUPPORTED ->
                    EmptyState(
                        "This server's Venus can't list keys",
                        Mod.fillMaxSize(),
                        icon = "access",
                        subtext = "It needs a newer Venus on the server",
                    )
                AccessKeysScreen.LOADING -> SkeletonList(ActivityModel.ROW_HEIGHT, Mod.fillMaxSize().padding(Space.XS))
                AccessKeysScreen.READY -> Keys(state)
            }
        }
        if (state.screen == AccessKeysScreen.READY && state.total > state.keys.size) {
            Spacer(Mod.height(VenusSpacing.SM))
            Text("Showing ${state.keys.size} of ${state.total} keys", Mod.fillWidth(), VenusTheme.TEXT_MUTED)
        }
    }
}

@Composable
private fun Keys(state: AccessKeysPageState) {
    val keys = state.shown
    Column(Mod.fillMaxSize().padding(Space.XS)) {
        SortHeader(COLUMNS_LEFT, state.sort, { state.sort = it }, trailing = COLUMNS_RIGHT)
        LazyColumn(keys.size, ActivityModel.ROW_HEIGHT, Mod.fillWidth().weight(1f)) { index ->
            keys.getOrNull(index)?.let { KeyRow(state, it) }
        }
    }
}

@Composable
private fun KeyRow(
    state: AccessKeysPageState,
    key: AccessKeyEntry,
) {
    val copy = LocalCopy.current
    Canvas(
        mod =
            Mod
                .fillMaxSize()
                .padding(ROW_PAD, 1)
                .contextMenu {
                    listOf(
                        MenuItem("Copy fingerprint") { copy(key.fingerprint) },
                        MenuItem("Revoke key…", danger = true, enabled = state.canRevoke) { state.revoke(key) },
                    )
                }.hoverable(),
        direction = Direction.Row,
        gap = ROW_PAD,
        align = Align.Center,
        onDraw = { scope ->
            if (scope.hovered) {
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        PlayerHead(AccessKeysModel.name(key), true, HEAD_SIZE)
        Column(Mod.weight(1f).clip(), gap = Space.XXS) {
            Row(Mod.fillWidth(), gap = Space.XS, align = Align.Center) {
                Text(AccessKeysModel.name(key))
                if (key.you) Chip("you", VenusTheme.ACCENT)
                Spacer(Mod.weight(1f))
                // A key in use says "online now" here, marked out by its colour.
                val usedColor = if (key.online) VenusTheme.SUCCESS else VenusTheme.TEXT_DISABLED
                Text(AccessKeysModel.lastUsed(key, state.now), Mod, usedColor)
            }
            Text(
                "${AccessKeysModel.shortFingerprint(key.fingerprint)} · ${AccessKeysModel.approved(key)}",
                Mod.fillWidth(),
                VenusTheme.TEXT_MUTED,
            )
        }
        Button(
            "Revoke",
            { state.revoke(key) },
            Mod.width(REVOKE_W).height(VenusDimensions.BUTTON_HEIGHT),
            ButtonStyle.Danger,
            enabled = state.canRevoke,
            horizontalPadding = 0,
            disabledReason = AccessKeysModel.LAST_KEY_REASON,
        )
    }
}
