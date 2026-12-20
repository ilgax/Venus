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
     * on, checked against the WCAG contrast ratio. Every text colour (body, secondary, accents, status
     * colours, button labels) needs 4.5:1 on every background it sits on. Greyed-out text and placeholders
     * need 3:1, and so do the outlines of text boxes and switches, which are how those controls are found.
     */
    fun contrastWarnings(theme: UiTheme): List<String> {
        val disabled = VenusTheme.mix(theme.textMuted, theme.surface, VenusTheme.DISABLED_MIX)
        val field = VenusTheme.mix(theme.border, theme.textMuted, VenusTheme.FIELD_BORDER_MIX)
        val foregrounds =
            listOf(
                "Text" to theme.text,
                "Muted text" to theme.textMuted,
                "Accent" to theme.accent,
                "Second accent" to theme.accentSecondary,
                "Success" to theme.success,
                "Warning" to theme.warning,
                "Danger" to theme.danger,
                "Info" to theme.info,
            )
        val backgrounds =
            listOf(
                "cards" to theme.surface,
                "the window" to theme.window,
                "buttons" to theme.raised,
                "hovered rows" to theme.hover,
                "selected rows" to theme.active,
            )
        val checks =
            foregrounds.flatMap { (fgName, fg) -> backgrounds.map { (bgName, bg) -> Check("$fgName on $bgName", fg, bg, BODY) } } +
                Check("Labels on accent buttons", theme.window, theme.accent, BODY) +
                listOf("cards" to theme.surface, "the window" to theme.window, "buttons" to theme.raised).flatMap { (bgName, bg) ->
                    listOf(
                        Check("Greyed-out text on $bgName", disabled, bg, MINOR),
                        Check("Field outlines on $bgName", field, bg, MINOR),
                    )
                }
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
    private const val MINOR = 3.0
}
