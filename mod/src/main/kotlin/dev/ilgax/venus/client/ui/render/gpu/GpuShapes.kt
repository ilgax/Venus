package dev.ilgax.venus.client.ui.render.gpu

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.render.ChartMath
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

    /**
     * Whether one optional pipeline is usable. A hit is a map lookup; a miss makes Minecraft try to
     * build the pipeline on the spot, so a failure is remembered until the next resource reload
     * instead of being retried every frame.
     */
    private class Gate(
        private val what: String,
        private val pipeline: () -> RenderPipeline,
    ) {
        @Volatile
        var failed = false

        fun ready(): Boolean {
            if (!registered || failed) return false
            val ready = runCatching { RenderSystem.getCompiledPipelineNullable(pipeline()) != null }.getOrDefault(false)
            if (!ready) {
                failed = true
                LOGGER.warn("Venus GPU {} are unavailable; drawing them with fills instead", what)
            }
            return ready
        }
    }

    private val shapes = Gate("shapes") { ShapePipeline.PIPELINE }
    private val graphs = Gate("graphs") { GraphPipeline.PIPELINE }
    private val logos = Gate("logo") { LogoPipeline.PIPELINE }
    private val icons = Gate("icons") { IconPipeline.PIPELINE }

    /** Called once from client init, before the first resource load compiles pipelines. */
    fun register() {
        if (registered) return
        RenderPipelines.registerOptional(ShapePipeline.PIPELINE)
        RenderPipelines.registerOptional(GraphPipeline.PIPELINE)
        RenderPipelines.registerOptional(LogoPipeline.PIPELINE)
        RenderPipelines.registerOptional(IconPipeline.PIPELINE)
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
            Identifier.fromNamespaceAndPath("venus", "gpu_shapes"),
            ResourceManagerReloadListener {
                shapes.failed = false
                graphs.failed = false
                logos.failed = false
                icons.failed = false
            },
        )
        registered = true
    }

    /** True when shapes should go through the GPU path this frame. */
    fun available(): Boolean = VenusEffects.gpuShapes && shapes.ready()

    /** True when graphs should go through the GPU path this frame. */
    fun graphsAvailable(): Boolean = VenusEffects.gpuShapes && graphs.ready()

    /** True when the logo should be drawn by its shader this frame. */
    fun logoAvailable(): Boolean = VenusEffects.gpuShapes && logos.ready()

    /** True when icons with a shader version ([IconPipeline.Kind]) should be drawn by it this frame. */
    fun iconsAvailable(): Boolean = VenusEffects.gpuShapes && icons.ready()

    /** The [kind] icon, [size] GUI units square, centred on ([cx], [cy]), stroked [stroke] GUI units wide. */
    internal fun icon(
        g: GuiGraphicsExtractor,
        kind: IconPipeline.Kind,
        cx: Float,
        cy: Float,
        size: Float,
        color: Int,
        stroke: Float = 1.15f,
    ) {
        if (size <= 0f || color ushr 24 == 0) return
        val pose = Matrix3x2f(UiRuntime.pose(g))
        g.guiRenderState.addGuiElement(IconRenderState(pose, kind, cx, cy, size, color, stroke, g.scissorStack.peek()))
    }

    /**
     * The Venus mark, [size] GUI units square, centred on ([cx], [cy]), in [gold] (the theme
     * accent). [rose] rides along in the vertex format but the one-colour mark doesn't use it.
     * [rise] (0..1) is how much of the line is drawn. [spin] turns it clockwise, in radians.
     */
    fun logo(
        g: GuiGraphicsExtractor,
        cx: Float,
        cy: Float,
        size: Float,
        gold: Int,
        rose: Int,
        rise: Float = 1f,
        spin: Float = 0f,
    ) {
        if (size <= 0f || (gold ushr 24 == 0 && rose ushr 24 == 0)) return
        val pose = Matrix3x2f(UiRuntime.pose(g))
        g.guiRenderState.addGuiElement(LogoRenderState(pose, cx, cy, size, gold, rose, rise, g.scissorStack.peek(), spin))
    }

    /**
     * Area graph through the points ([xs], [ys]) (GUI units, xs increasing): a monotone cubic
     * through the points ([ChartMath.tangents]), an anti-aliased line [lineWidth] thick along it, and an area
     * below it fading from [areaStrength] at [chartTop] to nothing at [floorY]. [colorAt] gives the
     * line colour at a point index; the area uses the same colour.
     */
    fun graph(
        g: GuiGraphicsExtractor,
        xs: FloatArray,
        ys: FloatArray,
        chartTop: Int,
        floorY: Int,
        colorAt: (Int) -> Int,
        lineWidth: Float = 1.2f,
        areaStrength: Float = 0.26f,
    ) {
        if (xs.size < 2 || xs.size != ys.size || floorY <= chartTop) return
        val pose = Matrix3x2f(UiRuntime.pose(g))
        val scissor = g.scissorStack.peek()
        val half = (lineWidth / 2f).coerceIn(0f, ShapeRenderState.MAX_BORDER_WIDTH)
        val height = floorY - chartTop
        val slopes = ChartMath.tangents(xs, ys)
        for (i in 0 until xs.size - 1) {
            val x0 = xs[i]
            val x1 = xs[i + 1]
            if (x1 <= x0) continue
            // The monotone curve stays between its two samples, so the quad only reaches up to the higher one.
            g.guiRenderState.addGuiElement(
                GraphSegmentRenderState(
                    pose = pose,
                    x0 = x0,
                    x1 = x1,
                    top = minOf(ys[i], ys[i + 1]) - half - EDGE_MARGIN,
                    y0 = ys[i],
                    y1 = ys[i + 1],
                    m0 = slopes[i] * (x1 - x0),
                    m1 = slopes[i + 1] * (x1 - x0),
                    colorStart = colorAt(i),
                    colorEnd = colorAt(i + 1),
                    floorY = floorY,
                    chartHeight = height,
                    halfThickness = half,
                    areaStrength = areaStrength,
                    scissor = scissor,
                ),
            )
        }
    }

    /**
     * Rounded rectangle at ([x], [y]) sized [width] × [height] GUI units. The fill blends from
     * [fillTop] to [fillBottom] (left to right when [horizontal]); a [borderWidth] > 0 draws
     * [border] inside the edge, over the fill. [glass] (0..1) adds a top sheen and a rim lit from
     * the top-left.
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
        horizontal: Boolean = false,
    ) {
        if (width <= 0f || height <= 0f) return
        if (fillTop ushr 24 == 0 && fillBottom ushr 24 == 0 && (border ushr 24 == 0 || borderWidth <= 0f)) return
        val r = radius.coerceIn(0f, minOf(width, height) / 2f)
        val bw = borderWidth.coerceIn(0f, ShapeRenderState.MAX_BORDER_WIDTH)
        val light = glass.coerceIn(0f, 1f)
        submit(
            g,
            x,
            y,
            width,
            height,
            EDGE_MARGIN,
            r,
            fillTop,
            fillBottom,
            border,
            bw,
            light,
            // A negative softness tells the shader the gradient runs left to right.
            softness = if (horizontal && fillTop != fillBottom) -ShapeRenderState.MAX_SOFTNESS else 0f,
            // The plain middle is a vertical gradient, so glass and horizontal shapes stay one quad.
            middleInset = if (light > 0f || (horizontal && fillTop != fillBottom)) null else maxOf(r, bw) + 1f,
            middleFill = fillTop ushr 24 != 0 || fillBottom ushr 24 != 0,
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
        val r = radius.coerceIn(0f, minOf(width, height) / 2f)
        submit(
            g,
            x,
            y,
            width,
            height,
            soft + EDGE_MARGIN,
            r,
            color,
            color,
            0,
            0f,
            if (cutout) 1f else 0f,
            soft,
            middleInset = r + 1f,
            middleFill = !cutout,
        )
    }

    /**
     * Adds the shape as shader strips around a plain-fill middle when [middleInset] allows it
     * (see [ShapeBands]), otherwise as one shader quad. Every piece carries the same shape
     * description, so the strips render exactly the pixels the single quad would have.
     */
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
        middleInset: Float?,
        middleFill: Boolean,
    ) {
        val quad = ShapeBands.Rect(x - margin, y - margin, x + width + margin, y + height + margin)
        val split = middleInset?.let { ShapeBands.split(quad, x, y, width, height, it) }
        val pose = Matrix3x2f(UiRuntime.pose(g))
        val scissor = g.scissorStack.peek()
        val pieces = split?.strips ?: listOf(quad)
        for (piece in pieces) {
            if (piece.width <= 0f || piece.height <= 0f) continue
            g.guiRenderState.addGuiElement(
                ShapeRenderState(
                    pose = pose,
                    quadX0 = piece.x0,
                    quadY0 = piece.y0,
                    quadX1 = piece.x1,
                    quadY1 = piece.y1,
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
                    scissor = scissor,
                ),
            )
        }
        if (split != null && middleFill) {
            val middle = split.middle
            // Same straight-alpha vertical blend the shader uses, sampled at the middle's edges.
            val top = lerpArgb(fillTop, fillBottom, (middle.y0 - y) / height)
            val bottom = lerpArgb(fillTop, fillBottom, (middle.y1 - y) / height)
            g.fillGradient(middle.x0.toInt(), middle.y0.toInt(), middle.x1.toInt(), middle.y1.toInt(), top, bottom)
        }
    }

    internal fun lerpArgb(
        from: Int,
        to: Int,
        t: Float,
    ): Int {
        if (from == to) return from
        val f = t.coerceIn(0f, 1f)

        fun channel(shift: Int): Int {
            val a = (from ushr shift) and 0xFF
            val b = (to ushr shift) and 0xFF
            return Math.round(a + (b - a) * f) and 0xFF
        }
        return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** Room around a shape for its half-pixel anti-aliased edge (one GUI unit is ≥ one pixel). */
    private const val EDGE_MARGIN = 1f
}
