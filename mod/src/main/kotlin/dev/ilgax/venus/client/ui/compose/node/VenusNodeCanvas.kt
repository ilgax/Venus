package dev.ilgax.venus.client.ui.compose.node

import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.component.VenusConsoleLine
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.component.VenusPlayerHead
import dev.ilgax.venus.client.ui.component.VenusPlayerRow
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.render.image.ImageDecoding
import dev.ilgax.venus.client.ui.render.image.RemoteImages
import dev.ilgax.venus.client.ui.widget.ScrollbarMath
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The real [NodeCanvas]: forwards to `VenusDraw` (rounded shapes, GPU path included),
 * [ScissorStack] and a Minecraft [Font]. One instance serves a page for its whole life; call
 * [begin] at the start of each render so it knows the frame's graphics and font. Measuring works
 * before the first [begin] by asking [UiRuntime] for the UI font.
 *
 * The scrollbar is drawn but not draggable; the wheel scrolls.
 */
class VenusNodeCanvas(
    private val defaultFont: () -> Font = { UiRuntime.font() },
) : NodeCanvas {
    private var graphics: GuiGraphicsExtractor? = null
    private var font: Font? = null

    /** Binds this frame's [graphics] and [font]; later measuring uses the same font as drawing. */
    fun begin(
        graphics: GuiGraphicsExtractor,
        font: Font,
    ) {
        this.graphics = graphics
        this.font = font
    }

    /** The graphics of the frame being drawn, or null before the first [begin]; for widgets that draw themselves. */
    val currentGraphics: GuiGraphicsExtractor? get() = graphics

    private fun currentFont(): Font = font ?: defaultFont()

    override fun width(text: String): Int = currentFont().width(text)

    override val lineHeight: Int get() = currentFont().lineHeight

    override fun box(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fill: Int,
        fillEnd: Int,
        border: Int,
        borderWidth: Int,
        glass: Float,
    ) {
        val g = graphics ?: return
        VenusDraw.box(
            g,
            x.toFloat(),
            y.toFloat(),
            width.toFloat(),
            height.toFloat(),
            radius.toFloat(),
            fill,
            fillEnd,
            border,
            borderWidth.toFloat(),
            glass = glass,
        )
    }

    override fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.textTruncated(g, currentFont(), text, x, y, maxWidth, color)
    }

    override fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        graphics?.let { ScissorStack.push(it, x, y, width, height) }
    }

    override fun popClip() {
        graphics?.let { ScissorStack.pop(it) }
    }

    override fun shadow(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        spread: Int,
        strength: Float,
        color: Int,
        radius: Int,
        offsetY: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.shadow(g, Bounds(x, y, width, height), spread, strength, color, radius, offsetY)
    }

    override fun glassCard(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        fill: Int,
        border: Int,
        radius: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.glassCard(g, Bounds(x, y, width, height), fill, border, radius)
    }

    override fun separator(
        x: Int,
        y: Int,
        width: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.fadedSeparator(g, x, y, width)
    }

    override fun progress(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        progress: Float,
        color: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.progressBar(g, Bounds(x, y, width, height), progress, color)
    }

    override fun chip(
        label: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.chip(g, currentFont(), label, x, y, color)
    }

    override fun eyebrow(
        text: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.eyebrow(g, currentFont(), text, x, y, color)
    }

    override fun scaledText(
        text: String,
        x: Int,
        y: Int,
        scale: Float,
        color: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.scaledText(g, currentFont(), text, x, y, scale, color)
    }

    override fun button(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        label: String,
        hover: Float,
        style: ButtonStyle,
        enabled: Boolean,
        icon: String?,
    ) {
        val g = graphics ?: return
        val mapped =
            when (style) {
                ButtonStyle.Primary -> VenusControls.Style.PRIMARY
                ButtonStyle.Secondary -> VenusControls.Style.SECONDARY
                ButtonStyle.Ghost -> VenusControls.Style.GHOST
                ButtonStyle.Danger -> VenusControls.Style.DANGER
            }
        VenusControls.button(g, currentFont(), Bounds(x, y, width, height), label, hover, mapped, enabled, icon)
    }

    override fun playerHead(
        x: Int,
        y: Int,
        size: Int,
        uuid: String,
        showHeads: Boolean,
    ) {
        val g = graphics ?: return
        VenusPlayerHead(x, y, uuid, size).render(g, showHeads)
    }

    override fun playerRow(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        name: String,
        uuid: String,
        online: Boolean,
        operator: Boolean,
        hovered: Boolean,
        showHeads: Boolean,
    ) {
        val g = graphics ?: return
        VenusPlayerRow(Bounds(x, y, width, height), name, uuid, online, operator).render(g, currentFont(), hovered, false, showHeads)
    }

    override fun emptyState(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        val g = graphics ?: return
        VenusEmptyState(Bounds(x, y, width, height))
            .apply {
                this.icon = icon
                this.message = message
                this.subtext = subtext
            }.render(g, currentFont())
    }

    override fun logo(
        cx: Int,
        cy: Int,
        radius: Int,
    ) {
        val g = graphics ?: return
        VenusIcons.logo(g, cx, cy, radius)
    }

    override fun icon(
        name: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        val g = graphics ?: return
        VenusIcons.draw(g, name, x, y, color)
    }

    override fun consoleLine(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        line: ConsoleLineParser.Parsed,
        selected: Boolean,
        hovered: Boolean,
    ) {
        val g = graphics ?: return
        val bounds = Bounds(x, y, width, height)
        if (hovered && !selected) VenusDraw.rect(g, bounds, VenusDraw.withAlpha(VenusTheme.HOVER, 0.6f))
        // The console font, not the page font: Monaspace with its texture healing.
        VenusConsoleLine(
            bounds,
            line.timestamp,
            line.level,
            line.text,
            line.logger,
            line.message,
        ).render(g, UiRuntime.consoleFont(), selected)
    }

    override val codeAdvance: Float
        get() = UiRuntime.consoleFont().width(CODE_PROBE).toFloat() / CODE_PROBE.length

    override val codeLineHeight: Int get() = UiRuntime.consoleFont().lineHeight

    override fun codeText(
        text: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.text(g, UiRuntime.consoleFont(), text, x, y, color, false)
    }

    override fun pulseDot(
        x: Int,
        y: Int,
        color: Int,
        live: Boolean,
    ) {
        val g = graphics ?: return
        VenusDraw.pulseDot(g, x, y, color, if (live) Motion.phase(PULSE_MS) else 0f, 2)
    }

    override fun remoteImage(
        url: String?,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fit: ImageFit,
    ): Boolean {
        val g = graphics ?: return false
        val mapped = if (fit == ImageFit.Contain) ImageDecoding.Fit.CONTAIN else ImageDecoding.Fit.COVER
        return RemoteImages.draw(g, url, x, y, width, height, radius, mapped)
    }

    override fun tooltip(
        lines: List<String>,
        x: Int,
        y: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.tooltip(g, currentFont(), lines, x, y)
    }

    override fun scrollbar(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        scroll: Int,
        contentHeight: Int,
    ) {
        val g = graphics ?: return
        val bounds = Bounds(x, y, width, height)
        val metrics = ScrollbarMath.metrics(bounds, contentHeight, height) ?: return
        val maxScroll = (contentHeight - height).coerceAtLeast(0)
        val thumbY = ScrollbarMath.thumbY(scroll, maxScroll, metrics)
        val w = VenusDimensions.SCROLLBAR_WIDTH
        VenusDraw.roundRect(g, metrics.x, metrics.trackY, w, metrics.trackHeight, VenusDraw.withAlpha(VenusTheme.RAISED, 0.4f), w / 2)
        VenusDraw.roundRect(g, metrics.x, thumbY, w, metrics.thumbHeight, VenusTheme.TEXT_DISABLED, w / 2)
    }
}

/** Text measured to find the console font's advance per character, which is averaged to stay exact for fractional advances. */
private const val CODE_PROBE = "MMMMMMMMMMMMMMMM"

/** Length of one pulse of a live status dot's halo. */
private const val PULSE_MS = 1600f
