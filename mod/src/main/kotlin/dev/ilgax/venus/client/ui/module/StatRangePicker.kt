package dev.ilgax.venus.client.ui.module

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.StatsRange
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/** The trend range control in the status banner: 10 min, 1 h, 24 h, 7 d. Older servers only offer the first. */
internal class StatRangePicker {
    private val thumb = SegmentThumb()
    private val hovers = HoverSet()
    var segments: List<Bounds> = emptyList()
        private set

    /** Draws the control at the banner's right end and returns where it sits. */
    fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        banner: Bounds,
        mouseX: Int,
        mouseY: Int,
    ): Bounds {
        val labels = StatsRange.entries.map { it.label }
        val width = minOf(VenusControls.segmentedWidth(font, labels), banner.width * 2 / 3)
        val height = minOf(banner.height - 4, font.lineHeight + 9)
        val bounds = Bounds(banner.right - width - 6, banner.centerY - height / 2, width, height)
        val selected = StatTrends.range().ordinal
        segments = VenusControls.segmented(graphics, font, bounds, labels, selected, thumb, hovers, mouseX, mouseY)
        if (!StatTrends.supported()) {
            segments.drop(1).forEachIndexed { i, segment ->
                VenusDraw.textCentered(graphics, font, labels[i + 1], segment, VenusTheme.TEXT_DISABLED, false)
            }
        }
        return bounds
    }

    /** Why a greyed-out range can't be picked, while the pointer is on it. */
    fun renderTip(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (StatTrends.supported() || segments.drop(1).none { it.contains(mouseX, mouseY) }) return
        val line = "Needs a newer Venus on the server"
        val x = (segments.last().right - font.width(line) - 12).coerceAtLeast(2)
        VenusDraw.tooltip(graphics, font, listOf(line), x, segments.first().bottom + font.lineHeight + 16)
    }

    fun click(
        mouseX: Double,
        mouseY: Double,
    ): Boolean {
        val index = segments.indexOfFirst { it.contains(mouseX, mouseY) }
        if (index < 0) return false
        if (index == 0 || StatTrends.supported()) VenusEffects.setStatsRange(StatsRange.entries[index])
        return true
    }

    /** Left and Right step through the ranges. */
    fun keyPressed(key: Int): Boolean {
        val step =
            when (key) {
                InputConstants.KEY_LEFT -> -1
                InputConstants.KEY_RIGHT -> 1
                else -> return false
            }
        if (!StatTrends.supported()) return false
        val next = (StatTrends.range().ordinal + step).coerceIn(0, StatsRange.entries.size - 1)
        VenusEffects.setStatsRange(StatsRange.entries[next])
        return true
    }
}
