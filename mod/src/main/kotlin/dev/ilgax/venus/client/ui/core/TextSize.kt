package dev.ilgax.venus.client.ui.core

import kotlinx.serialization.Serializable

/**
 * How large Venus draws its text, saved for this PC. Venus' typefaces are rasterised [delta] pixels larger
 * or smaller than their usual size; lines keep their height, so every page keeps its layout. With
 * Minecraft's font the setting has no effect, since that font comes in one size.
 */
@Serializable
enum class TextSize(
    val label: String,
    val delta: Float,
) {
    SMALL("Small", -1f),
    NORMAL("Normal", 0f),
    LARGE("Large", 1f),
}
