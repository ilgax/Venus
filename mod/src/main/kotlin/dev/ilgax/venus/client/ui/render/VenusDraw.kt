package dev.ilgax.venus.client.ui.render

import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.core.lerp
import dev.ilgax.venus.client.ui.render.font.VenusFonts
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Reusable native Minecraft drawing helpers for the Venus UI kit.
 * Every method is stateless; callers pass a [GuiGraphicsExtractor] and integer
 * coordinates. Rounded shapes are rasterized as a handful of horizontal spans
 * so they stay crisp at every GUI scale without textures.
 */
object VenusDraw {
    /** Drawing units per GUI pixel for curves, from the Smooth corners setting (1 = plain GUI pixels). */
    internal fun pixelScale(): Int = VenusEffects.corners.pixelScale(UiRuntime.guiScale())

    fun rect(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        color: Int,
    ) {
        g.fill(bounds.x, bounds.y, bounds.right, bounds.bottom, color)
    }

    fun rect(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
    ) {
        g.fill(x, y, x + width, y + height, color)
    }

    fun border(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        color: Int = VenusTheme.BORDER,
    ) {
        g.outline(bounds.x, bounds.y, bounds.width, bounds.height, color)
    }

    fun border(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int = VenusTheme.BORDER,
    ) {
        g.outline(x, y, width, height, color)
    }

    fun panel(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        fill: Int = VenusTheme.SURFACE,
        border: Int = VenusTheme.BORDER,
    ) {
        rect(g, bounds, fill)
        border(g, bounds, border)
    }

    // ------------------------------------------------------------------
    // Rounded geometry
    // ------------------------------------------------------------------

    /**
     * Horizontal inset of row [row] (0 = outermost) of a corner with [radius].
     * Shared by fills and outlines so they rasterize identically.
     */
    internal fun cornerInset(
        radius: Int,
        row: Int,
    ): Int {
        if (radius <= 0 || row >= radius) return 0
        val dy = radius - row - 0.5f
        val dx = sqrt((radius * radius - dy * dy).coerceAtLeast(0f))
        return (radius - dx).roundToInt().coerceIn(0, radius)
    }

    private fun effectiveRadius(
        width: Int,
        height: Int,
        radius: Int,
    ): Int = radius.coerceAtMost(minOf(width, height) / 2).coerceAtLeast(0)

    /**
     * Runs [block] in screen-pixel space: one unit is one physical pixel instead of
     * one GUI pixel. At GUI scale 3 a 5px corner drawn in GUI pixels is a coarse
     * staircase; drawn here it gets 15 rows and reads as a real curve.
     */
    internal inline fun inScreenPixels(
        g: GuiGraphicsExtractor,
        scale: Int,
        block: () -> Unit,
    ) {
        val pose = UiRuntime.pose(g)
        pose.pushMatrix()
        pose.scale(1f / scale, 1f / scale)
        try {
            block()
        } finally {
            pose.popMatrix()
        }
    }

    /** Filled rectangle with rounded corners. */
    fun roundRect(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        radius: Int = VenusTheme.RADIUS,
    ) {
        if (width <= 0 || height <= 0) return
        val r = effectiveRadius(width, height, radius)
        if (r == 0) {
            g.fill(x, y, x + width, y + height, color)
            return
        }
        if (GpuShapes.available()) {
            GpuShapes.rect(g, x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(), r.toFloat(), color)
            return
        }
        val s = VenusDraw.pixelScale()
        if (s > 1) {
            inScreenPixels(g, s) {
                val (px, py, pw, ph, pr) = listOf(x * s, y * s, width * s, height * s, r * s)
                // Rows with the same inset merge into one band: far fewer GUI elements.
                var row = 0
                while (row < pr) {
                    val inset = cornerInset(pr, row)
                    var end = row + 1
                    while (end < pr && cornerInset(pr, end) == inset) end++
                    g.fill(px + inset, py + row, px + pw - inset, py + end, color)
                    g.fill(px + inset, py + ph - end, px + pw - inset, py + ph - row, color)
                    row = end
                }
                g.fill(px, py + pr, px + pw, py + ph - pr, color)
            }
            return
        }
        guiRoundRect(g, x, y, width, height, color, r)
    }

    /** [roundRect] rasterized in GUI pixels; cheaper, for soft shapes where curve precision doesn't show. */
    private fun guiRoundRect(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        radius: Int,
    ) {
        if (width <= 0 || height <= 0) return
        val r = effectiveRadius(width, height, radius)
        var row = 0
        while (row < r) {
            val inset = cornerInset(r, row)
            var end = row + 1
            while (end < r && cornerInset(r, end) == inset) end++
            g.fill(x + inset, y + row, x + width - inset, y + end, color)
            g.fill(x + inset, y + height - end, x + width - inset, y + height - row, color)
            row = end
        }
        g.fill(x, y + r, x + width, y + height - r, color)
    }

    fun roundRect(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        color: Int,
        radius: Int = VenusTheme.RADIUS,
    ) = roundRect(g, bounds.x, bounds.y, bounds.width, bounds.height, color, radius)

    /** Rounded rectangle filled with a vertical gradient ([top] → [bottom]). */
    fun roundGradient(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        top: Int,
        bottom: Int,
        radius: Int = VenusTheme.RADIUS,
    ) {
        val (x, y, width, height) = bounds
        if (width <= 0 || height <= 0) return
        val r = effectiveRadius(width, height, radius)
        if (r > 0 && GpuShapes.available()) {
            GpuShapes.rect(g, x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(), r.toFloat(), top, bottom)
            return
        }
        val s = VenusDraw.pixelScale()
        if (s > 1 && r > 0) {
            inScreenPixels(g, s) {
                val (px, py, pw, ph, pr) = listOf(x * s, y * s, width * s, height * s, r * s)
                val pspan = (ph - 1).coerceAtLeast(1).toFloat()
                for (row in 0 until pr) {
                    val inset = cornerInset(pr, row)
                    g.fill(px + inset, py + row, px + pw - inset, py + row + 1, blendArgb(top, bottom, row / pspan))
                    val bottomRow = ph - row - 1
                    g.fill(px + inset, py + bottomRow, px + pw - inset, py + bottomRow + 1, blendArgb(top, bottom, bottomRow / pspan))
                }
                if (ph > pr * 2) {
                    g.fillGradient(
                        px,
                        py + pr,
                        px + pw,
                        py + ph - pr,
                        blendArgb(top, bottom, pr / pspan),
                        blendArgb(
                            top,
                            bottom,
                            (ph - pr - 1) / pspan,
                        ),
                    )
                }
            }
            return
        }
        val span = (height - 1).coerceAtLeast(1).toFloat()
        for (row in 0 until r) {
            val inset = cornerInset(r, row)
            g.fill(x + inset, y + row, x + width - inset, y + row + 1, blendArgb(top, bottom, row / span))
            val bottomRow = height - row - 1
            g.fill(x + inset, y + bottomRow, x + width - inset, y + bottomRow + 1, blendArgb(top, bottom, bottomRow / span))
        }
        if (height > r * 2) {
            g.fillGradient(
                x,
                y + r,
                x + width,
                y + height - r,
                blendArgb(top, bottom, r / span),
                blendArgb(
                    top,
                    bottom,
                    (height - r - 1) / span,
                ),
            )
        }
    }

    /** One-pixel outline that follows [roundRect]'s silhouette exactly. */
    fun roundOutline(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        radius: Int = VenusTheme.RADIUS,
    ) {
        if (width <= 1 || height <= 1) return
        val r = effectiveRadius(width, height, radius)
        if (r == 0) {
            g.outline(x, y, width, height, color)
            return
        }
        if (GpuShapes.available()) {
            GpuShapes.rect(g, x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(), r.toFloat(), 0, border = color, borderWidth = 1f)
            return
        }
        val s = VenusDraw.pixelScale()
        if (s > 1 && r > 1) {
            inScreenPixels(g, s) { screenOutline(g, x * s, y * s, width * s, height * s, r * s, s, color) }
            return
        }
        val right = x + width
        val bottom = y + height
        // Straight edges
        g.fill(x + cornerInset(r, 0), y, right - cornerInset(r, 0), y + 1, color)
        g.fill(x + cornerInset(r, 0), bottom - 1, right - cornerInset(r, 0), bottom, color)
        g.fill(x, y + r, x + 1, bottom - r, color)
        g.fill(right - 1, y + r, right, bottom - r, color)
        // Stair-stepped corners
        for (row in 1 until r) {
            val inset = cornerInset(r, row)
            val span = (cornerInset(r, row - 1) - inset).coerceAtLeast(1)
            g.fill(x + inset, y + row, x + inset + span, y + row + 1, color)
            g.fill(right - inset - span, y + row, right - inset, y + row + 1, color)
            g.fill(x + inset, bottom - row - 1, x + inset + span, bottom - row, color)
            g.fill(right - inset - span, bottom - row - 1, right - inset, bottom - row, color)
        }
    }

    fun roundOutline(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        color: Int,
        radius: Int = VenusTheme.RADIUS,
    ) = roundOutline(g, bounds.x, bounds.y, bounds.width, bounds.height, color, radius)

    /**
     * A [thickness]-wide rounded ring in screen pixels: each corner row is the outer
     * curve minus the inner one, so no pixel is painted twice (matters for alpha).
     */
    private fun screenOutline(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        thickness: Int,
        color: Int,
    ) {
        val right = x + width
        val bottom = y + height

        // (outer, inner) insets for a corner row; inner = -1 means the row is solid edge.
        fun insets(row: Int): Pair<Int, Int> {
            val outer = cornerInset(radius, row)
            val innerRow = row - thickness
            if (innerRow < 0) return outer to -1
            return outer to (thickness + cornerInset(radius - thickness, innerRow)).coerceAtLeast(outer)
        }

        var row = 0
        while (row < radius) {
            val (outer, inner) = insets(row)
            var end = row + 1
            while (end < radius && insets(end) == outer to inner) end++
            if (inner < 0) {
                g.fill(x + outer, y + row, right - outer, y + end, color)
                g.fill(x + outer, bottom - end, right - outer, bottom - row, color)
            } else if (inner > outer) {
                g.fill(x + outer, y + row, x + inner, y + end, color)
                g.fill(right - inner, y + row, right - outer, y + end, color)
                g.fill(x + outer, bottom - end, x + inner, bottom - row, color)
                g.fill(right - inner, bottom - end, right - outer, bottom - row, color)
            }
            row = end
        }
        g.fill(x, y + radius, x + thickness, bottom - radius, color)
        g.fill(right - thickness, y + radius, right, bottom - radius, color)
    }

    /** Rounded card: fill (optionally a top-to-bottom gradient into [fillBottom]) plus a hairline border. */
    fun card(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        fill: Int = VenusTheme.SURFACE,
        border: Int = VenusTheme.BORDER,
        radius: Int = VenusTheme.RADIUS,
        fillBottom: Int = fill,
    ) {
        val (x, y, width, height) = bounds
        if (width <= 0 || height <= 0) return
        val r = effectiveRadius(width, height, radius)
        box(g, x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(), r.toFloat(), fill, fillBottom, border)
    }

    /**
     * Rounded box at fractional GUI coordinates: a fill from [fill] to [fillEnd] (top to bottom,
     * or left to right when [horizontal]) with a [borderWidth] border painted over it. On the GPU
     * path it is one smooth shape, so it can glide between pixels while it animates; the fill path
     * snaps it to whole GUI pixels.
     */
    fun box(
        g: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        fill: Int,
        fillEnd: Int = fill,
        border: Int = 0,
        borderWidth: Float = 1f,
        horizontal: Boolean = false,
        glass: Float = 0f,
    ) {
        if (width <= 0f || height <= 0f) return
        if (GpuShapes.available()) {
            GpuShapes.rect(
                g,
                x,
                y,
                width,
                height,
                radius,
                fill,
                fillEnd,
                border,
                if (border ushr 24 ==
                    0
                ) {
                    0f
                } else {
                    borderWidth
                },
                glass,
                horizontal,
            )
            return
        }
        val b =
            Bounds(x.roundToInt(), y.roundToInt(), (x + width).roundToInt() - x.roundToInt(), (y + height).roundToInt() - y.roundToInt())
        if (b.width <= 0 || b.height <= 0) return
        val r = effectiveRadius(b.width, b.height, radius.roundToInt())
        when {
            fill == fillEnd -> roundRect(g, b, fill, r)
            !horizontal -> roundGradient(g, b, fill, fillEnd, r)
            else -> {
                // Rounded caps in the end colours around a straight horizontal gradient.
                val cap = r.coerceAtMost(b.width / 2)
                roundRect(g, b.x, b.y, cap * 2, b.height, fill, r)
                roundRect(g, b.right - cap * 2, b.y, cap * 2, b.height, fillEnd, r)
                hGradient(g, Bounds(b.x + cap, b.y, b.width - cap * 2, b.height), fill, fillEnd)
            }
        }
        if (border ushr 24 != 0 && borderWidth > 0f) roundOutline(g, b, border, r)
    }

    /**
     * Rounded card with a faint top highlight that reads as a lit glass edge.
     * Use for primary containers (modules, modals, the main window).
     */
    fun glassCard(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        fill: Int = VenusTheme.SURFACE,
        border: Int = VenusTheme.BORDER,
        radius: Int = VenusTheme.RADIUS,
    ) {
        card(g, bounds, fill, border, radius)
        val inset = radius.coerceAtLeast(2) + 2
        if (VenusEffects.glow && bounds.width > inset * 2) {
            hGradient3(
                g,
                Bounds(bounds.x + inset, bounds.y, bounds.width - inset * 2, 1),
                withAlpha(VenusTheme.TEXT, 0f),
                withAlpha(VenusTheme.TEXT, 0.10f),
                withAlpha(VenusTheme.TEXT, 0f),
            )
        }
    }

    /**
     * Soft drop shadow / glow: concentric rounded rings with falling alpha.
     * [spread] is the blur radius in pixels; [strength] the peak alpha 0..1.
     */
    fun shadow(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        spread: Int = 10,
        strength: Float = 0.45f,
        color: Int = 0xFF000000.toInt(),
        radius: Int = VenusTheme.RADIUS,
        offsetY: Int = 3,
    ) {
        if (spread <= 0 || strength <= 0f) return
        // A soft blur needs neither curve precision nor a ring per pixel: a few stacked,
        // faint rounded fills at GUI resolution fall off the same way for a fraction of
        // the draw calls (each fill is a GUI element, and they add up fast).
        val layers = VenusEffects.shadowLayers.coerceAtMost(spread)
        if (layers <= 0) return
        if (GpuShapes.available()) {
            // One quad with a smooth falloff; peak strength matches the stacked layers.
            GpuShapes.shadow(
                g,
                bounds.x.toFloat(),
                (bounds.y + offsetY).toFloat(),
                bounds.width.toFloat(),
                bounds.height.toFloat(),
                radius.toFloat(),
                withAlpha(color, strength * 0.55f),
                spread.toFloat(),
            )
            return
        }
        val alpha = (strength * 0.55f / layers).coerceIn(0f, 1f)
        for (k in layers downTo 1) {
            val grow = spread * k / layers
            guiRoundRect(
                g,
                bounds.x - grow,
                bounds.y - grow + offsetY,
                bounds.width + grow * 2,
                bounds.height + grow * 2,
                withAlpha(color, alpha),
                radius + grow,
            )
        }
    }

    /** Filled circle centered on ([cx], [cy]). */
    fun disc(
        g: GuiGraphicsExtractor,
        cx: Int,
        cy: Int,
        radius: Int,
        color: Int,
    ) {
        if (radius <= 0) return
        roundRect(g, cx - radius, cy - radius, radius * 2, radius * 2, color, radius)
    }

    /** Disc with a vertical two-tone gradient (top → bottom). */
    fun gradientDisc(
        g: GuiGraphicsExtractor,
        cx: Int,
        cy: Int,
        radius: Int,
        top: Int,
        bottom: Int,
    ) {
        if (radius <= 0) return
        val size = radius * 2
        if (GpuShapes.available()) {
            val d = size.toFloat()
            GpuShapes.rect(g, (cx - radius).toFloat(), (cy - radius).toFloat(), d, d, radius.toFloat(), top, bottom)
            return
        }
        for (row in 0 until size) {
            val fromEdge = if (row < radius) row else size - row - 1
            val inset = cornerInset(radius, fromEdge)
            val color = blendArgb(top, bottom, row / (size - 1f).coerceAtLeast(1f))
            g.fill(cx - radius + inset, cy - radius + row, cx + radius - inset, cy - radius + row + 1, color)
        }
    }

    /** Pill (fully rounded ends). */
    fun pill(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        color: Int,
    ) = roundRect(g, bounds, color, bounds.height / 2)

    // ------------------------------------------------------------------
    // Lines & gradients
    // ------------------------------------------------------------------

    /**
     * Horizontal separator line, 1px tall.
     */
    fun hSeparator(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        color: Int = VenusTheme.BORDER,
    ) {
        g.fill(x, y, x + width, y + 1, color)
    }

    fun vSeparator(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        height: Int,
        color: Int = VenusTheme.BORDER,
    ) {
        g.fill(x, y, x + 1, y + height, color)
    }

    /** Hairline that fades out at both ends — softer than a hard rule. */
    fun fadedSeparator(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        color: Int = VenusTheme.BORDER_BRIGHT,
    ) {
        hGradient3(g, Bounds(x, y, width, 1), withAlpha(color, 0f), color, withAlpha(color, 0f))
    }

    /**
     * Subtle vertical gradient. Used sparingly for top bars / headers, never
     * as decorative clutter.
     */
    fun vGradient(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        top: Int,
        bottom: Int,
    ) {
        g.fillGradient(bounds.x, bounds.y, bounds.right, bounds.bottom, top, bottom)
    }

    /**
     * Horizontal gradient rasterized as vertical slices. [step] trades
     * smoothness for draw calls on wide areas.
     */
    fun hGradient(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        left: Int,
        right: Int,
        step: Int = 2,
    ) {
        if (bounds.width <= 0 || bounds.height <= 0) return
        // One vertical-gradient quad turned on its side, instead of a fill per slice:
        // each fill is a separate GUI element, and hundreds of them cost real frame time.
        // [step] is kept for callers but no longer needed.
        val pose = UiRuntime.pose(g)
        pose.pushMatrix()
        pose.translate(bounds.right.toFloat(), bounds.y.toFloat())
        pose.rotate((Math.PI / 2).toFloat())
        g.fillGradient(0, 0, bounds.height, bounds.width, right, left)
        pose.popMatrix()
    }

    /** Three-stop horizontal gradient (left → mid → right). */
    fun hGradient3(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        left: Int,
        mid: Int,
        right: Int,
        step: Int = 2,
    ) {
        val half = bounds.width / 2
        hGradient(g, Bounds(bounds.x, bounds.y, half, bounds.height), left, mid, step)
        hGradient(g, Bounds(bounds.x + half, bounds.y, bounds.width - half, bounds.height), mid, right, step)
    }

    /** Thin accent stroke: gold fading into rose — the Venus signature. */
    fun accentStroke(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        alpha: Float = 1f,
    ) {
        hGradient(g, bounds, withAlpha(VenusTheme.ACCENT, alpha), withAlpha(VenusTheme.ACCENT_2, alpha))
    }

    /**
     * Status dot — small filled circle.
     */
    fun statusDot(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        color: Int,
        size: Int = 6,
    ) {
        roundRect(g, x, y, size, size, color, size / 2)
    }

    /**
     * Status dot with an expanding, fading halo. [pulse] in 0..1 drives the halo.
     */
    fun pulseDot(
        g: GuiGraphicsExtractor,
        cx: Int,
        cy: Int,
        color: Int,
        pulse: Float,
        radius: Int = 3,
    ) {
        if (GpuShapes.available()) {
            // The halo grows smoothly instead of a whole pixel at a time.
            val halo = radius + 1 + pulse * 4f
            box(g, cx - halo, cy - halo, halo * 2, halo * 2, halo, withAlpha(color, 0.28f * (1f - pulse)))
            box(g, cx - radius - 1f, cy - radius - 1f, radius * 2 + 2f, radius * 2 + 2f, radius + 1f, withAlpha(color, 0.25f))
            box(g, cx - radius.toFloat(), cy - radius.toFloat(), radius * 2f, radius * 2f, radius.toFloat(), color)
            return
        }
        val haloRadius = radius + 1 + (pulse * 4).roundToInt()
        disc(g, cx, cy, haloRadius, withAlpha(color, 0.28f * (1f - pulse)))
        disc(g, cx, cy, radius + 1, withAlpha(color, 0.25f))
        disc(g, cx, cy, radius, color)
    }

    /**
     * Horizontal progress bar. [progress] in 0..1.
     */
    fun progressBar(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        progress: Float,
        fill: Int = VenusTheme.ACCENT,
        track: Int = VenusTheme.RAISED,
    ) {
        val r = bounds.height / 2
        roundRect(g, bounds, track, r)
        val p = progress.coerceIn(0f, 1f)
        val fillW = (bounds.width * p).toInt().coerceAtLeast(0)
        if (fillW > 0) {
            roundRect(g, bounds.x, bounds.y, fillW.coerceAtLeast(bounds.height.coerceAtMost(bounds.width)), bounds.height, fill, r)
        }
    }

    /** Progress bar whose fill is the gold→rose accent gradient. */
    fun gradientProgress(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        progress: Float,
        track: Int = VenusTheme.RAISED,
    ) {
        roundRect(g, bounds, track, bounds.height / 2)
        val p = progress.coerceIn(0f, 1f)
        if (GpuShapes.available()) {
            // One shape with a left-to-right gradient, sized to the exact fraction.
            if (p <= 0f) return
            val w = (bounds.width * p).coerceAtLeast(minOf(bounds.height, bounds.width).toFloat())
            val h = bounds.height.toFloat()
            box(
                g,
                bounds.x.toFloat(),
                bounds.y.toFloat(),
                w,
                h,
                h / 2f,
                VenusTheme.ACCENT,
                blendArgb(VenusTheme.ACCENT, VenusTheme.ACCENT_2, p),
                horizontal = true,
            )
            return
        }
        val fillW = (bounds.width * p).roundToInt()
        if (fillW <= 0) return
        val fillBounds = Bounds(bounds.x, bounds.y, fillW.coerceAtLeast(bounds.height), bounds.height)
        if (bounds.height <= 2) {
            hGradient(g, fillBounds, VenusTheme.ACCENT, VenusDraw.blendArgb(VenusTheme.ACCENT, VenusTheme.ACCENT_2, p))
        } else {
            roundRect(g, fillBounds, VenusTheme.ACCENT, bounds.height / 2)
            val inner = Bounds(fillBounds.x + bounds.height / 2, fillBounds.y, fillBounds.width - bounds.height, fillBounds.height)
            hGradient(g, inner, VenusTheme.ACCENT, blendArgb(VenusTheme.ACCENT, VenusTheme.ACCENT_2, p))
            roundRect(
                g,
                fillBounds.right - bounds.height,
                fillBounds.y,
                bounds.height,
                bounds.height,
                blendArgb(VenusTheme.ACCENT, VenusTheme.ACCENT_2, p),
                bounds.height / 2,
            )
        }
    }

    /**
     * Ping/connection bar — N segments lit by [bars] (0..[segments]).
     */
    fun pingBars(
        g: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        bars: Int,
        segments: Int = 5,
        segmentWidth: Int = 3,
        gap: Int = 1,
        fullHeight: Int = 10,
        onColor: Int = VenusTheme.SUCCESS,
        offColor: Int = VenusTheme.TEXT_DISABLED,
    ) {
        val lit = bars.coerceIn(0, segments)
        for (i in 0 until segments) {
            val segX = x + i * (segmentWidth + gap)
            val segH = (fullHeight * (i + 1) / segments).coerceAtLeast(2)
            val segY = y + (fullHeight - segH)
            val color = if (i < lit) onColor else offColor
            rect(g, segX, segY, segmentWidth, segH, color)
        }
    }

    /**
     * Focus ring drawn around a widget when it holds keyboard focus.
     */
    fun focusOutline(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        color: Int = VenusTheme.ACCENT,
    ) {
        if (GpuShapes.available()) {
            // A crisp ring with a soft glow around it, instead of two stacked hairlines.
            val (x, y, w, h) = bounds
            val r = VenusTheme.RADIUS + 1f
            GpuShapes.shadow(g, x - 1f, y - 1f, w + 2f, h + 2f, r, withAlpha(color, 0.35f), 3f, cutout = true)
            box(g, x - 1f, y - 1f, w + 2f, h + 2f, r, 0, border = color)
            return
        }
        roundOutline(g, bounds.x - 2, bounds.y - 2, bounds.width + 4, bounds.height + 4, withAlpha(color, 0.35f), VenusTheme.RADIUS + 2)
        roundOutline(g, bounds.x - 1, bounds.y - 1, bounds.width + 2, bounds.height + 2, color, VenusTheme.RADIUS + 1)
    }

    /**
     * Hover overlay blended at [t] (0..1) — used by widgets for fade in.
     */
    fun hoverOverlay(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        t: Float,
        color: Int = VenusTheme.HOVER,
    ) {
        if (t <= 0f) return
        roundRect(g, bounds, withAlpha(color, t))
    }

    // ------------------------------------------------------------------
    // Text
    // ------------------------------------------------------------------

    fun text(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
        color: Int = VenusTheme.TEXT,
        shadow: Boolean = false,
    ) {
        g.text(font, text, x, y, color, shadow)
    }

    fun text(
        g: GuiGraphicsExtractor,
        font: Font,
        text: Component,
        x: Int,
        y: Int,
        color: Int = VenusTheme.TEXT,
        shadow: Boolean = false,
    ) {
        g.text(font, text, x, y, color, shadow)
    }

    /**
     * Text drawn at a fractional [scale] (e.g. 1.5 for headline numbers).
     * Coordinates are the unscaled top-left.
     */
    fun scaledText(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
        scale: Float,
        color: Int = VenusTheme.TEXT,
        shadow: Boolean = false,
    ) {
        if (scale == 1f) {
            g.text(font, text, x, y, color, shadow)
            return
        }
        val pose = UiRuntime.pose(g)
        pose.pushMatrix()
        pose.translate(x.toFloat(), y.toFloat())
        pose.scale(scale, scale)
        // A Venus font rasterised for the larger size, so the glyphs aren't just magnified.
        g.text(VenusFonts.scaled(font, scale), text, 0, 0, color, shadow)
        pose.popMatrix()
    }

    /** Small uppercase, letter-spaced label used for section headers. */
    fun eyebrow(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
        color: Int = VenusTheme.TEXT_MUTED,
    ): Int {
        var cx = x
        for (ch in text.uppercase()) {
            val s = ch.toString()
            g.text(font, s, cx, y, color, false)
            cx += font.width(s) + 1
        }
        return cx - x
    }

    fun eyebrowWidth(
        font: Font,
        text: String,
    ): Int = text.uppercase().sumOf { font.width(it.toString()) + 1 }

    fun textCentered(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        bounds: Bounds,
        color: Int = VenusTheme.TEXT,
        shadow: Boolean = false,
    ) {
        val w = font.width(text)
        g.text(font, text, bounds.x + (bounds.width - w) / 2, bounds.y + (bounds.height - font.lineHeight) / 2 + 1, color, shadow)
    }

    fun textCenteredX(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        centerX: Int,
        y: Int,
        color: Int = VenusTheme.TEXT,
        shadow: Boolean = false,
    ) {
        val w = font.width(text)
        g.text(font, text, centerX - w / 2, y, color, shadow)
    }

    /**
     * Left-aligned text truncated with ellipsis if it exceeds [maxWidth].
     */
    fun textTruncated(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
        maxWidth: Int,
        color: Int = VenusTheme.TEXT,
        shadow: Boolean = false,
    ): String {
        val fullW = font.width(text)
        if (fullW <= maxWidth) {
            g.text(font, text, x, y, color, shadow)
            return text
        }
        val ellipsis = "..."
        val ellipsisW = font.width(ellipsis)
        val limit = maxWidth - ellipsisW
        if (limit <= 0) {
            g.text(font, ellipsis, x, y, color, shadow)
            return ellipsis
        }
        var end = text.length
        while (end > 0 && font.width(text.substring(0, end)) > limit) end--
        val truncated = text.substring(0, end) + ellipsis
        g.text(font, truncated, x, y, color, shadow)
        return truncated
    }

    /**
     * Right-aligned text.
     */
    fun textRight(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        rightX: Int,
        y: Int,
        color: Int = VenusTheme.TEXT,
        shadow: Boolean = false,
    ) {
        val w = font.width(text)
        g.text(font, text, rightX - w, y, color, shadow)
    }

    // ------------------------------------------------------------------
    // Chips & badges
    // ------------------------------------------------------------------

    /** Pill-shaped tag with tinted fill. Returns the drawn width. */
    fun chip(
        g: GuiGraphicsExtractor,
        font: Font,
        label: String,
        x: Int,
        y: Int,
        color: Int,
        height: Int = font.lineHeight + 5,
    ): Int {
        val w = font.width(label) + 12
        val b = Bounds(x, y, w, height)
        card(g, b, withAlpha(color, 0.16f), withAlpha(color, 0.38f), height / 2)
        g.text(font, label, x + 6, y + (height - font.lineHeight) / 2 + 1, color, false)
        return w
    }

    fun chipWidth(
        font: Font,
        label: String,
    ): Int = font.width(label) + 12

    // ------------------------------------------------------------------
    // Color
    // ------------------------------------------------------------------

    /**
     * Interpolated color for hover/press fades. [from]→[to] by [t] (0..1) on
     * RGB channels; alpha taken from [to].
     */
    fun blendColor(
        from: Int,
        to: Int,
        t: Float,
    ): Int {
        val tt = t.coerceIn(0f, 1f)
        val r = lerp((from shr 16) and 0xFF, (to shr 16) and 0xFF, tt)
        val gr = lerp((from shr 8) and 0xFF, (to shr 8) and 0xFF, tt)
        val b = lerp(from and 0xFF, to and 0xFF, tt)
        val a = (to shr 24) and 0xFF
        return (a shl 24) or (r shl 16) or (gr shl 8) or b
    }

    /** Full ARGB interpolation, alpha included. */
    fun blendArgb(
        from: Int,
        to: Int,
        t: Float,
    ): Int {
        val tt = t.coerceIn(0f, 1f)
        val a = lerp((from ushr 24) and 0xFF, (to ushr 24) and 0xFF, tt)
        val r = lerp((from shr 16) and 0xFF, (to shr 16) and 0xFF, tt)
        val gr = lerp((from shr 8) and 0xFF, (to shr 8) and 0xFF, tt)
        val b = lerp(from and 0xFF, to and 0xFF, tt)
        return (a shl 24) or (r shl 16) or (gr shl 8) or b
    }

    /** Replace [color]'s alpha with [alpha] (0..1) multiplied by its own alpha. */
    fun withAlpha(
        color: Int,
        alpha: Float,
    ): Int {
        val base = ((color ushr 24) and 0xFF) / 255f
        val a = (base * alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    // ------------------------------------------------------------------
    // Tooltips
    // ------------------------------------------------------------------

    /**
     * Standard tooltip rectangle + text drawn at [x], [y]. Caller ensures the
     * tooltip fits on screen (the screen clips to its bounds anyway).
     */
    fun tooltip(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
    ) = tooltip(g, font, listOf(text), x, y)

    fun tooltip(
        g: GuiGraphicsExtractor,
        font: Font,
        lines: List<String>,
        x: Int,
        y: Int,
    ) {
        if (lines.isEmpty()) return
        val pad = VenusSpacing.SM
        val w = (lines.maxOf { font.width(it) }) + pad * 2
        val h = font.lineHeight * lines.size + pad * 2
        val tx = x.coerceAtLeast(0)
        val ty = (y - h).coerceAtLeast(0)
        val b = Bounds(tx, ty, w, h)
        shadow(g, b, spread = 6, strength = 0.5f)
        card(g, b, VenusTheme.RAISED, VenusTheme.BORDER_BRIGHT)
        lines.forEachIndexed { i, line ->
            g.text(font, line, tx + pad, ty + pad + i * font.lineHeight, VenusTheme.TEXT, false)
        }
    }
}
