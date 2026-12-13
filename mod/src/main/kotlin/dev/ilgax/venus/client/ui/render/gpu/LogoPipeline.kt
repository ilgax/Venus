package dev.ilgax.venus.client.ui.render.gpu

import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import dev.ilgax.venus.client.ui.render.LogoMark
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.state.gui.GuiElementRenderState
import net.minecraft.resources.Identifier
import org.joml.Matrix3x2fc
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** The render pipeline behind [GpuShapes.logo]; same vertex format as [ShapePipeline]. */
internal object LogoPipeline {
    private val SHADER: Identifier = Identifier.fromNamespaceAndPath("venus", "core/gui_logo")

    val PIPELINE: RenderPipeline =
        RenderPipeline
            .builder(RenderPipelines.GUI_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("venus", "pipeline/gui_logo"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withVertexBinding(0, ShapePipeline.FORMAT)
            .build()
}

/**
 * The Venus mark ([LogoMark]) as one quad, [size] GUI units square, centred on ([centerX], [centerY]),
 * turned [spin] radians clockwise. The mark stays inside the quad's inscribed circle, so turning it
 * only turns the coordinates the shader sees, never clips it.
 */
internal class LogoRenderState(
    private val pose: Matrix3x2fc,
    private val centerX: Float,
    private val centerY: Float,
    private val size: Float,
    private val gold: Int,
    private val rose: Int,
    private val rise: Float,
    private val scissor: ScreenRectangle?,
    spin: Float = 0f,
) : GuiElementRenderState {
    private val half = size / 2f
    private val cosSpin = cos(spin)
    private val sinSpin = sin(spin)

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
            .setColor(gold)
            // Turning the mark clockwise on screen means sampling it at the counter-clockwise-turned point.
            .setUv((sx * cosSpin + sy * sinSpin) * LogoMark.EXTENT, (sy * cosSpin - sx * sinSpin) * LogoMark.EXTENT)
            .setUv1(ShapeRenderState.highHalf(rose), ShapeRenderState.lowHalf(rose))
            .setUv2(0, 0)
            .setUv3(0f, 0f)
            .setNormal(0f, rise, 0f)
            .setLineWidth(0f)
    }

    override fun pipeline(): RenderPipeline = LogoPipeline.PIPELINE

    override fun textureSetup(): TextureSetup = TextureSetup.noTexture()

    override fun scissorArea(): ScreenRectangle? = scissor

    override fun bounds(): ScreenRectangle? = screenBounds
}
