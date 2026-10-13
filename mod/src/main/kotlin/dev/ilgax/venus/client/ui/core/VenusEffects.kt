package dev.ilgax.venus.client.ui.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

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

/**
 * Client-wide effects settings. They live outside UI profiles on purpose: what a
 * machine can afford doesn't change with the layout you pick. Stored in
 * `config/venus/ui-settings.json`.
 */
internal object VenusEffects {
    @Serializable
    private data class Settings(
        val effects: EffectsConfig = EffectsConfig(),
        val palette: VenusPalette = VenusPalette.DUSK,
    )

    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }
    private var loaded = false

    var config: EffectsConfig = EffectsConfig()
        private set

    /** Light or dark: Venus at dusk (default) or Venus at dawn. */
    var palette: VenusPalette = VenusPalette.DUSK
        private set

    val corners: CornerQuality get() = config.corners
    val smoothGraphs: Boolean get() = config.smoothGraphs
    val shadowLayers: Int get() = config.shadows.layers
    val glow: Boolean get() = config.glow
    val gpuShapes: Boolean get() = config.gpuShapes

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val saved = runCatching { json.decodeFromString(Settings.serializer(), Files.readString(file())) }.getOrDefault(Settings())
        config = saved.effects
        palette = saved.palette
    }

    fun applyPreset(level: EffectsLevel) = set(EffectsConfig.of(level))

    fun set(next: EffectsConfig) {
        loaded = true
        if (next == config) return
        config = next
        save()
    }

    fun setPalette(next: VenusPalette) {
        loaded = true
        if (next == palette) return
        palette = next
        save()
    }

    private fun save() {
        runCatching {
            val target = file()
            Files.createDirectories(target.parent)
            Files.writeString(target, json.encodeToString(Settings.serializer(), Settings(config, palette)))
        }
    }

    /** Test hook: forget the loaded value so the next [ensureLoaded] reads the file again. */
    internal fun resetForTest() {
        loaded = false
        config = EffectsConfig()
        palette = VenusPalette.DUSK
    }

    private fun file(): Path =
        UiRuntime
            .gameDirectory()
            .resolve("config")
            .resolve("venus")
            .resolve("ui-settings.json")
}
