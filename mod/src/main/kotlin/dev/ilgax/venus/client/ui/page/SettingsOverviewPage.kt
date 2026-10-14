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
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Settings overview: the active UI profile at a glance — a palette preview,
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
    private val presetThumb = SegmentThumb()
    private val hovers = HoverSet()
    private var advancedOpen = false
    private var laidOutSwitches = 0

    override fun layout(contentBounds: Bounds) {
        viewport = contentBounds
        relayout()
    }

    /** Lays the cards out from the current [scroll]; the page scrolls when the cards outgrow it. */
    private fun relayout() {
        // As a module the grid cell is the card; as a whole page the cards sit inside a margin.
        bounds = viewport.inset(if (parts == SettingsParts.FULL) 12 else 0).translate(0, -scroll)
        card =
            when (parts) {
                SettingsParts.FULL -> Bounds(bounds.x, bounds.y, minOf(bounds.width, 420), minOf(bounds.height, CARD_HEIGHT))
                SettingsParts.PROFILE -> Bounds(bounds.x, bounds.y, bounds.width, maxOf(bounds.height, CARD_HEIGHT))
                SettingsParts.EFFECTS -> Bounds(bounds.x, bounds.y, 0, 0)
            }
        customizeBounds =
            if (card.width == 0) Bounds(0, 0, 0, 0) else Bounds(card.x + 14, card.bottom - 14 - 22, minOf(150, card.width - 28), 22)
        layoutEffects()
    }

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
        VenusDraw.textTruncated(g, font, profileName(), x + 26, y + font.lineHeight + 3, card.width - 54, VenusTheme.TEXT, false)
        y += 32

        // Palette preview: the live theme as a row of swatches.
        val swatches =
            intArrayOf(
                VenusTheme.WINDOW,
                VenusTheme.SURFACE,
                VenusTheme.RAISED,
                VenusTheme.ACCENT,
                VenusTheme.ACCENT_2,
                VenusTheme.SUCCESS,
                VenusTheme.WARNING,
                VenusTheme.DANGER,
            )
        val size = 16
        swatches.forEachIndexed { i, color ->
            val sb = Bounds(x + i * (size + 6), y, size, size)
            VenusDraw.roundRect(g, sb, color, size / 2)
            VenusDraw.roundOutline(g, sb, VenusDraw.withAlpha(VenusTheme.TEXT, 0.14f), size / 2)
        }
        y += size + 12

        val warnings = UiThemeRuntime.contrastWarnings(UiThemeRuntime.current)
        val readability = if (warnings.isEmpty()) "Theme readability looks good" else warnings.first()
        val readColor = if (warnings.isEmpty()) VenusTheme.SUCCESS else VenusTheme.WARNING
        VenusDraw.statusDot(g, x, y + 1, readColor, 6)
        VenusDraw.textTruncated(g, font, readability, x + 12, y, card.width - 40, readColor, false)
        y += font.lineHeight + 6
        val motion = if (Motion.reduced) "Animations off" else "Animations on · ${"%.1f".format(Motion.scale)}x"
        VenusDraw.statusDot(g, x, y + 1, if (Motion.reduced) VenusTheme.TEXT_DISABLED else VenusTheme.ACCENT, 6)
        VenusDraw.text(g, font, motion, x + 12, y, VenusTheme.TEXT_MUTED, false)
        y += font.lineHeight + 10

        // Theme: Venus at dusk (dark, default) or Venus at dawn (light). Saved for this PC.
        VenusDraw.text(g, font, "Theme", x, y + 6, VenusTheme.TEXT_MUTED, false)
        themeSegments =
            VenusControls.segmented(
                g,
                font,
                Bounds(x + 48, y, minOf(140, card.right - 14 - (x + 48)), 20),
                VenusPalette.entries.map { it.label },
                VenusEffects.palette.ordinal,
                themeThumb,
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

    private companion object {
        val OFF_ON = listOf("Off", "On")
        const val CARD_HEIGHT = 200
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
