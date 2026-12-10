package dev.ilgax.venus.client.ui.compose.node

/** Measures text for the layout engine; the only font knowledge layout needs. */
interface TextMeasurer {
    /** Width in GUI pixels of [text] drawn on a single line. */
    fun width(text: String): Int

    /** Height in GUI pixels of one line of text. */
    val lineHeight: Int
}

/**
 * What nodes draw with. Keeps the node tree, layout and tests free of Minecraft: the real
 * implementation ([VenusNodeCanvas]) maps these calls onto `VenusDraw`, tests record them.
 * All coordinates are absolute GUI pixels.
 */
interface NodeCanvas : TextMeasurer {
    /**
     * A rounded box: fill (a vertical gradient from [fill] to [fillEnd]), then a
     * [borderWidth] border over it. A zero-alpha colour paints nothing.
     */
    fun box(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fill: Int,
        fillEnd: Int = fill,
        border: Int = 0,
        borderWidth: Int = 1,
        glass: Float = 0f,
    )

    /** One line of text at [x] and [y] (top-left), cut with an ellipsis when wider than [maxWidth]. */
    fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    )

    /** Restricts drawing to a rectangle until the matching [popClip]; clips nest. */
    fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    )

    fun popClip()
}
