package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.ChatServices
import dev.ilgax.venus.client.ui.module.ServerLogServices
import dev.ilgax.venus.client.ui.page.chat.ChatContent
import dev.ilgax.venus.client.ui.page.chat.ChatFields
import dev.ilgax.venus.client.ui.page.chat.ChatPageState
import dev.ilgax.venus.client.ui.page.chat.ChatSession
import dev.ilgax.venus.client.ui.page.console.ConsoleContent
import dev.ilgax.venus.client.ui.page.console.ConsoleFields
import dev.ilgax.venus.client.ui.page.console.ConsoleModel
import dev.ilgax.venus.client.ui.page.console.ConsoleSession
import dev.ilgax.venus.client.ui.page.console.ConsoleState
import dev.ilgax.venus.client.ui.page.console.ConsoleTab
import dev.ilgax.venus.client.ui.page.console.ConsoleTabBar
import dev.ilgax.venus.client.ui.page.console.ConsoleTabs
import dev.ilgax.venus.client.ui.page.console.ConsoleUiSnapshot
import dev.ilgax.venus.client.ui.page.logs.LogsContent
import dev.ilgax.venus.client.ui.page.logs.LogsFields
import dev.ilgax.venus.client.ui.page.logs.LogsPageState
import dev.ilgax.venus.client.ui.page.logs.LogsSession
import dev.ilgax.venus.client.ui.shell.QuickAction
import dev.ilgax.venus.protocol.CommandCompletionsPacket
import dev.ilgax.venus.protocol.MAX_CHAT_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_LOG_QUERY_LENGTH
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.ChatState
import dev.ilgax.venus.state.ChatView
import dev.ilgax.venus.state.LogFilesView
import dev.ilgax.venus.state.LogPageView
import dev.ilgax.venus.state.ServerLogState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox

/**
 * The Console page built with Compose: the same log, header buttons and command box as
 * the classic `ConsolePage`, with the same constructor and the same [ConsoleParts]. All the logic lives in
 * [ConsoleState] and [ConsoleModel]; [ConsoleContent] draws it. This class connects them to the
 * screen: it feeds `SessionState` into the state every frame, hosts the native command box (the
 * log part declares none) and routes keys.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeConsolePage(
    sendConsoleCommand: (String) -> Unit,
    subscribeLogs: () -> Unit,
    historyLimit: () -> Int = { ConsoleModel.DEFAULT_HISTORY_LIMIT },
    /** Which part this instance draws: the whole page, or one dashboard-style card of it. */
    parts: ConsoleParts = ConsoleParts.FULL,
    requestCompletions: (String) -> String = { "" },
    /** The screen's Live, Chat and Logs tabs; without them the page is the live console only. */
    private val tabs: ConsoleTabs? = null,
    chat: ChatServices = ChatServices(),
    serverLogs: ServerLogServices = ServerLogServices(),
    openPlayer: (String) -> Unit = {},
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: ConsoleState =
        ConsoleState(
            session = ConsoleSessionView,
            sendCommand = sendConsoleCommand,
            subscribeLogs = subscribeLogs,
            copyToClipboard = UiRuntime::copyToClipboard,
            historyLimit = historyLimit,
            parts = parts,
            inputFocused = { page.isFieldFocused(ConsoleFields.INPUT) },
            blurInput = { page.setFieldFocused(ConsoleFields.INPUT, false) },
            requestCompletions = requestCompletions,
            searchFocused = { page.isFieldFocused(ConsoleFields.SEARCH) },
        )
    private val lineHeight = ConsoleModel.lineHeight(UiRuntime.font().lineHeight)

    /** Whether this part shows the tabs: the one with the log, when the screen gave it some. */
    private val tabbed = tabs != null && parts != ConsoleParts.INPUT
    private val chatState: ChatPageState =
        ChatPageState(ChatSessionView, chat.subscribe, chat.send, openPlayer)
    private val logsState: LogsPageState =
        LogsPageState(
            session = LogsSessionView,
            services = serverLogs,
            copyToClipboard = UiRuntime::copyToClipboard,
            searchFocused = { page.isFieldFocused(LogsFields.SEARCH) },
        )
    private val width = mutableIntStateOf(0)
    private val measurer: TextMeasurer = PageFontMeasurer()
    private val page: ComposePage =
        ComposePage(
            { Content() },
            buildList {
                if (state.hasInput) add(TextFieldSpec(ConsoleFields.INPUT, "Enter command...", prompt = true, consoleFont = true))
                if (state.hasLog) add(TextFieldSpec(ConsoleFields.SEARCH, "Search the log", search = true))
                if (tabbed) {
                    add(TextFieldSpec(ChatFields.INPUT, "Message everyone", maxLength = MAX_CHAT_MESSAGE_LENGTH))
                    add(TextFieldSpec(LogsFields.SEARCH, "Search the file", maxLength = MAX_LOG_QUERY_LENGTH, search = true))
                }
            },
        )

    /** The open tab; always Live for a part without tabs. */
    private val tab: ConsoleTab get() = if (tabbed) tabs?.tab ?: ConsoleTab.LIVE else ConsoleTab.LIVE

    @Composable
    private fun Content() {
        val tabs = tabs.takeIf { tabbed }
        val bar: (@Composable () -> Unit)? = tabs?.let { { ConsoleTabBar(it, chatState.view.unread) } }
        when (tab) {
            ConsoleTab.LIVE -> ConsoleContent(state, lineHeight, bar)
            ConsoleTab.CHAT ->
                ChatContent(chatState, width.intValue, measurer, { page.isFieldFocused(ChatFields.INPUT) }, bar!!)
            ConsoleTab.LOGS -> LogsContent(logsState, width.intValue, lineHeight, bar!!)
        }
    }

    /** The page's native text boxes (the command box, unless this is only the log), for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    /** The command box, or null when this part has none. */
    fun inputField(): EditBox? = if (state.hasInput) widgets().firstOrNull() as? EditBox else null

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): ConsoleUiSnapshot = state.snapshot()

    override fun layout(contentBounds: Bounds) {
        width.intValue = contentBounds.width
        page.layout(contentBounds)
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        state.poll()
        if (tabbed) {
            chatState.poll(showing = tab == ConsoleTab.CHAT)
            logsState.poll(showing = tab == ConsoleTab.LOGS)
        }
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() {
        state.onEnter()
        page.onEnter()
        if (state.hasInput && (tabs == null || tabs.tab == ConsoleTab.LIVE)) {
            page.setFieldFocused(ConsoleFields.INPUT, true)
        }
    }

    override fun trail(): List<String> = listOfNotNull(logsState.open?.name?.takeIf { tab == ConsoleTab.LOGS })

    override fun back(): Boolean = tab == ConsoleTab.LOGS && logsState.close()

    override fun showPath(shown: Boolean) {
        logsState.pathShown = shown
    }

    override fun quickActions(): List<QuickAction> =
        tabs
            .takeIf { tabbed }
            ?.let {
                listOf(
                    QuickAction("Server chat") { it.tab = ConsoleTab.CHAT },
                    QuickAction("Server logs and crash reports") { it.tab = ConsoleTab.LOGS },
                )
            }.orEmpty()

    override fun onLeave() = page.onLeave()

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean = page.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseClicked(mouseX, mouseY, button)

    override fun mouseReleased(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseReleased(mouseX, mouseY, button)

    /** A drag from a log line chooses the lines it passes over. */
    fun mouseDragged(
        mouseX: Double,
        mouseY: Double,
    ): Boolean = page.mouseDragged(mouseX, mouseY)

    /** Enter, Up and Down in the command box, and Ctrl+C on a chosen line. */
    fun keyPressed(
        keyCode: Int,
        scanCode: Int,
        modifiers: Int,
    ): Boolean = page.keyPressed(keyCode, scanCode, modifiers)

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

/** The session as the Console page reads it: straight from [SessionState]. */
private object ConsoleSessionView : ConsoleSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val lines: List<String> get() = SessionState.consoleLines

    override fun clear() = SessionState.clearConsole()

    override val completions: CommandCompletionsPacket? get() = SessionState.commandCompletions
}

/** Measures text with the game's font, for the chat's line wrapping. */
private class PageFontMeasurer : TextMeasurer {
    override fun width(text: String): Int = UiRuntime.font().width(text)

    override val lineHeight: Int get() = UiRuntime.font().lineHeight
}

/** The session as the Chat tab reads it: straight from [SessionState] and [ChatState]. */
private object ChatSessionView : ChatSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.CHAT)
    override val view: ChatView get() = ChatState.view

    override fun markSeen() = ChatState.markSeen()

    override fun unsubscribed() = ChatState.unsubscribed()
}

private object LogsSessionView : LogsSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.SERVER_LOGS)
    override val files: LogFilesView get() = ServerLogState.files
    override val page: LogPageView get() = ServerLogState.page
    override val copy: LogPageView get() = ServerLogState.copy
}
