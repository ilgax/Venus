package dev.ilgax.venus.client.ui.component

/**
 * Console line parsing — pure, unit-testable. Extracts timestamp, logger name,
 * level, and message from a raw log line. Handles the bracketed formats Venus
 * already streams via Log4j appender batches.
 */
object ConsoleLineParser {
    data class Parsed(
        val timestamp: String,
        val level: String,
        val text: String,
        val logger: String = "",
        val message: String = "",
    )

    private val LEVELS = setOf("INFO", "WARN", "WARNING", "ERROR", "SEVERE", "DEBUG", "TRACE")
    private val TS_REGEX = Regex("""^\[(\d{2}:\d{2}:\d{2})\]\s+(.*)$""")
    private val LEVEL_ONLY_REGEX = Regex("""^\[(INFO|WARN|WARNING|ERROR|SEVERE|DEBUG|TRACE)\]\s*(.*)$""")
    private val BRACKET_REGEX = Regex("""^\[([^\]]+)\]\s*(.*)$""")
    private val LOGGER_LEVEL_REGEX = Regex("""^([^/]+)/((?:INFO|WARN|WARNING|ERROR|SEVERE|DEBUG|TRACE))$""")

    fun parse(raw: String): Parsed {
        val tsMatch = TS_REGEX.matchEntire(raw)
        if (tsMatch != null) {
            val (ts, rest) = tsMatch.destructured
            val bracketMatch = BRACKET_REGEX.matchEntire(rest)
            if (bracketMatch != null) {
                val (bracketContent, afterBracket) = bracketMatch.destructured
                val levelOnly = LEVEL_ONLY_REGEX.matchEntire("[$bracketContent] $afterBracket")
                if (levelOnly != null && bracketContent.uppercase() in LEVELS) {
                    return Parsed(ts, bracketContent.uppercase(), rest, "", afterBracket.trim())
                }
                val loggerLevel = LOGGER_LEVEL_REGEX.matchEntire(bracketContent)
                if (loggerLevel != null) {
                    val (loggerName, lvl) = loggerLevel.destructured
                    return Parsed(ts, lvl.uppercase(), rest, loggerName.trim(), afterBracket.trim())
                }
                val level = extractLevel(afterBracket)
                return Parsed(ts, level, rest, bracketContent.trim(), afterBracket.trim())
            }
            val level = extractLevel(rest)
            return Parsed(ts, level, rest, "", rest.trim())
        }
        val levelMatch = LEVEL_ONLY_REGEX.matchEntire(raw)
        if (levelMatch != null) {
            val (lvl, msg) = levelMatch.destructured
            return Parsed("", lvl.uppercase(), msg.trim(), "", msg.trim())
        }
        return Parsed("", "", raw, "", raw)
    }

    fun simplifyLoggerName(name: String): String {
        if (name.isEmpty() || '.' !in name) return name
        return name.substringAfterLast('.')
    }

    private fun extractLevel(rest: String): String {
        val upper = rest.uppercase()
        for (level in LEVELS) {
            if (upper.contains("[$level]") or upper.contains("/$level]") or upper.contains(" $level ") or upper.contains(" $level:")) {
                return level
            }
        }
        return ""
    }
}
