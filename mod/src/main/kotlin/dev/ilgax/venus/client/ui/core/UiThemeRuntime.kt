package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.profile.UiTheme
import java.util.Locale
import kotlin.math.roundToInt

object UiThemeRuntime {
    var current: UiTheme = UiTheme()
        private set

    /** Applies a profile's theme through the chosen light/dark palette (see [VenusPalette]). */
    fun activate(theme: UiTheme) {
        VenusEffects.ensureLoaded()
        val effective = VenusEffects.palette.resolve(theme)
        current = effective
        VenusTheme.apply(effective)
        VenusSpacing.apply(effective)
        VenusDimensions.apply(effective)
    }

    fun reset() {
        activate(UiTheme())
    }

    /**
     * Readability problems in [theme], worst first: every pair of colours Venus draws text or status
     * on, checked against the WCAG contrast ratio. Body text needs 4.5:1; secondary text, accents,
     * status colours and button labels need 3:1; greyed-out text only has to stay visible (2:1).
     */
    fun contrastWarnings(theme: UiTheme): List<String> {
        val disabled = VenusTheme.mix(theme.textMuted, theme.surface, VenusTheme.DISABLED_MIX)
        val checks =
            listOf(
                Check("Text on the window", theme.text, theme.window, BODY),
                Check("Text on cards", theme.text, theme.surface, BODY),
                Check("Text on buttons", theme.text, theme.raised, BODY),
                Check("Text on hovered rows", theme.text, theme.hover, BODY),
                Check("Muted text on the window", theme.textMuted, theme.window, SECONDARY),
                Check("Muted text on cards", theme.textMuted, theme.surface, SECONDARY),
                Check("Muted text on buttons", theme.textMuted, theme.raised, SECONDARY),
                Check("Greyed-out text on cards", disabled, theme.surface, DISABLED),
                Check("Accent on cards", theme.accent, theme.surface, SECONDARY),
                Check("Accent on the window", theme.accent, theme.window, SECONDARY),
                Check("Labels on accent buttons", theme.window, theme.accent, SECONDARY),
                Check("Success on cards", theme.success, theme.surface, SECONDARY),
                Check("Warning on cards", theme.warning, theme.surface, SECONDARY),
                Check("Danger on cards", theme.danger, theme.surface, SECONDARY),
            )
        return checks
            .map { it to contrastRatio(it.foreground, it.background) }
            .filter { (check, ratio) -> ratio < check.minimum }
            .sortedBy { (check, ratio) -> ratio / check.minimum }
            .map { (check, ratio) -> "${check.label} is hard to read (${ratio(ratio)}, needs ${ratio(check.minimum)})" }
    }

    private class Check(
        val label: String,
        val foreground: Int,
        val background: Int,
        val minimum: Double,
    )

    private fun ratio(value: Double): String = String.format(Locale.ROOT, "%.1f:1", value)

    internal fun contrastRatio(
        foreground: Int,
        background: Int,
    ): Double {
        val lighter = maxOf(luminance(foreground), luminance(background))
        val darker = minOf(luminance(foreground), luminance(background))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val value = ((color ushr shift) and 0xFF) / 255.0
            return if (value <= 0.03928) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        return channel(16) * 0.2126 + channel(8) * 0.7152 + channel(0) * 0.0722
    }

    internal fun scaled(
        base: Int,
        theme: UiTheme,
    ): Int = (base * (theme.spacing / 8f)).roundToInt().coerceAtLeast(1)

    private const val BODY = 4.5
    private const val SECONDARY = 3.0
    private const val DISABLED = 2.0
}
