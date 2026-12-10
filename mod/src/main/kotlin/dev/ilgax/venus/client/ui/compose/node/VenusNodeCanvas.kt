package dev.ilgax.venus.client.ui.compose.node

import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The real [NodeCanvas]: forwards to `VenusDraw` (rounded shapes, GPU path included),
 * [ScissorStack] and a Minecraft [Font]. One instance serves a page for its whole life; call
 * [begin] at the start of each render so it knows the frame's graphics and font. Measuring works
 * before the first [begin] by asking [UiRuntime] for the UI font.
 */
class VenusNodeCanvas(
    private val defaultFont: () -> Font = { UiRuntime.font() },
) : NodeCanvas {
    private var graphics: GuiGraphicsExtractor? = null
    private var font: Font? = null

    /** Binds this frame's [graphics] and [font]; later measuring uses the same font as drawing. */
    fun begin(
        graphics: GuiGraphicsExtractor,
        font: Font,
    ) {
        this.graphics = graphics
        this.font = font
    }

    private fun currentFont(): Font = font ?: defaultFont()

    override fun width(text: String): Int = currentFont().width(text)

    override val lineHeight: Int get() = currentFont().lineHeight

    override fun box(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fill: Int,
        fillEnd: Int,
        border: Int,
        borderWidth: Int,
        glass: Float,
    ) {
        val g = graphics ?: return
        VenusDraw.box(
            g,
            x.toFloat(),
            y.toFloat(),
            width.toFloat(),
            height.toFloat(),
            radius.toFloat(),
            fill,
            fillEnd,
            border,
            borderWidth.toFloat(),
            glass = glass,
        )
    }

    override fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    ) {
        val g = graphics ?: return
        VenusDraw.textTruncated(g, currentFont(), text, x, y, maxWidth, color)
    }

    override fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        graphics?.let { ScissorStack.push(it, x, y, width, height) }
    }

    override fun popClip() {
        graphics?.let { ScissorStack.pop(it) }
    }
}
