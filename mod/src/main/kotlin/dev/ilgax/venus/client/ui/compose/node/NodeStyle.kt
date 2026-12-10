package dev.ilgax.venus.client.ui.compose.node

/** Main axis of a flex container: [Row] lays children left to right, [Column] top to bottom. */
enum class Direction { Row, Column }

/** How children share leftover space along the main axis. */
enum class Justify { Start, Center, End, SpaceBetween, SpaceAround }

/** Where a child sits on the cross axis. [Stretch] grows content-sized children to fill it. */
enum class Align { Start, Center, End, Stretch }

/** Horizontal placement of text inside a text node that is wider than its text. */
enum class TextAlign { Start, Center, End }

/**
 * How one axis of a node is sized.
 *
 * - [Fixed]: an exact pixel size.
 * - [Fill]: on the main axis, a share of the free space (by [Fill.weight]); on the cross axis,
 *   the whole container.
 * - [Wrap]: just big enough for the content (the default).
 * - [Percent]: a fraction (0..1) of the container's inner size.
 */
sealed interface Dimension {
    data class Fixed(
        val px: Int,
    ) : Dimension

    data class Fill(
        val weight: Float = 1f,
    ) : Dimension

    data object Wrap : Dimension

    data class Percent(
        val fraction: Float,
    ) : Dimension
}

/** Pixel counts for the four sides of a box. */
data class Insets(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    val horizontal: Int get() = left + right
    val vertical: Int get() = top + bottom

    companion object {
        val None = Insets()

        fun all(value: Int) = Insets(value, value, value, value)

        fun symmetric(
            horizontal: Int = 0,
            vertical: Int = 0,
        ) = Insets(horizontal, vertical, horizontal, vertical)
    }
}

/**
 * Everything the flex layout engine reads from a node. Immutable, so a node can compare a new
 * style to its old one and skip the relayout when nothing changed.
 *
 * Units are whole GUI pixels. [minWidth] and friends are hard limits applied after the
 * size rule; [maxWidth] and [maxHeight] default to "no limit".
 */
data class NodeStyle(
    val direction: Direction = Direction.Column,
    val width: Dimension = Dimension.Wrap,
    val height: Dimension = Dimension.Wrap,
    val minWidth: Int = 0,
    val minHeight: Int = 0,
    val maxWidth: Int = Int.MAX_VALUE,
    val maxHeight: Int = Int.MAX_VALUE,
    val padding: Insets = Insets.None,
    /** Space between neighbouring children along the main axis. */
    val gap: Int = 0,
    val justify: Justify = Justify.Start,
    val alignItems: Align = Align.Start,
    /** Overrides the parent's [alignItems] for this node. */
    val alignSelf: Align? = null,
    /**
     * Main-axis share in the parent, like Compose's `weight`. Above zero it overrides the
     * parent-axis [width]/[height] with [Dimension.Fill].
     */
    val weight: Float = 0f,
    /** How strongly this node gives up main-axis size when its siblings overflow; 0 never shrinks. */
    val shrink: Float = 0f,
    /** Clip children (and this node's own drawing) to its bounds. */
    val clip: Boolean = false,
    /**
     * Vertical scroll container: children are laid out at their full height and shifted by the
     * node's scroll offset. Only meaningful for [Direction.Column]; implies [clip].
     */
    val scrollable: Boolean = false,
    /**
     * Takes no part in its parent's flow and instead covers the parent's whole rectangle (padding
     * included), like an overlay. Its own children are laid out by its own rules, so a centered
     * column makes a dialog. Drawn and hit-tested in child order, so a later one sits on top.
     */
    val absolute: Boolean = false,
)
