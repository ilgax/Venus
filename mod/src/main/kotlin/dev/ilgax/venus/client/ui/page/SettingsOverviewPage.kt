package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.CornerQuality
import dev.ilgax.venus.client.ui.core.EffectsConfig
import dev.ilgax.venus.client.ui.core.EffectsLevel
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.ShadowLevel
import dev.ilgax.venus.client.ui.core.UiThemeRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusPalette
import dev.ilgax.venus.client.ui.core.VenusScale
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Settings overview: the active UI profile at a glance — theme and font pickers,
 * readability check, motion state — the entry point to the editor, and the
 * machine-wide Effects card (presets plus an Advanced section of individual switches).
 */
class SettingsOverviewPage(
    private val profileName: () -> String,
    private val onCustomize: () -> Unit,
    /** The whole page, or just one of its cards when the page is built from separate modules. */
    private val parts: SettingsParts = SettingsParts.FULL,
    /** Re-applies the theme after the Dusk/Dawn choice changes. */
    private val onThemeChange: () -> Unit = {},
    /** Opens the font settings popup (the gear beside the Font picker). */
    private val onFontSettings: () -> Unit = {},
) : VenusPageContract {
    /** One Advanced switch: its label, choices, current choice, and how a choice updates the config. */
    private class Switch(
        val label: String,
        val options: () -> List<String>,
        val selected: (EffectsConfig) -> Int,
        val apply: (EffectsConfig, Int) -> EffectsConfig,
        /** False while the switch would do nothing, e.g. a fill-drawing setting while GPU shapes draw everything. */
        val shown: () -> Boolean = { true },
    ) {
        val thumb = SegmentThumb()
        var segments: List<Bounds> = emptyList()
    }

    private val switches =
        listOf(
            Switch("GPU shapes", { OFF_ON }, { if (it.gpuShapes) 1 else 0 }, { c, i -> c.copy(gpuShapes = i == 1) }),
            Switch(
                "Smooth corners",
                { CornerQuality.entries.map { it.label } },
                { it.corners.ordinal },
                { c, i -> c.copy(corners = CornerQuality.entries[i]) },
                { !GpuShapes.available() },
            ),
            Switch(
                "Smooth graphs",
                { OFF_ON },
                { if (it.smoothGraphs) 1 else 0 },
                { c, i -> c.copy(smoothGraphs = i == 1) },
                { !GpuShapes.graphsAvailable() },
            ),
            // GPU shadows are one smooth falloff whatever the level, so only on and off remain.
            Switch(
                "Shadows",
                { if (GpuShapes.available()) OFF_ON else ShadowLevel.entries.map { it.label } },
                { if (GpuShapes.available()) (if (it.shadows == ShadowLevel.OFF) 0 else 1) else it.shadows.ordinal },
                { c, i ->
                    val level =
                        when {
                            !GpuShapes.available() -> ShadowLevel.entries[i]
                            i == 0 -> ShadowLevel.OFF
                            else -> c.shadows.takeIf { it != ShadowLevel.OFF } ?: ShadowLevel.FULL
                        }
                    c.copy(shadows = level)
                },
            ),
            Switch("Glows", { OFF_ON }, { if (it.glow) 1 else 0 }, { c, i -> c.copy(glow = i == 1) }),
        )

    private fun shownSwitches(): List<Switch> = switches.filter { it.shown() }

    private var viewport = Bounds(0, 0, 0, 0)
    private var bounds = Bounds(0, 0, 0, 0)
    private var scroll = 0
    private var card = Bounds(0, 0, 0, 0)
    private var effectsCard = Bounds(0, 0, 0, 0)
    private var customizeBounds = Bounds(0, 0, 0, 0)
    private var presetBounds = Bounds(0, 0, 0, 0)
    private var advancedBounds = Bounds(0, 0, 0, 0)
    private var presetSegments: List<Bounds> = emptyList()
    private var themeSegments: List<Bounds> = emptyList()
    private val themeThumb = SegmentThumb()
    private var fontSegments: List<Bounds> = emptyList()
    private val fontThumb = SegmentThumb()
    private var fontGearBounds = Bounds(0, 0, 0, 0)
    private var scaleSegments: List<Bounds> = emptyList()
    private val scaleThumb = SegmentThumb()
    private val presetThumb = SegmentThumb()
    private val hovers = HoverSet()
    private var advancedOpen = false
    private var laidOutSwitches = 0
    private var compactCard = false

    override fun layout(contentBounds: Bounds) {
        viewport = contentBounds
        relayout()
    }

    /** Lays the cards out from the current [scroll]; the page scrolls when the cards outgrow it. */
    private fun relayout() {
        // As a module the grid cell is the card; as a whole page the cards sit inside a margin.
        bounds = viewport.inset(if (parts == SettingsParts.FULL) 12 else 0).translate(0, -scroll)
        val width = if (parts == SettingsParts.FULL) minOf(bounds.width, 420) else bounds.width
        // A short grid cell drops the status lines and moves the button into the header.
        compactCard = bounds.height < cardHeight(width, compact = false)
        val height = cardHeight(width, compactCard)
        card =
            when (parts) {
                SettingsParts.FULL -> Bounds(bounds.x, bounds.y, width, minOf(bounds.height, height))
                SettingsParts.PROFILE -> Bounds(bounds.x, bounds.y, width, maxOf(bounds.height, height))
                SettingsParts.EFFECTS -> Bounds(bounds.x, bounds.y, 0, 0)
            }
        customizeBounds =
            if (card.width == 0) {
                Bounds(0, 0, 0, 0)
            } else if (compactCard) {
                val w = minOf(COMPACT_BUTTON_WIDTH, card.width / 3)
                Bounds(card.right - 14 - w, card.y + 12, w, 22)
            } else {
                Bounds(card.x + 14, card.y + height - 14 - 22, minOf(150, card.width - 28), 22)
            }
        layoutEffects()
    }

    /** Width of the Theme and Font pickers: up to 140, leaving room for the gear beside the Font picker. */
    private fun pickerWidth(width: Int): Int = minOf(140, width - 28 - 48 - GEAR_GAP - GEAR_SIZE)

    /** The profile card's height: its content, the pickers, then the Customize button unless it sits in the header. */
    private fun cardHeight(
        width: Int,
        compact: Boolean,
    ): Int = pickersTop(compact) + (20 + ROW_STEP * 2) + (if (compact) 0 else 10 + 22) + 14

    /** Top of the Theme row: below the header, plus the status lines unless [compact]. */
    private fun pickersTop(compact: Boolean): Int = if (compact) HEADER_HEIGHT else HEADER_HEIGHT + DETAILS_HEIGHT

    /** The Effects card sits beside the profile card when there's room, otherwise below it. */
    private fun layoutEffects() {
        laidOutSwitches = shownSwitches().size
        val height = if (advancedOpen) effectsOpenHeight() else EFFECTS_HEIGHT
        val besideX = card.right + 12
        effectsCard =
            if (parts == SettingsParts.PROFILE) {
                Bounds(bounds.x, bounds.y, 0, 0)
            } else if (parts == SettingsParts.EFFECTS) {
                Bounds(bounds.x, bounds.y, bounds.width, maxOf(height, bounds.height))
            } else if (bounds.right - besideX >= EFFECTS_MIN_WIDTH) {
                Bounds(besideX, card.y, minOf(bounds.right - besideX, 360), height)
            } else {
                Bounds(card.x, card.bottom + 12, card.width, height)
            }
        presetBounds = Bounds(effectsCard.x + 14, effectsCard.y + 30, effectsCard.width - 28, 20)
        advancedBounds = Bounds(effectsCard.x + 10, presetBounds.bottom + 8, 90, 16)
    }

    private fun maxScroll(): Int = (maxOf(card.bottom, effectsCard.bottom) + 12 + scroll - viewport.bottom).coerceAtLeast(0)

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (!viewport.contains(mouseX, mouseY)) return false
        val next = (scroll - (scrollY * SCROLL_STEP).toInt()).coerceIn(0, maxScroll())
        if (next != scroll) {
            scroll = next
            relayout()
        }
        return true
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        // The Effects card is sized for the switches shown; GPU shapes turning on or off changes how many.
        if (advancedOpen && shownSwitches().size != laidOutSwitches) relayout()
        ScissorStack.with(g, viewport) {
            if (card.width > 0) renderProfileCard(g, font, mouseX, mouseY)
            if (effectsCard.width > 0) renderEffectsCard(g, font, mouseX, mouseY)
        }
    }

    private fun renderProfileCard(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        VenusDraw.glassCard(g, card, VenusTheme.SURFACE, VenusTheme.BORDER)
        if (VenusEffects.glow) {
            VenusDraw.roundGradient(
                g,
                Bounds(card.x + 1, card.y + 1, card.width - 2, 50),
                VenusDraw.withAlpha(VenusTheme.ACCENT, 0.07f),
                VenusDraw.withAlpha(VenusTheme.ACCENT, 0f),
                VenusTheme.RADIUS - 1,
            )
        }
        val x = card.x + 14
        var y = card.y + 14
        VenusIcons.logo(g, x + 9, y + 9, 6)
        VenusDraw.eyebrow(g, font, "UI Profile", x + 26, y, VenusTheme.TEXT_MUTED)
        // In a compact card the Customize button shares the header row with the name.
        val nameWidth = if (compactCard) customizeBounds.x - 8 - (x + 26) else card.width - 54
        VenusDraw.textTruncated(g, font, profileName(), x + 26, y + font.lineHeight + 3, nameWidth, VenusTheme.TEXT, false)
        if (!compactCard) renderDetails(g, font, x, y + 32)
        y = card.y + pickersTop(compactCard)

        // Theme: Venus at dusk (dark, default) or Venus at dawn (light). Saved for this PC.
        VenusDraw.text(g, font, "Theme", x, y + 6, VenusTheme.TEXT_MUTED, false)
        themeSegments =
            VenusControls.segmented(
                g,
                font,
                Bounds(x + 48, y, pickerWidth(card.width), 20),
                VenusPalette.entries.map { it.label },
                VenusEffects.palette.ordinal,
                themeThumb,
                hovers,
                mouseX,
                mouseY,
            )

        // Font, on its own row: Venus' typefaces or Minecraft's, lined up with the Theme picker.
        y += ROW_STEP
        VenusDraw.text(g, font, "Font", x, y + 6, VenusTheme.TEXT_MUTED, false)
        fontSegments =
            VenusControls.segmented(
                g,
                font,
                Bounds(x + 48, y, pickerWidth(card.width), 20),
                FONT_CHOICES,
                if (VenusEffects.fonts) 0 else 1,
                fontThumb,
                hovers,
                mouseX,
                mouseY,
            )
        // The gear opens the font settings popup, where the console's typeface is picked.
        fontGearBounds = Bounds(x + 48 + pickerWidth(card.width) + GEAR_GAP, y, GEAR_SIZE, 20)
        renderGear(g, fontGearBounds, hovers.value("font_gear", fontGearBounds.contains(mouseX, mouseY)))

        // Scale: Venus' own GUI scale while the panel is open, or Auto to follow Minecraft's. Saved for this PC.
        y += ROW_STEP
        VenusDraw.text(g, font, "Scale", x, y + 6, VenusTheme.TEXT_MUTED, false)
        scaleSegments =
            VenusControls.segmented(
                g,
                font,
                Bounds(x + 48, y, pickerWidth(card.width), 20),
                SCALE_CHOICES,
                VenusEffects.guiScale,
                scaleThumb,
                hovers,
                mouseX,
                mouseY,
            )

        VenusControls.button(
            g,
            font,
            customizeBounds,
            "Customize UI",
            hovers.value("customize", customizeBounds.contains(mouseX, mouseY)),
            VenusControls.Style.PRIMARY,
            icon = "edit",
        )
    }

    /** A square button with the gear icon, styled like the segmented picker beside it. */
    private fun renderGear(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        hover: Float,
    ) {
        VenusDraw.card(
            g,
            bounds,
            VenusDraw.blendArgb(VenusTheme.WINDOW, VenusTheme.HOVER, hover),
            VenusDraw.blendColor(VenusTheme.BORDER, VenusTheme.BORDER_BRIGHT, hover),
            VenusTheme.RADIUS,
        )
        val color = VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, hover)
        VenusIcons.draw(g, "gear", bounds.centerX - VenusIcons.SIZE / 2, bounds.centerY - VenusIcons.SIZE / 2, color)
    }

    /** The readability check and the motion state, under the header. */
    private fun renderDetails(
        g: GuiGraphicsExtractor,
        font: Font,
        x: Int,
        top: Int,
    ) {
        var y = top
        val warnings = UiThemeRuntime.contrastWarnings(UiThemeRuntime.current)
        val readability =
            when (warnings.size) {
                0 -> "Theme readability looks good"
                1 -> warnings.first()
                else -> "${warnings.first()} · ${warnings.size - 1} more"
            }
        val readColor = if (warnings.isEmpty()) VenusTheme.SUCCESS else VenusTheme.WARNING
        VenusDraw.statusDot(g, x, y + 1, readColor, 6)
        VenusDraw.textTruncated(g, font, readability, x + 12, y, card.width - 40, readColor, false)
        y += font.lineHeight + 6
        val motion = if (Motion.reduced) "Animations off" else "Animations on · ${"%.1f".format(Motion.scale)}x"
        VenusDraw.statusDot(g, x, y + 1, if (Motion.reduced) VenusTheme.TEXT_DISABLED else VenusTheme.ACCENT, 6)
        VenusDraw.text(g, font, motion, x + 12, y, VenusTheme.TEXT_MUTED, false)
    }

    /**
     * Effects: a machine-wide quality knob. Presets set every switch at once; the
     * Advanced section changes them one by one (the preset then reads as custom).
     */
    private fun renderEffectsCard(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val config = VenusEffects.config
        VenusDraw.glassCard(g, effectsCard, VenusTheme.SURFACE, VenusTheme.BORDER)
        VenusDraw.eyebrow(g, font, "Effects", effectsCard.x + 14, effectsCard.y + 14, VenusTheme.TEXT_MUTED)
        if (config.preset == null) {
            VenusDraw.textRight(g, font, "Custom", effectsCard.right - 14, effectsCard.y + 14, VenusTheme.ACCENT)
        }
        presetSegments =
            VenusControls.segmented(
                g,
                font,
                presetBounds,
                EffectsLevel.entries.map { it.label },
                config.preset?.ordinal ?: -1,
                presetThumb,
                hovers,
                mouseX,
                mouseY,
            )

        val toggleColor = if (advancedBounds.contains(mouseX, mouseY)) VenusTheme.TEXT else VenusTheme.TEXT_MUTED
        VenusDraw.text(
            g,
            font,
            if (advancedOpen) "- Hide advanced" else "+ Advanced",
            advancedBounds.x + 4,
            advancedBounds.centerY - font.lineHeight / 2 + 1,
            toggleColor,
        )
        if (!advancedOpen) return

        var y = advancedBounds.bottom + 8
        val controlW = minOf(SWITCH_WIDTH, effectsCard.width / 2)
        switches.forEach { switch -> if (!switch.shown()) switch.segments = emptyList() }
        shownSwitches().forEach { switch ->
            val row = Bounds(effectsCard.x + 14, y, effectsCard.width - 28, 20)
            VenusDraw.textTruncated(
                g,
                font,
                switch.label,
                row.x,
                row.centerY - font.lineHeight / 2 + 1,
                row.width - controlW - 8,
                VenusTheme.TEXT,
            )
            val control = Bounds(row.right - controlW, row.y, controlW, row.height)
            switch.segments =
                VenusControls.segmented(g, font, control, switch.options(), switch.selected(config), switch.thumb, hovers, mouseX, mouseY)
            y += row.height + 6
        }
    }

    private fun effectsOpenHeight(): Int = EFFECTS_HEIGHT + shownSwitches().size * SWITCH_STEP + 4

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !viewport.contains(mouseX, mouseY)) return false
        themeSegments.forEachIndexed { i, b ->
            if (card.width > 0 && b.contains(mouseX, mouseY)) {
                VenusEffects.setPalette(VenusPalette.entries[i])
                onThemeChange()
                return true
            }
        }
        fontSegments.forEachIndexed { i, b ->
            if (card.width > 0 && b.contains(mouseX, mouseY)) {
                VenusEffects.setFonts(i == 0)
                return true
            }
        }
        scaleSegments.forEachIndexed { i, b ->
            if (card.width > 0 && b.contains(mouseX, mouseY)) {
                VenusEffects.setGuiScale(i)
                VenusScale.reapply()
                return true
            }
        }
        if (card.width > 0 && fontGearBounds.contains(mouseX, mouseY)) {
            onFontSettings()
            return true
        }
        presetSegments.forEachIndexed { i, b ->
            if (b.contains(mouseX, mouseY)) {
                VenusEffects.applyPreset(EffectsLevel.entries[i])
                return true
            }
        }
        if (effectsCard.width > 0 && advancedBounds.contains(mouseX, mouseY)) {
            advancedOpen = !advancedOpen
            relayout()
            scroll = scroll.coerceIn(0, maxScroll())
            relayout()
            return true
        }
        if (advancedOpen) {
            switches.forEach { switch ->
                switch.segments.forEachIndexed { i, b ->
                    if (b.contains(mouseX, mouseY)) {
                        VenusEffects.set(switch.apply(VenusEffects.config, i))
                        return true
                    }
                }
            }
        }
        if (!customizeBounds.contains(mouseX, mouseY)) return false
        onCustomize()
        return true
    }

    internal fun scrolledForTest(): Int = scroll

    internal fun advancedToggleForTest(): Bounds = advancedBounds

    internal fun fontChoicesForTest(): List<Bounds> = fontSegments

    internal fun customizeForTest(): Bounds = customizeBounds

    internal fun fontGearForTest(): Bounds = fontGearBounds

    private companion object {
        val OFF_ON = listOf("Off", "On")
        val FONT_CHOICES = listOf("Venus", "Minecraft")

        // The card header (padding, logo and profile name), then the two status lines.
        const val HEADER_HEIGHT = 46
        const val DETAILS_HEIGHT = 34
        const val COMPACT_BUTTON_WIDTH = 110

        const val GEAR_SIZE = 20
        const val GEAR_GAP = 4
        const val ROW_STEP = 26
        val SCALE_CHOICES = listOf("Auto") + VenusScale.CHOICES.map { it.toString() }
        const val EFFECTS_HEIGHT = 92
        const val SWITCH_STEP = 26
        const val EFFECTS_MIN_WIDTH = 240
        const val SWITCH_WIDTH = 150
        const val SCROLL_STEP = 20
    }
}

/** Which part of Settings a [SettingsOverviewPage] draws. */
enum class SettingsParts {
    FULL,
    PROFILE,
    EFFECTS,
}
