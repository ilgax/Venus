package dev.ilgax.venus.client.ui.render.gpu

import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.state.gui.GuiElementRenderState
import org.joml.Matrix3x2fc
import kotlin.math.ceil
import kotlin.math.floor

/**
 * One rounded shape as a single GUI quad. The quad spans [quadX0]..[quadX1] × [quadY0]..[quadY1]
 * (the shape plus room for its anti-aliased edge or shadow); every vertex carries the same shape
 * description, and the fragment shader does the rest.
 */
internal class ShapeRenderState(
    private val pose: Matrix3x2fc,
    private val quadX0: Float,
    private val quadY0: Float,
    private val quadX1: Float,
    private val quadY1: Float,
    private val centerX: Float,
    private val centerY: Float,
    private val halfWidth: Float,
    private val halfHeight: Float,
    private val radius: Float,
    private val fillTop: Int,
    private val fillBottom: Int,
    private val border: Int,
    private val borderWidth: Float,
    /** Glass light amount for shapes; 1 to cut the shape out of its own shadow for shadows. */
    private val effect: Float,
    /** Shadow falloff distance in GUI units; 0 for a plain shape, negative for a left-to-right fill. */
    private val softness: Float,
    private val scissor: ScreenRectangle?,
) : GuiElementRenderState {
    private val screenBounds: ScreenRectangle? =
        ScreenRectangle(
            floor(quadX0).toInt(),
            floor(quadY0).toInt(),
            (ceil(quadX1) - floor(quadX0)).toInt(),
            (ceil(quadY1) - floor(quadY0)).toInt(),
        ).transformMaxBounds(pose).let { bounds -> if (scissor != null) scissor.intersection(bounds) else bounds }

    override fun buildVertices(consumer: VertexConsumer) {
        vertex(consumer, quadX0, quadY0)
        vertex(consumer, quadX0, quadY1)
        vertex(consumer, quadX1, quadY1)
        vertex(consumer, quadX1, quadY0)
    }

    private fun vertex(
        consumer: VertexConsumer,
        x: Float,
        y: Float,
    ) {
        consumer
            .addVertexWith2DPose(pose, x, y)
            .setColor(fillTop)
            .setUv(x - centerX, y - centerY)
            .setUv1(highHalf(fillBottom), lowHalf(fillBottom))
            .setUv2(highHalf(border), lowHalf(border))
            .setUv3(halfWidth, halfHeight)
            .setNormal(borderWidth / MAX_BORDER_WIDTH, effect, softness / MAX_SOFTNESS)
            .setLineWidth(radius)
    }

    override fun pipeline(): RenderPipeline = ShapePipeline.PIPELINE

    override fun textureSetup(): TextureSetup = TextureSetup.noTexture()

    override fun scissorArea(): ScreenRectangle? = scissor

    override fun bounds(): ScreenRectangle? = screenBounds

    companion object {
        /** Border widths and shadow softness travel as signed bytes scaled by these. */
        const val MAX_BORDER_WIDTH = 4f
        const val MAX_SOFTNESS = 64f

        /** Alpha and red of an ARGB colour; the shader reads them back from a signed short. */
        fun highHalf(argb: Int): Int = (argb ushr 16).toShort().toInt()

        /** Green and blue of an ARGB colour. */
        fun lowHalf(argb: Int): Int = (argb and 0xFFFF).toShort().toInt()
    }
}
