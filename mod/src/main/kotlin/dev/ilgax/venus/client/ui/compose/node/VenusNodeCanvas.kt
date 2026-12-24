package dev.ilgax.venus.client.ui.compose.node

import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.component.VenusConsoleLine
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.component.VenusModal
import dev.ilgax.venus.client.ui.component.VenusPlayerHead
import dev.ilgax.venus.client.ui.component.VenusPlayerRow
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusModalRequest
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.SkinHeads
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
        VenusControls.button(g, currentFont(), Bounds(x, y, width, height), label, hover, mapped(style), enabled, icon)
    }

    override fun busyButton(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        style: ButtonStyle,
    ) {
        val g = graphics ?: return
        VenusControls.button(g, currentFont(), Bounds(x, y, width, height), "", 0f, mapped(style), true, null)
        val color =
            when (style) {
                // The spinner takes the label's colour, which stays readable on the button.
                ButtonStyle.Primary -> VenusTheme.ON_ACCENT
                ButtonStyle.Danger -> VenusTheme.DANGER
                else -> VenusTheme.TEXT
            }
        spinner(x + width / 2, y + height / 2, color)
    }

    override fun spinner(
        cx: Int,
        cy: Int,
        color: Int,
    ) {
        val g = graphics ?: return
        // Eight dots round a small circle; the bright one travels and the rest fade behind it.
        val head = Motion.phase(SPIN_MS) * SPINNER_DOTS
        for (i in 0 until SPINNER_DOTS) {
            val angle = i * 2.0 * Math.PI / SPINNER_DOTS - Math.PI / 2
            val dx = Math.round(Math.cos(angle) * SPINNER_RADIUS).toInt()
            val dy = Math.round(Math.sin(angle) * SPINNER_RADIUS).toInt()
            val behind = ((head - i) % SPINNER_DOTS + SPINNER_DOTS) % SPINNER_DOTS
            val alpha = (1f - behind / SPINNER_DOTS).coerceIn(0.2f, 1f)
            VenusDraw.rect(g, cx + dx - 1, cy + dy - 1, 2, 2, VenusDraw.withAlpha(color, alpha))
        }
    }

    override fun resultButton(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        label: String,
        ok: Boolean,
        progress: Float,
        style: ButtonStyle,
    ) {
        val g = graphics ?: return
        val tint = if (ok) VenusTheme.SUCCESS else VenusTheme.DANGER
        // The mark holds, then fades as the label comes back for the last part of the flash.
        val back = ((progress - RESULT_HOLD) / (1f - RESULT_HOLD)).coerceIn(0f, 1f)
        val b = Bounds(x, y, width, height)
        VenusControls.button(g, currentFont(), b, "", 0f, mapped(style), true, null)
        box(
            x,
            y,
            width,
            height,
            VenusTheme.RADIUS,
            VenusDraw.withAlpha(tint, 0.22f * (1f - back)),
            border =
                VenusDraw.withAlpha(
                    tint,
                    0.8f * (1f - back),
                ),
        )
        if (back > 0f) {
            val font = currentFont()
            val labelColor = VenusDraw.withAlpha(if (style == ButtonStyle.Primary) VenusTheme.ON_ACCENT else VenusTheme.TEXT, back)
            val shown = minOf(font.width(label), width - 4)
            text(label, x + (width - shown) / 2, y + (height - font.lineHeight) / 2 + 1, labelColor, width - 4)
        }
        val markColor = VenusDraw.withAlpha(tint, 1f - back)
        val cx = x + width / 2
        val cy = y + height / 2
        if (ok) {
            // A tick: a short stroke down to the right, then a long one up.
            for (i in 0..2) VenusDraw.rect(g, cx - 4 + i, cy - 1 + i, 2, 2, markColor)
            for (i in 0..4) VenusDraw.rect(g, cx - 1 + i, cy + 1 - i, 2, 2, markColor)
        } else {
            for (i in -3..3) {
                VenusDraw.rect(g, cx + i - 1, cy + i - 1, 2, 2, markColor)
                VenusDraw.rect(g, cx + i - 1, cy - i - 1, 2, 2, markColor)
            }
        }
    }

    override fun switch(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        progress: Float,
        hover: Float,
        enabled: Boolean,
    ) {
        val g = graphics ?: return
        VenusControls.switch(g, Bounds(x, y, width, height), progress, hover, enabled)
    }

    override fun dialog(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        kind: ModalKind,
        title: String,
        message: String,
        confirm: String,
        cancel: String,
    ) {
        val g = graphics ?: return
        val modal = VenusModal(Bounds(x, y, width, height), VenusModalRequest(kind, title, message, confirm, cancel))
        modal.tick(SETTLED_MS)
        modal.render(g, currentFont())
    }

    override fun toast(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        kind: ToastKind,
        title: String?,
        message: String,
    ) {
        val g = graphics ?: return
        val font = currentFont()
        val bounds = Bounds(x, y, width, height)
        val color = kind.color
        VenusDraw.shadow(g, bounds, spread = 10, strength = 0.55f)
        VenusDraw.card(g, bounds, VenusTheme.OVERLAY, VenusDraw.withAlpha(color, 0.35f))
        VenusDraw.roundRect(g, Bounds(x + 6, y + 7, 2, height - 14), color, 1)
        val maxW = width - 26
        if (title != null) {
            VenusDraw.textTruncated(g, font, title, x + 16, y + 9, maxW, VenusTheme.TEXT)
            VenusDraw.textTruncated(g, font, message, x + 16, y + 11 + font.lineHeight, maxW, VenusTheme.TEXT_MUTED)
        } else {
            VenusDraw.textTruncated(g, font, message, x + 16, bounds.centerY - font.lineHeight / 2 + 1, maxW, VenusTheme.TEXT)
        }
    }

    private fun mapped(style: ButtonStyle): VenusControls.Style =
        when (style) {
            ButtonStyle.Primary -> VenusControls.Style.PRIMARY
            ButtonStyle.Secondary -> VenusControls.Style.SECONDARY
            ButtonStyle.Ghost -> VenusControls.Style.GHOST
            ButtonStyle.Outline -> VenusControls.Style.OUTLINE
            ButtonStyle.Danger -> VenusControls.Style.DANGER
        }

    override fun playerHead(
        x: Int,
        y: Int,
        size: Int,
        uuid: String,
        showHeads: Boolean,
    ) {
        val g = graphics ?: return
        if (showHeads && SkinHeads.draw(g, uuid, x, y, size)) return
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
        selected: Boolean,
    ) {
        val g = graphics ?: return
        VenusPlayerRow(Bounds(x, y, width, height), name, uuid, online, operator).render(g, currentFont(), hovered, selected, showHeads)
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
        // VenusDraw.tooltip draws upwards from its y, so give it the box's bottom edge.
        VenusDraw.tooltip(g, currentFont(), lines, x, y + lines.size * currentFont().lineHeight + VenusSpacing.SM * 2)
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

/** One turn of a busy button's spinner. */
private const val SPIN_MS = 900f

/** Long enough for a dialog's opening animation to have finished. */
private const val SETTLED_MS = 10_000f

/** Dots round a busy button's spinner, and how far they sit from its centre. */
private const val SPINNER_DOTS = 8
private const val SPINNER_RADIUS = 4.0

/** The part of a result flash the ✓ or ✗ holds before the label fades back in. */
private const val RESULT_HOLD = 0.7f
