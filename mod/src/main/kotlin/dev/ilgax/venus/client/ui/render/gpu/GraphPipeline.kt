package dev.ilgax.venus.client.ui.render.gpu

import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.state.gui.GuiElementRenderState
import net.minecraft.resources.Identifier
import org.joml.Matrix3x2fc
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The render pipeline behind [GpuShapes.graph]; same vertex format as [ShapePipeline]. */
internal object GraphPipeline {
    private val SHADER: Identifier = Identifier.fromNamespaceAndPath("venus", "core/gui_graph")

    val PIPELINE: RenderPipeline =
        RenderPipeline
            .builder(RenderPipelines.GUI_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("venus", "pipeline/gui_graph"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withVertexBinding(0, ShapePipeline.FORMAT)
            .build()
}

/**
 * One graph segment: the quad from [x0] to [x1] and from the top of the curve (plus room for the
 * line) down to the chart floor. The shader rebuilds the cubic between [y0] and [y1] from the end
 * slopes [m0] and [m1] (height change per whole segment).
 */
internal class GraphSegmentRenderState(
    private val pose: Matrix3x2fc,
    private val x0: Float,
    private val x1: Float,
    private val top: Float,
    private val y0: Float,
    private val y1: Float,
    private val m0: Float,
    private val m1: Float,
    private val colorStart: Int,
    private val colorEnd: Int,
    private val floorY: Int,
    private val chartHeight: Int,
    private val halfThickness: Float,
    private val areaStrength: Float,
    private val scissor: ScreenRectangle?,
) : GuiElementRenderState {
    private val screenBounds: ScreenRectangle? =
        ScreenRectangle(
            floor(x0).toInt(),
            floor(top).toInt(),
            (ceil(x1) - floor(x0)).toInt().coerceAtLeast(1),
            (floorY - floor(top).toInt()).coerceAtLeast(1),
        ).transformMaxBounds(pose).let { bounds -> if (scissor != null) scissor.intersection(bounds) else bounds }

    override fun buildVertices(consumer: VertexConsumer) {
        vertex(consumer, x0, top, colorStart)
        vertex(consumer, x0, floorY.toFloat(), colorStart)
        vertex(consumer, x1, floorY.toFloat(), colorEnd)
        vertex(consumer, x1, top, colorEnd)
    }

    private fun vertex(
        consumer: VertexConsumer,
        x: Float,
        y: Float,
        color: Int,
    ) {
        consumer
            .addVertexWith2DPose(pose, x, y)
            .setColor(color)
            .setUv(x - x0, y)
            .setUv1(floorY, chartHeight)
            .setUv2(packSlope(m0), packSlope(m1))
            .setUv3(y0, y1)
            .setNormal(halfThickness / ShapeRenderState.MAX_BORDER_WIDTH, areaStrength, 0f)
            .setLineWidth(x1 - x0)
    }

    override fun pipeline(): RenderPipeline = GraphPipeline.PIPELINE

    override fun textureSetup(): TextureSetup = TextureSetup.noTexture()

    override fun scissorArea(): ScreenRectangle? = scissor

    override fun bounds(): ScreenRectangle? = screenBounds

    companion object {
        /** End slopes travel as signed shorts in 1/32 GUI units; `gui_graph.vsh` divides them back. */
        const val SLOPE_SCALE = 32f

        fun packSlope(slope: Float): Int = (slope * SLOPE_SCALE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
    }
}
