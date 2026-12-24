package dev.ilgax.venus.client.ui.page.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.Button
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
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.onKey
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.tooltip
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.CHAT_KIND_PANEL

object ChatFields {
    const val INPUT = "chat_message"
}

private const val LEFT_BUTTON = 0
private const val SCROLLBAR_ROOM = 8
private const val SEND_PAD = Space.MD
private const val PANEL_CHIP = "Panel"

/** The Chat tab: the tabs, what was said (only chat, joins, leaves, deaths and broadcasts) and the message box. */
@Composable
fun ChatContent(
    state: ChatPageState,
    width: Int,
    measurer: TextMeasurer,
    inputFocused: () -> Boolean,
    tabs: @Composable () -> Unit,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Column(
        Mod.fillMaxSize().padding(pad).onKey(global = true) { key, _ ->
            (Keys.isEnter(key) && inputFocused()).also { if (it) state.send() }
        },
    ) {
        Row(Mod.fillWidth().height(VenusDimensions.BUTTON_HEIGHT), gap = VenusSpacing.SM) { tabs() }
        Spacer(Mod.height(VenusSpacing.SM))
        when (state.screen) {
            ChatScreen.INACTIVE -> Spacer(Mod.fillMaxSize())
            ChatScreen.UNSUPPORTED ->
                Card(Mod.fillWidth().weight(1f)) {
                    EmptyState(
                        "This server's Venus doesn't have Chat",
                        Mod.fillMaxSize(),
                        icon = "console",
                        subtext = "Update Venus on the server to see chat here",
                    )
                }
            ChatScreen.READY -> {
                Card(Mod.fillWidth().weight(1f).padding(1)) {
                    val view = state.view
                    when {
                        view.error != null -> EmptyState(view.error, Mod.fillMaxSize(), icon = "console")
                        !view.loaded -> SkeletonList(rowHeight(measurer), Mod.fillMaxSize())
                        view.messages.isEmpty() -> EmptyState("Nothing has been said yet", Mod.fillMaxSize(), icon = "console")
                        else -> Messages(state, width - pad * 2, measurer)
                    }
                }
                state.refusal?.let {
                    Spacer(Mod.height(Space.XXS))
                    Text(it, Mod.fillWidth(), VenusTheme.WARNING)
                }
                Spacer(Mod.height(VenusSpacing.SM))
                Row(Mod.fillWidth().height(VenusDimensions.INPUT_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
                    TextField(
                        ChatFields.INPUT,
                        state.draft,
                        state::updateDraft,
                        Mod.weight(1f).height(VenusDimensions.INPUT_HEIGHT),
                        error = state.refusal != null,
                    )
                    Button("Send", state::send, style = ButtonStyle.Primary, enabled = state.canSend, horizontalPadding = SEND_PAD)
                }
            }
        }
    }
}

private fun rowHeight(measurer: TextMeasurer): Int = measurer.lineHeight + Space.XS

@Composable
private fun Messages(
    state: ChatPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val height = rowHeight(measurer)
    val head = measurer.lineHeight
    val timeWidth = measurer.width("00:00")
    // Time, gap, head, gap; what is left takes the name and the text.
    val room = width - 2 - Space.SM * 2 - SCROLLBAR_ROOM - timeWidth - head - Space.SM * 2
    val messages = state.view.messages
    val rows =
        remember(messages, room) {
            ChatModel.rows(messages, room, measurer::width) { entry ->
                if (!ChatModel.spoken(entry)) {
                    0
                } else {
                    val chip = if (entry.kind == CHAT_KIND_PANEL) measurer.width(PANEL_CHIP) + Space.SM * 3 else 0
                    measurer.width(entry.name) + Space.SM + chip
                }
            }
        }
    LazyColumn(
        count = rows.size,
        itemHeight = height,
        mod = Mod.fillMaxSize().padding(Space.SM, Space.XS, Space.SM, Space.XS),
        state = state.list,
        scrollStep = height * VenusDimensions.SCROLL_LINES,
    ) { index ->
        rows.getOrNull(index)?.let { MessageRow(state, it, timeWidth, head) }
    }
}

@Composable
private fun MessageRow(
    state: ChatPageState,
    row: ChatRow,
    timeWidth: Int,
    head: Int,
) {
    val entry = row.entry
    val spoken = ChatModel.spoken(entry)
    val copy = LocalCopy.current
    val menu =
        Mod.fillMaxSize().contextMenu {
            listOf(
                MenuItem("Copy message") { copy(entry.text) },
                MenuItem("Open profile", enabled = entry.uuid != null) { entry.uuid?.let(state.openPlayer) },
            )
        }
    val open = entry.uuid?.let { uuid -> Mod.clickable { if (it == LEFT_BUTTON) state.openPlayer(uuid) } } ?: Mod
    Row(menu, gap = Space.SM, align = Align.Center) {
        if (row.first) {
            Text(
                ChatModel.time(entry.time),
                Mod.width(timeWidth).tooltip(listOf(ChatModel.fullTime(entry.time))),
                VenusTheme.TEXT_DISABLED,
            )
        } else {
            Spacer(Mod.width(timeWidth))
        }
        val uuid = entry.uuid
        if (row.first && uuid != null) PlayerHead(uuid, true, head, mod = open) else Spacer(Mod.size(head, head))
        if (row.first && spoken) {
            Text(entry.name, open, VenusTheme.ACCENT)
            if (entry.kind == CHAT_KIND_PANEL) Chip(PANEL_CHIP, VenusTheme.TEXT_MUTED)
        }
        // A join, leave or death starts with the player's name, so the line itself opens the profile.
        val line = if (spoken) Mod.weight(1f) else open.weight(1f)
        Text(row.text, line, if (spoken) VenusTheme.TEXT else VenusTheme.TEXT_MUTED)
    }
}
