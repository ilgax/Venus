package dev.ilgax.venus.client.ui.render.gpu

import com.mojang.blaze3d.systems.RenderSystem
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import net.fabricmc.fabric.api.resource.v1.ResourceLoader
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.PackType
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import org.joml.Matrix3x2f
import org.slf4j.LoggerFactory

/**
 * Rounded shapes drawn by the GPU: each fill, outline, gradient or shadow is one quad whose
 * edge the fragment shader computes, instead of a band of fills per corner row. Edges are
 * anti-aliased at every GUI scale.
 *
 * Works through Minecraft's renderer abstraction, so the same shaders run on every backend.
 * Callers check [available] and keep their fill-based drawing as the fallback: the pipeline
 * is optional, and a shader that fails to build (an old driver, a broken resource pack)
 * switches Venus back to fills until the next resource reload.
 */
object GpuShapes {
    private val LOGGER = LoggerFactory.getLogger("venus")

    @Volatile
    private var registered = false

    @Volatile
    private var failed = false

    /** Called once from client init, before the first resource load compiles pipelines. */
    fun register() {
        if (registered) return
        RenderPipelines.registerOptional(ShapePipeline.PIPELINE)
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
            Identifier.fromNamespaceAndPath("venus", "gpu_shapes"),
            ResourceManagerReloadListener { failed = false },
        )
        registered = true
    }

    /** True when shapes should go through the GPU path this frame. */
    fun available(): Boolean = VenusEffects.gpuShapes && pipelineReady()

    private fun pipelineReady(): Boolean {
        if (!registered || failed) return false
        // A hit is a map lookup. A miss makes Minecraft try to build the pipeline on the spot,
        // so remember the failure instead of retrying every frame.
        val ready = runCatching { RenderSystem.getCompiledPipelineNullable(ShapePipeline.PIPELINE) != null }.getOrDefault(false)
        if (!ready) {
            failed = true
            LOGGER.warn("Venus GPU shapes are unavailable; drawing shapes with fills instead")
        }
        return ready
    }

    /**
     * Rounded rectangle at ([x], [y]) sized [width] × [height] GUI units. The fill blends from
     * [fillTop] to [fillBottom]; a [borderWidth] > 0 draws [border] inside the edge. [glass]
     * (0..1) adds a top sheen and a rim lit from the top-left.
     */
    fun rect(
        g: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        fillTop: Int,
        fillBottom: Int = fillTop,
        border: Int = 0,
        borderWidth: Float = 0f,
        glass: Float = 0f,
    ) {
        if (width <= 0f || height <= 0f) return
        if (fillTop ushr 24 == 0 && fillBottom ushr 24 == 0 && (border ushr 24 == 0 || borderWidth <= 0f)) return
        val halfWidth = width / 2f
        val halfHeight = height / 2f
        submit(
            g,
            x,
            y,
            width,
            height,
            EDGE_MARGIN,
            radius.coerceIn(0f, minOf(halfWidth, halfHeight)),
            fillTop,
            fillBottom,
            border,
            borderWidth.coerceIn(0f, ShapeRenderState.MAX_BORDER_WIDTH),
            glass.coerceIn(0f, 1f),
            softness = 0f,
        )
    }

    /**
     * Soft shadow around a rounded rectangle: [color] at full strength under the shape, fading
     * to nothing [softness] GUI units outside it. [cutout] leaves the inside clear, for shapes
     * that aren't opaque.
     */
    fun shadow(
        g: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        color: Int,
        softness: Float,
        cutout: Boolean = false,
    ) {
        if (width <= 0f || height <= 0f || color ushr 24 == 0 || softness <= 0f) return
        val soft = softness.coerceAtMost(ShapeRenderState.MAX_SOFTNESS)
        submit(
            g,
            x,
            y,
            width,
            height,
            soft + EDGE_MARGIN,
            radius.coerceIn(0f, minOf(width, height) / 2f),
            color,
            color,
            0,
            0f,
            if (cutout) 1f else 0f,
            soft,
        )
    }

    private fun submit(
        g: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        margin: Float,
        radius: Float,
        fillTop: Int,
        fillBottom: Int,
        border: Int,
        borderWidth: Float,
        effect: Float,
        softness: Float,
    ) {
        g.guiRenderState.addGuiElement(
            ShapeRenderState(
                pose = Matrix3x2f(UiRuntime.pose(g)),
                quadX0 = x - margin,
                quadY0 = y - margin,
                quadX1 = x + width + margin,
                quadY1 = y + height + margin,
                centerX = x + width / 2f,
                centerY = y + height / 2f,
                halfWidth = width / 2f,
                halfHeight = height / 2f,
                radius = radius,
                fillTop = fillTop,
                fillBottom = fillBottom,
                border = border,
                borderWidth = borderWidth,
                effect = effect,
                softness = softness,
                scissor = g.scissorStack.peek(),
            ),
        )
    }

    /** Room around a shape for its half-pixel anti-aliased edge (one GUI unit is ≥ one pixel). */
    private const val EDGE_MARGIN = 1f
}
