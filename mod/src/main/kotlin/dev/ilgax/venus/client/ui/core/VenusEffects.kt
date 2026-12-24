package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.render.font.ConsoleFace
import dev.ilgax.venus.client.ui.render.font.UiFace
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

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
        /** Mona Sans and Monaspace Neon instead of the Minecraft font. */
        val fonts: Boolean = true,
        /** The interface typeface. */
        val uiFont: UiFace = UiFace.MONA_SANS,
        /** The console typeface. */
        val consoleFont: ConsoleFace = ConsoleFace.NEON,
        /** Venus' own GUI scale while its screens are open; 0 follows Minecraft's. */
        val guiScale: Int = 0,
        val textSize: TextSize = TextSize.NORMAL,
        /** Animations, the logo's spin, pulsing dots and glows off, whatever the profile and preset say. */
        val reduceEffects: Boolean = false,
        /** How far back the Dashboard's trend lines reach. */
        val statsRange: StatsRange = StatsRange.TEN_MINUTES,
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

    /** Venus' own typefaces, or the Minecraft font when off. Saved for this PC. */
    var fonts: Boolean = true
        private set

    /** The interface typeface used while Venus fonts are on. Saved for this PC. */
    var uiFont: UiFace = UiFace.MONA_SANS
        private set

    /** The console's Monaspace family, or Minecraft's font. Saved for this PC. */
    var consoleFont: ConsoleFace = ConsoleFace.NEON
        private set

    /** Venus' own GUI scale while its screens are open, 0 to follow Minecraft. Saved for this PC. */
    var guiScale: Int = 0
        private set

    val corners: CornerQuality get() = config.corners
    val smoothGraphs: Boolean get() = config.smoothGraphs
    val shadowLayers: Int get() = config.shadows.layers
    val glow: Boolean get() = config.glow && !reduceEffects

    /** How large Venus' typefaces are drawn. Saved for this PC. */
    var textSize: TextSize = TextSize.NORMAL
        private set

    /** How far back the Dashboard's trend lines reach. Saved for this PC. */
    var statsRange: StatsRange = StatsRange.TEN_MINUTES
        private set

    /** Motion and glows off everywhere in Venus. Saved for this PC. */
    var reduceEffects: Boolean = false
        private set
    val gpuShapes: Boolean get() = config.gpuShapes

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val saved = runCatching { json.decodeFromString(Settings.serializer(), Files.readString(file())) }.getOrDefault(Settings())
        config = saved.effects
        palette = saved.palette
        fonts = saved.fonts
        consoleFont = saved.consoleFont
        uiFont = saved.uiFont
        guiScale = saved.guiScale.coerceIn(0, MAX_GUI_SCALE)
        textSize = saved.textSize
        reduceEffects = saved.reduceEffects
        statsRange = saved.statsRange
    }

    fun setStatsRange(next: StatsRange) {
        ensureLoaded()
        if (next == statsRange) return
        statsRange = next
        save()
    }

    fun setTextSize(next: TextSize) {
        loaded = true
        if (next == textSize) return
        textSize = next
        save()
    }

    fun setReduceEffects(next: Boolean) {
        loaded = true
        if (next == reduceEffects) return
        reduceEffects = next
        save()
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

    fun setFonts(next: Boolean) {
        loaded = true
        if (next == fonts) return
        fonts = next
        save()
    }

    fun setUiFont(next: UiFace) {
        loaded = true
        if (next == uiFont) return
        uiFont = next
        save()
    }

    fun setConsoleFont(next: ConsoleFace) {
        loaded = true
        if (next == consoleFont) return
        consoleFont = next
        save()
    }

    fun setGuiScale(next: Int) {
        loaded = true
        val value = next.coerceIn(0, MAX_GUI_SCALE)
        if (value == guiScale) return
        guiScale = value
        save()
    }

    private fun save() {
        runCatching {
            val target = file()
            Files.createDirectories(target.parent)
            Files.writeString(
                target,
                json.encodeToString(
                    Settings.serializer(),
                    Settings(config, palette, fonts, uiFont, consoleFont, guiScale, textSize, reduceEffects, statsRange),
                ),
            )
        }
    }

    /** Test hook: forget the loaded value so the next [ensureLoaded] reads the file again. */
    internal fun resetForTest() {
        loaded = false
        config = EffectsConfig()
        palette = VenusPalette.DUSK
        fonts = true
        consoleFont = ConsoleFace.NEON
        uiFont = UiFace.MONA_SANS
        guiScale = 0
        textSize = TextSize.NORMAL
        reduceEffects = false
        statsRange = StatsRange.TEN_MINUTES
    }

    private const val MAX_GUI_SCALE = 4

    private fun file(): Path =
        UiRuntime
            .gameDirectory()
            .resolve("config")
            .resolve("venus")
            .resolve("ui-settings.json")
}
