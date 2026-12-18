package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * A floating panel above the main window: a raised frame with a title, an optional detail on
 * the right of the header and the round close button. The screen dims the panel underneath,
 * pops the popup in, and closes it on Escape, on the close button or on a click outside.
 * Subclasses fill the body.
 */
abstract class VenusPopup(
    val title: String,
) {
    private val closeHover = Animation(VenusDimensions.ANIM_HOVER_MS)

    var bounds: Bounds = Bounds(0, 0, 0, 0)
        private set

    /** Called once when the popup opens. */
    open fun open() {}

    /** The popup's size, at most [maxWidth] × [maxHeight]. */
    open fun size(
        maxWidth: Int,
        maxHeight: Int,
    ): Pair<Int, Int> = maxWidth to maxHeight

    open fun layout(bounds: Bounds) {
        this.bounds = bounds
    }

    /** The area under the header that subclasses draw into. */
    protected fun body(): Bounds =
        Bounds(bounds.x + PAD, bounds.y + HEADER_HEIGHT + 6, bounds.width - PAD * 2, bounds.height - HEADER_HEIGHT - 6 - PAD)

    fun closeBounds(): Bounds =
        Bounds(bounds.right - PAD - CLOSE_SIZE + 2, bounds.y + (HEADER_HEIGHT - CLOSE_SIZE) / 2 + 2, CLOSE_SIZE, CLOSE_SIZE)

    /** Muted text on the right of the header, such as the current value of a metric. */
    protected open fun headerDetail(): String? = null

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val radius = VenusTheme.RADIUS + 2
        VenusDraw.shadow(g, bounds, spread = 14, strength = 0.7f, radius = radius, offsetY = 5)
        VenusDraw.card(g, bounds, VenusTheme.OVERLAY, VenusTheme.BORDER_BRIGHT, radius)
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
        headerDetail()?.let { VenusDraw.textRight(g, font, it, close.x - 10, textY, VenusTheme.TEXT_MUTED) }
        renderClose(g, close, mouseX, mouseY)
        VenusDraw.fadedSeparator(g, bounds.x + 8, bounds.y + HEADER_HEIGHT + 2, bounds.width - 16)

        renderBody(g, font, mouseX, mouseY, partialTick)
    }

    protected abstract fun renderBody(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    )

    /** A left click inside the popup, away from the close button. True when it did something. */
    open fun mouseClicked(
        mouseX: Int,
        mouseY: Int,
    ): Boolean = false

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
        VenusDraw.card(
            g,
            close,
            VenusDraw.blendArgb(VenusDraw.withAlpha(VenusTheme.RAISED, 0.7f), VenusDraw.withAlpha(VenusTheme.DANGER, 0.16f), h),
            VenusDraw.blendColor(VenusTheme.BORDER, VenusTheme.DANGER, h * 0.6f),
            radius,
        )
        val color = VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.DANGER, h)
        VenusIcons.draw(g, "close", close.centerX - VenusIcons.SIZE / 2, close.centerY - VenusIcons.SIZE / 2, color)
    }

    companion object {
        const val PAD = Space.MD
        const val HEADER_HEIGHT = 26

        // Matches the window close button; odd so the 9px icon centers exactly.
        const val CLOSE_SIZE = 21
    }
}
