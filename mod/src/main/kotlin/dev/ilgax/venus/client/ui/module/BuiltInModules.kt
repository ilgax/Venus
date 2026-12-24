package dev.ilgax.venus.client.ui.module

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.VenusPlayerHead
import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Durations
import dev.ilgax.venus.client.ui.core.Ease
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.Smooth
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.StatsRange
import dev.ilgax.venus.client.ui.core.TypeScale
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.VenusPageContract
import dev.ilgax.venus.client.ui.profile.UiModuleInstance
import dev.ilgax.venus.client.ui.render.ChartMath
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import dev.ilgax.venus.protocol.MAX_STAT_HISTORY_POINTS
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.state.SessionState
import dev.ilgax.venus.state.StatHistoryState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import kotlin.math.roundToInt

abstract class BaseUiModule(
    final override val instance: UiModuleInstance,
) : UiModule {
    protected var bounds = Bounds(0, 0, 0, 0)

    internal val layoutBounds: Bounds get() = bounds
    private val hover = Animation(VenusDimensions.ANIM_HOVER_MS)

    final override fun layout(bounds: Bounds) {
        this.bounds = bounds
        onLayout(bounds)
    }

    protected open fun onLayout(bounds: Bounds) {}

    protected val accent: Int
        get() = instance.style.accentOverride ?: VenusTheme.ACCENT

    /**
     * Draw the module's card and header; returns the body bounds below the
     * header. [trailing] renders right-aligned header content (counts, values).
     * [trailingWidth] reserves room for it so a long title is shortened instead of
     * running into it.
     */
    protected fun surface(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int = -1,
        mouseY: Int = -1,
        trailingWidth: Int = 0,
        trailing: ((Int, Int) -> Unit)? = null,
    ): Bounds {
        hover.target = if (bounds.contains(mouseX, mouseY)) 1f else 0f
        hover.tickFrame()
        val h = hover.eased()
        val fill = instance.style.backgroundOverride ?: VenusTheme.SURFACE
        val border = instance.style.borderOverride ?: VenusDraw.blendColor(VenusTheme.BORDER, VenusTheme.BORDER_BRIGHT, h)
        VenusDraw.card(graphics, bounds, fill, border)
        val padding = instance.style.padding ?: CARD_PADDING
        val inner = bounds.inset(padding)
        val title = instance.title
        if (instance.style.showTitle && !title.isNullOrBlank() && inner.height > font.lineHeight * 2) {
            val titleRoom = if (trailingWidth > 0) inner.width - trailingWidth - TITLE_TRAILING_GAP else inner.width
            VenusDraw.eyebrow(graphics, font, fitEyebrow(font, title, titleRoom), inner.x, inner.y, VenusTheme.TEXT_MUTED)
            trailing?.invoke(inner.right, inner.y)
            val headerH = font.lineHeight + 6
            return Bounds(inner.x, inner.y + headerH, inner.width, inner.height - headerH)
        }
        return inner
    }

    protected companion object {
        const val CARD_PADDING = Space.MD
        const val TITLE_TRAILING_GAP = Space.SM

        /** Shortens an eyebrow title with an ellipsis so it fits within [maxWidth]. */
        fun fitEyebrow(
            font: Font,
            title: String,
            maxWidth: Int,
        ): String {
            if (VenusDraw.eyebrowWidth(font, title) <= maxWidth) return title
            var end = title.length
            while (end > 0 && VenusDraw.eyebrowWidth(font, title.take(end).trimEnd() + "...") > maxWidth) end--
            return title.take(end).trimEnd() + "..."
        }
    }
}

/** Slim banner: server identity on the left, live state on the right. */
class ServerStatusModule(
    instance: UiModuleInstance,
) : BaseUiModule(instance) {
    private val picker = StatRangePicker()

    internal val rangeSegments: List<Bounds> get() = picker.segments

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = button == InputConstants.MOUSE_BUTTON_LEFT && picker.click(mouseX, mouseY)

    fun keyPressed(key: Int): Boolean = picker.keyPressed(key)

    override fun renderOverlay(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) = picker.renderTip(graphics, font, mouseX, mouseY)

    override fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val active = SessionState.sessionActive
        val stateColor = if (active) VenusTheme.SUCCESS else VenusTheme.DANGER
        VenusDraw.card(
            graphics,
            bounds,
            instance.style.backgroundOverride ?: VenusTheme.SURFACE,
            instance.style.borderOverride ?: VenusTheme.BORDER,
        )
        // Soft wash of the state color from the left edge.
        if (VenusEffects.glow) {
            VenusDraw.hGradient(
                graphics,
                Bounds(bounds.x + 1, bounds.y + 1, (bounds.width / 3).coerceAtLeast(1), bounds.height - 2),
                VenusDraw.withAlpha(stateColor, 0.08f),
                VenusDraw.withAlpha(stateColor, 0f),
            )
        }
        val textY = bounds.centerY - font.lineHeight / 2 + 1
        VenusDraw.pulseDot(graphics, bounds.x + 14, bounds.centerY, stateColor, if (active) Motion.phase(2000f) else 0f, 3)
        val server = SessionState.serverListName ?: SessionState.serverAddress ?: "No server"
        var x = bounds.x + 26
        var right = picker.render(graphics, font, bounds, mouseX, mouseY).x - 8
        val range = StatTrends.range()
        val since = StatTrends.historyStart(range, StatHistoryState.view, StatHistoryState.liveSamples(), StatHistoryState.now())
        if (since != null) {
            val label = StatTrends.historyStartLabel(since, range)
            if (right - font.width(label) > x + font.width(server) + 8) {
                VenusDraw.textRight(graphics, font, label, right, textY, VenusTheme.TEXT_DISABLED)
                right -= font.width(label) + 8
            }
        }
        val stats = SessionState.latestStats
        val chipH = font.lineHeight + 5
        val chipY = bounds.centerY - chipH / 2
        val nameMax = (right - x).coerceAtLeast(1)
        x += font.width(VenusDraw.textTruncated(graphics, font, server, x, textY, nameMax, VenusTheme.TEXT)) + 8
        val version = stats?.minecraftVersion
        if (version != null && x + VenusDraw.chipWidth(font, version) < right) {
            x += VenusDraw.chip(graphics, font, version, x, chipY, VenusTheme.TEXT_MUTED, chipH) + 8
        }
        val motd = stats?.serverName
        if (motd != null && motd != server && x < right - 20) {
            VenusDraw.textTruncated(graphics, font, motd, x, textY, right - x, VenusTheme.TEXT_MUTED)
        }
    }
}

/**
 * Headline number with an optional animated ratio meter. Cards with an
 * [actionLabel] (history views, the Players count) report clicks to [onAction].
 */
class MetricCardModule(
    instance: UiModuleInstance,
    private val onAction: ((UiModuleInstance) -> Unit)? = null,
    /** Asks the server for recorded stats: request id, range in seconds, points wanted. */
    private val requestHistory: (String, Int, Int) -> Unit = { _, _, _ -> },
) : BaseUiModule(instance) {
    private val meter = Smooth(speed = 8f)

    /** The hover readout for the trend line under the pointer, filled while drawing it. */
    internal var readout: List<String> = emptyList()
        private set

    override fun renderOverlay(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (readout.isEmpty() || !bounds.contains(mouseX, mouseY)) return
        val width = readout.maxOf { font.width(it) } + Space.MD * 2
        val x = (mouseX + 8).coerceAtMost(bounds.right - width).coerceAtLeast(2)
        VenusDraw.tooltip(graphics, font, readout, x, mouseY - 4)
    }

    private val action: String?
        get() = if (onAction != null) actionLabel(instance) else null

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || action == null || !bounds.contains(mouseX, mouseY)) return false
        onAction?.invoke(instance)
        return true
    }

    override fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val primary = instance.settings.primaryMetric
        val secondary = instance.settings.secondaryMetric
        val ratio = metricRatio(primary, secondary)
        val status = metricStatus(primary)
        val inner =
            surface(graphics, font, mouseX, mouseY, trailingWidth = if (status != null) 6 else 0) { right, y ->
                if (status != null) VenusDraw.statusDot(graphics, right - 6, y + 1, status, 6)
            }
        val value = formatMetric(primary)
        // The number itself carries the health colour, so a glance answers "is it fine?".
        val valueColor = if (SessionState.latestStats == null) VenusTheme.TEXT_DISABLED else status ?: VenusTheme.TEXT
        val scale = if (inner.height >= font.lineHeight * 3 / 2) TypeScale.TITLE else TypeScale.BODY
        VenusDraw.scaledText(graphics, font, value, inner.x, inner.y, scale, valueColor)
        if (secondary != null) {
            val label =
                if (isPair(primary, secondary)) {
                    "of ${formatMetric(secondary)}"
                } else {
                    "${metricLabel(secondary)} ${formatMetric(secondary)}"
                }
            val valueW = (font.width(value) * scale).roundToInt()
            val baseline = inner.y + ((font.lineHeight * scale).roundToInt() - font.lineHeight)
            if (inner.x + valueW + 6 + font.width(label) <= inner.right) {
                VenusDraw.text(graphics, font, label, inner.x + valueW + 6, baseline, VenusTheme.TEXT_MUTED)
            }
        }
        val pad = instance.style.padding ?: CARD_PADDING
        val trendTop = inner.y + (font.lineHeight * scale).roundToInt() + 3
        val trendBottom = if (ratio != null) bounds.bottom - pad / 2 - 4 else inner.bottom
        readout = emptyList()
        if (primary in TREND_METRICS && trendBottom - trendTop >= MIN_TREND_HEIGHT) {
            val area = Bounds(inner.x, trendTop, inner.width, trendBottom - trendTop)
            drawTrend(graphics, font, primary!!, secondary, area, status, mouseX, mouseY)
        }
        if (ratio != null) {
            meter.target = ratio.toFloat()
            meter.tick()
            VenusDraw.gradientProgress(
                graphics,
                Bounds(bounds.x + pad, bounds.bottom - pad / 2 - 2, bounds.width - pad * 2, 2),
                meter.value,
            )
        }
    }

    override fun onActivate() {
        meter.snap(0f)
    }

    /**
     * [metric] over the chosen range as a thin line over a faint fill, coloured like the value, with a
     * fainter stroke out to each moment's worst value. Time without data stays empty.
     */
    private fun drawTrend(
        graphics: GuiGraphicsExtractor,
        font: Font,
        metric: String,
        secondary: String?,
        area: Bounds,
        status: Int?,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (area.width < 2) return
        val range = StatTrends.range()
        val recorded = metric in StatTrends.RECORDED
        if (recorded && StatTrends.supported() && SessionState.sessionActive) {
            StatHistoryState.claim(range.seconds)?.let { id ->
                requestHistory(id, range.seconds, area.width.coerceIn(MIN_HISTORY_POINTS, MAX_STAT_HISTORY_POINTS))
            }
        }
        val view = StatHistoryState.view
        if (recorded && StatTrends.supported() && !view.failed && (view.rangeSeconds != range.seconds || view.answer == null)) {
            val shade = VenusDraw.withAlpha(VenusTheme.BORDER, 0.35f + 0.4f * Motion.pulse(SKELETON_MS))
            VenusDraw.roundRect(graphics, area, shade)
            return
        }
        // A metric the server doesn't record says that its line still covers ten minutes.
        if (!recorded && range != StatsRange.TEN_MINUTES) {
            VenusDraw.textRight(graphics, font, StatsRange.TEN_MINUTES.label, area.right, area.y, VenusTheme.TEXT_DISABLED)
        }
        val low = StatTrends.lowIsWorst(metric)
        val trend = StatTrends.trend(metric, range, view, StatHistoryState.liveSamples(), StatHistoryState.now())
        val columns = StatTrends.columns(trend, area.width, low)
        val samples = columns.flatMap { listOfNotNull(it.avg, it.worst) }
        val latest = SessionState.latestStats
        if (samples.isEmpty() || latest == null) return
        val hi = trendCeiling(metric, secondary, latest, samples)
        if (hi <= 0.0) return
        val color = status ?: VenusTheme.ACCENT
        val fill = VenusDraw.withAlpha(color, TREND_FILL_ALPHA)
        val spike = VenusDraw.withAlpha(color, TREND_WORST_ALPHA)

        fun yFor(v: Double): Int = area.bottom - 1 - ((v / hi).coerceIn(0.0, 1.0) * (area.height - 1)).roundToInt()

        var prevY = -1
        columns.forEachIndexed { col, point ->
            val v = point.avg
            if (v == null) {
                prevY = -1
                return@forEachIndexed
            }
            val y = yFor(v)
            val top = if (prevY < 0) y else minOf(prevY, y)
            val bottom = if (prevY < 0) y else maxOf(prevY, y)
            VenusDraw.rect(graphics, area.x + col, top, 1, bottom - top + 1, color)
            if (y + 1 < area.bottom) VenusDraw.rect(graphics, area.x + col, y + 1, 1, area.bottom - y - 1, fill)
            val worst = yFor(point.worst ?: v)
            if (worst != y) VenusDraw.rect(graphics, area.x + col, minOf(worst, y), 1, kotlin.math.abs(worst - y), spike)
            prevY = y
        }

        if (area.contains(mouseX, mouseY)) {
            val point = columns[(mouseX - area.x).coerceIn(0, columns.size - 1)]
            VenusDraw.vSeparator(graphics, mouseX, area.y, area.height, VenusDraw.withAlpha(VenusTheme.TEXT, 0.25f))
            val time = StatTrends.formatTime(point.time, if (recorded) range else StatsRange.TEN_MINUTES)
            readout =
                if (point.avg == null) {
                    listOf(time, "No data")
                } else {
                    val worst = formatValue(metric, point.worst ?: point.avg)
                    listOf(time, "avg ${formatValue(metric, point.avg)}", "${if (low) "min" else "max"} $worst")
                }
        }
    }

    /** What a card's history popup plots: its title and the graph's primary/secondary metrics. */
    data class HistoryView(
        val title: String,
        val primary: String,
        val secondary: String?,
    )

    companion object {
        /** Card primary metric -> the history view its click opens. The TPS card graphs MSPT, which actually moves. */
        private val HISTORY_VIEWS =
            mapOf(
                "ram_used" to HistoryView("Memory History", "ram_used", "ram_max"),
                "tps" to HistoryView("MSPT History", "mspt", "tps"),
                "mspt" to HistoryView("MSPT History", "mspt", "tps"),
            )

        /** Metrics whose card draws a trend line; uptime only ever climbs, so it gets none. */
        val TREND_METRICS = setOf("tps", "mspt", "cpu_load", "ram_used", "online_players")

        private const val MIN_TREND_HEIGHT = 6
        private const val TREND_FILL_ALPHA = 0.14f
        private const val TREND_WORST_ALPHA = 0.45f
        private const val MIN_HISTORY_POINTS = 60
        private const val SKELETON_MS = 1600f
        const val PROFILER = "Profiler"
        const val PLAYERS = "Players"

        /** The history popup a card falls back to when no page hosts the Profiler. */
        fun historyView(card: UiModuleInstance): HistoryView? = HISTORY_VIEWS[card.settings.primaryMetric]

        /** What clicking the card opens ([PROFILER], [PLAYERS]), or null when it does nothing. */
        fun actionLabel(card: UiModuleInstance): String? =
            when {
                historyView(card) != null || card.settings.primaryMetric == "cpu_load" -> PROFILER
                card.settings.primaryMetric == "online_players" -> PLAYERS
                else -> null
            }

        /** The top of a trend line's scale: the metric's natural limit, else a little above the highest sample. */
        internal fun trendCeiling(
            metric: String,
            secondary: String?,
            latest: StatsPacket,
            samples: List<Double>,
        ): Double {
            val peak = samples.maxOrNull() ?: 0.0
            return when (metric) {
                "tps" -> 20.0
                // One tick's budget, unless the server is already past it.
                "mspt" -> maxOf(50.0, peak * 1.1)
                "cpu_load" -> 1.0
                else ->
                    (if (isPair(metric, secondary)) statValue(latest, secondary) else null)
                        ?.takeIf { it > 0.0 } ?: (peak * 1.2)
            }
        }
    }
}

/**
 * Area chart over the session's stat history: gradient fill, two-tone line,
 * draw-in reveal on activation, and a hover crosshair with the sample value.
 */
class StatGraphModule(
    instance: UiModuleInstance,
) : BaseUiModule(instance) {
    private val reveal = Animation(Durations.SLOW)

    override fun onActivate() {
        reveal.setImmediate(0f)
        reveal.target = 1f
    }

    override fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val primary = instance.settings.primaryMetric
        val secondary = instance.settings.secondaryMetric
        val history = SessionState.statsHistory
        val samples = history.mapNotNull { statValue(it, primary) }
        val inner =
            surface(graphics, font, mouseX, mouseY) { right, y ->
                val latest = samples.lastOrNull()
                if (latest != null) {
                    val text = formatValue(primary, latest)
                    VenusDraw.textRight(graphics, font, text, right, y, VenusTheme.TEXT)
                    if (secondary != null) {
                        val sec =
                            if (isPair(primary, secondary)) {
                                "of ${formatMetric(secondary)}"
                            } else {
                                "${metricLabel(secondary)} ${formatMetric(secondary)}"
                            }
                        VenusDraw.textRight(graphics, font, sec, right - font.width(text) - 6, y, VenusTheme.TEXT_MUTED)
                    }
                }
            }
        if (samples.size < 2) {
            renderWaiting(graphics, font, inner)
            return
        }
        reveal.tickFrame()

        val ceiling =
            when {
                isPair(primary, secondary) -> history.lastOrNull()?.let { statValue(it, secondary) }
                primary == "tps" -> 20.0
                // One tick's budget; only drawn when the data gets close to it.
                primary == "mspt" -> 50.0
                else -> null
            }
        val (lo, hi) = range(primary, samples, ceiling)
        val span = (hi - lo).takeIf { it > 1e-6 } ?: 1.0

        // Footer: min / avg / max of the visible window.
        val footerH = font.lineHeight + 5
        val footerY = inner.bottom - font.lineHeight + 1
        var fx = inner.x
        for ((label, value) in listOf("min" to samples.min(), "avg" to samples.average(), "max" to samples.max())) {
            VenusDraw.text(graphics, font, label, fx, footerY, VenusTheme.TEXT_DISABLED)
            fx += font.width(label) + 4
            val v = formatValue(primary, value)
            VenusDraw.text(graphics, font, v, fx, footerY, VenusTheme.TEXT_MUTED)
            fx += font.width(v) + 12
        }
        VenusDraw.textRight(graphics, font, "${samples.size} samples", inner.right, footerY, VenusTheme.TEXT_DISABLED)

        // Y-axis gridlines on round values, labelled in a left gutter sized to the widest label.
        val ticks = axisTicks(primary, lo, hi)
        val gutter = ticks.maxOf { font.width(it.second) } + 6
        val chart = Bounds(inner.x + gutter, inner.y + 4, inner.width - gutter, inner.height - 4 - footerH - 2)

        fun yFor(v: Double): Float = chart.bottom - 1 - (((v - lo) / span) * (chart.height - 1)).toFloat()

        VenusDraw.hSeparator(graphics, chart.x, chart.bottom - 1, chart.width, VenusTheme.BORDER)
        for ((value, label) in ticks) {
            val gy = yFor(value).roundToInt().coerceIn(chart.y, chart.bottom - 1)
            if (gy < chart.bottom - 1) {
                VenusDraw.hSeparator(graphics, chart.x, gy, chart.width, VenusDraw.withAlpha(VenusTheme.BORDER, 0.6f))
            }
            VenusDraw.textRight(graphics, font, label, chart.x - 6, gy - font.lineHeight / 2 + 1, VenusTheme.TEXT_DISABLED)
        }

        if (ceiling != null && ceiling in lo..hi) {
            val cy = yFor(ceiling).roundToInt().coerceIn(chart.y, chart.bottom - 1)
            var dx = 0
            while (dx < chart.width) {
                VenusDraw.rect(graphics, chart.x + dx, cy, 3, 1, VenusDraw.withAlpha(VenusTheme.ACCENT_2, 0.5f))
                dx += 6
            }
        }

        val visibleW = (chart.width * reveal.eased(Ease::standard)).roundToInt().coerceAtLeast(1)
        // Draw in screen pixels so the line is a smooth curve rather than GUI-pixel stairs.
        val s = if (VenusEffects.smoothGraphs) UiRuntime.guiScale() else 1
        val last = samples.size - 1
        val ys = FloatArray(samples.size) { yFor(samples[it]).coerceIn(chart.y.toFloat(), chart.bottom - 1f) }
        ScissorStack.with(graphics, Bounds(chart.x, chart.y - 2, visibleW, chart.height + 4)) {
            if (GpuShapes.graphsAvailable()) {
                // One shader quad per sample segment instead of two fills per pixel column.
                val xs = FloatArray(samples.size) { chart.x + chart.width * it / last.toFloat() }
                GpuShapes.graph(graphics, xs, ys, chart.y, chart.bottom, {
                    VenusDraw.blendColor(
                        accent,
                        VenusTheme.ACCENT_2,
                        it / last.toFloat(),
                    )
                })
                return@with
            }
            VenusDraw.inScreenPixels(graphics, s) {
                val left = chart.x * s
                val ceilY = chart.y * s
                val floorY = chart.bottom * s
                val width = chart.width * s
                val height = (chart.height * s).coerceAtLeast(1)
                // One column per GUI pixel: smooth enough at screen-pixel height, and a fraction of the fills.
                val step = s
                val half = s / 2
                // Slopes per sample step, so the curve matches the GPU path.
                val slopes = ChartMath.tangents(FloatArray(samples.size) { it.toFloat() }, ys)
                var prevY = yAt(ys, slopes, 0f) * s
                var dx = 0
                while (dx < width) {
                    val t = dx / (width - 1f).coerceAtLeast(1f)
                    val y = yAt(ys, slopes, t) * s
                    val top = y.roundToInt().coerceIn(ceilY, floorY - 1)
                    val lineColor = VenusDraw.blendColor(accent, VenusTheme.ACCENT_2, t)
                    // Area: the fade is anchored to the chart, not the column, so neighbouring columns match.
                    val depth = (floorY - top).toFloat() / height
                    graphics.fillGradient(
                        left + dx,
                        top,
                        left + dx + step,
                        floorY,
                        VenusDraw.withAlpha(lineColor, 0.26f * depth),
                        VenusDraw.withAlpha(lineColor, 0f),
                    )
                    // Line: bridge the vertical gap from the previous column so steep slopes stay continuous.
                    val a = prevY.roundToInt().coerceIn(ceilY, floorY - 1)
                    graphics.fill(left + dx, minOf(a, top) - half, left + dx + step, maxOf(a, top) + s - half, lineColor)
                    prevY = y
                    dx += step
                }
            }
        }

        // Live head of the line
        if (visibleW >= chart.width - 1) {
            val endY = yFor(samples.last()).roundToInt().coerceIn(chart.y, chart.bottom - 1)
            VenusDraw.pulseDot(graphics, chart.right - 2, endY, VenusTheme.ACCENT_2, Motion.phase(1600f), 2)
        }

        // Hover crosshair
        if (chart.contains(mouseX, mouseY)) {
            val t = ((mouseX - chart.x) / (chart.width - 1f)).coerceIn(0f, 1f)
            val index = (t * (samples.size - 1)).roundToInt()
            val v = samples[index]
            val sx = chart.x + ((chart.width - 1) * index / (samples.size - 1f)).roundToInt()
            val sy = yFor(v).roundToInt().coerceIn(chart.y, chart.bottom - 1)
            VenusDraw.vSeparator(graphics, sx, chart.y, chart.height, VenusDraw.withAlpha(VenusTheme.TEXT, 0.25f))
            VenusDraw.disc(graphics, sx, sy, 3, VenusTheme.WINDOW)
            VenusDraw.disc(graphics, sx, sy, 2, VenusTheme.ACCENT)
            val label = formatValue(primary, v)
            val lw = VenusDraw.chipWidth(font, label)
            val lx = (sx + 6).let { if (it + lw > chart.right) sx - 6 - lw else it }
            val ly = (sy - font.lineHeight - 8).coerceAtLeast(chart.y)
            VenusDraw.roundRect(graphics, Bounds(lx, ly, lw, font.lineHeight + 5), VenusTheme.RAISED, (font.lineHeight + 5) / 2)
            VenusDraw.chip(graphics, font, label, lx, ly, VenusTheme.ACCENT)
        }
    }

    private fun renderWaiting(
        graphics: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
    ) {
        // A gently breathing placeholder baseline while history accumulates.
        val pulse = Motion.pulse(2200f)
        val y = inner.centerY + 4
        VenusDraw.fadedSeparator(graphics, inner.x, y, inner.width, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.25f + 0.35f * pulse))
        VenusDraw.textCenteredX(graphics, font, "Collecting history...", inner.centerX, y - font.lineHeight - 6, VenusTheme.TEXT_MUTED)
    }

    /** Curve height at [t] (0..1 across the chart) through [ys], one sample step apart. */
    private fun yAt(
        ys: FloatArray,
        slopes: FloatArray,
        t: Float,
    ): Float {
        val pos = t * (ys.size - 1)
        val i = pos.toInt().coerceIn(0, ys.size - 2)
        return ChartMath.hermite(ys[i], ys[i + 1], slopes[i], slopes[i + 1], pos - i)
    }

    /** Gridline values inside [lo]..[hi] with their labels, on round numbers in the metric's display unit. */
    private fun axisTicks(
        metric: String?,
        lo: Double,
        hi: Double,
    ): List<Pair<Double, String>> {
        val unit =
            when (metric) {
                "ram_used", "ram_max" -> 1 / 1024.0
                "cpu_load" -> 100.0
                else -> 1.0
            }
        val (values, step) = ChartMath.ticks(lo * unit, hi * unit, minStep = if (metric in WHOLE_METRICS) 1.0 else 0.0)
        val decimals = maxOf(ChartMath.decimals(step), if (metric in ONE_DECIMAL_METRICS) 1 else 0)
        return values.map { display ->
            val number = String.format("%.${decimals}f", display)
            val label =
                when (metric) {
                    "ram_used", "ram_max" -> "$number GB"
                    "cpu_load" -> "$number%"
                    in ONE_DECIMAL_METRICS, in WHOLE_METRICS -> number
                    else -> formatValue(metric, display)
                }
            display / unit to label
        }
    }

    private companion object {
        val ONE_DECIMAL_METRICS = setOf("ram_used", "ram_max", "tps", "mspt")
        val WHOLE_METRICS = setOf("online_players", "max_players")
    }

    /** Fit the axis to the data (with breathing room) instead of anchoring at zero. */
    private fun range(
        metric: String?,
        samples: List<Double>,
        ceiling: Double?,
    ): Pair<Double, Double> {
        var min = samples.min()
        var max = samples.max()
        // Pull in the capacity/target line only when the data is already close to it.
        if (ceiling != null && ceiling >= max && ceiling - max <= (max - min).coerceAtLeast(max * 0.05) * 0.6) max = ceiling
        if (metric == "tps") min = min.coerceAtMost(max - 2.0)
        val pad = ((max - min) * 0.12).coerceAtLeast(maxOf(0.25, max * 0.01))
        min = (min - pad).coerceAtLeast(0.0)
        max += pad
        return min to max
    }
}

class OnlinePlayersModule(
    instance: UiModuleInstance,
    private val onOpenPlayer: ((String) -> Unit)? = null,
) : BaseUiModule(instance) {
    /** Row hit areas from the last frame, so clicks open the player drawn under the cursor. */
    private var rowTargets: List<Pair<Bounds, String>> = emptyList()

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val open = onOpenPlayer ?: return false
        val uuid = rowTargets.firstOrNull { it.first.contains(mouseX, mouseY) }?.second ?: return false
        open(uuid)
        return true
    }

    override fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val players = SessionState.latestPlayerList?.onlinePlayers.orEmpty()
        val inner =
            surface(graphics, font, mouseX, mouseY) { right, y ->
                val count = players.size.toString()
                val w = VenusDraw.chipWidth(font, count)
                VenusDraw.chip(
                    graphics,
                    font,
                    count,
                    right - w,
                    y - 3,
                    if (players.isEmpty()) VenusTheme.TEXT_MUTED else VenusTheme.SUCCESS,
                )
            }
        rowTargets = emptyList()
        if (players.isEmpty()) {
            VenusDraw.textCentered(graphics, font, "Nobody online yet", inner, VenusTheme.TEXT_MUTED, false)
            return
        }
        val maxSlots = SessionState.latestStats?.maxPlayers ?: SessionState.latestPlayerList?.maxPlayers
        val footerH = if (maxSlots != null && maxSlots > 0) font.lineHeight + 10 else 0
        val list = inner.shrink(bottom = footerH)
        val rowH = 18
        val rows = (list.height / rowH).coerceAtLeast(1).coerceAtMost(instance.settings.maxRows.coerceIn(1, 32))
        val targets = mutableListOf<Pair<Bounds, String>>()
        rowTargets = targets
        players.take(rows).forEachIndexed { index, player ->
            val row = Bounds(list.x - 4, list.y + index * rowH, list.width + 8, rowH - 2)
            targets.add(row to player.uuid)
            if (row.contains(mouseX, mouseY)) VenusDraw.roundRect(graphics, row, VenusTheme.HOVER)
            VenusPlayerHead(row.x + 4, row.centerY - 6, player.uuid, 12).render(graphics, instance.settings.showPlayerHeads)
            VenusDraw.textTruncated(
                graphics,
                font,
                player.displayName,
                row.x + 22,
                row.centerY - font.lineHeight / 2 + 1,
                row.width - 40,
                VenusTheme.TEXT,
            )
            if (player.operator) {
                VenusDraw.textRight(
                    graphics,
                    font,
                    "OP",
                    row.right - 16,
                    row.centerY - font.lineHeight / 2 + 1,
                    VenusTheme.TEXT_MUTED,
                )
            }
            VenusDraw.statusDot(graphics, row.right - 9, row.centerY - 2, VenusTheme.SUCCESS, 4)
        }
        val hidden = players.size - rows
        if (hidden > 0) {
            VenusDraw.text(graphics, font, "+$hidden more", list.x, list.y + rows * rowH + 2, VenusTheme.TEXT_MUTED)
        }
        if (maxSlots != null && maxSlots > 0) {
            val fy = inner.bottom - font.lineHeight + 1
            VenusDraw.fadedSeparator(graphics, inner.x, fy - 7, inner.width)
            VenusDraw.text(graphics, font, "Slots", inner.x, fy, VenusTheme.TEXT_DISABLED)
            val count = "${players.size} / $maxSlots"
            VenusDraw.textRight(graphics, font, count, inner.right, fy, VenusTheme.TEXT_MUTED)
            val barX = inner.x + font.width("Slots") + 8
            VenusDraw.gradientProgress(
                graphics,
                Bounds(barX, fy + font.lineHeight / 2 - 2, inner.right - font.width(count) - 8 - barX, 2),
                players.size.toFloat() / maxSlots,
            )
        }
    }
}

class ActiveTransfersModule(
    instance: UiModuleInstance,
) : BaseUiModule(instance) {
    /** Only shown while something is uploading or downloading; finished transfers don't count. */
    override val hidden: Boolean
        get() = SessionState.activeFileTransfers.none { it.status !in FINISHED_STATUSES }

    override fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val transfers = SessionState.activeFileTransfers
        val running = transfers.count { it.status == "running" }
        val rowH = font.lineHeight * 2 + 12
        val inner =
            surface(graphics, font, mouseX, mouseY) { right, y ->
                val bodyH = bounds.height - (instance.style.padding ?: CARD_PADDING) * 2 - font.lineHeight - 6
                val hidden = transfers.size - (bodyH / rowH).coerceIn(1, 8)
                if (running > 0 || hidden > 0) {
                    val label =
                        listOfNotNull(
                            running
                                .takeIf {
                                    it > 0
                                }?.let { "$it active" },
                            hidden.takeIf { it > 0 }?.let { "+$it" },
                        ).joinToString(" \u00B7 ")
                    val w = VenusDraw.chipWidth(font, label)
                    VenusDraw.chip(graphics, font, label, right - w, y - 3, VenusTheme.ACCENT)
                }
            }
        if (transfers.isEmpty()) {
            renderIdle(graphics, font, inner)
            return
        }
        val rows = (inner.height / rowH).coerceIn(1, 8)
        transfers.take(rows).forEachIndexed { index, transfer ->
            val y = inner.y + index * rowH
            val upload = transfer.direction.equals("upload", ignoreCase = true)
            val failed = transfer.status == "failed" || transfer.status == "cancelled"
            val tint =
                if (failed) {
                    VenusTheme.DANGER
                } else if (upload) {
                    VenusTheme.ACCENT
                } else {
                    VenusTheme.ACCENT_2
                }
            VenusDraw.disc(graphics, inner.x + 6, y + font.lineHeight / 2, 6, VenusDraw.withAlpha(tint, 0.16f))
            VenusDraw.textCenteredX(graphics, font, if (upload) "\u2191" else "\u2193", inner.x + 6, y, tint)
            val pct =
                if (transfer.totalBytes > 0) {
                    (transfer.transferredBytes * 100 / transfer.totalBytes).coerceIn(0, 100).toInt()
                } else {
                    null
                }
            val status = if (failed || transfer.status != "running") transfer.status else pct?.let { "$it%" } ?: ""
            VenusDraw.textRight(graphics, font, status, inner.right, y, if (failed) VenusTheme.DANGER else VenusTheme.TEXT)
            val textX = inner.x + 18
            VenusDraw.textTruncated(graphics, font, transfer.path, textX, y, inner.right - textX - font.width(status) - 8, VenusTheme.TEXT)
            val lineY = y + font.lineHeight + 3
            val done = "${bytes(transfer.transferredBytes)} of ${bytes(transfer.totalBytes)}"
            VenusDraw.text(graphics, font, done, textX, lineY, VenusTheme.TEXT_DISABLED)
            if (transfer.status == "running") {
                VenusDraw.textRight(graphics, font, "${bytes(transfer.bytesPerSecond)}/s", inner.right, lineY, VenusTheme.TEXT_MUTED)
            }
            val bar = Bounds(textX, lineY + font.lineHeight + 2, inner.right - textX, 2)
            if (failed) {
                VenusDraw.progressBar(graphics, bar, (pct ?: 0) / 100f, VenusTheme.DANGER)
            } else {
                VenusDraw.gradientProgress(graphics, bar, (pct ?: 0) / 100f)
            }
        }
    }

    /** Compact idle state: a quiet glyph and a hint, sized for a short card. */
    private fun renderIdle(
        graphics: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
    ) {
        val twoLines = inner.height >= font.lineHeight * 2 + 4
        val blockH = if (twoLines) font.lineHeight * 2 + 3 else font.lineHeight
        val y = inner.centerY - blockH / 2
        VenusDraw.disc(graphics, inner.x + 9, inner.centerY, 9, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.08f))
        VenusIcons.draw(graphics, "files", inner.x + 5, inner.centerY - VenusIcons.SIZE / 2, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.7f))
        VenusDraw.text(graphics, font, "No active transfers", inner.x + 26, y + 1, VenusTheme.TEXT_MUTED)
        if (twoLines) {
            VenusDraw.textTruncated(
                graphics,
                font,
                "Uploads and downloads show up here",
                inner.x + 26,
                y + font.lineHeight + 4,
                inner.width - 26,
                VenusTheme.TEXT_DISABLED,
            )
        }
    }
}

private val FINISHED_STATUSES = setOf("completed", "failed", "cancelled")

private fun bytes(value: Long): String =
    when {
        value >= 1_073_741_824 -> String.format("%.1f GiB", value / 1_073_741_824.0)
        value >= 1_048_576 -> String.format("%.1f MiB", value / 1_048_576.0)
        value >= 1024 -> String.format("%.0f KiB", value / 1024.0)
        else -> "$value B"
    }

class PageWorkflowModule(
    instance: UiModuleInstance,
    val page: VenusPageContract,
    private val childProvider: () -> List<AbstractWidget> = { emptyList() },
    private val keyHandler: ((Int, Int, Int) -> Boolean)? = null,
    private val charHandler: ((Int) -> Boolean)? = null,
    private val dragHandler: ((Double, Double) -> Boolean)? = null,
    private val hiddenWhen: () -> Boolean = { false },
) : BaseUiModule(instance) {
    override val hidden: Boolean get() = hiddenWhen()

    override fun onLayout(bounds: Bounds) {
        page.layout(bounds)
    }

    override fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        page.render(graphics, font, mouseX, mouseY, partialTick)
    }

    override fun onActivate() {
        page.onEnter()
        children().forEach { it.visible = true }
    }

    override fun onDeactivate() {
        page.onLeave()
        children().forEach { it.visible = false }
    }

    override fun children(): List<AbstractWidget> = childProvider()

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

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean = page.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)

    fun keyPressed(
        key: Int,
        scanCode: Int,
        modifiers: Int,
    ): Boolean = keyHandler?.invoke(key, scanCode, modifiers) == true

    /** A character was typed (a Unicode code point); true when the page took it. */
    fun charTyped(codepoint: Int): Boolean = charHandler?.invoke(codepoint) == true

    /** The pointer moved with a button held; true when the page is tracking a drag. */
    fun mouseDragged(
        mouseX: Double,
        mouseY: Double,
    ): Boolean = dragHandler?.invoke(mouseX, mouseY) == true
}

internal fun formatMetric(metric: String?): String {
    val stats = SessionState.latestStats ?: return "--"
    val value = statValue(stats, metric) ?: return "--"
    return formatValue(metric, value)
}

internal fun formatValue(
    metric: String?,
    value: Double,
): String =
    when (metric) {
        "tps", "mspt" -> String.format("%.1f", value)
        "cpu_load" -> String.format("%.0f%%", value * 100)
        "ram_used", "ram_max" -> String.format("%.1f GB", value / 1024.0)
        "online_players", "max_players" -> value.toLong().toString()
        "uptime" -> {
            val seconds = value.toLong()
            val days = seconds / 86_400
            val hours = (seconds % 86_400) / 3600
            val minutes = (seconds % 3600) / 60
            if (days > 0) "${days}d ${hours}h" else "${hours}h ${minutes}m"
        }
        else -> String.format("%.1f", value)
    }

internal fun metricLabel(metric: String?): String =
    when (metric) {
        "tps" -> "tps"
        "mspt" -> "mspt"
        "cpu_load" -> "cpu"
        "ram_used" -> "used"
        "ram_max" -> "max"
        "online_players" -> "online"
        "max_players" -> "max"
        "uptime" -> "up"
        else -> metric.orEmpty()
    }

/** True when [secondary] is the capacity [primary] is measured against (used of max). */
internal fun isPair(
    primary: String?,
    secondary: String?,
): Boolean =
    (primary == "ram_used" && secondary == "ram_max") ||
        (primary == "online_players" && secondary == "max_players")

/** 0..1 fill for metrics that read naturally as a share of a whole. */
private fun metricRatio(
    primary: String?,
    secondary: String?,
): Double? {
    val stats = SessionState.latestStats
    return when {
        primary == "ram_used" && secondary == "ram_max" -> stats?.let { ratio(it.ramUsed?.toDouble(), it.ramMax?.toDouble()) } ?: 0.0
        primary == "online_players" && secondary == "max_players" ->
            stats?.let { ratio(it.onlinePlayers?.toDouble(), it.maxPlayers?.toDouble()) } ?: 0.0
        primary == "tps" -> stats?.tps?.let { (it / 20.0).coerceIn(0.0, 1.0) } ?: 0.0
        else -> null
    }
}

private fun ratio(
    value: Double?,
    max: Double?,
): Double = if (value == null || max == null || max <= 0.0) 0.0 else (value / max).coerceIn(0.0, 1.0)

/** Semantic health color for metrics with well-known thresholds. */
private fun metricStatus(metric: String?): Int? {
    val stats = SessionState.latestStats ?: return null
    return when (metric) {
        "tps" ->
            stats.tps?.let {
                when {
                    it >= 19.0 -> VenusTheme.SUCCESS
                    it >= 15.0 -> VenusTheme.WARNING
                    else -> VenusTheme.DANGER
                }
            }
        "mspt" ->
            stats.mspt?.let {
                when {
                    it <= 40.0 -> VenusTheme.SUCCESS
                    it <= 50.0 -> VenusTheme.WARNING
                    else -> VenusTheme.DANGER
                }
            }
        "ram_used" ->
            ratio(stats.ramUsed?.toDouble(), stats.ramMax?.toDouble()).let {
                when {
                    it < 0.75 -> VenusTheme.SUCCESS
                    it < 0.9 -> VenusTheme.WARNING
                    else -> VenusTheme.DANGER
                }
            }
        else -> null
    }
}

internal fun statValue(
    stats: StatsPacket,
    metric: String?,
): Double? =
    when (metric) {
        "tps" -> stats.tps
        "mspt" -> stats.mspt
        "cpu_load" -> stats.cpuLoad
        "ram_used" -> stats.ramUsed?.toDouble()
        "ram_max" -> stats.ramMax?.toDouble()
        "online_players" -> stats.onlinePlayers?.toDouble()
        "max_players" -> stats.maxPlayers?.toDouble()
        "uptime" -> stats.uptime?.toDouble()
        else -> null
    }
