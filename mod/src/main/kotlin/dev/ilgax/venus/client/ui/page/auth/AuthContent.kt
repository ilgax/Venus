package dev.ilgax.venus.client.ui.page.auth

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
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.PlayerHead
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.Separator
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.fillHeight
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme

private const val LEFT_BUTTON = 0
private const val CARD_PAD = Space.MD
private const val SEPARATOR_PAD = Space.SM
private const val ROW_INSET = Space.XS
private const val HEAD_SIZE = 12
private const val DETAIL_PAD = Space.MD
private const val MEDALLION = 24
private const val TIMELINE_NODE = 6
private const val STATUS_DOT = 6
private const val STATUS_GAP = Space.SM

/**
 * The Auth page as Compose: the pending requests on the left and, on the right, the picked request
 * with Approve and Deny, or the current session's status and recent history when none is
 * picked. It looks and behaves like the classic `AuthPage`; every decision comes from [state].
 * [width] is the page's width in GUI pixels and [measurer] the font's, which decide whether the
 * longer eyebrow labels fit.
 */
@Composable
fun AuthContent(
    state: AuthPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    val gap = VenusSpacing.MD
    val inner = width - pad * 2
    val listWidth = AuthModel.listWidth(inner, gap)
    Row(Mod.fillMaxSize().padding(pad), gap = gap) {
        PendingCard(state, listWidth, measurer, Mod.weight(LIST_WEIGHT).fillHeight())
        DetailsCard(state, inner - listWidth - gap, measurer, Mod.weight(DETAILS_WEIGHT).fillHeight())
    }
}

/** The two cards share the width three to two, as the classic page splits it. */
private const val LIST_WEIGHT = 3f
private const val DETAILS_WEIGHT = 2f

// ---- Pending requests ----

@Composable
private fun PendingCard(
    state: AuthPageState,
    cardWidth: Int,
    measurer: TextMeasurer,
    mod: Mod,
) {
    Card(mod) {
        val count = state.pending.size.toString()
        val chipWidth = measurer.width(count) + CHIP_PAD
        val title = AuthModel.fitLabel(measurer, AuthModel.PENDING_TITLE, "Pending", cardWidth - 26 - chipWidth)
        Header(title) { Chip(count, VenusTheme.TEXT_MUTED) }
        if (state.pending.isEmpty()) {
            EmptyState(AuthModel.EMPTY_MESSAGE, Mod.fillMaxSize(), icon = "access", subtext = AuthModel.EMPTY_SUBTEXT)
        } else {
            val rowHeight = VenusDimensions.ROW_HEIGHT
            LazyColumn(state.pending.size, rowHeight, Mod.fillMaxSize().padding(ROW_INSET, 0, ROW_INSET, 0)) { index ->
                state.pending.getOrNull(index)?.let { RequestRow(state, it) }
            }
        }
    }
}

private const val CHIP_PAD = Space.MD

/** The eyebrow title with [trailing] at the right, and the faded separator under it. */
@Composable
private fun Header(
    title: String,
    trailing: @Composable () -> Unit = {},
) {
    Row(Mod.fillWidth().height(AuthModel.HEADER_HEIGHT).padding(CARD_PAD, 0), align = Align.Center) {
        Eyebrow(title, VenusTheme.TEXT_MUTED, Mod.weight(1f))
        trailing()
    }
    Separator(Mod.fillWidth().padding(SEPARATOR_PAD, 0))
}

@Composable
private fun RequestRow(
    state: AuthPageState,
    request: AuthRequest,
) {
    val selected = request.id == state.selectedRequestId
    Canvas(
        mod =
            Mod
                .fillMaxSize()
                .padding(ROW_INSET, 0, ROW_INSET, 0)
                .clickable { if (it == LEFT_BUTTON) state.select(request.id) }
                .hoverable(),
        direction = Direction.Row,
        gap = ROW_INSET + 4,
        align = Align.Center,
        onDraw = { scope ->
            val b = scope.bounds
            if (selected) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, Colors.withAlpha(VenusTheme.ACTIVE, 0.8f))
            } else if (scope.hovered) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        PlayerHead(request.playerUuid, true, HEAD_SIZE)
        Text(request.playerName, Mod.weight(1f).clip())
        StatusIndicator("Pending", VenusTheme.WARNING)
    }
}

/** A coloured dot with a label, like the status shown on a request. */
@Composable
private fun StatusIndicator(
    label: String,
    color: Int,
) {
    Row(gap = STATUS_GAP, align = Align.Center) {
        Canvas(
            mod = Mod.size(STATUS_DOT, STATUS_DOT),
            onDraw = { scope ->
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, STATUS_DOT, STATUS_DOT, STATUS_DOT / 2, color)
            },
        )
        Text(label, Mod, color)
    }
}

// ---- Details ----

@Composable
private fun DetailsCard(
    state: AuthPageState,
    cardWidth: Int,
    measurer: TextMeasurer,
    mod: Mod,
) {
    Card(mod) {
        Header("Details")
        val request = state.selected
        if (request == null) {
            SessionStatus(state, cardWidth, measurer)
        } else {
            RequestDetails(state, request)
        }
    }
}

@Composable
private fun RequestDetails(
    state: AuthPageState,
    request: AuthRequest,
) {
    Column(Mod.fillWidth().padding(DETAIL_PAD, DETAIL_PAD / 2), gap = Space.XS) {
        Text("Player: ${request.playerName}", Mod.fillWidth())
        Text("UUID: ${request.playerUuid}", Mod.fillWidth(), VenusTheme.TEXT_MUTED)
        Text("Time: ${request.time}", Mod.fillWidth(), VenusTheme.TEXT_MUTED)
        Text("Key: ${request.reason}", Mod.fillWidth(), VenusTheme.TEXT_MUTED)
        Text("Approve lets this key use Venus from now on.", Mod.fillWidth(), VenusTheme.TEXT_DISABLED)
        Spacer(Mod.height(VenusSpacing.SM))
        Row(Mod.fillWidth(), gap = VenusSpacing.SM) {
            val button = Mod.weight(1f).height(VenusDimensions.BUTTON_HEIGHT)
            Button("Approve", state::approve, button, ButtonStyle.Primary, horizontalPadding = 0)
            Button("Deny", state::deny, button, ButtonStyle.Danger, horizontalPadding = 0)
        }
    }
}

/** With no request picked: the session's state in a medallion, then the recent history as a timeline. */
@Composable
private fun SessionStatus(
    state: AuthPageState,
    cardWidth: Int,
    measurer: TextMeasurer,
) {
    val status = AuthModel.status(state.handshake, state.problem)
    val live = AuthModel.pulses(state.handshake)
    val textWidth = cardWidth - DETAIL_PAD - MEDALLION - 8 - DETAIL_PAD
    Column(Mod.fillWidth().padding(DETAIL_PAD, DETAIL_PAD), gap = DETAIL_PAD) {
        Row(Mod.fillWidth(), gap = Space.SM, align = Align.Center) {
            Canvas(
                mod = Mod.size(MEDALLION, MEDALLION),
                onDraw = { scope ->
                    val b = scope.bounds
                    scope.canvas.box(b.x, b.y, MEDALLION, MEDALLION, MEDALLION / 2, Colors.withAlpha(status.color, 0.10f))
                    scope.canvas.pulseDot(b.centerX, b.centerY, status.color, live)
                },
            )
            Column(Mod.weight(1f).clip(), gap = Space.XXS) {
                Text(AuthModel.captionFor(measurer, textWidth), Mod.fillWidth(), VenusTheme.TEXT_MUTED)
                Text(status.label, Mod.fillWidth(), status.color)
            }
        }
        Column(Mod.fillWidth(), gap = VenusSpacing.SM) {
            Eyebrow(AuthModel.fitLabel(measurer, "Recent History", "History", cardWidth - DETAIL_PAD * 2), VenusTheme.TEXT_DISABLED)
            AuthModel.history(state.handshake, state.problem).forEach { line -> TimelineRow(line, status.color) }
        }
        if (state.handshake == AuthHandshake.IDLE && state.problem?.reviewKey == true) {
            Button(
                "Review key",
                state::reviewKey,
                Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT),
                ButtonStyle.Primary,
                horizontalPadding = 0,
            )
        }
    }
}

@Composable
private fun TimelineRow(
    line: String,
    color: Int,
) {
    Row(Mod.fillWidth(), gap = DETAIL_PAD - TIMELINE_NODE, align = Align.Center) {
        Canvas(
            mod = Mod.size(TIMELINE_NODE, TIMELINE_NODE),
            onDraw = { scope ->
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, TIMELINE_NODE, TIMELINE_NODE, TIMELINE_NODE / 2, Colors.withAlpha(color, 0.35f))
                scope.canvas.box(b.centerX - 1, b.centerY - 1, 2, 2, 1, color)
            },
        )
        Text(line, Mod.weight(1f).clip())
    }
}
