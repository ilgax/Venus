package dev.ilgax.venus.client.ui.render.gpu

import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.vertex.VertexFormat
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier

/**
 * The render pipeline behind [GpuShapes]: vanilla's GUI pipeline (same uniforms, blending
 * and quad topology) with Venus' shape shaders and a vertex format wide enough to carry a
 * whole shape description per vertex.
 *
 * Only touched once [GpuShapes.register] has run, so JVM tests never build GPU objects.
 */
internal object ShapePipeline {
    /**
     * Each attribute uses a vanilla semantic name so [com.mojang.blaze3d.vertex.BufferBuilder]
     * knows how to write it; the shaders give them their own meaning (see `gui_shape.vsh`).
     */
    val FORMAT: VertexFormat =
        VertexFormat
            .builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("UV1", GpuFormat.RG16_SINT)
            .addAttribute("UV2", GpuFormat.RG16_SINT)
            .addAttribute("UV3", GpuFormat.RG32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGBA8_SNORM)
            .addAttribute("LineWidth", GpuFormat.R32_FLOAT)
            .build()

    private val SHADER: Identifier = Identifier.fromNamespaceAndPath("venus", "core/gui_shape")

    val PIPELINE: RenderPipeline =
        RenderPipeline
            .builder(RenderPipelines.GUI_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("venus", "pipeline/gui_shape"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withVertexBinding(0, FORMAT)
            .build()
}
