package dev.ilgax.venus.client.ui.core

/**
 * The spacing scale, in GUI pixels: every gap, padding and margin is one of these steps, so
 * spacing lines up across pages. [XXS] is for hairline gaps between lines of text; the rest is a
 * 4 px scale. These are fixed numbers for layout maths and constants; [VenusSpacing] holds the same
 * steps scaled with the theme's density.
 */
object Space {
    const val XXS = 2
    const val XS = 4
    const val SM = 8
    const val MD = 12
    const val LG = 16
    const val XL = 24
    const val XXL = 32
}
