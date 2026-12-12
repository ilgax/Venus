package dev.ilgax.venus.client.ui.compose.editor

import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.core.VenusTheme

/** The colour of each [TokenKind], taken from the live theme so a theme change recolours the editor. */
object SyntaxColors {
    fun color(kind: TokenKind): Int =
        when (kind) {
            TokenKind.TEXT -> VenusTheme.CONSOLE_DEFAULT
            TokenKind.KEY -> VenusTheme.ACCENT
            TokenKind.STRING -> VenusTheme.SUCCESS
            TokenKind.NUMBER -> VenusTheme.ACCENT_2
            TokenKind.BOOLEAN -> VenusTheme.WARNING
            TokenKind.NULL -> VenusTheme.WARNING
            TokenKind.COMMENT -> Colors.blend(VenusTheme.TEXT_MUTED, VenusTheme.TEXT_DISABLED, COMMENT_DIM)
            TokenKind.PUNCTUATION -> VenusTheme.TEXT_MUTED
            TokenKind.SECTION -> VenusTheme.ACCENT_2
            TokenKind.TIMESTAMP -> VenusTheme.CONSOLE_TIMESTAMP
            TokenKind.LEVEL_INFO -> VenusTheme.CONSOLE_INFO
            TokenKind.LEVEL_WARN -> VenusTheme.CONSOLE_WARN
            TokenKind.LEVEL_ERROR -> VenusTheme.CONSOLE_ERROR
            TokenKind.LEVEL_DEBUG -> VenusTheme.CONSOLE_DEBUG
        }

    /** How far comments sit between the muted and disabled text colours. */
    private const val COMMENT_DIM = 0.4f
}
