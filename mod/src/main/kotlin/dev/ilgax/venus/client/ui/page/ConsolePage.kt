package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.VenusConsoleLine
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Console page. Scrollable console output with timestamp, log level, colored
 * semantic categories. Command input uses native [VenusTextField] (EditBox
 * wrapper) preserving clipboard/selection/Unicode. Command history, auto-scroll
 * toggle, clear, pause.
 *
 * Efficient history handling: no permanent widget per line. Lines are rendered
 * in a bounded loop from [SessionState.consoleLines] (already capped at 500).
 * The [historyLimit] setting can further reduce the visible window.
 */
class ConsolePage(
    private val sendConsoleCommand: (String) -> Unit,
    private val subscribeLogs: () -> Unit,
    private val historyLimit: () -> Int = { 500 },
    /** Which part this instance draws: the whole page, or one dashboard-style card of it. */
    private val parts: ConsoleParts = ConsoleParts.FULL,
) : VenusPageContract {
    private val hasLog get() = parts != ConsoleParts.INPUT
    private val hasInput get() = parts != ConsoleParts.LOG

    // As its own card the command box keeps the side padding (so it lines up with the log) but
    // drops the vertical one, since the grid already spaces cards apart.
    private fun innerBounds(): Bounds {
        val pad = VenusDimensions.CONTENT_PADDING
        return if (parts == ConsoleParts.INPUT) {
            Bounds(contentBounds.x + pad, contentBounds.y, contentBounds.width - pad * 2, contentBounds.height)
        } else {
            contentBounds.inset(pad)
        }
    }

    private var contentBounds: Bounds = Bounds(0, 0, 0, 0)
    private var font: Font? = null
    private var inputField: VenusTextField? = null
    private var logsSubscribed = false
    private var scrollOffset = 0
    private var autoScroll = true
    private var paused = false
    private var selectedStart: Int? = null
    private var selectedEnd: Int? = null
    private var draggingScrollbar = false
    private val commandHistory = mutableListOf<String>()
    private val hovers = HoverSet()
    private var historyIndex: Int? = null
    private var clearBtnBounds: Bounds = Bounds(0, 0, 0, 0)
    private var pauseBtnBounds: Bounds = Bounds(0, 0, 0, 0)
    private var autoScrollBtnBounds: Bounds = Bounds(0, 0, 0, 0)

    internal fun currentUiState(): ConsoleUiState =
        ConsoleUiState(
            logsSubscribed = logsSubscribed,
            scrollOffset = scrollOffset,
            autoScroll = autoScroll,
            paused = paused,
            selection = if (selectedStart == null) null else selectionRange(),
            commandHistory = commandHistory.toList(),
            historyIndex = historyIndex,
        )

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
        val inner = innerBounds()
        val inputH = VenusDimensions.INPUT_HEIGHT
        // On its own the command box centers in its card; on the full page it sits under the log.
        val inputY = if (parts == ConsoleParts.INPUT) inner.centerY - inputH / 2 else inner.bottom - inputH
        inputField?.leadingInset = PROMPT_INSET
        inputField?.layout(Bounds(inner.x, inputY, inner.width, inputH))
        if (!hasLog) {
            clearBtnBounds = Bounds(0, 0, 0, 0)
            pauseBtnBounds = Bounds(0, 0, 0, 0)
            autoScrollBtnBounds = Bounds(0, 0, 0, 0)
            return
        }

        val f = font ?: UiRuntime.font()
        val btnH = VenusDimensions.BUTTON_HEIGHT
        val btnY = inner.y
        var bx = inner.right
        val clearW = f.width("Clear") + 16
        bx -= clearW
        clearBtnBounds = Bounds(bx, btnY, clearW, btnH)
        bx -= VenusSpacing.SM
        val pauseLabel = if (paused) "Resume" else "Pause"
        val pauseW = f.width(pauseLabel) + 16
        bx -= pauseW
        pauseBtnBounds = Bounds(bx, btnY, pauseW, btnH)
        bx -= VenusSpacing.SM
        val autoLabel = if (autoScroll) "Auto" else "Manual"
        val autoW = f.width(autoLabel) + 16
        bx -= autoW
        autoScrollBtnBounds = Bounds(bx, btnY, autoW, btnH)
    }

    fun inputField(): VenusTextField? {
        if (!hasInput) return null
        if (inputField == null) {
            inputField =
                VenusTextField(
                    UiRuntime.consoleFont(),
                    0,
                    0,
                    100,
                    placeholder = "Enter command...",
                )
        }
        return inputField
    }

    fun detachInput() {
        inputField?.setVisible(false)
    }

    override fun onEnter() {
        inputField?.setVisible(true)
        inputField?.setFocused(true)
        if (hasLog && !logsSubscribed && SessionState.sessionActive) {
            subscribeLogs()
            logsSubscribed = true
        }
    }

    override fun onLeave() {
        inputField?.setVisible(false)
        inputField?.setFocused(false)
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        this.font = font
        val inner = innerBounds()

        if (!hasLog) {
            renderInput(g, font, mouseX, mouseY)
            return
        }
        renderHeader(g, font, inner)
        renderLabelButton(g, font, autoScrollBtnBounds, if (autoScroll) "Auto" else "Manual", mouseX, mouseY, active = autoScroll)
        renderLabelButton(g, font, pauseBtnBounds, if (paused) "Resume" else "Pause", mouseX, mouseY, active = paused)
        renderLabelButton(g, font, clearBtnBounds, "Clear", mouseX, mouseY, danger = true)

        val consoleBounds = consoleBounds(inner)
        renderConsole(g, font, consoleBounds, mouseX, mouseY)
        if (hasInput) renderInput(g, font, mouseX, mouseY)
    }

    private fun renderInput(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val input = inputField ?: return
        input.renderBackground(g, mouseX, mouseY)
        val ib = input.bounds
        val promptY = ib.centerY - font.lineHeight / 2 + 1
        VenusDraw.text(g, font, "\u203A", ib.x + 8, promptY, if (input.isFocused) VenusTheme.ACCENT else VenusTheme.TEXT_MUTED, false)
        if (input.isFocused && input.value.isNotEmpty() && ib.width > 240) {
            VenusDraw.textRight(g, font, "Enter \u21B5", ib.right - 8, promptY, VenusTheme.TEXT_DISABLED, false)
        }
    }

    private fun consoleBounds(inner: Bounds): Bounds {
        val below = if (hasInput) VenusDimensions.INPUT_HEIGHT + VenusSpacing.SM else 0
        return Bounds(inner.x, inner.y + HEADER_OFFSET, inner.width, inner.height - HEADER_OFFSET - below)
    }

    private fun renderHeader(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
    ) {
        val y = inner.y + (VenusDimensions.BUTTON_HEIGHT - font.lineHeight) / 2 + 1
        val w = VenusDraw.eyebrow(g, font, "Console", inner.x, y, VenusTheme.TEXT)
        val live = SessionState.sessionActive && !paused
        val color =
            when {
                !SessionState.sessionActive -> VenusTheme.TEXT_DISABLED
                paused -> VenusTheme.WARNING
                else -> VenusTheme.SUCCESS
            }
        val dotX = inner.x + w + 12
        VenusDraw.pulseDot(g, dotX, y + font.lineHeight / 2 - 1, color, if (live) Motion.phase(1600f) else 0f, 2)
        val hint =
            when {
                !SessionState.sessionActive -> "Authenticate to send commands"
                paused -> "Paused"
                else -> "Live"
            }
        val limit = autoScrollBtnBounds.x - dotX - 16
        if (limit > 20) VenusDraw.textTruncated(g, font, hint, dotX + 8, y, limit, VenusTheme.TEXT_MUTED, false)
    }

    private fun renderLabelButton(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        mouseX: Int,
        mouseY: Int,
        active: Boolean = false,
        danger: Boolean = false,
    ) {
        if (bounds.width == 0) return
        val style =
            when {
                danger -> VenusControls.Style.GHOST
                active -> VenusControls.Style.SECONDARY
                else -> VenusControls.Style.GHOST
            }
        val h = hovers.value(label, bounds.contains(mouseX, mouseY))
        VenusControls.button(g, font, bounds, label, h, style)
        if (active) VenusDraw.roundOutline(g, bounds, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.5f))
    }

    private fun renderConsole(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        VenusDraw.card(g, bounds, VenusDraw.blendColor(VenusTheme.WINDOW, VenusTheme.BACKGROUND, 0.5f), VenusTheme.BORDER)

        val lines = visibleLines()
        val lineH = font.lineHeight + 2
        val view = bounds.shrink(top = LINE_TOP, bottom = 2)
        val visibleCount = (view.height / lineH).coerceAtLeast(1)
        val maxScroll = (lines.size - visibleCount).coerceAtLeast(0)

        if (autoScroll && !paused && !draggingScrollbar) {
            scrollOffset = maxScroll
        }
        scrollOffset = scrollOffset.coerceIn(0, maxScroll)

        if (lines.isEmpty()) {
            VenusEmptyState(bounds).run {
                icon = "console"
                message = if (SessionState.sessionActive) "Waiting for logs..." else "Authenticate to view console"
                render(g, font)
            }
            return
        }

        val first = scrollOffset
        val last = minOf(lines.size, scrollOffset + visibleCount + 1)

        ScissorStack.with(g, bounds.inset(1)) {
            for (i in first until last) {
                val y = view.y + (i - scrollOffset) * lineH
                if (y + lineH < bounds.y || y > bounds.bottom) continue
                val parsed = ConsoleLineParser.parse(lines[i])
                val lineBounds = Bounds(bounds.x + 2, y, bounds.width - 4 - VenusDimensions.SCROLLBAR_WIDTH - 4, lineH)
                val selected = selectedStart != null && i in selectionRange()
                if (!selected && lineBounds.contains(mouseX, mouseY)) {
                    VenusDraw.rect(g, lineBounds, VenusDraw.withAlpha(VenusTheme.HOVER, 0.6f))
                }
                VenusConsoleLine(
                    bounds = lineBounds,
                    timestamp = parsed.timestamp,
                    level = parsed.level,
                    text = parsed.text,
                    logger = parsed.logger,
                    message = parsed.message,
                ).render(
                    g,
                    UiRuntime.consoleFont(),
                    selected,
                )
            }
        }

        // Fade the top edge so lines dissolve as they scroll away.
        VenusDraw.vGradient(
            g,
            Bounds(bounds.x + 1, bounds.y + 1, bounds.width - 2, 8),
            VenusDraw.blendColor(VenusTheme.WINDOW, VenusTheme.BACKGROUND, 0.5f),
            VenusDraw.withAlpha(VenusDraw.blendColor(VenusTheme.WINDOW, VenusTheme.BACKGROUND, 0.5f), 0f),
        )
        renderScrollbar(g, bounds, lines.size, visibleCount, maxScroll, mouseY)

        if (!autoScroll && scrollOffset < maxScroll) {
            val label = "${maxScroll - scrollOffset} newer \u2193"
            val w = VenusDraw.chipWidth(font, label)
            val ch = font.lineHeight + 5
            val cx = bounds.right - w - 14
            val cy = bounds.bottom - ch - 6
            VenusDraw.roundRect(g, Bounds(cx, cy, w, ch), VenusTheme.RAISED, ch / 2)
            VenusDraw.chip(g, font, label, cx, cy, VenusTheme.ACCENT, ch)
        }
    }

    private fun renderScrollbar(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        total: Int,
        visible: Int,
        maxScroll: Int,
        mouseY: Int,
    ) {
        if (total <= visible) return
        val trackH = bounds.height - 8
        val thumbH = (trackH * visible / total).coerceAtLeast(VenusDimensions.SCROLLBAR_THUMB_MIN)
        val thumbY = bounds.y + 4 + (if (maxScroll == 0) 0 else (trackH - thumbH) * scrollOffset / maxScroll)
        val w = VenusDimensions.SCROLLBAR_WIDTH
        val sbX = bounds.right - w - 3
        VenusDraw.roundRect(g, sbX, bounds.y + 4, w, trackH, VenusDraw.withAlpha(VenusTheme.RAISED, 0.5f), w / 2)
        VenusDraw.roundRect(
            g,
            sbX,
            thumbY,
            w,
            thumbH,
            if (draggingScrollbar) VenusTheme.ACCENT else VenusTheme.TEXT_DISABLED,
            w / 2,
        )
    }

    private fun visibleLines(): List<String> {
        val all = SessionState.consoleLines
        val limit = historyLimit()
        return if (all.size > limit) {
            all.takeLast(limit)
        } else {
            all
        }
    }

    private fun selectionRange(): IntRange {
        val s = selectedStart ?: return -1..-1
        val e = selectedEnd ?: s
        return minOf(s, e)..maxOf(s, e)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val inner = innerBounds()
        val bounds = consoleBounds(inner)
        if (!hasLog || !bounds.contains(mouseX.toInt(), mouseY.toInt())) return false
        val lines = visibleLines()
        val lineH = UiRuntime.font().lineHeight + 2
        val visibleCount = ((bounds.height - LINE_TOP - 2) / lineH).coerceAtLeast(1)
        val maxScroll = (lines.size - visibleCount).coerceAtLeast(0)
        val dir = if (scrollY > 0) -1 else 1
        scrollOffset = (scrollOffset + dir * VenusDimensions.SCROLL_LINES).coerceIn(0, maxScroll)
        autoScroll = false
        return true
    }

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val inner = innerBounds()

        if (clearBtnBounds.contains(mouseX, mouseY)) {
            SessionState.clearConsole()
            scrollOffset = 0
            selectedStart = null
            selectedEnd = null
            return true
        }
        if (pauseBtnBounds.contains(mouseX, mouseY)) {
            paused = !paused
            return true
        }
        if (autoScrollBtnBounds.contains(mouseX, mouseY)) {
            autoScroll = !autoScroll
            return true
        }
        val bounds = consoleBounds(inner)
        if (hasLog && bounds.contains(mouseX, mouseY)) {
            val lines = visibleLines()
            val lineH = UiRuntime.font().lineHeight + 2
            val idx = scrollOffset + ((mouseY.toInt() - bounds.y - LINE_TOP).coerceAtLeast(0)) / lineH
            if (idx in lines.indices) {
                selectedStart = idx
                selectedEnd = idx
            }
            inputField?.setFocused(false)
            return true
        }

        if (inputField?.bounds?.contains(mouseX, mouseY) == true) {
            inputField?.setFocused(true)
            return true
        }
        return false
    }

    fun keyPressed(
        keyCode: Int,
        scanCode: Int,
        modifiers: Int,
    ): Boolean {
        val input = inputField
        if (input != null && input.isFocused) {
            when (keyCode) {
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                    submitCommand()
                    return true
                }
                InputConstants.KEY_UP -> {
                    navigateHistory(-1)
                    return true
                }
                InputConstants.KEY_DOWN -> {
                    navigateHistory(1)
                    return true
                }
            }
        }
        if (hasLog && keyCode == InputConstants.KEY_C && (modifiers and InputConstants.MOD_CONTROL) != 0) {
            copySelection()
            return true
        }
        return false
    }

    private fun submitCommand() {
        val input = inputField ?: return
        val cmd = input.value.trim()
        if (cmd.isEmpty() || !SessionState.sessionActive) return
        sendConsoleCommand(cmd)
        if (commandHistory.lastOrNull() != cmd) {
            commandHistory.add(cmd)
            while (commandHistory.size > VenusDimensions.MAX_COMMAND_HISTORY) commandHistory.removeAt(0)
        }
        input.clear()
        historyIndex = null
        scrollOffset = 0
    }

    private fun navigateHistory(direction: Int) {
        if (commandHistory.isEmpty()) return
        val input = inputField ?: return
        historyIndex =
            when {
                historyIndex == null && direction < 0 -> commandHistory.lastIndex
                historyIndex == null -> 0
                else -> (historyIndex!! + direction).coerceIn(0, commandHistory.lastIndex)
            }
        input.setValue(commandHistory[historyIndex!!])
        input.moveCursorToEnd()
    }

    private fun copySelection() {
        val range = selectionRange()
        if (range.first < 0) return
        val lines = visibleLines()
        if (lines.isEmpty()) return
        val from = range.first.coerceIn(0, lines.lastIndex)
        val to = range.last.coerceIn(0, lines.lastIndex)
        UiRuntime.copyToClipboard(lines.subList(from, to + 1).joinToString("\n"))
    }
}

/** Which part of the console a [ConsolePage] draws. */
enum class ConsoleParts {
    FULL,
    LOG,
    INPUT,
}

private const val HEADER_OFFSET = 26
private const val LINE_TOP = 4
private const val PROMPT_INSET = 10

internal data class ConsoleUiState(
    val logsSubscribed: Boolean,
    val scrollOffset: Int,
    val autoScroll: Boolean,
    val paused: Boolean,
    val selection: IntRange?,
    val commandHistory: List<String>,
    val historyIndex: Int?,
)
