package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.EffectsLevel
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.Smooth
import dev.ilgax.venus.client.ui.core.UiThemeRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics

/**
 * Settings overview: the active UI profile at a glance — a palette preview,
 * readability check, motion state — and the entry point to the editor.
 */
class SettingsOverviewPage(
    private val profileName: () -> String,
    private val onCustomize: () -> Unit,
) : VenusPageContract {
    private var bounds = Bounds(0, 0, 0, 0)
    private var card = Bounds(0, 0, 0, 0)
    private var customizeBounds = Bounds(0, 0, 0, 0)
    private var effectsBounds = Bounds(0, 0, 0, 0)
    private var effectSegments: List<Bounds> = emptyList()
    private val effectsThumb = Smooth(speed = 20f)
    private val hovers = HoverSet()

    override fun layout(contentBounds: Bounds) {
        bounds = contentBounds.inset(12)
        card = Bounds(bounds.x, bounds.y, minOf(bounds.width, 420), minOf(bounds.height, CARD_HEIGHT))
        customizeBounds = Bounds(card.x + 14, card.bottom - 14 - 22, minOf(150, card.width - 28), 22)
        effectsBounds = Bounds(card.x + 14, customizeBounds.y - 30, minOf(EFFECTS_WIDTH, card.width - 28), 20)
    }

    override fun render(
        g: GuiGraphics,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        VenusDraw.glassCard(g, card, VenusTheme.SURFACE, VenusTheme.BORDER)
        VenusDraw.roundGradient(
            g,
            Bounds(card.x + 1, card.y + 1, card.width - 2, 50),
            VenusDraw.withAlpha(VenusTheme.ACCENT, 0.07f),
            VenusDraw.withAlpha(VenusTheme.ACCENT, 0f),
            VenusTheme.RADIUS - 1,
        )
        val x = card.x + 14
        var y = card.y + 14
        VenusIcons.logo(g, x + 9, y + 9, 6)
        VenusDraw.eyebrow(g, font, "UI Profile", x + 26, y, VenusTheme.TEXT_MUTED)
        VenusDraw.textTruncated(g, font, profileName(), x + 26, y + font.lineHeight + 3, card.width - 54, VenusTheme.TEXT, false)
        y += 32

        // Palette preview: the live theme as a row of swatches.
        val swatches =
            intArrayOf(
                VenusTheme.WINDOW,
                VenusTheme.SURFACE,
                VenusTheme.RAISED,
                VenusTheme.ACCENT,
                VenusTheme.ACCENT_2,
                VenusTheme.SUCCESS,
                VenusTheme.WARNING,
                VenusTheme.DANGER,
            )
        val size = 16
        swatches.forEachIndexed { i, color ->
            val sb = Bounds(x + i * (size + 6), y, size, size)
            VenusDraw.roundRect(g, sb, color, size / 2)
            VenusDraw.roundOutline(g, sb, VenusDraw.withAlpha(0xFFFFFFFF.toInt(), 0.10f), size / 2)
        }
        y += size + 12

        val warnings = UiThemeRuntime.contrastWarnings(UiThemeRuntime.current)
        val readability = if (warnings.isEmpty()) "Theme readability looks good" else warnings.first()
        val readColor = if (warnings.isEmpty()) VenusTheme.SUCCESS else VenusTheme.WARNING
        VenusDraw.statusDot(g, x, y + 1, readColor, 6)
        VenusDraw.textTruncated(g, font, readability, x + 12, y, card.width - 40, readColor, false)
        y += font.lineHeight + 6
        val motion = if (Motion.reduced) "Animations off" else "Animations on · ${"%.1f".format(Motion.scale)}x"
        VenusDraw.statusDot(g, x, y + 1, if (Motion.reduced) VenusTheme.TEXT_DISABLED else VenusTheme.ACCENT, 6)
        VenusDraw.text(g, font, motion, x + 12, y, VenusTheme.TEXT_MUTED, false)

        // Effects: a machine-wide quality knob. Lower levels drop shadows, glows and
        // screen-resolution curves to save frame time; changes apply immediately.
        VenusDraw.eyebrow(g, font, "Effects", effectsBounds.x, effectsBounds.y - font.lineHeight - 4, VenusTheme.TEXT_DISABLED)
        effectSegments =
            VenusControls.segmented(
                g,
                font,
                effectsBounds,
                EffectsLevel.entries.map { it.label },
                VenusEffects.level.ordinal,
                effectsThumb,
                hovers,
                mouseX,
                mouseY,
            )

        VenusControls.button(
            g,
            font,
            customizeBounds,
            "Customize UI",
            hovers.value("customize", customizeBounds.contains(mouseX, mouseY)),
            VenusControls.Style.PRIMARY,
            icon = "edit",
        )
    }

    private companion object {
        const val CARD_HEIGHT = 208
        const val EFFECTS_WIDTH = 220
    }

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != 0) return false
        effectSegments.forEachIndexed { i, b ->
            if (b.contains(mouseX, mouseY)) {
                VenusEffects.set(EffectsLevel.entries[i])
                return true
            }
        }
        if (!customizeBounds.contains(mouseX, mouseY)) return false
        onCustomize()
        return true
    }
}
