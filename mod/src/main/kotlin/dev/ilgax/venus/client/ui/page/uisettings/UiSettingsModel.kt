package dev.ilgax.venus.client.ui.page.uisettings

import dev.ilgax.venus.client.ui.core.CornerQuality
import dev.ilgax.venus.client.ui.core.EffectsConfig
import dev.ilgax.venus.client.ui.core.ShadowLevel
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.layout.PanelSize
import dev.ilgax.venus.client.ui.page.SettingsParts

/** A line of text with the colour of the dot before it. */
data class SettingsLine(
    val text: String,
    val color: Int,
)

/** Which GPU paths are drawing this frame; a switch that would do nothing meanwhile is hidden. */
data class GpuSupport(
    val shapes: Boolean,
    val graphs: Boolean,
)

/** Whether a typeface can be drawn now: shipped with Venus or downloaded, still to fetch, on its way or failed. */
sealed interface FaceStatus {
    data object Missing : FaceStatus

    data class Downloading(
        val progress: Float,
    ) : FaceStatus

    data object Ready : FaceStatus

    data class Failed(
        val reason: String,
    ) : FaceStatus
}

/** One Advanced switch of the Effects card. */
enum class EffectSwitch(
    val label: String,
) {
    GPU_SHAPES("GPU shapes"),
    CORNERS("Smooth corners"),
    GRAPHS("Smooth graphs"),
    SHADOWS("Shadows"),
    GLOWS("Glows"),
    ;

    /** The choices; GPU shadows are one smooth falloff whatever the level, so only on and off remain. */
    fun options(gpu: GpuSupport): List<String> =
        when (this) {
            CORNERS -> CornerQuality.entries.map { it.label }
            SHADOWS -> if (gpu.shapes) UiSettingsModel.OFF_ON else ShadowLevel.entries.map { it.label }
            else -> UiSettingsModel.OFF_ON
        }

    /** The index of the current choice in [options]. */
    fun selected(
        config: EffectsConfig,
        gpu: GpuSupport,
    ): Int =
        when (this) {
            GPU_SHAPES -> config.gpuShapes.toIndex()
            CORNERS -> config.corners.ordinal
            GRAPHS -> config.smoothGraphs.toIndex()
            SHADOWS -> if (gpu.shapes) (config.shadows != ShadowLevel.OFF).toIndex() else config.shadows.ordinal
            GLOWS -> config.glow.toIndex()
        }

    /** The config after choosing option [index]. */
    fun apply(
        config: EffectsConfig,
        index: Int,
        gpu: GpuSupport,
    ): EffectsConfig =
        when (this) {
            GPU_SHAPES -> config.copy(gpuShapes = index == 1)
            CORNERS -> config.copy(corners = CornerQuality.entries[index])
            GRAPHS -> config.copy(smoothGraphs = index == 1)
            SHADOWS -> {
                val level =
                    when {
                        !gpu.shapes -> ShadowLevel.entries[index]
                        index == 0 -> ShadowLevel.OFF
                        else -> config.shadows.takeIf { it != ShadowLevel.OFF } ?: ShadowLevel.FULL
                    }
                config.copy(shadows = level)
            }
            GLOWS -> config.copy(glow = index == 1)
        }

    /** True while "Reduce motion and glow" holds this off, whatever the switch is set to. */
    fun overridden(reduceEffects: Boolean): Boolean = reduceEffects && this == GLOWS

    /** False while the switch would do nothing, e.g. a fill-drawing setting while GPU shapes draw everything. */
    fun shown(gpu: GpuSupport): Boolean =
        when (this) {
            CORNERS -> !gpu.shapes
            GRAPHS -> !gpu.graphs
            else -> true
        }

    private fun Boolean.toIndex(): Int = if (this) 1 else 0
}

/**
 * The Settings overview's decisions that need no screen: the wording and colours of the status lines,
 * which Advanced switches show, and how the cards size and sit. Both the classic and the Compose
 * Settings page use it, so they stay in step.
 */
object UiSettingsModel {
    val OFF_ON = listOf("Off", "On")
    val FONT_CHOICES = listOf("Venus", "Minecraft")

    /** "Auto" (follow Minecraft) then each scale Venus can run at. */
    fun scaleChoices(scales: List<Int>): List<String> = listOf("Auto") + scales.map { it.toString() }

    /** What a previewed scale means: its number, the room it leaves, and how the panel lays out in it. */
    fun scaleCaption(preview: ScalePreview): String {
        val layout =
            when (PanelSize.of(preview.width)) {
                PanelSize.WIDE -> "full sidebar"
                PanelSize.MEDIUM -> "icon sidebar"
                PanelSize.NARROW -> "pages on top"
            }
        return "Scale ${preview.scale} · ${preview.width} x ${preview.height} · $layout"
    }

    const val LABEL_WIDTH = 48
    val ROW_HEIGHT: Int get() = 22 + VenusDimensions.GROW
    const val ROW_GAP = Space.XS
    val ROWS_HEIGHT: Int get() = ROW_HEIGHT * 4 + ROW_GAP * 3
    const val GEAR_SIZE = 22
    const val GEAR_GAP = Space.XS
    const val CARD_PAD = Space.MD
    const val HEADER_ROW = 32
    const val DETAILS_HEIGHT = 34
    val BUTTON_HEIGHT: Int get() = 22 + VenusDimensions.GROW
    const val BUTTON_GAP = Space.MD
    const val COMPACT_BUTTON_WIDTH = 110
    const val BUTTON_WIDTH = 150
    const val PROFILE_WIDTH = 420
    const val CARD_GAP = Space.MD
    const val FULL_INSET = Space.MD
    val EFFECTS_CLOSED_HEIGHT: Int get() = 94 + ROW_GAP + ROW_HEIGHT
    val SWITCH_STEP: Int get() = ROW_HEIGHT + ROW_GAP
    const val EFFECTS_MIN_WIDTH = 240
    const val EFFECTS_MAX_WIDTH = 360
    const val SWITCH_WIDTH = 150
    const val SCROLL_STEP = 20
    const val ADVANCED_WIDTH = 90
    const val ADVANCED_HEIGHT = 16
    const val ADVANCED_GAP = Space.SM

    /** The margin around the cards: a whole page leaves one, a card in a dashboard cell fills it. */
    fun inset(parts: SettingsParts): Int = if (parts == SettingsParts.FULL) FULL_INSET else 0

    /** Width of the profile card in an area [areaWidth] wide. */
    fun profileWidth(
        parts: SettingsParts,
        areaWidth: Int,
    ): Int = if (parts == SettingsParts.FULL) minOf(areaWidth, PROFILE_WIDTH) else areaWidth

    /** Width of the Theme, Font and Scale pickers: up to 140, leaving room for the gear beside the Font picker. */
    fun pickerWidth(cardWidth: Int): Int = minOf(140, cardWidth - CARD_PAD * 2 - LABEL_WIDTH - GEAR_GAP - GEAR_SIZE)

    /** The profile card's height: header, status lines unless [compact], the pickers, then Customize unless it sits in the header. */
    fun profileHeight(compact: Boolean): Int {
        val details = if (compact) 0 else DETAILS_HEIGHT
        val button = if (compact) 0 else BUTTON_GAP + BUTTON_HEIGHT
        return CARD_PAD * 2 + HEADER_ROW + details + ROWS_HEIGHT + button
    }

    /** A short area drops the status lines and moves the button into the header. */
    fun compact(areaHeight: Int): Boolean = areaHeight < profileHeight(compact = false)

    /** The profile card's height: a whole page never makes it taller than the page, a cell it fills. */
    fun profileCardHeight(
        parts: SettingsParts,
        areaHeight: Int,
        compact: Boolean,
    ): Int =
        if (parts == SettingsParts.FULL) {
            minOf(areaHeight, profileHeight(compact))
        } else {
            maxOf(areaHeight, profileHeight(compact))
        }

    /** The Effects card sits beside the profile card when there is room, otherwise below it. */
    fun effectsBeside(
        parts: SettingsParts,
        areaWidth: Int,
        cardWidth: Int,
    ): Boolean = parts == SettingsParts.FULL && areaWidth - cardWidth - CARD_GAP >= EFFECTS_MIN_WIDTH

    /** The Effects card's width: what is left beside the profile card (at most 360), or the profile card's when stacked. */
    fun effectsWidth(
        beside: Boolean,
        areaWidth: Int,
        cardWidth: Int,
    ): Int = if (beside) minOf(areaWidth - cardWidth - CARD_GAP, EFFECTS_MAX_WIDTH) else cardWidth

    /** The Effects card's content height with [shown] switches listed when [open]. */
    fun effectsHeight(
        open: Boolean,
        shown: Int,
    ): Int = if (open) EFFECTS_CLOSED_HEIGHT + ADVANCED_GAP + shown * SWITCH_STEP - ROW_GAP else EFFECTS_CLOSED_HEIGHT

    /** The Effects card's height: a whole page sizes it to its content, a cell fills it. */
    fun effectsCardHeight(
        parts: SettingsParts,
        areaHeight: Int,
        open: Boolean,
        shown: Int,
    ): Int =
        if (parts == SettingsParts.EFFECTS) {
            maxOf(effectsHeight(open, shown), areaHeight)
        } else {
            effectsHeight(open, shown)
        }

    /** Width of an Advanced switch's control. */
    fun switchWidth(cardWidth: Int): Int = minOf(SWITCH_WIDTH, cardWidth / 2)

    /** Width of the Customize button: a third of the card at most when it shares the header. */
    fun customizeWidth(
        cardWidth: Int,
        compact: Boolean,
    ): Int = if (compact) minOf(COMPACT_BUTTON_WIDTH, cardWidth / 3) else minOf(BUTTON_WIDTH, cardWidth - CARD_PAD * 2)

    /** The readability check: good, the worst problem, or the worst and a count of the others. */
    fun readability(warnings: List<String>): SettingsLine {
        val text =
            when (warnings.size) {
                0 -> "Theme readability looks good"
                1 -> warnings.first()
                else -> "${warnings.first()} · ${warnings.size - 1} more"
            }
        return SettingsLine(text, if (warnings.isEmpty()) VenusTheme.SUCCESS else VenusTheme.WARNING)
    }

    /** The motion state, with the colour of its dot. */
    fun motion(
        reduced: Boolean,
        scale: Float,
    ): SettingsLine =
        SettingsLine(
            if (reduced) "Animations off" else "Animations on · ${"%.1f".format(scale)}x",
            if (reduced) VenusTheme.TEXT_DISABLED else VenusTheme.ACCENT,
        )

    // ---- Font settings ----

    const val FONT_POPUP_WIDTH = 420
    const val FONT_POPUP_MIN_WIDTH = 300
    const val FONT_ROW_HEIGHT = 24
    const val FONT_CAPTION_HEIGHT = 16
    const val FONT_NOTE_HEIGHT = 22
    const val FONT_COLUMN_GAP = 18
    const val FONT_HEADER_HEIGHT = 30
    const val FONT_POPUP_PAD = Space.MD
    const val FONT_POPUP_MARGIN = Space.SM
    const val FONT_NOTE = "Fonts other than Mona Sans and Neon download when first picked."

    /** The font popup's height with [rows] faces in its taller column. */
    fun fontPopupHeight(rows: Int): Int =
        FONT_HEADER_HEIGHT + FONT_CAPTION_HEIGHT + rows * FONT_ROW_HEIGHT + FONT_NOTE_HEIGHT + FONT_POPUP_PAD * 2

    /** The font popup's width in a page [areaWidth] wide. */
    fun fontPopupWidth(areaWidth: Int): Int = minOf(FONT_POPUP_WIDTH, areaWidth - FONT_POPUP_MARGIN * 2)

    /** Whether the font popup fits inside a page [areaWidth] by [areaHeight]; if not, the screen opens its own. */
    fun fontPopupFits(
        areaWidth: Int,
        areaHeight: Int,
        rows: Int,
    ): Boolean = fontPopupWidth(areaWidth) >= FONT_POPUP_MIN_WIDTH && fontPopupHeight(rows) <= areaHeight - FONT_POPUP_MARGIN * 2

    /** What a face's row says at its right. */
    fun faceStatusText(
        status: FaceStatus,
        selected: Boolean,
    ): String =
        when (status) {
            is FaceStatus.Downloading -> "${(status.progress * 100).toInt()}%"
            is FaceStatus.Failed -> "Retry"
            FaceStatus.Missing -> ""
            FaceStatus.Ready -> if (selected) "In use" else ""
        }

    fun faceStatusColor(status: FaceStatus): Int =
        when (status) {
            is FaceStatus.Failed -> VenusTheme.DANGER
            is FaceStatus.Downloading, FaceStatus.Missing -> VenusTheme.ACCENT
            FaceStatus.Ready -> VenusTheme.TEXT_MUTED
        }
}
