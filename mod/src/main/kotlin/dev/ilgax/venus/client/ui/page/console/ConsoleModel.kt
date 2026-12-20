package dev.ilgax.venus.client.ui.page.console

import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions

/**
 * The console's decisions that need no screen: which lines show, how the command history walks,
 * what a command must look like to be sent, and the wording of the header. Both the classic and
 * the Compose console page use it, so they stay in step.
 */
object ConsoleModel {
    /** Most lines the session keeps, and so the default for the history limit setting. */
    const val DEFAULT_HISTORY_LIMIT = 500

    /** Space between a log line's text rows: one pixel above and below the font's line height. */
    const val LINE_GAP = Space.XXS

    /** Height of one log line for a font [fontLineHeight] pixels tall. */
    fun lineHeight(fontLineHeight: Int): Int = fontLineHeight + LINE_GAP

    /** The newest [limit] lines of [all]; [all] itself when it is short enough. */
    fun window(
        all: List<String>,
        limit: Int,
    ): List<String> = if (all.size > limit) all.takeLast(limit.coerceAtLeast(0)) else all

    /** The command to send for what was typed, or null when it is blank or no session is live. */
    fun commandToSend(
        typed: String,
        sessionActive: Boolean,
    ): String? = typed.trim().takeIf { it.isNotEmpty() && sessionActive }

    /** The lines from [range] joined with newlines, or null when the range is empty or there are no lines. */
    fun copyText(
        lines: List<String>,
        range: IntRange?,
    ): String? {
        if (range == null || range.first < 0 || lines.isEmpty()) return null
        val from = range.first.coerceIn(0, lines.lastIndex)
        val to = range.last.coerceIn(0, lines.lastIndex)
        return lines.subList(from, to + 1).joinToString("\n")
    }

    /** The span between two clicked lines, in either order; null when nothing is selected. */
    fun selectionRange(
        start: Int?,
        end: Int?,
    ): IntRange? {
        val s = start ?: return null
        val e = end ?: s
        return minOf(s, e)..maxOf(s, e)
    }

    /** The word beside the live dot in the header. */
    fun statusHint(
        sessionActive: Boolean,
        paused: Boolean,
    ): String =
        when {
            !sessionActive -> "Authenticate to send commands"
            paused -> "Paused"
            else -> "Live"
        }

    /** What the log area says while it has no lines. */
    fun emptyMessage(sessionActive: Boolean): String = if (sessionActive) "Waiting for logs..." else ""

    fun autoLabel(autoScroll: Boolean): String = if (autoScroll) "Auto" else "Manual"

    fun pauseLabel(paused: Boolean): String = if (paused) "Resume" else "Pause"

    /** The button that says how many lines sit below the view. */
    fun newerLabel(linesBelow: Int): String = "$linesBelow newer ↓"

    const val NO_MATCH = "No lines match"

    /** How serious a parsed [level] is: 2 errors, 1 warnings, 0 the rest. */
    fun severity(level: String): Int =
        when (level) {
            "ERROR", "SEVERE" -> 2
            "WARN", "WARNING" -> 1
            else -> 0
        }

    /**
     * The [lines] the log shows for [level] and [query]. [severityOf] gives a line's severity, or
     * -1 for a line with no level or time of its own (a stack trace's), which takes the line above's.
     */
    fun filter(
        lines: List<String>,
        level: ConsoleLevel,
        query: String,
        severityOf: (String) -> Int,
    ): List<String> {
        val q = query.trim()
        if (level == ConsoleLevel.ALL && q.isEmpty()) return lines
        var last = 0
        return lines.filter { line ->
            val own = severityOf(line)
            if (own >= 0) last = own
            last >= level.minSeverity && (q.isEmpty() || line.contains(q, ignoreCase = true))
        }
    }
}

/** The log's level filter. */
enum class ConsoleLevel(
    val label: String,
    val minSeverity: Int,
) {
    ALL("All", 0),
    WARN("Warnings", 1),
    ERROR("Errors", 2),
}

/** Remembers each line's severity, so filtering a long log does not parse it again every time. */
class ConsoleSeverities {
    private val known = HashMap<String, Int>()

    fun of(line: String): Int {
        known[line]?.let { return it }
        if (known.size > MAX_KNOWN) known.clear()
        val parsed = ConsoleLineParser.parse(line)
        val value = if (parsed.level.isEmpty() && parsed.timestamp.isEmpty()) -1 else ConsoleModel.severity(parsed.level)
        known[line] = value
        return value
    }

    private companion object {
        const val MAX_KNOWN = 4_000
    }
}

/**
 * The commands sent so far, newest last, for the Up and Down keys. Repeating the previous
 * command does not add it twice, and only the newest [limit] are kept.
 */
class CommandHistory(
    private val limit: Int = VenusDimensions.MAX_COMMAND_HISTORY,
) {
    private val items = mutableListOf<String>()

    /** The remembered commands, oldest first. */
    val entries: List<String> get() = items.toList()

    /** Which command the keys have walked to, or null when they have not (or a command was just sent). */
    var index: Int? = null
        private set

    val size: Int get() = items.size

    operator fun get(index: Int): String = items[index]

    /** The newest command before [before] that holds [query] (any case), for Ctrl+R; null when none does. */
    fun find(
        query: String,
        before: Int = items.size,
    ): Int? = (before.coerceAtMost(items.size) - 1 downTo 0).firstOrNull { items[it].contains(query, ignoreCase = true) }

    /** Remembers a sent [command] and returns the walk to its start. */
    fun record(command: String) {
        if (items.lastOrNull() != command) {
            items.add(command)
            while (items.size > limit) items.removeAt(0)
        }
        index = null
    }

    /**
     * Steps back ([direction] -1) or forward (1) and returns the command now showing, or null when
     * there is no history. The first step back lands on the newest command.
     */
    fun step(direction: Int): String? {
        if (items.isEmpty()) return null
        val current = index
        val next =
            when {
                current == null && direction < 0 -> items.lastIndex
                current == null -> 0
                else -> (current + direction).coerceIn(0, items.lastIndex)
            }
        index = next
        return items[next]
    }
}
