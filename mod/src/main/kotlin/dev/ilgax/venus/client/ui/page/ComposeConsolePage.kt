package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.page.console.ConsoleContent
import dev.ilgax.venus.client.ui.page.console.ConsoleFields
import dev.ilgax.venus.client.ui.page.console.ConsoleModel
import dev.ilgax.venus.client.ui.page.console.ConsoleSession
import dev.ilgax.venus.client.ui.page.console.ConsoleState
import dev.ilgax.venus.client.ui.page.console.ConsoleUiSnapshot
import dev.ilgax.venus.protocol.CommandCompletionsPacket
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
    private val page: ComposePage =
        ComposePage(
            { ConsoleContent(state, lineHeight) },
            buildList {
                if (state.hasInput) add(TextFieldSpec(ConsoleFields.INPUT, "Enter command...", prompt = true, consoleFont = true))
                if (state.hasLog) add(TextFieldSpec(ConsoleFields.SEARCH, "Search the log", search = true))
            },
        )

    /** The page's native text boxes (the command box, unless this is only the log), for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    /** The command box, or null when this part has none. */
    fun inputField(): EditBox? = if (state.hasInput) widgets().firstOrNull() as? EditBox else null

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): ConsoleUiSnapshot = state.snapshot()

    override fun layout(contentBounds: Bounds) = page.layout(contentBounds)

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        state.poll()
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() {
        state.onEnter()
        page.onEnter()
        if (state.hasInput) page.setFieldFocused(ConsoleFields.INPUT, true)
    }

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
