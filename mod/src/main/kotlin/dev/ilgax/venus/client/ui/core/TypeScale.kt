package dev.ilgax.venus.client.ui.core

/**
 * The three text sizes: a small spaced-out capitals label (`Eyebrow`), body text at the font's own
 * size, and a title [TITLE] times larger for page and card headings, names and headline numbers.
 * A half step keeps Minecraft's pixel font crisp at every GUI scale.
 */
object TypeScale {
    /** Body text, the font's own size. */
    const val BODY = 1f

    /** Titles: page and card headings, a player's or plugin's name, a metric card's value. */
    const val TITLE = 1.5f
}
