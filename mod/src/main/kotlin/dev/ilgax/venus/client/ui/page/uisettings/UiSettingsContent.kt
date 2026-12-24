package dev.ilgax.venus.client.ui.page.uisettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.HoverFade
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Overlay
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.ScrollColumn
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.EffectsLevel
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.TextSize
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.SettingsParts
import dev.ilgax.venus.client.ui.render.font.FontFile
import kotlin.math.roundToInt

private const val LEFT_BUTTON = 0
private const val LOGO_WIDTH = 26
private const val LOGO_HEIGHT = 22
private const val LOGO_CENTER = 9
private const val LOGO_RADIUS = 6
private const val NAME_GAP = Space.XS
private const val STATUS_DOT = 6
private const val STATUS_GAP = Space.SM
private const val GLOW_HEIGHT = 50
private const val GLOW_ALPHA = 0.07f
private const val HEADER_GAP = Space.XS
private const val EFFECTS_HEADER = 16
private const val FONT_HOVER_FILL = 0.7f
private const val CLOSE_WIDTH = 52
private const val CLOSE_HEIGHT = 20
private const val NOTE_GAP = Space.SM
private const val FONT_ROW_INSET = Space.MD
private const val FONT_ROW_PAD = Space.XXS

/**
 * The Settings overview as Compose: the profile card (name, readability and motion lines, the Theme,
 * Font and Scale pickers, Customize) and the Effects card (presets and the Advanced switches), beside
 * each other when there is room, with the font settings popup over them. It looks and behaves like the
 * classic `SettingsOverviewPage`; every decision comes from [state]. [width] and [height] are the
 * page's size in GUI pixels, which decide the cards' sizes, whether the profile card is compact and
 * whether the font popup fits. A short page scrolls.
 */
@Composable
fun UiSettingsContent(
    state: UiSettingsState,
    width: Int,
    height: Int,
    alerts: AlertsCardState? = null,
) {
    val parts = state.parts
    val inset = UiSettingsModel.inset(parts)
    val areaWidth = width - inset * 2
    val areaHeight = height - inset * 2
    Box(Mod.fillMaxSize()) {
        ScrollColumn(Mod.fillMaxSize().padding(inset), scrollStep = UiSettingsModel.SCROLL_STEP) {
            val compact = UiSettingsModel.compact(areaHeight)
            val cardWidth = UiSettingsModel.profileWidth(parts, areaWidth)
            val profileHeight = UiSettingsModel.profileCardHeight(parts, areaHeight, compact)
            val beside = UiSettingsModel.effectsBeside(parts, areaWidth, cardWidth)
            val effectsWidth = UiSettingsModel.effectsWidth(beside, areaWidth, cardWidth)
            val effectsHeight = UiSettingsModel.effectsCardHeight(parts, areaHeight, state.advancedOpen, state.shownSwitches.size)
            when {
                parts == SettingsParts.PROFILE -> ProfileCard(state, cardWidth, profileHeight, compact, width, height)
                parts == SettingsParts.EFFECTS -> EffectsCard(state, effectsWidth, effectsHeight)
                beside ->
                    Row(Mod.fillWidth(), gap = UiSettingsModel.CARD_GAP) {
                        ProfileCard(state, cardWidth, profileHeight, compact, width, height)
                        EffectsCard(state, effectsWidth, effectsHeight)
                    }
                else -> {
                    ProfileCard(state, cardWidth, profileHeight, compact, width, height)
                    Spacer(Mod.height(UiSettingsModel.CARD_GAP))
                    EffectsCard(state, effectsWidth, effectsHeight)
                }
            }
            if (alerts != null && parts == SettingsParts.FULL) {
                Spacer(Mod.height(UiSettingsModel.CARD_GAP))
                val alertsWidth = if (beside) cardWidth + UiSettingsModel.CARD_GAP + effectsWidth else cardWidth
                AlertsCard(alerts, alertsWidth)
            }
        }
        if (state.fontsOpen) FontSettingsOverlay(state, width)
    }
}

// ---- Profile card ----

@Composable
private fun ProfileCard(
    state: UiSettingsState,
    cardWidth: Int,
    cardHeight: Int,
    compact: Boolean,
    pageWidth: Int,
    pageHeight: Int,
) {
    val glow = state.config.glow
    val pickerWidth = UiSettingsModel.pickerWidth(cardWidth)
    val customizeWidth = UiSettingsModel.customizeWidth(cardWidth, compact)
    val preview = state.scalePreview
    Canvas(
        mod = Mod.width(cardWidth).height(cardHeight).padding(UiSettingsModel.CARD_PAD),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.SURFACE, VenusTheme.SURFACE, VenusTheme.BORDER)
            if (glow) {
                val accent = VenusTheme.ACCENT
                scope.canvas.box(
                    b.x + 1,
                    b.y + 1,
                    b.width - 2,
                    GLOW_HEIGHT,
                    VenusTheme.RADIUS - 1,
                    Colors.withAlpha(accent, GLOW_ALPHA),
                    Colors.withAlpha(accent, 0f),
                )
            }
        },
        onDrawOver = { scope -> if (preview != null) drawScalePreview(scope, preview, compact) },
    ) {
        // In a compact card the Customize button shares the header row with the name.
        Row(Mod.fillWidth().height(UiSettingsModel.HEADER_ROW), align = Align.Start) {
            Logo()
            Column(Mod.weight(1f).clip(), gap = NAME_GAP) {
                Eyebrow("UI Profile", VenusTheme.TEXT_MUTED)
                Text(state.profileName, Mod.fillWidth())
            }
            if (compact) CustomizeButton(state, customizeWidth)
        }
        if (!compact) {
            Column(Mod.fillWidth().height(UiSettingsModel.DETAILS_HEIGHT), gap = STATUS_GAP) {
                StatusLine(UiSettingsModel.readability(state.warnings))
                StatusLine(UiSettingsModel.motion(state.motionReduced, state.motionScale), textColor = VenusTheme.TEXT_MUTED)
            }
        }
        Column(Mod.fillWidth(), gap = UiSettingsModel.ROW_GAP) {
            // Theme: Venus at dusk (dark, default) or Venus at dawn (light). Saved for this PC.
            PickerRow("Theme") {
                SegmentedControl(state.paletteLabels, state.palette, state::pickPalette, Mod.width(pickerWidth))
            }
            // Font, on its own row: Venus' typefaces or Minecraft's. The gear opens the font settings.
            PickerRow("Font") {
                SegmentedControl(UiSettingsModel.FONT_CHOICES, if (state.fonts) 0 else 1, state::pickFonts, Mod.width(pickerWidth))
                Spacer(Mod.width(UiSettingsModel.GEAR_GAP))
                GearButton { state.openFonts(pageWidth, pageHeight) }
            }
            // Scale: Venus' own GUI scale while the panel is open, or Auto to follow Minecraft's.
            PickerRow("Scale") {
                SegmentedControl(
                    UiSettingsModel.scaleChoices(state.guiScaleChoices),
                    state.guiScale,
                    state::pickScale,
                    Mod.width(pickerWidth),
                    onPreview = state::previewScale,
                )
            }
            // Text size: Venus' typefaces drawn smaller or larger; lines keep their height.
            PickerRow("Text") {
                SegmentedControl(TextSize.entries.map { it.label }, state.textSize, state::pickTextSize, Mod.width(pickerWidth))
            }
        }
        if (!compact) {
            Spacer(Mod.height(UiSettingsModel.BUTTON_GAP))
            CustomizeButton(state, customizeWidth)
        }
    }
}

/** A button and a line of text at the size [preview] would give them, over the card above the Scale picker. */
private fun drawScalePreview(
    scope: DrawScope,
    preview: ScalePreview,
    compact: Boolean,
) {
    val canvas = scope.canvas
    val b = scope.bounds
    val details = if (compact) 0 else UiSettingsModel.DETAILS_HEIGHT
    val rows = (UiSettingsModel.ROW_HEIGHT + UiSettingsModel.ROW_GAP) * 2
    val height = UiSettingsModel.CARD_PAD + UiSettingsModel.HEADER_ROW + details + rows - Space.SM
    val box = Bounds(b.x + Space.XS, b.y + Space.XS, b.width - Space.XS * 2, height)
    canvas.box(box.x, box.y, box.width, box.height, VenusTheme.RADIUS, VenusTheme.OVERLAY, border = VenusTheme.BORDER_BRIGHT)
    canvas.pushClip(box.x + 1, box.y + 1, box.width - 2, box.height - 2)
    val left = box.x + Space.SM
    canvas.text(UiSettingsModel.scaleCaption(preview), left, box.y + Space.XS, VenusTheme.TEXT_MUTED, box.width - Space.SM * 2)

    fun sized(units: Int): Int = (units * preview.ratio).roundToInt().coerceAtLeast(1)
    val label = "Save"
    val buttonWidth = sized(canvas.width(label) + Space.SM * 2)
    val buttonHeight = sized(canvas.lineHeight + SAMPLE_PAD * 2)
    val top = box.y + Space.XS + canvas.lineHeight
    val y = top + ((box.bottom - top - buttonHeight) / 2).coerceAtLeast(0)
    canvas.box(
        left,
        y,
        buttonWidth,
        buttonHeight,
        sized(VenusTheme.RADIUS),
        Colors.withAlpha(VenusTheme.ACCENT, SAMPLE_FILL),
        border = VenusTheme.ACCENT,
    )
    canvas.scaledText(label, left + sized(Space.SM), y + sized(SAMPLE_PAD), preview.ratio, VenusTheme.ACCENT)
    canvas.scaledText("Text at this size", left + buttonWidth + sized(Space.SM), y + sized(SAMPLE_PAD), preview.ratio, VenusTheme.TEXT)
    canvas.popClip()
}

private const val SAMPLE_PAD = 3
private const val SAMPLE_FILL = 0.2f

@Composable
private fun CustomizeButton(
    state: UiSettingsState,
    buttonWidth: Int,
) {
    Button(
        "Customize UI",
        state::customizeUi,
        Mod.size(buttonWidth, UiSettingsModel.BUTTON_HEIGHT),
        ButtonStyle.Primary,
        icon = "edit",
        horizontalPadding = 0,
    )
}

/** The Venus mark, centred a little in from the left as on the classic card. */
@Composable
private fun Logo() {
    Canvas(
        mod = Mod.size(LOGO_WIDTH, LOGO_HEIGHT),
        onDraw = { scope -> scope.canvas.logo(scope.bounds.x + LOGO_CENTER, scope.bounds.y + LOGO_CENTER, LOGO_RADIUS) },
    )
}

@Composable
private fun StatusLine(
    line: SettingsLine,
    textColor: Int = line.color,
) {
    Row(Mod.fillWidth(), gap = STATUS_GAP, align = Align.Center) {
        Canvas(
            mod = Mod.size(STATUS_DOT, STATUS_DOT),
            onDraw = { scope ->
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, STATUS_DOT, STATUS_DOT, STATUS_DOT / 2, line.color)
            },
        )
        Text(line.text, Mod.weight(1f), textColor)
    }
}

/** A label and its picker on one line. */
@Composable
private fun PickerRow(
    label: String,
    control: @Composable () -> Unit,
) {
    Row(Mod.fillWidth().height(UiSettingsModel.ROW_HEIGHT), align = Align.Center) {
        Text(label, Mod.width(UiSettingsModel.LABEL_WIDTH), VenusTheme.TEXT_MUTED)
        control()
    }
}

/** A square button with the gear icon, styled like the segmented picker beside it. */
@Composable
private fun GearButton(onClick: () -> Unit) {
    val fade = remember { HoverFade() }
    Canvas(
        mod = Mod.size(UiSettingsModel.GEAR_SIZE, UiSettingsModel.GEAR_SIZE).clickable { if (it == LEFT_BUTTON) onClick() }.hoverable(),
        layoutKey = GEAR_KEY,
        onDraw = { scope ->
            val b = scope.bounds
            val hover = fade.update(scope.hovered)
            scope.canvas.box(
                b.x,
                b.y,
                b.width,
                b.height,
                VenusTheme.RADIUS,
                Colors.blend(VenusTheme.WINDOW, VenusTheme.HOVER, hover),
                border = Colors.blend(VenusTheme.BORDER, VenusTheme.BORDER_BRIGHT, hover),
            )
            val color = Colors.blend(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, hover)
            scope.canvas.icon("gear", b.centerX - NodeCanvas.ICON_SIZE / 2, b.centerY - NodeCanvas.ICON_SIZE / 2, color)
        },
    )
}

/** What names the gear button, for tests to find it by. */
const val GEAR_KEY = "settings-font-gear"

// ---- Effects card ----

/**
 * Effects: a machine-wide quality knob. Presets set every switch at once; the Advanced section changes
 * them one by one (the preset then reads as custom).
 */
@Composable
private fun EffectsCard(
    state: UiSettingsState,
    cardWidth: Int,
    cardHeight: Int,
) {
    val config = state.config
    Card(
        Mod.width(cardWidth).height(cardHeight).padding(UiSettingsModel.CARD_PAD),
    ) {
        Row(Mod.fillWidth().height(EFFECTS_HEADER), align = Align.Center) {
            Eyebrow("Effects", VenusTheme.TEXT_MUTED, Mod.weight(1f))
            if (config.preset == null) Text("Custom", Mod, VenusTheme.ACCENT)
        }
        Spacer(Mod.height(HEADER_GAP))
        SegmentedControl(
            EffectsLevel.entries.map { it.label },
            config.preset?.ordinal ?: -1,
            state::pickPreset,
            Mod.fillWidth(),
        )
        Spacer(Mod.height(UiSettingsModel.ROW_GAP))
        // One switch for anyone bothered by motion: animations, the logo's spin, pulsing dots and glows.
        Row(Mod.fillWidth().height(UiSettingsModel.ROW_HEIGHT), align = Align.Center) {
            Text("Reduce motion and glow", Mod.weight(1f).clip())
            Switch(state.reduceEffects, state::pickReduceEffects)
        }
        Spacer(Mod.height(UiSettingsModel.ADVANCED_GAP))
        AdvancedToggle(state)
        if (state.advancedOpen) {
            Spacer(Mod.height(UiSettingsModel.ADVANCED_GAP))
            Column(Mod.fillWidth(), gap = UiSettingsModel.ROW_GAP) {
                state.shownSwitches.forEach { switch -> key(switch) { SwitchRow(state, switch, cardWidth) } }
            }
        }
    }
}

@Composable
private fun AdvancedToggle(state: UiSettingsState) {
    val label = if (state.advancedOpen) "- Hide advanced" else "+ Advanced"
    Canvas(
        mod =
            Mod
                .size(UiSettingsModel.ADVANCED_WIDTH, UiSettingsModel.ADVANCED_HEIGHT)
                .clickable { if (it == LEFT_BUTTON) state.toggleAdvanced() }
                .hoverable(),
        layoutKey = label,
        onDraw = { scope ->
            val b = scope.bounds
            val color = if (scope.hovered) VenusTheme.TEXT else VenusTheme.TEXT_MUTED
            scope.canvas.text(label, b.x + ADVANCED_TEXT_INSET, b.centerY - scope.canvas.lineHeight / 2 + 1, color, b.width)
        },
    )
}

private const val ADVANCED_TEXT_INSET = Space.XS

@Composable
private fun SwitchRow(
    state: UiSettingsState,
    switch: EffectSwitch,
    cardWidth: Int,
) {
    Row(Mod.fillWidth().height(UiSettingsModel.ROW_HEIGHT), align = Align.Center) {
        Text(switch.label, Mod.weight(1f).clip())
        val options = switch.options(state.gpu)
        val selected = switch.selected(state.config, state.gpu)
        if (switch.overridden(state.reduceEffects)) {
            Text("Off: reduce motion", Mod, VenusTheme.TEXT_DISABLED)
        } else if (options == UiSettingsModel.OFF_ON) {
            Switch(selected == 1, { state.pickSwitch(switch, if (it) 1 else 0) })
        } else {
            SegmentedControl(
                options,
                selected,
                { state.pickSwitch(switch, it) },
                Mod.width(UiSettingsModel.switchWidth(cardWidth)),
            )
        }
    }
}

// ---- Font settings ----

/**
 * Font settings, opened from the gear beside the Font picker: the interface typeface on the left, the
 * console's on the right. Faces that don't ship with Venus download the first time they're picked; their
 * row shows the progress meanwhile. A click outside the popup, its Close button or Escape closes it.
 */
@Composable
private fun FontSettingsOverlay(
    state: UiSettingsState,
    pageWidth: Int,
) {
    val rows = maxOf(state.uiFaces.size, state.consoleFaces.size)
    val onKey: (Int, Int) -> Boolean = { key, _ ->
        if (key == Keys.ESCAPE) {
            state.closeFonts()
            true
        } else {
            false
        }
    }
    Overlay(onKey, onClick = state::closeFonts) {
        // The popup handles clicks of its own, so only the scrim around it closes it.
        Card(
            Mod
                .width(UiSettingsModel.fontPopupWidth(pageWidth))
                .height(UiSettingsModel.fontPopupHeight(rows))
                .padding(UiSettingsModel.FONT_POPUP_PAD)
                .clickable { },
            fill = VenusTheme.OVERLAY,
            border = VenusTheme.BORDER_BRIGHT,
            floating = true,
        ) {
            Row(Mod.fillWidth().height(UiSettingsModel.FONT_HEADER_HEIGHT), align = Align.Start) {
                Eyebrow("Fonts", VenusTheme.TEXT, Mod.weight(1f))
                Button("Close", state::closeFonts, Mod.size(CLOSE_WIDTH, CLOSE_HEIGHT), ButtonStyle.Ghost, horizontalPadding = 0)
            }
            Row(Mod.fillWidth(), gap = UiSettingsModel.FONT_COLUMN_GAP) {
                FaceColumn(state, "Interface", state.uiFaces, Mod.weight(1f))
                FaceColumn(state, "Console", state.consoleFaces, Mod.weight(1f))
            }
            Text(UiSettingsModel.FONT_NOTE, Mod.fillWidth().padding(0, NOTE_GAP, 0, 0), VenusTheme.TEXT_DISABLED)
        }
    }
}

@Composable
private fun FaceColumn(
    state: UiSettingsState,
    title: String,
    faces: List<FontFile>,
    mod: Mod,
) {
    Column(mod, gap = FONT_ROW_PAD) {
        Row(Mod.fillWidth().height(UiSettingsModel.FONT_CAPTION_HEIGHT - FONT_ROW_PAD)) {
            Eyebrow(title, VenusTheme.TEXT_MUTED)
        }
        faces.forEach { face -> key(face) { FaceRow(state, face) } }
    }
}

@Composable
private fun FaceRow(
    state: UiSettingsState,
    face: FontFile,
) {
    val selected = state.isSelected(face)
    val status = state.faceStatus(face)
    Canvas(
        mod =
            Mod
                .fillWidth()
                .height(UiSettingsModel.FONT_ROW_HEIGHT - FONT_ROW_PAD)
                .padding(FONT_ROW_INSET, 0)
                .clickable { if (it == LEFT_BUTTON) state.pickFace(face) }
                .hoverable(),
        direction = Direction.Row,
        gap = FONT_ROW_INSET,
        align = Align.Center,
        onDraw = { scope ->
            val b = scope.bounds
            val fill =
                when {
                    selected -> VenusTheme.ACTIVE
                    scope.hovered -> Colors.withAlpha(VenusTheme.HOVER, FONT_HOVER_FILL)
                    else -> 0
                }
            scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, fill)
            if (selected) scope.canvas.box(b.x + 1, b.y + 4, 2, b.height - 8, 1, VenusTheme.ACCENT)
        },
    ) {
        Text(face.label, Mod.weight(1f).clip())
        Text(UiSettingsModel.faceStatusText(status, selected), Mod, UiSettingsModel.faceStatusColor(status))
    }
}
