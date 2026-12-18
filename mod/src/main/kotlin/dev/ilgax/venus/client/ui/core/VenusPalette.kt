package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.profile.UiTheme
import kotlinx.serialization.Serializable

/**
 * The two Venus looks. Dusk is the dark default (the profile's own colors);
 * dawn is the light theme: warm paper surfaces under a pale morning sky, led by
 * a deep rose gold with the gold as its second accent, both dark enough to read
 * on a light background: every text colour, accents and status colours included, keeps
 * at least 4.5:1 contrast on each Dawn background. Its danger red leans away from the rose gold so accents
 * never look like errors, and the rose gold keeps clear of the warning amber.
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
            info = DAWN_THEME.info,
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
                accent = 0xFF915058.toInt(),
                accentSecondary = 0xFF875812.toInt(),
                text = 0xFF2B2230.toInt(),
                textMuted = 0xFF6A5E71.toInt(),
                success = 0xFF227045.toInt(),
                warning = 0xFF8E5509.toInt(),
                danger = 0xFFAF3A2A.toInt(),
                info = 0xFF2F64A8.toInt(),
            )
    }
}
