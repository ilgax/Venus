package dev.ilgax.venus.client.ui.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

/** How much visual polish the panel draws; lower levels trade looks for frame time. */
@Serializable
enum class EffectsLevel(
    val label: String,
) {
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
}

/**
 * Client-wide effects setting. It lives outside UI profiles on purpose: what a
 * machine can afford doesn't change with the layout you pick. Stored in
 * `config/venus/ui-settings.json`.
 */
internal object VenusEffects {
    @Serializable
    private data class Settings(
        val effects: EffectsLevel = EffectsLevel.HIGH,
    )

    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }
    private var loaded = false

    var level: EffectsLevel = EffectsLevel.HIGH
        private set

    /** Curves drawn in screen pixels instead of GUI pixels. */
    val smoothShapes: Boolean get() = level != EffectsLevel.LOW

    /** Layers in the soft shadow under windows and popups; 0 means no shadow. */
    val shadowLayers: Int
        get() =
            when (level) {
                EffectsLevel.HIGH -> 4
                EffectsLevel.MEDIUM -> 2
                EffectsLevel.LOW -> 0
            }

    /** Ambient glows and color washes. */
    val glow: Boolean get() = level == EffectsLevel.HIGH

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        level =
            runCatching { json.decodeFromString(Settings.serializer(), Files.readString(file())).effects }
                .getOrDefault(EffectsLevel.HIGH)
    }

    fun set(next: EffectsLevel) {
        loaded = true
        if (next == level) return
        level = next
        runCatching {
            val target = file()
            Files.createDirectories(target.parent)
            Files.writeString(target, json.encodeToString(Settings.serializer(), Settings(next)))
        }
    }

    /** Test hook: forget the loaded value so the next [ensureLoaded] reads the file again. */
    internal fun resetForTest() {
        loaded = false
        level = EffectsLevel.HIGH
    }

    private fun file(): Path =
        UiRuntime
            .gameDirectory()
            .resolve("config")
            .resolve("venus")
            .resolve("ui-settings.json")
}
