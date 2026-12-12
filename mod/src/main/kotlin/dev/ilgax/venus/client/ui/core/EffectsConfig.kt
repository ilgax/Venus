package dev.ilgax.venus.client.ui.core

import kotlinx.serialization.Serializable

/** Effects presets; picking one sets every individual switch in [EffectsConfig]. */
@Serializable
enum class EffectsLevel(
    val label: String,
) {
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
}

/** Shadow strength under windows and popups. */
@Serializable
enum class ShadowLevel(
    val label: String,
    val layers: Int,
) {
    OFF("Off", 0),
    LIGHT("Light", 2),
    FULL("Full", 4),
}

/** How finely rounded corners are drawn. */
@Serializable
enum class CornerQuality(
    val label: String,
) {
    OFF("Off"),
    MEDIUM("Medium"),
    FULL("Full"),
    ;

    /** Drawing units per GUI pixel for curves: none, about half the screen resolution, or all of it. */
    fun pixelScale(guiScale: Int): Int =
        when (this) {
            OFF -> 1
            MEDIUM -> ((guiScale + 1) / 2).coerceAtLeast(1)
            FULL -> guiScale.coerceAtLeast(1)
        }
}

/** The individual switches behind the presets, editable under Settings > Advanced. */
@Serializable
data class EffectsConfig(
    /** Rounded corners drawn finer than GUI pixels. */
    val corners: CornerQuality = CornerQuality.FULL,
    /** Graph lines and fills drawn in screen pixels. */
    val smoothGraphs: Boolean = true,
    val shadows: ShadowLevel = ShadowLevel.FULL,
    /** Ambient glows and color washes. */
    val glow: Boolean = true,
    /** Rounded shapes and shadows drawn by a GPU shader: one quad each, smooth at any scale. */
    val gpuShapes: Boolean = true,
) {
    /** The preset these switches match, or null when they've been customized. */
    val preset: EffectsLevel? get() = EffectsLevel.entries.firstOrNull { of(it) == this }

    companion object {
        fun of(level: EffectsLevel): EffectsConfig =
            when (level) {
                EffectsLevel.HIGH -> EffectsConfig()
                EffectsLevel.MEDIUM -> EffectsConfig(corners = CornerQuality.MEDIUM, shadows = ShadowLevel.LIGHT, glow = false)
                EffectsLevel.LOW ->
                    EffectsConfig(
                        corners = CornerQuality.OFF,
                        smoothGraphs = false,
                        shadows = ShadowLevel.OFF,
                        glow = false,
                    )
            }
    }
}
