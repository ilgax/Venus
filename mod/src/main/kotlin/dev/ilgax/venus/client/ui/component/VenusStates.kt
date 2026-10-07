package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.TextRenderUtil
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Empty state — centered muted message + optional subtext.
 */
class VenusEmptyState(
    val bounds: Bounds,
) {
    var message: String = "Nothing here"
    var subtext: String? = null

    var icon: String = "dot"

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
    ) {
        val maxW = (bounds.width - 16).coerceAtLeast(1)
        // Wrap the subtext so narrow cards (compact Access page) don't spill it past their edges.
        val subLines = subtext?.let { TextRenderUtil.split(font, it, maxW).take(2) }.orEmpty()
        val blockH = VenusIcons.SIZE + 26 + font.lineHeight + subLines.size * (font.lineHeight + 2) + (if (subLines.isEmpty()) 0 else 2)
        if (bounds.height < blockH) {
            VenusDraw.textCentered(g, font, TextRenderUtil.truncate(font, message, maxW), bounds, VenusTheme.TEXT_MUTED, false)
            return
        }
        var y = bounds.centerY - blockH / 2
        val cx = bounds.centerX
        // Halo + glyph
        VenusDraw.disc(g, cx, y + 10, 12, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.06f + 0.04f * Motion.pulse(3200f)))
        VenusDraw.disc(g, cx, y + 10, 9, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.08f))
        VenusIcons.draw(g, icon, cx - VenusIcons.SIZE / 2, y + 10 - VenusIcons.SIZE / 2, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.85f))
        y += 30
        VenusDraw.textCenteredX(g, font, TextRenderUtil.truncate(font, message, maxW), cx, y, VenusTheme.TEXT, false)
        y += font.lineHeight + 4
        subLines.forEach { line ->
            VenusDraw.textCenteredX(g, font, TextRenderUtil.truncate(font, line, maxW), cx, y, VenusTheme.TEXT_MUTED, false)
            y += font.lineHeight + 2
        }
    }
}

/**
 * Player head placeholder. Renders a colored square derived from the UUID hash
 * until real skin textures are wired. The texture path is prepared so a real
 * head render can drop in without changing call sites.
 */
class VenusPlayerHead(
    val x: Int,
    val y: Int,
    val uuid: String,
    val size: Int = VenusDimensions.PLAYER_HEAD_SIZE,
) {
    fun render(
        g: GuiGraphicsExtractor,
        showHeads: Boolean = true,
    ) {
        val radius = (size / 4).coerceAtLeast(2)
        if (showHeads) {
            val hash = uuid.hashCode()
            val a = PALETTE[Math.floorMod(hash, PALETTE.size)]
            val b = PALETTE[Math.floorMod(hash ushr 8, PALETTE.size)]
            VenusDraw.roundGradient(g, Bounds(x, y, size, size), a, VenusDraw.blendColor(a, b, 0.8f), radius)
            VenusDraw.roundOutline(g, x, y, size, size, VenusDraw.withAlpha(0xFFFFFFFF.toInt(), 0.14f), radius)
        } else {
            VenusDraw.roundRect(g, x, y, size, size, VenusTheme.RAISED, radius)
            VenusDraw.roundOutline(g, x, y, size, size, VenusTheme.BORDER, radius)
        }
    }

    private companion object {
        /** Soft dusk hues so generated avatars harmonize with the theme. */
        val PALETTE =
            intArrayOf(
                0xFFE9B872.toInt(),
                0xFFE68FA6.toInt(),
                0xFFB49BE8.toInt(),
                0xFF8FB8E6.toInt(),
                0xFF86D9A8.toInt(),
                0xFFF2A07B.toInt(),
                0xFFD98BC9.toInt(),
                0xFF9FD3D0.toInt(),
            )
    }
}
