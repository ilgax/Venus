package dev.ilgax.venus.client.ui.widget

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import net.minecraft.client.input.MouseButtonEvent

/**
 * Scrollbar metrics and drag math — pure, unit-testable.
 */
data class ScrollbarMetrics(
    val x: Int,
    val trackY: Int,
    val trackHeight: Int,
    val thumbHeight: Int,
    val maxThumbTravel: Int,
)

object ScrollbarMath {
    fun metrics(
        bounds: Bounds,
        totalItems: Int,
        visibleItems: Int,
    ): ScrollbarMetrics? {
        if (totalItems <= visibleItems) return null
        val trackHeight = bounds.height - 8
        val thumbHeight = (trackHeight * visibleItems / totalItems).coerceAtLeast(VenusDimensions.SCROLLBAR_THUMB_MIN)
        return ScrollbarMetrics(
            x = bounds.right - VenusDimensions.SCROLLBAR_WIDTH - 2,
            trackY = bounds.y + 4,
            trackHeight = trackHeight,
            thumbHeight = thumbHeight,
            maxThumbTravel = (trackHeight - thumbHeight).coerceAtLeast(0),
        )
    }

    fun scrollFromThumb(
        thumbTop: Int,
        metrics: ScrollbarMetrics,
        maxScroll: Int,
    ): Int {
        val clamped = thumbTop.coerceIn(metrics.trackY, metrics.trackY + metrics.maxThumbTravel)
        val ratio = if (metrics.maxThumbTravel == 0) 0f else (clamped - metrics.trackY).toFloat() / metrics.maxThumbTravel
        return (maxScroll * ratio).toInt()
    }

    fun thumbY(
        scrollOffset: Int,
        maxScroll: Int,
        metrics: ScrollbarMetrics,
    ): Int {
        val ratio = if (maxScroll == 0) 0f else scrollOffset.toFloat() / maxScroll
        return metrics.trackY + (metrics.maxThumbTravel * ratio).toInt()
    }
}

/**
 * Scrollbar widget — renders track + thumb and handles drag. Scroll value is
 * owned by the caller (list/table); this widget reports drag deltas.
 */
class VenusScrollbar(
    x: Int = 0,
    y: Int = 0,
    height: Int,
    private val totalItems: () -> Int,
    private val visibleItems: () -> Int,
    private val maxScroll: () -> Int,
    private val getScroll: () -> Int,
    private val setScroll: (Int) -> Unit,
) : VenusWidget(
        x,
        y,
        VenusDimensions.SCROLLBAR_WIDTH,
        height,
        net.minecraft.network.chat.Component
            .empty(),
    ) {
    private var dragging = false
    private val hover =
        dev.ilgax.venus.client.ui.core
            .Animation(VenusDimensions.ANIM_HOVER_MS)

    override fun drawVenus(
        g: net.minecraft.client.gui.GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val metrics = ScrollbarMath.metrics(bounds, totalItems(), visibleItems()) ?: return
        val thumbY = ScrollbarMath.thumbY(getScroll(), maxScroll(), metrics)
        val w = VenusDimensions.SCROLLBAR_WIDTH
        val near = mouseX in (metrics.x - 6)..(metrics.x + w + 2) && mouseY in metrics.trackY..(metrics.trackY + metrics.trackHeight)
        hover.target = if (near || dragging) 1f else 0f
        hover.tickFrame()
        val h = hover.eased()
        VenusDraw.roundRect(
            g,
            metrics.x,
            metrics.trackY,
            w,
            metrics.trackHeight,
            VenusDraw.withAlpha(VenusTheme.RAISED, 0.4f + 0.4f * h),
            w / 2,
        )
        val thumbColor =
            if (dragging) {
                VenusTheme.ACCENT
            } else {
                VenusDraw.blendColor(VenusTheme.TEXT_DISABLED, VenusTheme.TEXT_MUTED, h)
            }
        VenusDraw.roundRect(g, metrics.x, thumbY, w, metrics.thumbHeight, thumbColor, w / 2)
    }

    override fun mouseClicked(
        mouseButtonEvent: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        if (!visible || mouseButtonEvent.button() != InputConstants.MOUSE_BUTTON_LEFT) return false
        val mouseX = mouseButtonEvent.x().toInt()
        val mouseY = mouseButtonEvent.y().toInt()
        val metrics = ScrollbarMath.metrics(bounds, totalItems(), visibleItems()) ?: return false
        if (mouseX in (metrics.x - 2)..(metrics.x + VenusDimensions.SCROLLBAR_WIDTH + 2) &&
            mouseY in metrics.trackY..(metrics.trackY + metrics.trackHeight)
        ) {
            dragging = true
            setFromMouse(mouseY.toDouble())
            return true
        }
        return false
    }

    override fun mouseDragged(
        mouseButtonEvent: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        if (!dragging || mouseButtonEvent.button() != InputConstants.MOUSE_BUTTON_LEFT) return false
        setFromMouse(mouseButtonEvent.y())
        return true
    }

    override fun mouseReleased(mouseButtonEvent: MouseButtonEvent): Boolean {
        if (dragging && mouseButtonEvent.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = false
            return true
        }
        return false
    }

    private fun setFromMouse(mouseY: Double) {
        val metrics = ScrollbarMath.metrics(bounds, totalItems(), visibleItems()) ?: return
        val thumbTop = (mouseY.toInt() - metrics.thumbHeight / 2)
        setScroll(ScrollbarMath.scrollFromThumb(thumbTop, metrics, maxScroll()))
    }
}
