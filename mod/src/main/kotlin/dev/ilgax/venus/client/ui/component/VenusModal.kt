package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusModalRequest
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.TextRenderUtil
import dev.ilgax.venus.client.ui.render.VenusDraw
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Modal dialog. Only one modal receives input at a time — the screen routes
 * input to the top of its modal stack. Escape closes when allowed. Outside
 * click behavior is controlled by [VenusModalRequest.dismissOnOutsideClick].
 *
 * The dialog is a rounded glass card with a semantic glyph, a soft accent
 * wash behind the header, and pill buttons. Dangerous actions (kind == DANGER)
 * use the coral palette so the color reinforces the risk.
 */
class VenusModal(
    val bounds: Bounds,
    val request: VenusModalRequest,
) {
    private val anim = Animation(VenusDimensions.ANIM_MODAL_MS)

    init {
        anim.target = 1f
    }

    val accentColor: Int
        get() =
            when (request.kind) {
                ModalKind.INFO -> VenusTheme.ACCENT
                ModalKind.WARN -> VenusTheme.WARNING
                ModalKind.DANGER -> VenusTheme.DANGER
                ModalKind.CONFIRM -> VenusTheme.ACCENT
            }

    fun tick(deltaMs: Float) {
        anim.tick(deltaMs)
    }

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int = -1,
        mouseY: Int = -1,
    ) {
        val radius = VenusTheme.RADIUS + 3
        VenusDraw.shadow(g, bounds, spread = 18, strength = 0.7f, radius = radius, offsetY = 6)
        VenusDraw.roundRect(g, bounds, VenusTheme.WINDOW, radius)
        if (VenusEffects.glow) {
            // Header wash follows the rounded corners instead of stopping in a hard-edged band.
            VenusDraw.roundGradient(
                g,
                Bounds(bounds.x + 1, bounds.y + 1, bounds.width - 2, 40),
                VenusDraw.withAlpha(accentColor, 0.07f),
                VenusDraw.withAlpha(accentColor, 0f),
                radius - 1,
            )
        }
        VenusDraw.roundOutline(g, bounds, VenusDraw.blendColor(VenusTheme.BORDER, accentColor, 0.35f), radius)
        if (VenusEffects.glow) {
            VenusDraw.hGradient3(
                g,
                Bounds(bounds.x + radius + 4, bounds.y, bounds.width - radius * 2 - 8, 1),
                VenusDraw.withAlpha(accentColor, 0f),
                accentColor,
                VenusDraw.withAlpha(accentColor, 0f),
            )
        }

        val pad = VenusDimensions.MODAL_PADDING
        // Semantic glyph: tinted disc with a mark.
        val iconCx = bounds.x + pad + 8
        val iconCy = bounds.y + pad + 8
        if (VenusEffects.glow) VenusDraw.disc(g, iconCx, iconCy, 10, VenusDraw.withAlpha(accentColor, 0.16f))
        VenusDraw.disc(g, iconCx, iconCy, 7, VenusDraw.withAlpha(accentColor, 0.28f))
        val mark = if (request.kind == ModalKind.INFO || request.kind == ModalKind.CONFIRM) "?" else "!"
        VenusDraw.textCenteredX(g, font, mark, iconCx + 1, iconCy - font.lineHeight / 2 + 1, accentColor)

        val titleX = iconCx + 18
        VenusDraw.textTruncated(g, font, request.title, titleX, bounds.y + pad + 4, bounds.right - pad - titleX, VenusTheme.TEXT)

        val msgY = bounds.y + pad + 26
        val btnH = VenusDimensions.BUTTON_HEIGHT
        val msgBounds = Bounds(bounds.x + pad, msgY, bounds.width - pad * 2, bounds.bottom - pad - btnH - 8 - msgY)
        renderWrapped(g, font, request.message, msgBounds)

        val confirm = confirmBounds(font)
        val cancel = cancelBounds(font)
        val confirmHover = confirm.contains(mouseX, mouseY)
        val cancelHover = cancel.contains(mouseX, mouseY)

        val confirmFill = if (request.kind == ModalKind.DANGER) VenusTheme.DANGER else VenusTheme.ACCENT
        VenusDraw.roundRect(
            g,
            confirm,
            if (confirmHover) VenusDraw.blendColor(confirmFill, 0xFFFFFFFF.toInt(), 0.15f) else confirmFill,
            confirm.height / 2,
        )
        VenusDraw.textCentered(g, font, request.confirmLabel, confirm, VenusTheme.WINDOW, false)

        VenusDraw.roundRect(g, cancel, if (cancelHover) VenusTheme.HOVER else VenusTheme.RAISED, cancel.height / 2)
        VenusDraw.roundOutline(g, cancel, VenusTheme.BORDER_BRIGHT, cancel.height / 2)
        VenusDraw.textCentered(g, font, request.cancelLabel, cancel, if (cancelHover) VenusTheme.TEXT else VenusTheme.TEXT_MUTED, false)
    }

    fun confirmBounds(font: Font): Bounds {
        val pad = VenusDimensions.MODAL_PADDING
        val btnY = bounds.bottom - pad - VenusDimensions.BUTTON_HEIGHT
        val confirmW = font.width(request.confirmLabel) + BUTTON_PADDING
        return Bounds(bounds.right - pad - confirmW, btnY, confirmW, VenusDimensions.BUTTON_HEIGHT)
    }

    fun cancelBounds(font: Font): Bounds {
        val pad = VenusDimensions.MODAL_PADDING
        val btnY = bounds.bottom - pad - VenusDimensions.BUTTON_HEIGHT
        val confirmW = font.width(request.confirmLabel) + BUTTON_PADDING
        val cancelW = font.width(request.cancelLabel) + BUTTON_PADDING
        return Bounds(bounds.right - pad - confirmW - BUTTON_GAP - cancelW, btnY, cancelW, VenusDimensions.BUTTON_HEIGHT)
    }

    private fun renderWrapped(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        bounds: Bounds,
    ) {
        val lines = TextRenderUtil.split(font, text, bounds.width)
        val lineH = font.lineHeight + 2
        lines.forEachIndexed { i, line ->
            if ((i + 1) * lineH > bounds.height + 2) return
            VenusDraw.text(g, font, line, bounds.x, bounds.y + i * lineH, VenusTheme.TEXT_MUTED, false)
        }
    }

    private companion object {
        const val BUTTON_PADDING = 28
        const val BUTTON_GAP = 6
    }
}
