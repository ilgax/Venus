package dev.ilgax.venus.client.ui.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Global motion settings and frame clock for the Venus UI.
 *
 * [enabled] and [scale] come from the active profile (behavior.animationsEnabled
 * and theme.animationScale). A scale of 0 or disabled animations snap every
 * transition to its end state, which doubles as a reduced-motion mode.
 */
object Motion {
    var enabled: Boolean = true
        internal set
    var scale: Float = 1f
        internal set

    private var lastFrameNanos = 0L

    /** Milliseconds elapsed since the previous [frame] call, clamped to avoid jumps. */
    var deltaMs: Float = 16.667f
        private set

    /** Monotonic UI time in milliseconds; drives ambient loops (pulses, shimmer). */
    val timeMs: Long
        get() = System.nanoTime() / 1_000_000L

    val reduced: Boolean
        get() = !enabled || scale <= 0f

    /** Advance the frame clock. Call once per screen render. */
    fun frame() {
        val now = System.nanoTime()
        deltaMs =
            if (lastFrameNanos == 0L) {
                16.667f
            } else {
                ((now - lastFrameNanos) / 1_000_000f).coerceIn(0f, MAX_FRAME_MS)
            }
        lastFrameNanos = now
    }

    /** Scale a base duration by the profile's animation scale. */
    fun duration(baseMs: Float): Float = if (reduced) 0f else baseMs * scale

    /** Ambient oscillation in 0..1 with the given period; constant 1 when motion is reduced. */
    fun pulse(periodMs: Float): Float {
        if (reduced) return 1f
        val phase = (timeMs % periodMs.toLong()) / periodMs
        return (0.5f - 0.5f * cos(phase * 2f * PI.toFloat()))
    }

    /** Ambient phase in 0..1 with the given period; 0 when motion is reduced. */
    fun phase(periodMs: Float): Float = if (reduced) 0f else (timeMs % periodMs.toLong()) / periodMs

    internal fun configure(
        animationsEnabled: Boolean,
        animationScale: Float,
    ) {
        enabled = animationsEnabled
        scale = animationScale.coerceIn(0f, 4f)
    }

    private const val MAX_FRAME_MS = 100f
}

/**
 * Easing curves. All map 0..1 → 0..1 (back/elastic may overshoot slightly).
 */
object Ease {
    fun linear(t: Float): Float = t.coerceIn(0f, 1f)

    fun outCubic(t: Float): Float {
        val x = 1f - t.coerceIn(0f, 1f)
        return 1f - x * x * x
    }

    fun inOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
    }

    fun outQuint(t: Float): Float {
        val x = 1f - t.coerceIn(0f, 1f)
        return 1f - x * x * x * x * x
    }

    fun outBack(t: Float): Float {
        val x = t.coerceIn(0f, 1f) - 1f
        val c1 = 1.70158f
        val c3 = c1 + 1f
        return 1f + c3 * x * x * x + c1 * x * x
    }

    fun outSine(t: Float): Float = sin(t.coerceIn(0f, 1f) * PI.toFloat() / 2f)
}

/**
 * Critically-damped follower: smoothly chases a moving target without a fixed
 * duration. Ideal for things whose destination changes mid-flight, like the
 * sliding navigation highlight or a scrolling viewport.
 */
class Smooth(
    initial: Float = 0f,
    private val speed: Float = 14f,
) {
    var value: Float = initial
        private set
    var target: Float = initial

    private var initialized = false

    fun snap(v: Float) {
        value = v
        target = v
        initialized = true
    }

    fun tick(deltaMs: Float = Motion.deltaMs): Float {
        if (!initialized || Motion.reduced) {
            snap(target)
            return value
        }
        val k = 1f - exp(-speed * Motion.scale.coerceAtLeast(0.01f).let { 1f / it } * deltaMs / 1000f)
        value += (target - value) * k
        if (kotlin.math.abs(target - value) < 0.05f) value = target
        return value
    }

    val settled: Boolean
        get() = value == target
}
