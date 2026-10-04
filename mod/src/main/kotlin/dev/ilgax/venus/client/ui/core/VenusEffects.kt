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

/** The individual switches behind the presets, editable under Settings > Advanced. */
@Serializable
data class EffectsConfig(
    /** Rounded corners drawn in screen pixels instead of GUI pixels. */
    val smoothShapes: Boolean = true,
    /** Graph lines and fills drawn in screen pixels. */
    val smoothGraphs: Boolean = true,
    val shadows: ShadowLevel = ShadowLevel.FULL,
    /** Ambient glows and color washes. */
    val glow: Boolean = true,
) {
    /** The preset these switches match, or null when they've been customized. */
    val preset: EffectsLevel? get() = EffectsLevel.entries.firstOrNull { of(it) == this }

    companion object {
        fun of(level: EffectsLevel): EffectsConfig =
            when (level) {
                EffectsLevel.HIGH -> EffectsConfig()
                EffectsLevel.MEDIUM -> EffectsConfig(shadows = ShadowLevel.LIGHT, glow = false)
                EffectsLevel.LOW -> EffectsConfig(smoothShapes = false, smoothGraphs = false, shadows = ShadowLevel.OFF, glow = false)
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

    val smoothShapes: Boolean get() = config.smoothShapes
    val smoothGraphs: Boolean get() = config.smoothGraphs
    val shadowLayers: Int get() = config.shadows.layers
    val glow: Boolean get() = config.glow

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        config =
            runCatching { json.decodeFromString(Settings.serializer(), Files.readString(file())).effects }
                .getOrDefault(EffectsConfig())
    }

    fun applyPreset(level: EffectsLevel) = set(EffectsConfig.of(level))

    fun set(next: EffectsConfig) {
        loaded = true
        if (next == config) return
        config = next
        runCatching {
            val target = file()
            Files.createDirectories(target.parent)
            Files.writeString(target, json.encodeToString(Settings.serializer(), Settings(next)))
        }
    }

    /** Test hook: forget the loaded value so the next [ensureLoaded] reads the file again. */
    internal fun resetForTest() {
        loaded = false
        config = EffectsConfig()
    }

    private fun file(): Path =
        UiRuntime
            .gameDirectory()
            .resolve("config")
            .resolve("venus")
            .resolve("ui-settings.json")
}
