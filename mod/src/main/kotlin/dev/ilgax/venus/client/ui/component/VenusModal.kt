package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusModalRequest
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.TextRenderUtil
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.shell.ConfirmText
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Modal dialog. Only one modal receives input at a time — the screen routes
 * input to the top of its modal stack. Escape closes when allowed. Outside
 * click behavior is controlled by [VenusModalRequest.dismissOnOutsideClick].
 *
 * The dialog is a rounded glass card with a semantic glyph, a soft accent
 * wash behind the header, and pill buttons. Dangerous actions use the coral
 * palette so the color reinforces the risk. Cancel holds the keyboard focus
 * when the dialog opens, so Enter is always the safe choice; Tab moves it.
 * A request with [VenusModalRequest.requiredText] keeps its confirm button
 * off until that text is typed, and [VenusModalRequest.fingerprints] are
 * drawn in colour-coded groups to compare at a glance.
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
                ModalKind.DANGER, ModalKind.IRREVERSIBLE -> VenusTheme.DANGER
                ModalKind.CONFIRM -> VenusTheme.ACCENT
            }

    private val dangerous: Boolean get() = request.kind == ModalKind.DANGER || request.kind == ModalKind.IRREVERSIBLE

    fun tick(deltaMs: Float) {
        anim.tick(deltaMs)
    }

    /** Whether the confirm button works: always, or once the required text has been [typed]. */
    fun confirmEnabled(typed: String): Boolean = request.requiredText?.let { ConfirmText.matches(typed, it) } ?: true

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int = -1,
        mouseY: Int = -1,
        typed: String = "",
        focus: Int = FOCUS_CANCEL,
    ) {
        val radius = VenusTheme.RADIUS + 3
        VenusDraw.shadow(g, bounds, spread = 18, strength = 0.7f, radius = radius, offsetY = 6)
        VenusDraw.roundRect(g, bounds, VenusTheme.OVERLAY, radius)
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
        // The kind's glyph: its shape says how serious the dialog is (see ModalGlyph).
        val iconCx = bounds.x + pad + 8
        val iconCy = bounds.y + pad + 8
        val glyph = ModalGlyph.of(request.kind)
        if (VenusEffects.glow) VenusDraw.disc(g, iconCx, iconCy, 10, VenusDraw.withAlpha(accentColor, 0.16f))
        if (!glyph.filled) VenusDraw.disc(g, iconCx, iconCy, 7, VenusDraw.withAlpha(accentColor, 0.28f))
        ModalGlyph.draw(g, glyph, iconCx, iconCy, accentColor, VenusTheme.ON_ACCENT)

        val titleX = iconCx + 18
        VenusDraw.textTruncated(g, font, request.title, titleX, bounds.y + pad + 4, bounds.right - pad - titleX, VenusTheme.TEXT)

        val msgY = bounds.y + pad + 26
        val btnH = VenusDimensions.BUTTON_HEIGHT
        val extras = extrasHeight(font, request)
        val msgBounds = Bounds(bounds.x + pad, msgY, bounds.width - pad * 2, bounds.bottom - pad - btnH - 8 - extras - msgY)
        renderWrapped(g, font, request.message, msgBounds)

        var y = msgBounds.bottom + Space.XS
        for ((label, print) in request.fingerprints) {
            VenusDraw.text(g, font, label, bounds.x + pad, y, VenusTheme.TEXT_MUTED, false)
            y += font.lineHeight + Space.XS
            fingerprintLines(print).forEach { line ->
                var x = bounds.x + pad
                line.forEach { group ->
                    VenusDraw.text(g, font, group, x, y, groupColor(group), false)
                    x += font.width(group) + GROUP_GAP
                }
                y += font.lineHeight + 2
            }
            y += Space.XS
        }
        val required = request.requiredText
        if (required != null) {
            val field = Bounds(bounds.x + pad, y, bounds.width - pad * 2, FIELD_HEIGHT)
            val matched = confirmEnabled(typed)
            val border = if (matched) VenusTheme.SUCCESS else VenusDraw.blendColor(VenusTheme.BORDER_BRIGHT, accentColor, 0.5f)
            VenusDraw.card(g, field, VenusTheme.SURFACE, border)
            val textY = field.centerY - font.lineHeight / 2 + 1
            if (typed.isEmpty()) {
                VenusDraw.textTruncated(
                    g,
                    font,
                    "Type \"$required\" to confirm",
                    field.x + 6,
                    textY,
                    field.width - 12,
                    VenusTheme.TEXT_MUTED,
                )
            } else {
                VenusDraw.textTruncated(g, font, typed, field.x + 6, textY, field.width - 12, VenusTheme.TEXT)
            }
            val caretX = field.x + 6 + font.width(typed).coerceAtMost(field.width - 14)
            if ((System.currentTimeMillis() / CARET_BLINK_MS) % 2 ==
                0L
            ) {
                VenusDraw.rect(g, caretX, textY - 1, 1, font.lineHeight, VenusTheme.TEXT)
            }
        }

        val confirm = confirmBounds(font)
        val cancel = cancelBounds(font)
        val enabled = confirmEnabled(typed)
        val confirmHover = enabled && confirm.contains(mouseX, mouseY)
        val cancelHover = cancel.contains(mouseX, mouseY)

        val base = if (dangerous) VenusTheme.DANGER else VenusTheme.ACCENT
        val confirmFill =
            when {
                !enabled -> VenusDraw.blendColor(base, VenusTheme.OVERLAY, 0.6f)
                confirmHover -> VenusDraw.blendColor(base, VenusTheme.LIGHT, 0.15f)
                else -> base
            }
        VenusDraw.roundRect(g, confirm, confirmFill, confirm.height / 2)
        VenusDraw.textCentered(g, font, request.confirmLabel, confirm, VenusTheme.ON_ACCENT, false)

        VenusDraw.card(g, cancel, if (cancelHover) VenusTheme.HOVER else VenusTheme.RAISED, VenusTheme.BORDER_BRIGHT, cancel.height / 2)
        VenusDraw.textCentered(g, font, request.cancelLabel, cancel, if (cancelHover) VenusTheme.TEXT else VenusTheme.TEXT_MUTED, false)

        // The focused button wears the accent ring, so Enter's target is always visible.
        val focused = if (focus == FOCUS_CONFIRM) confirm else cancel
        VenusDraw.roundOutline(
            g,
            Bounds(focused.x - 2, focused.y - 2, focused.width + 4, focused.height + 4),
            VenusTheme.ACCENT,
            focused.height / 2 + 2,
        )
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

    companion object {
        const val FOCUS_CANCEL = 0
        const val FOCUS_CONFIRM = 1
        private const val BUTTON_PADDING = 28
        private const val BUTTON_GAP = Space.SM
        private const val GROUP_GAP = 5
        private const val GROUPS_PER_LINE = 6
        private val FIELD_HEIGHT: Int get() = 20 + VenusDimensions.GROW
        private const val CARET_BLINK_MS = 530L
        private const val BASE_HEIGHT = 128
        private const val BASE_MESSAGE_LINES = 3

        /** Room the fingerprints and the typing field take under the message. */
        private fun extrasHeight(
            font: Font,
            request: VenusModalRequest,
        ): Int {
            val prints =
                request.fingerprints.sumOf { (_, print) ->
                    font.lineHeight + Space.XS + fingerprintLines(print).size * (font.lineHeight + 2) + Space.XS
                }
            val field = if (request.requiredText != null) FIELD_HEIGHT + Space.SM else 0
            return prints + field + if (prints + field > 0) Space.XS else 0
        }

        /** How tall a dialog for [request] is at [width]: the classic height plus a long message, its fingerprints and typing field. */
        fun heightFor(
            font: Font,
            request: VenusModalRequest,
            width: Int,
        ): Int {
            val lines = TextRenderUtil.split(font, request.message, width - VenusDimensions.MODAL_PADDING * 2).size
            val extraLines = (lines - BASE_MESSAGE_LINES).coerceAtLeast(0)
            return BASE_HEIGHT + extraLines * (font.lineHeight + 2) + extrasHeight(font, request)
        }

        /** A SHA256 fingerprint as lines of four-character groups, without its prefix, for comparing by eye. */
        fun fingerprintLines(fingerprint: String): List<List<String>> =
            fingerprint
                .removePrefix("SHA256:")
                .trimEnd('=')
                .chunked(4)
                .chunked(GROUPS_PER_LINE)

        /** Each group's own colour, from its characters, so two fingerprints differ visibly where they differ. */
        fun groupColor(group: String): Int {
            val palette =
                listOf(VenusTheme.ACCENT, VenusTheme.ACCENT_2, VenusTheme.SUCCESS, VenusTheme.INFO, VenusTheme.WARNING, VenusTheme.TEXT)
            return palette[Math.floorMod(group.sumOf { it.code * 31 }, palette.size)]
        }
    }
}
