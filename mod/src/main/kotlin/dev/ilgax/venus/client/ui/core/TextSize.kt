package dev.ilgax.venus.client.ui.core

import kotlinx.serialization.Serializable

/**
 * How large Venus draws its text, saved for this PC. Venus' typefaces are rasterised [delta] pixels larger
 * or smaller than their usual size, and rows, buttons and text boxes are [grow] pixels taller or shorter so the
 * text keeps its room. With Minecraft's font the setting has no effect, since that font comes in one size.
 */
@Serializable
enum class TextSize(
    val label: String,
    val delta: Float,
    val grow: Int,
) {
    SMALL("Small", -1f, -3),
    NORMAL("Normal", 0f, 0),
    LARGE("Large", 1f, 3),
}
