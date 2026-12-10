package dev.ilgax.venus.client.ui.compose.node

import dev.ilgax.venus.client.ui.core.lerp
import kotlin.math.roundToInt

/** Colour maths on ARGB ints for composables; the same formulas as `VenusDraw`, without Minecraft. */
object Colors {
    /** [color] with its alpha multiplied by [alpha] (0..1). */
    fun withAlpha(
        color: Int,
        alpha: Float,
    ): Int {
        val base = ((color ushr 24) and 0xFF) / 255f
        val a = (base * alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    /** Blends the RGB of [from] toward [to] by [t] (0..1); the alpha is taken from [to]. */
    fun blend(
        from: Int,
        to: Int,
        t: Float,
    ): Int {
        val tt = t.coerceIn(0f, 1f)
        val r = lerp((from shr 16) and 0xFF, (to shr 16) and 0xFF, tt)
        val g = lerp((from shr 8) and 0xFF, (to shr 8) and 0xFF, tt)
        val b = lerp(from and 0xFF, to and 0xFF, tt)
        val a = (to shr 24) and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
