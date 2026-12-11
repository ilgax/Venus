package dev.ilgax.venus.client.ui.page.console

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.page.ConsoleParts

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
        if (!hasLog) return
        val next = ConsoleModel.window(session.lines, historyLimit())
        if (!sameLines(next, lines)) lines = next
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
        if (index !in lines.indices) return
        selectedStart = index
        selectedEnd = index
        blurInput()
    }

    /** A click on the log away from any line: only takes focus off the command box. */
    fun clickLog() = blurInput()

    // ---- Command line ----

    fun updateInput(value: String) {
        input = value
    }

    /** Sends the typed command (if there is one and the session is live) and remembers it. */
    fun submit() {
        val command = ConsoleModel.commandToSend(input, sessionActive) ?: return
        sendCommand(command)
        history.record(command)
        input = ""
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
        val typing = hasInput && inputFocused()
        if (typing) {
            when (key) {
                Keys.UP -> navigateHistory(-1)
                Keys.DOWN -> navigateHistory(1)
                else -> if (Keys.isEnter(key)) submit() else return false
            }
            return true
        }
        if (hasLog && key == Keys.C && (modifiers and Keys.MOD_CONTROL) != 0) {
            val text = ConsoleModel.copyText(lines, selection) ?: return false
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
