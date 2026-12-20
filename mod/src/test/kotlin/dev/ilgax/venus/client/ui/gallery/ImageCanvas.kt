package dev.ilgax.venus.client.ui.gallery

import dev.ilgax.venus.client.ui.component.ModalGlyph
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/**
 * Draws [NodeCanvas] calls into an image without Minecraft, for the gallery screenshot tests. Shapes and
 * colours come from the same theme tokens and colour functions as the real renderer; text is drawn as one
 * block per character, so the images don't depend on fonts installed on the machine.
 */
class ImageCanvas(
    image: BufferedImage,
) : NodeCanvas {
    private val g =
        image.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
            setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        }
    private val clips = ArrayDeque<Shape?>()

    override fun width(text: String): Int = text.length * ADVANCE

    override val lineHeight: Int = LINE

    private fun paint(argb: Int) = Color(argb, true)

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
        if (width <= 0 || height <= 0) return
        val arc = (radius * 2f).coerceAtMost(minOf(width, height).toFloat())
        if (fill ushr 24 != 0 || fillEnd ushr 24 != 0) {
            g.paint =
                if (fillEnd ==
                    fill
                ) {
                    paint(fill)
                } else {
                    GradientPaint(0f, y.toFloat(), paint(fill), 0f, (y + height).toFloat(), paint(fillEnd))
                }
            g.fill(RoundRectangle2D.Float(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(), arc, arc))
        }
        if (border ushr 24 != 0) {
            g.paint = paint(border)
            g.stroke = BasicStroke(borderWidth.toFloat())
            g.draw(RoundRectangle2D.Float(x + 0.5f, y + 0.5f, width - 1f, height - 1f, arc, arc))
        }
    }

    override fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    ) {
        g.paint = paint(color)
        text.forEachIndexed { i, ch ->
            if (maxWidth > 0 && (i + 1) * ADVANCE > maxWidth) return
            if (!ch.isWhitespace()) g.fillRect(x + i * ADVANCE, y + 1, ADVANCE - 1, GLYPH_H)
        }
    }

    override fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        clips.addLast(g.clip)
        g.clipRect(x, y, width, height)
    }

    override fun popClip() {
        g.clip = clips.removeLast()
    }

    override fun separator(
        x: Int,
        y: Int,
        width: Int,
    ) = box(x, y, width, 1, 0, VenusTheme.BORDER)

    override fun progress(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        progress: Float,
        color: Int,
    ) {
        box(x, y, width, height, height / 2, VenusTheme.RAISED)
        box(x, y, (width * progress.coerceIn(0f, 1f)).toInt(), height, height / 2, color)
    }

    override fun chip(
        label: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        val h = lineHeight + 5
        box(x, y, width(label) + 12, h, h / 2, VenusDraw.withAlpha(color, 0.16f), border = VenusDraw.withAlpha(color, 0.38f))
        text(label, x + 6, y + 3, color, 0)
    }

    override fun eyebrow(
        text: String,
        x: Int,
        y: Int,
        color: Int,
    ) = text(text.uppercase(), x, y, color, 0)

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
        val (fill, border, textColor) = VenusControls.buttonColors(styleOf(style), if (enabled) hover else 0f, enabled)
        box(x, y, width, height, VenusTheme.RADIUS, fill, border = border)
        val iconW = if (icon != null) NodeCanvas.ICON_SIZE + 5 else 0
        val start = x + (width - iconW - width(label)) / 2
        if (icon != null) icon(icon, start, y + (height - NodeCanvas.ICON_SIZE) / 2, textColor)
        text(label, start + iconW, y + (height - lineHeight) / 2 + 1, textColor, 0)
    }

    override fun busyButton(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        style: ButtonStyle,
    ) {
        button(x, y, width, height, "", 0f, style, true, null)
        val color =
            when (style) {
                ButtonStyle.Primary -> VenusTheme.ON_ACCENT
                ButtonStyle.Danger -> VenusTheme.DANGER
                else -> VenusTheme.TEXT
            }
        spinner(x + width / 2, y + height / 2, color)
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
        button(x, y, width, height, "", 0f, style, true, null)
        val tint = if (ok) VenusTheme.SUCCESS else VenusTheme.DANGER
        box(x, y, width, height, VenusTheme.RADIUS, VenusDraw.withAlpha(tint, 0.22f), border = VenusDraw.withAlpha(tint, 0.8f))
        g.paint = paint(tint)
        val cx = x + width / 2
        val cy = y + height / 2
        if (ok) {
            for (i in 0..2) g.fillRect(cx - 4 + i, cy - 1 + i, 2, 2)
            for (i in 0..4) g.fillRect(cx - 1 + i, cy + 1 - i, 2, 2)
        } else {
            for (i in 0..5) {
                g.fillRect(cx - 3 + i, cy - 3 + i, 2, 2)
                g.fillRect(cx + 2 - i, cy - 3 + i, 2, 2)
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
        val on = progress.coerceIn(0f, 1f)
        val (track, border, knob) = VenusControls.switchColors(on, hover, enabled)
        box(x, y, width, height, height / 2, track, border = border)
        val size = height - 4
        box(x + 2 + ((width - height) * on).toInt(), y + 2, size, size, size / 2, knob)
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
        when {
            selected -> box(x, y, width, height, VenusTheme.RADIUS, VenusTheme.ACTIVE)
            hovered -> box(x, y, width, height, VenusTheme.RADIUS, VenusTheme.HOVER)
        }
        val hues = VenusTheme.AVATAR_HUES
        val head = 16
        box(x + 4, y + (height - head) / 2, head, head, 4, hues[Math.floorMod(uuid.hashCode(), hues.size)])
        text(name, x + 26, y + (height - lineHeight) / 2 + 1, if (online) VenusTheme.TEXT else VenusTheme.TEXT_MUTED, width - 60)
        if (operator) chip("OP", x + width - 60, y + (height - lineHeight - 5) / 2, VenusTheme.ACCENT)
        box(x + width - 12, y + height / 2 - 3, 6, 6, 3, if (online) VenusTheme.SUCCESS else VenusTheme.TEXT_DISABLED)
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
        val cy = y + height / 2
        icon(icon, x + (width - NodeCanvas.ICON_SIZE) / 2, cy - 22, VenusTheme.TEXT_DISABLED)
        text(message, x + (width - width(message)) / 2, cy - 6, VenusTheme.TEXT_MUTED, 0)
        subtext?.let { text(it, x + (width - width(it)) / 2, cy + 6, VenusTheme.TEXT_DISABLED, 0) }
    }

    override fun icon(
        name: String,
        x: Int,
        y: Int,
        color: Int,
    ) = box(x, y, NodeCanvas.ICON_SIZE, NodeCanvas.ICON_SIZE, 2, 0, border = color)

    override fun pulseDot(
        x: Int,
        y: Int,
        color: Int,
        live: Boolean,
    ) = box(x, y, 6, 6, 3, color)

    override fun spinner(
        cx: Int,
        cy: Int,
        color: Int,
    ) {
        for (i in 0 until SPINNER_DOTS) {
            val angle = i * 2.0 * Math.PI / SPINNER_DOTS - Math.PI / 2
            val dx = Math.round(Math.cos(angle) * 4).toInt()
            val dy = Math.round(Math.sin(angle) * 4).toInt()
            val alpha = (1f - i.toFloat() / SPINNER_DOTS).coerceIn(0.2f, 1f)
            box(cx + dx - 1, cy + dy - 1, 2, 2, 0, VenusDraw.withAlpha(color, alpha))
        }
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
        val accent =
            when (kind) {
                ModalKind.INFO, ModalKind.CONFIRM -> VenusTheme.ACCENT
                ModalKind.WARN -> VenusTheme.WARNING
                ModalKind.DANGER, ModalKind.IRREVERSIBLE -> VenusTheme.DANGER
            }
        box(x, y, width, height, VenusTheme.RADIUS + 3, VenusTheme.OVERLAY, border = VenusTheme.BORDER_BRIGHT)
        val pad = 12
        val cx = x + pad + 8
        val cy = y + pad + 8
        val glyph = ModalGlyph.of(kind)
        if (!glyph.filled) box(cx - 7, cy - 7, 14, 14, 7, VenusDraw.withAlpha(accent, 0.28f))
        for (p in glyph.pixels) {
            g.paint = paint(if (p.cutout) VenusTheme.ON_ACCENT else accent)
            g.fillRect(cx + p.x, cy + p.y, p.w, p.h)
        }
        text(title, cx + 18, y + pad + 4, VenusTheme.TEXT, width - pad * 2 - 26)
        text(message, x + pad, y + pad + 26, VenusTheme.TEXT_MUTED, width - pad * 2)
        val bh = 20
        val by = y + height - pad - bh
        val cw = width(confirm) + 24
        val cancelW = width(cancel) + 24
        box(x + width - pad - cw, by, cw, bh, bh / 2, accent)
        text(confirm, x + width - pad - cw + 12, by + 6, VenusTheme.ON_ACCENT, 0)
        box(x + width - pad - cw - 6 - cancelW, by, cancelW, bh, bh / 2, VenusTheme.RAISED, border = VenusTheme.BORDER_BRIGHT)
        text(cancel, x + width - pad - cw - 6 - cancelW + 12, by + 6, VenusTheme.TEXT_MUTED, 0)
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
        val color = kind.color
        box(x, y, width, height, VenusTheme.RADIUS, VenusTheme.OVERLAY, border = VenusDraw.withAlpha(color, 0.35f))
        box(x + 6, y + 7, 2, height - 14, 1, color)
        if (title != null) {
            text(title, x + 16, y + 9, VenusTheme.TEXT, width - 26)
            text(message, x + 16, y + 11 + lineHeight, VenusTheme.TEXT_MUTED, width - 26)
        } else {
            text(message, x + 16, y + (height - lineHeight) / 2 + 1, VenusTheme.TEXT, width - 26)
        }
    }

    fun dispose() = g.dispose()

    private fun styleOf(style: ButtonStyle): VenusControls.Style =
        when (style) {
            ButtonStyle.Primary -> VenusControls.Style.PRIMARY
            ButtonStyle.Secondary -> VenusControls.Style.SECONDARY
            ButtonStyle.Ghost -> VenusControls.Style.GHOST
            ButtonStyle.Outline -> VenusControls.Style.OUTLINE
            ButtonStyle.Danger -> VenusControls.Style.DANGER
        }

    private companion object {
        const val ADVANCE = 6
        const val LINE = 9
        const val GLYPH_H = 6
        const val SPINNER_DOTS = 8
    }
}
