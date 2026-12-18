package dev.ilgax.venus.client.ui.layout

import dev.ilgax.venus.client.ui.profile.NavigationPlacement
import dev.ilgax.venus.client.ui.profile.UiShell
import dev.ilgax.venus.client.ui.profile.UiTheme

/**
 * How the panel arranges itself for its width, in GUI units: [WIDE] has the sidebar with labels,
 * [MEDIUM] a sidebar of icons with tooltips, and [NARROW] the pages in a bar along the top with the
 * compact layout under it. A menu the profile already puts at the top or bottom stays there.
 */
enum class PanelSize {
    WIDE,
    MEDIUM,
    NARROW,
    ;

    /** [shell] with its navigation arranged for this size. */
    fun adapt(shell: UiShell): UiShell {
        val side = shell.navigationPlacement == NavigationPlacement.LEFT || shell.navigationPlacement == NavigationPlacement.RIGHT
        return when {
            !side || this == WIDE -> shell
            this == MEDIUM -> shell.copy(showNavigationLabels = false)
            else -> shell.copy(navigationPlacement = NavigationPlacement.TOP)
        }
    }

    /** [theme] with the sidebar as slim as this size wants it. */
    fun adapt(theme: UiTheme): UiTheme = if (this == MEDIUM) theme.copy(navigationSize = ICON_SIDEBAR) else theme

    companion object {
        /** From here up the sidebar shows its labels. */
        const val WIDE_WIDTH = 760

        /**
         * From here up there is a sidebar of icons beside the normal layout. The slim sidebar leaves the
         * page as much room at this width as the labelled one does at 630.
         */
        const val MEDIUM_WIDTH = 540

        /** Below this height the compact layout shows at any width. */
        const val SHORT_HEIGHT = 320

        /** Width of the sidebar when it holds icons only. */
        const val ICON_SIDEBAR = 44

        fun of(width: Int): PanelSize =
            when {
                width >= WIDE_WIDTH -> WIDE
                width >= MEDIUM_WIDTH -> MEDIUM
                else -> NARROW
            }

        /** Whether a panel of this size uses the profile's compact layout; the editor opens on the same one. */
        fun compactLayout(
            width: Int,
            height: Int,
        ): Boolean = of(width) == NARROW || height < SHORT_HEIGHT
    }
}
