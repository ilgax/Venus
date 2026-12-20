package dev.ilgax.venus.client.ui.page.console

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.page.ConsoleParts
import dev.ilgax.venus.protocol.CommandCompletionsPacket

/**
 * What the Console page reads from the live session. In the game this is `SessionState`; tests
 * use a fake. [lines] may copy, so [ConsoleState.poll] reads it once a frame.
 */
interface ConsoleSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean

    /** Every console line the session holds, oldest first. */
    val lines: List<String>

    /** Forgets all console lines. */
    fun clear()

    /** The latest answer to the Tab key, if the server sent one. */
    val completions: CommandCompletionsPacket? get() = null
}

/** A plain copy of the page's state, for tests. */
data class ConsoleUiSnapshot(
    val logsSubscribed: Boolean,
    val autoScroll: Boolean,
    val paused: Boolean,
    val selection: IntRange?,
    val commandHistory: List<String>,
    val historyIndex: Int?,
    val input: String,
)

/**
 * Everything the Compose Console page knows and does, apart from drawing it: the lines to show,
 * follow and pause, the chosen line, the command being typed and its history. The fields are
 * Compose state, so the composables recompose when they change; the methods are what clicks and
 * keys call. The session is not Compose state, so [poll] copies the lines from it each frame.
 *
 * Which native text box has focus is the page's business, not the state's: [inputFocused] asks,
 * and [blurInput] takes focus away when a log line is clicked. Callbacks are injected like the
 * classic page's, so the state has no Minecraft in it.
 */
class ConsoleState(
    private val session: ConsoleSession,
    private val sendCommand: (String) -> Unit,
    private val subscribeLogs: () -> Unit,
    private val copyToClipboard: (String) -> Unit,
    private val historyLimit: () -> Int = { ConsoleModel.DEFAULT_HISTORY_LIMIT },
    /** Which part of the console this page draws. */
    val parts: ConsoleParts = ConsoleParts.FULL,
    private val inputFocused: () -> Boolean = { true },
    private val blurInput: () -> Unit = {},
    /** Asks the server how a typed command could go on; the request id, or "" when it can't. */
    private val requestCompletions: (String) -> String = { "" },
    /** Whether the log's search box has focus, so its keys stay its own. */
    private val searchFocused: () -> Boolean = { false },
) {
    val hasLog: Boolean get() = parts != ConsoleParts.INPUT
    val hasInput: Boolean get() = parts != ConsoleParts.LOG

    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set

    /** The lines the log shows: the session's newest, up to the history limit. */
    var lines by mutableStateOf<List<String>>(emptyList(), referentialEqualityPolicy())
        private set

    // ---- The page itself ----

    /** The log's scroll position; follows the newest line until the user scrolls away. */
    val list = LazyListState(follow = true)
    var paused by mutableStateOf(false)
        private set
    var input by mutableStateOf("")
        private set
    private var selectedStart by mutableStateOf<Int?>(null)
    private var selectedEnd by mutableStateOf<Int?>(null)

    /** Which levels the log shows. */
    var level by mutableStateOf(ConsoleLevel.ALL)
        private set

    /** What the search box holds; the log shows only lines containing it. */
    var search by mutableStateOf("")
        private set

    private val severities = ConsoleSeverities()
    private val shownLines = derivedStateOf { ConsoleModel.filter(lines, level, search, severities::of) }

    /** The lines the log shows after the level filter and the search. */
    val shown: List<String> get() = shownLines.value

    /** The suggestions from the last Tab, and which one is in the box (-1 for none). */
    var completions by mutableStateOf<List<String>>(emptyList())
        private set
    var completionIndex by mutableStateOf(-1)
        private set
    private var completionRequest: String? = null

    /** What Ctrl+R looks for in the sent commands while a search is on, else null. */
    var historyQuery by mutableStateOf<String?>(null)
        private set

    /** Whether the last Ctrl+R found nothing older. */
    var historyMissed by mutableStateOf(false)
        private set
    private var historyHit = 0
    private var completionBase = ""

    // Where a drag across the log started.
    private var dragIndex = 0
    private var dragY = 0
    private val history = CommandHistory()
    private var logsSubscribed = false

    /** Whether the log sticks to the newest line (Auto) rather than staying where it is (Manual). */
    val autoScroll: Boolean get() = list.follow

    /** The chosen lines, or null when none is chosen. */
    val selection: IntRange? get() = ConsoleModel.selectionRange(selectedStart, selectedEnd)

    init {
        poll()
    }

    // ---- Per frame ----

    /** Copies the session into state. Call once per frame. */
    fun poll() {
        if (session.active != sessionActive) sessionActive = session.active
        if (hasInput) pollCompletions()
        if (!hasLog) return
        val next = ConsoleModel.window(session.lines, historyLimit())
        if (!sameLines(next, lines)) lines = next
    }

    /** Takes the server's answer to the last Tab, if it came and the box still holds what was asked. */
    private fun pollCompletions() {
        val asked = completionRequest ?: return
        val answer = session.completions?.takeIf { it.requestId == asked } ?: return
        completionRequest = null
        if (input != completionBase) return
        completions = answer.suggestions
        completionIndex = if (answer.suggestions.isEmpty()) -1 else 0
        answer.suggestions.firstOrNull()?.let { input = it }
    }

    /** Lines only ever append, drop off the front or clear, so the ends and the size tell. */
    private fun sameLines(
        a: List<String>,
        b: List<String>,
    ): Boolean = a.size == b.size && (a.isEmpty() || (a.first() == b.first() && a.last() == b.last()))

    // ---- Page lifecycle ----

    /** The page became active: subscribe to the log stream once, as soon as the session is live. */
    fun onEnter() {
        if (hasLog && !logsSubscribed && session.active) {
            subscribeLogs()
            logsSubscribed = true
        }
    }

    // ---- Log ----

    fun toggleAuto() = list.setFollow(!list.follow)

    fun togglePause() {
        paused = !paused
        list.setFrozen(paused)
    }

    /** Jumps to the newest line and follows again, for the "N newer" button. */
    fun jumpToNewest() = list.setFollow(true)

    fun selectLevel(value: ConsoleLevel) {
        level = value
        clearSelection()
    }

    fun updateSearch(value: String) {
        if (value == search) return
        search = value
        clearSelection()
    }

    /** Drops the level filter and the search. */
    fun showAll() {
        level = ConsoleLevel.ALL
        search = ""
        clearSelection()
    }

    private fun clearSelection() {
        selectedStart = null
        selectedEnd = null
    }

    /** Copies the chosen lines, for the Copy button. */
    fun copySelection() {
        ConsoleModel.copyText(shown, selection)?.let(copyToClipboard)
    }

    /** Empties the log and forgets the chosen line. */
    fun clear() {
        session.clear()
        lines = emptyList()
        selectedStart = null
        selectedEnd = null
        list.scrollTo(0)
    }

    fun isSelected(index: Int): Boolean = selection?.let { index in it } == true

    /** Chooses line [index] and takes keyboard focus off the command box. */
    fun selectLine(index: Int) {
        if (index !in shown.indices) return
        selectedStart = index
        selectedEnd = index
        blurInput()
    }

    /** The mouse went down on line [index] at [y]: Shift stretches the choice to it, otherwise it starts a new one. */
    fun pressLine(
        index: Int,
        y: Int,
        modifiers: Int,
    ) {
        if (index !in shown.indices) return
        if (modifiers and Keys.MOD_SHIFT != 0 && selectedStart != null) {
            selectedEnd = index
            blurInput()
        } else {
            selectLine(index)
        }
        dragIndex = index
        dragY = y
    }

    /** A drag from the pressed line reached [y]: the choice runs to the line under it. */
    fun dragTo(
        y: Int,
        lineHeight: Int,
    ) {
        if (selectedStart == null || shown.isEmpty()) return
        val step = Math.floorDiv(y - dragY + lineHeight / 2, lineHeight.coerceAtLeast(1))
        selectedEnd = (dragIndex + step).coerceIn(0, shown.lastIndex)
    }

    /** A click on the log away from any line: only takes focus off the command box. */
    fun clickLog() = blurInput()

    // ---- Command line ----

    fun updateInput(value: String) {
        if (value != completions.getOrNull(completionIndex)) dropCompletions()
        if (historyQuery != null && value != input) endHistorySearch()
        input = value
    }

    private fun dropCompletions() {
        if (completions.isNotEmpty()) completions = emptyList()
        completionIndex = -1
        completionRequest = null
    }

    /**
     * The Tab key: asks the server how the typed command could go on and puts the first answer in the
     * box; pressed again while a suggestion is showing, it steps to the next one.
     */
    fun complete() {
        val current = completions.getOrNull(completionIndex)
        if (current != null && input == current && completions.size > 1) {
            completionIndex = (completionIndex + 1) % completions.size
            input = completions[completionIndex]
            return
        }
        if (!sessionActive || input.isBlank()) return
        completionBase = input
        completionRequest = requestCompletions(input).ifBlank { null }
    }

    /**
     * Ctrl+R: puts the newest sent command that holds what is typed in the box; pressed again, the next
     * older one. Typing ends the search.
     */
    fun searchHistory() {
        val query = historyQuery ?: input
        val found = history.find(query, if (historyQuery == null) history.size else historyHit)
        historyQuery = query
        historyMissed = found == null
        if (found == null) return
        historyHit = found
        input = history[found]
        dropCompletions()
    }

    private fun endHistorySearch() {
        historyQuery = null
        historyMissed = false
    }

    /** Sends the typed command (if there is one and the session is live) and remembers it. */
    fun submit() {
        val command = ConsoleModel.commandToSend(input, sessionActive) ?: return
        sendCommand(command)
        history.record(command)
        input = ""
        endHistorySearch()
        dropCompletions()
    }

    /** Puts an earlier ([direction] -1) or later (1) command from the history in the box. */
    fun navigateHistory(direction: Int) {
        history.step(direction)?.let { input = it }
    }

    /**
     * A key went down. Enter, Up and Down belong to the command box while it has focus; Ctrl+C
     * copies the chosen line unless the box has focus (so it can copy its own text). True when used.
     */
    fun onKey(
        key: Int,
        modifiers: Int,
    ): Boolean {
        if (searchFocused()) return false
        val typing = hasInput && inputFocused()
        if (typing) {
            when (key) {
                Keys.R -> if (modifiers and Keys.MOD_CONTROL != 0) searchHistory() else return false
                Keys.UP -> navigateHistory(-1)
                Keys.DOWN -> navigateHistory(1)
                Keys.TAB -> if (modifiers and Keys.MOD_CONTROL == 0) complete() else return false
                else -> if (Keys.isEnter(key)) submit() else return false
            }
            return true
        }
        if (hasLog && key == Keys.C && (modifiers and Keys.MOD_CONTROL) != 0) {
            val text = ConsoleModel.copyText(shown, selection) ?: return false
            copyToClipboard(text)
            return true
        }
        return false
    }

    /** A plain copy of the page's state. */
    fun snapshot(): ConsoleUiSnapshot =
        ConsoleUiSnapshot(
            logsSubscribed = logsSubscribed,
            autoScroll = autoScroll,
            paused = paused,
            selection = selection,
            commandHistory = history.entries,
            historyIndex = history.index,
            input = input,
        )
}
