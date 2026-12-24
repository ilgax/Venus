package dev.ilgax.venus.client.ui.page.console

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.shrink

enum class ConsoleTab(
    val label: String,
) {
    LIVE("Live"),
    CHAT("Chat"),
    LOGS("Logs"),
}

/**
 * Which tab of the Console page is open. One is shared by the screen's console modules, so the command box
 * of a split layout can give its place away while another tab is open.
 */
class ConsoleTabs {
    var tab by mutableStateOf(ConsoleTab.LIVE)
}

/** The Live, Chat and Logs tabs; [unread] chat lines are counted on the Chat one. */
@Composable
fun ConsoleTabBar(
    tabs: ConsoleTabs,
    unread: Int,
) {
    SegmentedControl(
        labels = ConsoleTab.entries.map { if (it == ConsoleTab.CHAT) chatTabLabel(unread) else it.label },
        selected = tabs.tab.ordinal,
        onSelect = { tabs.tab = ConsoleTab.entries[it] },
        mod = Mod.shrink(1f),
    )
}

fun chatTabLabel(unread: Int): String =
    when {
        unread <= 0 -> ConsoleTab.CHAT.label
        unread > 99 -> "${ConsoleTab.CHAT.label} 99+"
        else -> "${ConsoleTab.CHAT.label} $unread"
    }
