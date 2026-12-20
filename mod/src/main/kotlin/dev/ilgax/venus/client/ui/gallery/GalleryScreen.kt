package dev.ilgax.venus.client.ui.gallery

import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.VenusNodeCanvas
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.TextSize
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.UiThemeRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusPalette
import dev.ilgax.venus.client.ui.core.VenusScale
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.profile.UiTheme
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * The control gallery, for development runs only (F7; see DevGallery). The bar along the top switches
 * the theme, the text size and reduced effects, the same saved settings the panel uses, so every
 * combination can be checked in one place; the sheet below is [Gallery], drawn by the real renderer.
 */
class GalleryScreen : Screen(Component.literal("Venus gallery")) {
    private val canvas = VenusNodeCanvas()
    private var scroll = 0
    private var contentHeight = 0
    private val toggles = mutableListOf<Pair<Bounds, () -> Unit>>()

    override fun init() {
        if (VenusScale.enter()) {
            width = minecraft.window.guiScaledWidth
            height = minecraft.window.guiScaledHeight
        }
        UiThemeRuntime.activate(UiTheme())
    }

    override fun removed() {
        VenusScale.leave()
        super.removed()
    }

    override fun isPauseScreen(): Boolean = false

    override fun extractRenderState(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        Motion.frame()
        graphics.fill(0, 0, width, height, VenusTheme.BACKGROUND)
        canvas.begin(graphics, UiRuntime.font())
        val sheetWidth = maxOf(width, Gallery.MIN_WIDTH)
        canvas.pushClip(0, BAR_H, width, height - BAR_H)
        contentHeight = Gallery.draw(canvas, 0, BAR_H - scroll, sheetWidth)
        canvas.popClip()
        renderBar(mouseX, mouseY)
    }

    private fun renderBar(
        mouseX: Int,
        mouseY: Int,
    ) {
        toggles.clear()
        canvas.box(0, 0, width, BAR_H, 0, VenusTheme.TOP_BAR, border = VenusTheme.BORDER)
        canvas.text("Gallery", Gallery.PAD, (BAR_H - canvas.lineHeight) / 2 + 1, VenusTheme.TEXT, 60)
        var x = Gallery.PAD + 60
        for (palette in VenusPalette.entries) {
            x =
                toggle(x, palette.label, VenusEffects.palette == palette, mouseX, mouseY) {
                    VenusEffects.setPalette(palette)
                    UiThemeRuntime.activate(UiTheme())
                }
        }
        x += TOGGLE_GAP * 2
        for (size in TextSize.entries) {
            x = toggle(x, size.label, VenusEffects.textSize == size, mouseX, mouseY) { VenusEffects.setTextSize(size) }
        }
        x += TOGGLE_GAP * 2
        val reduced = VenusEffects.reduceEffects
        toggle(x, "Reduce effects", reduced, mouseX, mouseY) { VenusEffects.setReduceEffects(!reduced) }
    }

    /** A toggle in the bar; returns where the next one starts. */
    private fun toggle(
        x: Int,
        label: String,
        on: Boolean,
        mouseX: Int,
        mouseY: Int,
        action: () -> Unit,
    ): Int {
        val w = canvas.width(label) + 16
        val bounds = Bounds(x, (BAR_H - TOGGLE_H) / 2, w, TOGGLE_H)
        val hover = if (bounds.contains(mouseX, mouseY)) 1f else 0f
        canvas.button(bounds.x, bounds.y, w, TOGGLE_H, label, hover, if (on) ButtonStyle.Primary else ButtonStyle.Secondary, true, null)
        toggles += bounds to action
        return x + w + TOGGLE_GAP
    }

    override fun mouseClicked(
        event: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        val hit = toggles.firstOrNull { it.first.contains(event.x(), event.y()) } ?: return super.mouseClicked(event, doubleClick)
        hit.second()
        return true
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        val max = (contentHeight - (height - BAR_H)).coerceAtLeast(0)
        scroll = (scroll - (verticalAmount * SCROLL_STEP).toInt()).coerceIn(0, max)
        return true
    }

    private companion object {
        const val BAR_H = 28
        const val TOGGLE_H = 18
        const val TOGGLE_GAP = 4
        const val SCROLL_STEP = 24
    }
}
