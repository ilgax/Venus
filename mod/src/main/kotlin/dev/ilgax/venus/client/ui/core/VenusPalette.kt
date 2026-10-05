package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.profile.UiTheme
import kotlinx.serialization.Serializable

/**
 * The two Venus looks. Dusk is the dark default (the profile's own colors);
 * dawn is the light theme: warm paper surfaces under a pale morning sky, with
 * the gold and rose accents deepened so they still read on a light background.
 */
@Serializable
enum class VenusPalette(
    val label: String,
) {
    DUSK("Dusk"),
    DAWN("Dawn"),
    ;

    /**
     * The colors to draw with. Dawn swaps in its own light colors; accents the
     * profile has customized away from the dusk defaults are kept.
     */
    fun resolve(profileTheme: UiTheme): UiTheme {
        if (this == DUSK) return profileTheme
        val dusk = UiTheme()
        return profileTheme.copy(
            background = DAWN_THEME.background,
            window = DAWN_THEME.window,
            topBar = DAWN_THEME.topBar,
            navigation = DAWN_THEME.navigation,
            surface = DAWN_THEME.surface,
            raised = DAWN_THEME.raised,
            hover = DAWN_THEME.hover,
            active = DAWN_THEME.active,
            border = DAWN_THEME.border,
            accent = if (profileTheme.accent == dusk.accent) DAWN_THEME.accent else profileTheme.accent,
            accentSecondary =
                if (profileTheme.accentSecondary == dusk.accentSecondary) DAWN_THEME.accentSecondary else profileTheme.accentSecondary,
            text = DAWN_THEME.text,
            textMuted = DAWN_THEME.textMuted,
            success = DAWN_THEME.success,
            warning = DAWN_THEME.warning,
            danger = DAWN_THEME.danger,
        )
    }

    companion object {
        /** "Venus at dawn": the morning star over a warm, pale sky. */
        val DAWN_THEME =
            UiTheme(
                background = 0xFFEDE4E0.toInt(),
                window = 0xFFFBF7F4.toInt(),
                topBar = 0xFFF5EEEA.toInt(),
                navigation = 0xFFF3ECE8.toInt(),
                surface = 0xFFFFFDFB.toInt(),
                raised = 0xFFF2EBE7.toInt(),
                hover = 0xFFECE2DE.toInt(),
                active = 0xFFF6DCD2.toInt(),
                border = 0xFFE2D6D1.toInt(),
                accent = 0xFFB97818.toInt(),
                accentSecondary = 0xFFC9506E.toInt(),
                text = 0xFF2B2230.toInt(),
                textMuted = 0xFF6E6276.toInt(),
                success = 0xFF2C8F59.toInt(),
                warning = 0xFFB86E0C.toInt(),
                danger = 0xFFC93F52.toInt(),
            )
    }
}
