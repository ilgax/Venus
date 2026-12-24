package dev.ilgax.venus.client.ui.page.logs

import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.protocol.LOG_KIND_CRASH
import dev.ilgax.venus.protocol.LOG_KIND_DEBUG
import dev.ilgax.venus.protocol.LOG_KIND_LATEST
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object LogsModel {
    /** `[12:00:00] [Server thread/INFO]: text`, also with a date before the time, and Paper's `[12:00:00 INFO]: text`. */
    private val FILE_LINE =
        Regex(
            """^\[(?:[^\]]*? )?(\d{2}:\d{2}:\d{2})(?:\.\d+)?(?: (INFO|WARN|ERROR|DEBUG|TRACE|FATAL))?\]:?\s*""" +
                """(?:\[([^\]]*)/(INFO|WARN|ERROR|DEBUG|TRACE|FATAL)\])?(?:\s*\[[^\]]*/[^\]]*\])?:?\s*(.*)$""",
        )
    private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH)

    /** A file's line as the console draws one; lines of a stack trace or a report are shown as they are. */
    fun parse(line: String): ConsoleLineParser.Parsed {
        val match = FILE_LINE.matchEntire(line) ?: return ConsoleLineParser.Parsed("", "", line, "", line)
        val (time, early, logger, late, message) = match.destructured
        val level = early.ifEmpty { late }.let { if (it == "FATAL") "ERROR" else it }
        if (level.isEmpty()) return ConsoleLineParser.parse(line)
        return ConsoleLineParser.Parsed(time, level, message, logger, message)
    }

    fun size(bytes: Long): String =
        when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
        }

    fun date(
        millis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = DATE.withZone(zone).format(Instant.ofEpochMilli(millis))

    fun kind(kind: String): String =
        when (kind) {
            LOG_KIND_CRASH -> "Crash"
            LOG_KIND_DEBUG -> "Debug"
            LOG_KIND_LATEST -> "Latest"
            else -> "Log"
        }

    /** Where the page sits among the matching lines. */
    fun range(
        from: Int,
        count: Int,
        total: Int,
        filtered: Boolean,
    ): String {
        val what = if (filtered) "matching lines" else "lines"
        if (count == 0) return "No $what"
        return String.format(Locale.ENGLISH, "%,d–%,d of %,d %s", from + 1, from + count, total, what)
    }
}
