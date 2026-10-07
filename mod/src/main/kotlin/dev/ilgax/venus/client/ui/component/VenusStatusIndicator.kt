package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.render.VenusDraw
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Status indicator — dot + label. Semantic color plus text so it's accessible
 * to color-blind users.
 */
class VenusStatusIndicator(
    val x: Int,
    val y: Int,
    val label: String,
    val color: Int,
) {
    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
    ) {
        VenusDraw.statusDot(g, x, y + (font.lineHeight - 6) / 2, color)
        VenusDraw.text(g, font, label, x + 11, y + 1, color, false)
    }
}
