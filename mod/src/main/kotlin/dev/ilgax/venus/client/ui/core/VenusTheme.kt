@file:Suppress("ktlint:standard:property-naming")

package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.profile.UiTheme

/**
 * Centralized Venus theme. One object holds every color, spacing token, and
 * dimension used by the UI kit so pages never scatter magic numbers.
 *
 * Aesthetic: "Venus at dusk". Deep ink-violet surfaces, a warm champagne-gold
 * primary accent that fades into a soft rose secondary, gently rounded cards,
 * and quiet motion. Sage/amber/coral are reserved for semantic states.
 */
object VenusTheme {
    /** How far greyed-out text is blended from muted text toward the card colour. */
    internal const val DISABLED_MIX = 0.22f

    /** How far outlines of fields and switches are blended from the border toward muted text. */
    internal const val FIELD_BORDER_MIX = 0.7f

    // ---- Backgrounds ----
    var BACKGROUND = 0xFF07060B.toInt()
        private set
    var WINDOW = 0xFF100E16.toInt()
        private set
    var TOP_BAR = 0xFF0D0B13.toInt()
        private set
    var SIDEBAR = 0xFF0C0A11.toInt()
        private set
    var SURFACE = 0xFF16131D.toInt()
        private set
    var RAISED = 0xFF1E1A27.toInt()
        private set
    var HOVER = 0xFF282231.toInt()
        private set
    var ACTIVE = 0xFF3A2B37.toInt()
        private set
    var BORDER = 0xFF27212F.toInt()
        private set
    var BORDER_BRIGHT = 0xFF3A3245.toInt()
        private set

    /** Popups, menus and dialogs: a step above raised controls. */
    var OVERLAY = 0xFF231E2C.toInt()
        private set

    // ---- Accent ----
    var ACCENT = 0xFFF2C27F.toInt()
        private set
    var ACCENT_2 = 0xFFE68FA6.toInt()
        private set

    // ---- Text ----
    var TEXT = 0xFFF5F0F7.toInt()
        private set
    var TEXT_MUTED = 0xFF9D94AC.toInt()
        private set
    var TEXT_DISABLED = 0xFF857D93.toInt()
        private set

    // ---- Semantic ----
    var SUCCESS = 0xFF86D9A8.toInt()
        private set
    var WARNING = 0xFFF2B86B.toInt()
        private set
    var DANGER = 0xFFF27C89.toInt()
        private set
    var DANGER_DIM = 0xFF3C1C25.toInt()
        private set
    var INFO = 0xFF8FB8F2.toInt()
        private set

    // ---- Roles ----
    // Backgrounds step up WINDOW -> SURFACE (cards) -> RAISED (controls) -> OVERLAY (popups, dialogs).
    // Text comes in three levels; every text and status colour keeps 4.5:1 on every background
    // in Dusk and Dawn (UiThemeRuntime.contrastWarnings checks it), greyed-out text excepted.

    /** Main text. */
    val TEXT_PRIMARY: Int get() = TEXT

    /** Secondary text: captions, hints, timestamps. */
    val TEXT_SECONDARY: Int get() = TEXT_MUTED

    // ---- Scrim/backdrop ----
    const val MODAL_SCRIM = 0xB8050409.toInt()

    // ---- Fixed tones ----
    // Every colour the pages draw comes from this object, so a theme recolours all of it.
    // ThemeColorsTest fails when a raw colour appears anywhere else.

    /** Outlines of text boxes and switches: 3:1 on every background they sit on, so the control can be found. */
    var FIELD_BORDER = 0xFF7A7286.toInt()
        private set

    /** Labels and spinners on accent-filled buttons: the window colour, which keeps 4.5:1 on the accent. */
    var ON_ACCENT = 0xFF100E16.toInt()
        private set

    /** Pure light, blended in for sheens and hover brightening. */
    var LIGHT = 0xFFFFFFFF.toInt()
        private set

    /** Pure dark, for drop shadows. */
    var SHADE = 0xFF000000.toInt()
        private set

    /** Hues for generated player avatars, soft enough to sit with the theme. */
    var AVATAR_HUES: IntArray = VenusPalette.AVATAR_HUES
        private set

    /** Event blocks by kind: actions, server things, control flow and variables. */
    var BLOCK_ACTION = 0xFF5B8DEF.toInt()
        private set
    var BLOCK_SERVER = 0xFF9B7BEA.toInt()
        private set
    var BLOCK_CONTROL = 0xFFE8A84A.toInt()
        private set
    var BLOCK_VARIABLE = 0xFFE5735C.toInt()
        private set

    // ---- Console / monospace accents ----
    var CONSOLE_INFO = 0xFFCFC6DE.toInt()
        private set
    var CONSOLE_WARN = 0xFFF2B86B.toInt()
        private set
    var CONSOLE_ERROR = 0xFFF27C89.toInt()
        private set
    var CONSOLE_DEBUG = 0xFF8A8199.toInt()
        private set
    var CONSOLE_DEFAULT = 0xFFDCD5E6.toInt()
        private set
    var CONSOLE_TIMESTAMP = 0xFF655D74.toInt()
        private set

    // ---- Shape ----
    var RADIUS = 5
        private set

    internal fun apply(theme: UiTheme) {
        BACKGROUND = theme.background
        WINDOW = theme.window
        TOP_BAR = theme.topBar
        SIDEBAR = theme.navigation
        SURFACE = theme.surface
        RAISED = theme.raised
        HOVER = theme.hover
        ACTIVE = theme.active
        BORDER = theme.border
        BORDER_BRIGHT = mix(theme.border, theme.textMuted, 0.18f)
        OVERLAY = mix(theme.raised, theme.hover, 0.5f)
        ACCENT = theme.accent
        ACCENT_2 = theme.accentSecondary
        TEXT = theme.text
        TEXT_MUTED = theme.textMuted
        TEXT_DISABLED = mix(theme.textMuted, theme.surface, DISABLED_MIX)
        SUCCESS = theme.success
        WARNING = theme.warning
        DANGER = theme.danger
        DANGER_DIM = mix(theme.surface, theme.danger, 0.16f)
        INFO = theme.info
        CONSOLE_INFO = mix(theme.text, theme.textMuted, 0.25f)
        CONSOLE_WARN = theme.warning
        CONSOLE_ERROR = theme.danger
        CONSOLE_DEBUG = mix(theme.textMuted, theme.surface, 0.15f)
        CONSOLE_DEFAULT = mix(theme.text, theme.textMuted, 0.12f)
        CONSOLE_TIMESTAMP = mix(theme.textMuted, theme.surface, 0.4f)
        ON_ACCENT = theme.window
        FIELD_BORDER = mix(theme.border, theme.textMuted, FIELD_BORDER_MIX)
        RADIUS = theme.cornerRadius
    }

    /** Opaque RGB mix of [from] toward [to] by [t]. */
    internal fun mix(
        from: Int,
        to: Int,
        t: Float,
    ): Int {
        fun ch(shift: Int): Int = lerp((from ushr shift) and 0xFF, (to ushr shift) and 0xFF, t)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/**
 * The [Space] scale (4 / 8 / 12 / 16 / 24 px) scaled with the theme's density, for spacing that
 * follows the user's compact or roomy setting.
 */
object VenusSpacing {
    var XS = Space.XS
        private set
    var SM = Space.SM
        private set
    var MD = Space.MD
        private set
    var LG = Space.LG
        private set
    var XL = Space.XL
        private set

    internal fun apply(theme: UiTheme) {
        XS = UiThemeRuntime.scaled(Space.XS, theme)
        SM = UiThemeRuntime.scaled(Space.SM, theme)
        MD = UiThemeRuntime.scaled(Space.MD, theme)
        LG = UiThemeRuntime.scaled(Space.LG, theme)
        XL = UiThemeRuntime.scaled(Space.XL, theme)
    }
}

/**
 * Standard layout dimensions. All widgets and pages reference these instead of
 * ad-hoc numbers so the layout stays consistent across pages and GUI scales.
 */
object VenusDimensions {
    // Window
    var CONTENT_PADDING = 14
        private set

    /**
     * Pixels rows, buttons and text boxes grow by (or shrink, when negative) with the text size. Nothing changes
     * with Minecraft's font, which has one size.
     */
    val GROW: Int get() = if (VenusEffects.fonts) VenusEffects.textSize.grow else 0

    // Rows & items
    private var baseRowHeight = 22
    val ROW_HEIGHT: Int get() = baseRowHeight + GROW

    // Controls
    private var baseButtonHeight = 20
    val BUTTON_HEIGHT: Int get() = baseButtonHeight + GROW
    val INPUT_HEIGHT: Int get() = 20 + GROW

    // Modal
    const val MODAL_PADDING = Space.LG

    // Icons
    const val ICON_SMALL = 12

    // Scrollbar
    const val SCROLLBAR_WIDTH = 4
    const val SCROLLBAR_THUMB_MIN = 14
    const val SCROLL_LINES = 3

    // Player head
    const val PLAYER_HEAD_SIZE = 16

    // Bounded histories
    const val MAX_COMMAND_HISTORY = 50

    // Animation durations (ms)
    const val ANIM_HOVER_MS = Durations.FAST
    const val ANIM_MODAL_MS = Durations.BASE
    const val ANIM_OPEN_MS = Durations.SLOW
    const val ANIM_PAGE_MS = Durations.BASE
    const val ANIM_TOAST_MS = Durations.BASE

    internal fun apply(theme: UiTheme) {
        CONTENT_PADDING = theme.contentPadding
        baseRowHeight = theme.rowHeight
        baseButtonHeight = theme.controlHeight
    }
}
