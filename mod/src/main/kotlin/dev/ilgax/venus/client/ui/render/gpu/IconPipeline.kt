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

/** The render pipeline behind [GpuShapes.icon]; same vertex format as [ShapePipeline]. */
internal object IconPipeline {
    private val SHADER: Identifier = Identifier.fromNamespaceAndPath("venus", "core/gui_icon")

    val PIPELINE: RenderPipeline =
        RenderPipeline
            .builder(RenderPipelines.GUI_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("venus", "pipeline/gui_icon"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withVertexBinding(0, ShapePipeline.FORMAT)
            .build()

    /** The icons `gui_icon.fsh` draws, by kind. */
    enum class Kind {
        CLOSE,
        GEAR,
    }
}

/** One icon as one quad, [size] GUI units square, centred on ([centerX], [centerY]). */
internal class IconRenderState(
    private val pose: Matrix3x2fc,
    private val kind: IconPipeline.Kind,
    private val centerX: Float,
    private val centerY: Float,
    private val size: Float,
    private val color: Int,
    private val stroke: Float,
    private val scissor: ScreenRectangle?,
) : GuiElementRenderState {
    private val half = size / 2f

    private val screenBounds: ScreenRectangle? =
        ScreenRectangle(
            floor(centerX - half).toInt(),
            floor(centerY - half).toInt(),
            (ceil(centerX + half) - floor(centerX - half)).toInt(),
            (ceil(centerY + half) - floor(centerY - half)).toInt(),
        ).transformMaxBounds(pose).let { bounds -> if (scissor != null) scissor.intersection(bounds) else bounds }

    override fun buildVertices(consumer: VertexConsumer) {
        vertex(consumer, -1f, -1f)
        vertex(consumer, -1f, 1f)
        vertex(consumer, 1f, 1f)
        vertex(consumer, 1f, -1f)
    }

    private fun vertex(
        consumer: VertexConsumer,
        sx: Float,
        sy: Float,
    ) {
        consumer
            .addVertexWith2DPose(pose, centerX + sx * half, centerY + sy * half)
            .setColor(color)
            .setUv(sx * half, sy * half)
            .setUv1(0, 0)
            .setUv2(0, 0)
            .setUv3(0f, 0f)
            .setNormal(kind.ordinal.toFloat(), 0f, 0f)
            .setLineWidth(stroke)
    }

    override fun pipeline(): RenderPipeline = IconPipeline.PIPELINE

    override fun textureSetup(): TextureSetup = TextureSetup.noTexture()

    override fun scissorArea(): ScreenRectangle? = scissor

    override fun bounds(): ScreenRectangle? = screenBounds
}
