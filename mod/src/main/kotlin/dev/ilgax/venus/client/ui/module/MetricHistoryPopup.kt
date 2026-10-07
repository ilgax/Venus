package dev.ilgax.venus.client.ui.module

import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.profile.UiModuleInstance
import dev.ilgax.venus.client.ui.profile.UiModuleSettings
import dev.ilgax.venus.client.ui.profile.UiModuleStyle
import dev.ilgax.venus.client.ui.profile.UiModuleType
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Floating panel that shows a metric's history graph above the main window,
 * opened by clicking a metric card. The graph itself is a bare
 * [StatGraphModule]; this class adds the frame, header and red close button.
 */
class MetricHistoryPopup(
    val title: String,
    private val primary: String,
    private val secondary: String?,
) {
    private val graph =
        StatGraphModule(
            UiModuleInstance(
                id = "history_popup:$primary",
                type = UiModuleType.STAT_GRAPH,
                title = title,
                settings = UiModuleSettings(primary, secondary),
                // Transparent, untitled card: the popup frame provides the chrome.
                style = UiModuleStyle(showTitle = false, backgroundOverride = 0, borderOverride = 0, padding = 0),
            ),
        )
    private val closeHover = Animation(VenusDimensions.ANIM_HOVER_MS)

    var bounds: Bounds = Bounds(0, 0, 0, 0)
        private set

    fun open() = graph.onActivate()

    fun layout(bounds: Bounds) {
        this.bounds = bounds
        graph.layout(Bounds(bounds.x + PAD, bounds.y + HEADER_HEIGHT + 6, bounds.width - PAD * 2, bounds.height - HEADER_HEIGHT - 6 - PAD))
    }

    fun closeBounds(): Bounds =
        Bounds(bounds.right - PAD - CLOSE_SIZE + 2, bounds.y + (HEADER_HEIGHT - CLOSE_SIZE) / 2 + 2, CLOSE_SIZE, CLOSE_SIZE)

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val radius = VenusTheme.RADIUS + 2
        VenusDraw.shadow(g, bounds, spread = 14, strength = 0.7f, radius = radius, offsetY = 5)
        VenusDraw.roundRect(g, bounds, VenusTheme.WINDOW, radius)
        VenusDraw.roundOutline(g, bounds, VenusTheme.BORDER_BRIGHT, radius)
        if (VenusEffects.glow) {
            VenusDraw.hGradient3(
                g,
                Bounds(bounds.x + radius + 6, bounds.y, bounds.width - radius * 2 - 12, 1),
                VenusDraw.withAlpha(VenusTheme.ACCENT, 0f),
                VenusDraw.withAlpha(VenusDraw.blendColor(VenusTheme.ACCENT, VenusTheme.ACCENT_2, 0.5f), 0.75f),
                VenusDraw.withAlpha(VenusTheme.ACCENT_2, 0f),
                step = 3,
            )
        }

        val textY = bounds.y + (HEADER_HEIGHT - font.lineHeight) / 2 + 3
        VenusDraw.eyebrow(g, font, title, bounds.x + PAD, textY, VenusTheme.TEXT)
        val close = closeBounds()
        val value =
            when {
                secondary == null -> formatMetric(primary)
                isPair(primary, secondary) -> "${formatMetric(primary)} of ${formatMetric(secondary)}"
                else -> "${formatMetric(primary)} ${metricLabel(primary)} · ${formatMetric(secondary)} ${metricLabel(secondary)}"
            }
        VenusDraw.textRight(g, font, value, close.x - 10, textY, VenusTheme.TEXT_MUTED)
        renderClose(g, close, mouseX, mouseY)
        VenusDraw.fadedSeparator(g, bounds.x + 8, bounds.y + HEADER_HEIGHT + 2, bounds.width - 16)

        graph.render(g, font, mouseX, mouseY, partialTick)
    }

    private fun renderClose(
        g: GuiGraphicsExtractor,
        close: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        closeHover.target = if (close.contains(mouseX, mouseY)) 1f else 0f
        closeHover.tickFrame()
        val h = closeHover.eased()
        // Same look as the main window's close button: quiet round chip that turns red on hover.
        val radius = close.height / 2
        VenusDraw.roundRect(
            g,
            close,
            VenusDraw.blendArgb(VenusDraw.withAlpha(VenusTheme.RAISED, 0.7f), VenusDraw.withAlpha(VenusTheme.DANGER, 0.16f), h),
            radius,
        )
        VenusDraw.roundOutline(g, close, VenusDraw.blendColor(VenusTheme.BORDER, VenusTheme.DANGER, h * 0.6f), radius)
        val color = VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.DANGER, h)
        VenusIcons.draw(g, "close", close.centerX - VenusIcons.SIZE / 2, close.centerY - VenusIcons.SIZE / 2, color)
    }

    private companion object {
        const val PAD = 14
        const val HEADER_HEIGHT = 26

        // Matches the window close button; odd so the 9px icon centers exactly.
        const val CLOSE_SIZE = 21
    }
}
