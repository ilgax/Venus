package dev.ilgax.venus.client.ui.page.uisettings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.core.EffectsConfig
import dev.ilgax.venus.client.ui.core.EffectsLevel
import dev.ilgax.venus.client.ui.core.TextSize
import dev.ilgax.venus.client.ui.page.SettingsParts
import dev.ilgax.venus.client.ui.render.font.ConsoleFace
import dev.ilgax.venus.client.ui.render.font.FontFile
import dev.ilgax.venus.client.ui.render.font.UiFace

/**
 * What the Settings overview reads from, and changes in, the machine-wide UI settings. In the game this
 * is `VenusEffects`, `UiThemeRuntime`, `Motion`, `GpuShapes` and `FontDownloads`; tests use a fake.
 * Reads must be cheap: [UiSettingsState.poll] makes them every frame.
 */
interface UiSettingsSession {
    /** The names of the themes to pick from (Dusk, Dawn). */
    val paletteLabels: List<String>

    /** Index into [paletteLabels] of the theme in use. */
    val palette: Int

    /** Whether Venus' typefaces are used instead of Minecraft's. */
    val fonts: Boolean

    /** Venus' own GUI scale while its panel is open; 0 follows Minecraft's. */
    val guiScale: Int

    /** The scales offered besides Auto. */
    val guiScaleChoices: List<Int>

    /** The individual effect switches. */
    val config: EffectsConfig

    /** Which GPU paths draw this frame. */
    val gpu: GpuSupport

    val uiFont: UiFace
    val consoleFont: ConsoleFace

    /** Readability problems of the theme in use, worst first. */
    val warnings: List<String>

    /** Whether animations are off. */
    val motionReduced: Boolean

    /** The animation speed. */
    val motionScale: Float

    /** Whether [face] can be drawn yet. */
    fun faceStatus(face: FontFile): FaceStatus

    fun pickPalette(index: Int)

    fun useFonts(on: Boolean)

    /** What picking [choice] (0 is Auto) would do, or null when that can't be told. */
    fun previewScale(choice: Int): ScalePreview? = null

    /** Applies the GUI scale at once. */
    fun applyGuiScale(scale: Int)

    fun applyConfig(config: EffectsConfig)

    fun applyPreset(level: EffectsLevel)

    /** Uses the interface face, switching Venus fonts on, and downloads it when needed. */
    fun pickUiFace(face: UiFace)

    /** Uses the console face and downloads it when needed. */
    fun pickConsoleFace(face: ConsoleFace)

    /** Index into [TextSize] of the size in use. */
    val textSize: Int get() = TextSize.NORMAL.ordinal

    fun pickTextSize(index: Int) {}

    /** Whether motion and glows are off everywhere. */
    val reduceEffects: Boolean get() = false

    fun useReducedEffects(on: Boolean) {}
}

/** A GUI scale not applied yet: [ratio] is how much larger or smaller than now everything gets, [width] by [height] the room left. */
data class ScalePreview(
    val scale: Int,
    val ratio: Float,
    val width: Int,
    val height: Int,
)

/** A plain copy of the page's state, for tests. */
data class UiSettingsSnapshot(
    val palette: Int,
    val fonts: Boolean,
    val guiScale: Int,
    val config: EffectsConfig,
    val advancedOpen: Boolean,
    val fontsOpen: Boolean,
)

/**
 * Everything the Compose Settings overview knows and does, apart from drawing it: the Theme, Font and
 * Scale pickers, the Effects presets and Advanced switches, Customize, and the font settings popup.
 * The fields are Compose state, so the composables read them and recompose when they change; the
 * session is not, so [poll] copies it in each frame.
 */
class UiSettingsState(
    private val session: UiSettingsSession,
    private val profileNameProvider: () -> String,
    private val customize: () -> Unit,
    val parts: SettingsParts = SettingsParts.FULL,
    /** Re-applies the theme after the Dusk/Dawn choice changes. */
    private val themeChanged: () -> Unit = {},
    /** Opens the screen's own font popup, for a page too small to hold one. */
    private val openScreenFonts: () -> Unit = {},
) {
    // ---- What the session says (refreshed by poll) ----
    var profileName by mutableStateOf("")
        private set
    var paletteLabels by mutableStateOf<List<String>>(emptyList())
        private set
    var palette by mutableIntStateOf(0)
        private set
    var fonts by mutableStateOf(true)
        private set
    var guiScale by mutableIntStateOf(0)
        private set
    var guiScaleChoices by mutableStateOf<List<Int>>(emptyList())
        private set
    var config by mutableStateOf(EffectsConfig())
        private set
    var gpu by mutableStateOf(GpuSupport(shapes = false, graphs = false))
        private set
    var uiFont by mutableStateOf(UiFace.MONA_SANS)
        private set
    var consoleFont by mutableStateOf(ConsoleFace.NEON)
        private set
    var warnings by mutableStateOf<List<String>>(emptyList())
        private set
    var motionReduced by mutableStateOf(false)
        private set
    var motionScale by mutableStateOf(1f)
        private set
    var textSize by mutableStateOf(TextSize.NORMAL.ordinal)
        private set
    var reduceEffects by mutableStateOf(false)
        private set

    /** The state of every typeface, kept up to date while the font popup is open. */
    var faceStatuses by mutableStateOf<Map<FontFile, FaceStatus>>(emptyMap())
        private set

    /** The scale held under the pointer, shown at its true size until the pointer is let go. */
    var scalePreview by mutableStateOf<ScalePreview?>(null)
        private set

    // ---- The page itself ----

    /** Whether the Advanced switches are listed. */
    var advancedOpen by mutableStateOf(false)
        private set

    /** Whether the font settings popup is up over the page. */
    var fontsOpen by mutableStateOf(false)
        private set

    /** The Advanced switches that would change something now. */
    val shownSwitches: List<EffectSwitch> get() = EffectSwitch.entries.filter { it.shown(gpu) }

    /** The faces the font popup lists: the interface's, then the console's. */
    val uiFaces: List<UiFace> get() = UiFace.entries
    val consoleFaces: List<ConsoleFace> get() = ConsoleFace.entries
    private val allFaces: List<FontFile> get() = uiFaces + consoleFaces

    // ---- Per frame ----

    /** Copies the session into state. Call once per frame while the page shows. */
    fun poll() {
        val name = profileNameProvider()
        if (name != profileName) profileName = name
        if (session.paletteLabels != paletteLabels) paletteLabels = session.paletteLabels
        if (session.palette != palette) palette = session.palette
        if (session.fonts != fonts) fonts = session.fonts
        if (session.guiScale != guiScale) guiScale = session.guiScale
        if (session.guiScaleChoices != guiScaleChoices) guiScaleChoices = session.guiScaleChoices
        if (session.config != config) config = session.config
        if (session.gpu != gpu) gpu = session.gpu
        if (session.uiFont != uiFont) uiFont = session.uiFont
        if (session.consoleFont != consoleFont) consoleFont = session.consoleFont
        if (session.motionReduced != motionReduced) motionReduced = session.motionReduced
        if (session.motionScale != motionScale) motionScale = session.motionScale
        if (session.textSize != textSize) textSize = session.textSize
        if (session.reduceEffects != reduceEffects) reduceEffects = session.reduceEffects
        // The readability check only shows on the profile card, and it is not free.
        if (parts != SettingsParts.EFFECTS && session.warnings != warnings) warnings = session.warnings
        if (fontsOpen) {
            val now = allFaces.associateWith { session.faceStatus(it) }
            if (now != faceStatuses) faceStatuses = now
        }
    }

    // ---- Profile card ----

    /** Picks the Dusk or Dawn theme and has the theme applied again. */
    fun pickPalette(index: Int) {
        session.pickPalette(index)
        themeChanged()
    }

    /** Picks Venus' typefaces (0) or Minecraft's (1). */
    fun pickFonts(index: Int) = session.useFonts(index == 0)

    /** Picks Venus' GUI scale; 0 is Auto, otherwise the scale itself. */
    fun pickScale(index: Int) = session.applyGuiScale(index)

    /** The pointer holds scale [index], or none any more. */
    fun previewScale(index: Int?) {
        scalePreview = index?.let(session::previewScale)
    }

    /** Picks Small (0), Normal (1) or Large (2) text. */
    fun pickTextSize(index: Int) = session.pickTextSize(index)

    /** Turns motion and glows off everywhere, or back to what the profile and preset say. */
    fun pickReduceEffects(on: Boolean) = session.useReducedEffects(on)

    /** Opens the UI editor. */
    fun customizeUi() = customize()

    // ---- Effects card ----

    fun pickPreset(index: Int) = session.applyPreset(EffectsLevel.entries[index])

    fun toggleAdvanced() {
        advancedOpen = !advancedOpen
    }

    /** Sets Advanced switch [switch] to option [index]. */
    fun pickSwitch(
        switch: EffectSwitch,
        index: Int,
    ) = session.applyConfig(switch.apply(config, index, gpu))

    // ---- Font settings ----

    /**
     * The gear beside the Font picker: opens the font popup over the page when it fits in [areaWidth] by
     * [areaHeight], otherwise has the screen open its own.
     */
    fun openFonts(
        areaWidth: Int,
        areaHeight: Int,
    ) {
        if (UiSettingsModel.fontPopupFits(areaWidth, areaHeight, maxOf(uiFaces.size, consoleFaces.size))) {
            fontsOpen = true
            faceStatuses = allFaces.associateWith { session.faceStatus(it) }
        } else {
            openScreenFonts()
        }
    }

    fun closeFonts() {
        fontsOpen = false
    }

    /** Picking a face uses it at once, downloading it first when needed. */
    fun pickFace(face: FontFile) {
        when (face) {
            is UiFace -> session.pickUiFace(face)
            is ConsoleFace -> session.pickConsoleFace(face)
        }
    }

    /** What a face's row says at its right, and in what colour. */
    fun faceStatus(face: FontFile): FaceStatus = faceStatuses[face] ?: FaceStatus.Ready

    /** Whether [face] is the one in use. */
    fun isSelected(face: FontFile): Boolean =
        when (face) {
            is UiFace -> uiFont == face
            is ConsoleFace -> consoleFont == face
            else -> false
        }

    /** A plain copy of the page's state. */
    fun snapshot(): UiSettingsSnapshot = UiSettingsSnapshot(palette, fonts, guiScale, config, advancedOpen, fontsOpen)
}
