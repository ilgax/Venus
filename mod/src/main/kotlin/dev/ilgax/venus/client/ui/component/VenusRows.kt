package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.font.ConsoleShaper
import dev.ilgax.venus.client.ui.render.font.VenusFonts
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Player row — head, name, online status dot, op indicator. Rendered in a list
 * loop, no per-row widget. [render] draws into [bounds]; the caller passes
 * [hovered] and [selected].
 */
class VenusPlayerRow(
    val bounds: Bounds,
    val name: String,
    val uuid: String,
    val online: Boolean,
    val operator: Boolean,
) {
    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        hovered: Boolean,
        selected: Boolean,
        showHeads: Boolean = true,
    ) {
        if (selected) {
            VenusDraw.roundRect(g, bounds, VenusDraw.withAlpha(VenusTheme.ACTIVE, 0.8f))
            VenusDraw.roundRect(g, Bounds(bounds.x + 1, bounds.y + 5, 2, bounds.height - 10), VenusTheme.ACCENT, 1)
        } else if (hovered) {
            VenusDraw.roundRect(g, bounds, VenusTheme.HOVER)
        }

        val headSize = VenusDimensions.PLAYER_HEAD_SIZE
        val head = VenusPlayerHead(bounds.x + 8, bounds.y + (bounds.height - headSize) / 2, uuid)
        head.render(g, showHeads)

        val nameX = bounds.x + headSize + 16
        val textY = bounds.y + (bounds.height - font.lineHeight) / 2 + 1
        val nameColor = if (online) VenusTheme.TEXT else VenusTheme.TEXT_MUTED
        val statusLabel = if (online) "Online" else "Offline"
        val statusW = font.width(statusLabel) + 14
        val opW = if (operator) VenusDraw.chipWidth(font, "OP") + 6 else 0
        val drawn =
            VenusDraw.textTruncated(
                g,
                font,
                name,
                nameX,
                textY,
                bounds.width - (nameX - bounds.x) - statusW - opW - 12,
                nameColor,
                false,
            )

        if (operator) {
            VenusDraw.chip(
                g,
                font,
                "OP",
                nameX + font.width(drawn) + 6,
                bounds.centerY - (font.lineHeight + 3) / 2,
                VenusTheme.ACCENT,
                font.lineHeight + 3,
            )
        }

        val statusColor = if (online) VenusTheme.SUCCESS else VenusTheme.TEXT_DISABLED
        VenusDraw.textRight(
            g,
            font,
            statusLabel,
            bounds.right - 8,
            textY,
            if (online) VenusTheme.TEXT_MUTED else VenusTheme.TEXT_DISABLED,
            false,
        )
        VenusDraw.statusDot(g, bounds.right - statusW - 2, bounds.centerY - 2, statusColor, 5)
    }
}

/**
 * Single console line with semantic coloring by log level. Rendered in a
 * bounded loop — no permanent widget per line.
 */
class VenusConsoleLine(
    val bounds: Bounds,
    val timestamp: String,
    val level: String,
    val text: String,
    val logger: String = "",
    val message: String = "",
) {
    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        selected: Boolean = false,
    ) {
        if (selected) {
            VenusDraw.rect(g, bounds, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.12f))
        }
        val textColor = if (level.isNotEmpty()) levelColor(level) else VenusTheme.CONSOLE_DEFAULT
        val severity = level.uppercase()
        if (severity == "WARN" || severity == "WARNING" || severity == "ERROR" || severity == "SEVERE") {
            VenusDraw.rect(g, bounds.x, bounds.y, 2, bounds.height - 1, textColor)
            VenusDraw.hGradient(
                g,
                Bounds(bounds.x + 2, bounds.y, (bounds.width / 2).coerceAtLeast(1), bounds.height - 1),
                VenusDraw.withAlpha(textColor, 0.10f),
                VenusDraw.withAlpha(textColor, 0f),
                step = 4,
            )
        }

        // In the console font each piece is shaped first, so Monaspace's texture healing shows.
        val face = VenusFonts.consoleFace(font)
        val shape: (String) -> String = if (face != null) { s -> ConsoleShaper.heal(s, face) } else { s -> s }
        var x = bounds.x + 6
        val textY = bounds.y + 1
        if (timestamp.isNotEmpty()) {
            val stamp = shape(timestamp)
            VenusDraw.text(g, font, stamp, x, textY, VenusTheme.CONSOLE_TIMESTAMP, false)
            x += font.width(stamp) + VenusSpacing.MD
        }
        if (logger.isNotEmpty()) {
            val simplified = ConsoleLineParser.simplifyLoggerName(logger)
            val sourceLabel =
                shape(
                    if (level.isNotEmpty()) {
                        "[$simplified/$level]"
                    } else {
                        "[$simplified]"
                    },
                )
            VenusDraw.text(g, font, sourceLabel, x, textY, VenusTheme.TEXT_DISABLED, false)
            x += font.width(sourceLabel) + VenusSpacing.SM
            val body = shape(message.removePrefix(":").trimStart())
            VenusDraw.textTruncated(g, font, body, x, textY, bounds.right - x, textColor, false)
        } else {
            VenusDraw.textTruncated(g, font, shape(text), x, textY, bounds.right - x, textColor, false)
        }
    }

    private fun levelColor(level: String): Int =
        when (level.uppercase()) {
            "INFO" -> VenusTheme.CONSOLE_INFO
            "WARN", "WARNING" -> VenusTheme.CONSOLE_WARN
            "ERROR", "SEVERE" -> VenusTheme.CONSOLE_ERROR
            "DEBUG", "TRACE" -> VenusTheme.CONSOLE_DEBUG
            else -> VenusTheme.CONSOLE_DEFAULT
        }
}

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
