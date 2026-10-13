package dev.ilgax.venus.client.ui.render.gpu

import kotlin.math.ceil
import kotlin.math.floor

/**
 * Splits a shape's quad into a plain middle and the strips around it that still need the shape
 * shader. Only the strips (corners, edges, borders, shadow falloff) pay for the per-pixel
 * distance maths; the middle, where every pixel is fully inside the shape, becomes an ordinary
 * GUI fill.
 *
 * ```
 * ┌────────────────┐
 * │      top       │
 * ├────┬──────┬────┤
 * │left│middle│right
 * ├────┴──────┴────┤
 * │     bottom     │
 * └────────────────┘
 * ```
 *
 * The middle snaps inward to whole GUI units so it lines up with vanilla fills; the strips share
 * its exact edges, so the pieces tile the quad without gaps or double-blended seams.
 */
internal object ShapeBands {
    /** Axis-aligned rectangle in GUI units. */
    data class Rect(
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
    ) {
        val width: Float get() = x1 - x0
        val height: Float get() = y1 - y0
    }

    /** The quad cut into strips for the shader and a whole-unit [middle] for a plain fill. */
    data class Split(
        val middle: Rect,
        val strips: List<Rect>,
    )

    /**
     * Middles narrower or shorter than this aren't worth the extra pieces: small shapes such as
     * buttons and dots stay one quad.
     */
    const val MIN_MIDDLE = 12f

    /**
     * Cuts [quad] around the middle of the shape [shapeX], [shapeY], [shapeWidth] × [shapeHeight],
     * keeping [inset] GUI units of every shape edge in the strips. Returns null when the middle
     * would be too small to bother.
     */
    fun split(
        quad: Rect,
        shapeX: Float,
        shapeY: Float,
        shapeWidth: Float,
        shapeHeight: Float,
        inset: Float,
    ): Split? {
        val mx0 = ceil(shapeX + inset)
        val my0 = ceil(shapeY + inset)
        val mx1 = floor(shapeX + shapeWidth - inset)
        val my1 = floor(shapeY + shapeHeight - inset)
        if (mx1 - mx0 < MIN_MIDDLE || my1 - my0 < MIN_MIDDLE) return null
        val middle = Rect(mx0, my0, mx1, my1)
        val strips =
            listOf(
                Rect(quad.x0, quad.y0, quad.x1, my0),
                Rect(quad.x0, my1, quad.x1, quad.y1),
                Rect(quad.x0, my0, mx0, my1),
                Rect(mx1, my0, quad.x1, my1),
            )
        return Split(middle, strips)
    }
}
