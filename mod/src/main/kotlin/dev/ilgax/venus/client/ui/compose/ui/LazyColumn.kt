package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeNode
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.runtime.InputDispatcher
import dev.ilgax.venus.client.ui.compose.runtime.VenusApplier
import kotlin.math.roundToInt

/**
 * Where a [LazyColumn] is scrolled and whether it follows its end. Keep one in `remember` (or in a
 * page's state) and pass it to the list; read it to show "N newer" badges or to move the view.
 *
 * **Follow mode** keeps the view on the last item as items are added (a log tail). Scrolling up
 * with the wheel turns it off; scrolling back down turns it on again only when [resumeAtBottom].
 * [frozen] holds the view where it is even while following (a pause) without forgetting the mode.
 */
@Stable
class LazyListState(
    follow: Boolean = false,
    private val resumeAtBottom: Boolean = false,
) {
    private var offset by mutableIntStateOf(0)
    private var following by mutableStateOf(follow)
    private var held by mutableStateOf(false)

    /** Height in pixels of the list's viewport, as of the last layout; zero before the first. */
    var viewportHeight by mutableIntStateOf(0)
        internal set

    private var itemCount by mutableIntStateOf(0)
    private var itemHeight = 1
    private var verticalPadding = 0

    /** Whether the view sticks to the end as items are added. */
    val follow: Boolean get() = following

    /** Whether the view is held in place even while [follow] is on. */
    val frozen: Boolean get() = held

    /** Height in pixels of all the items, including the list's own vertical padding. */
    val contentHeight: Int get() = itemCount * itemHeight + verticalPadding

    /** The farthest the list can scroll, in pixels. */
    val maxScroll: Int get() = (contentHeight - viewportHeight).coerceAtLeast(0)

    /** The scroll offset in force: the end while following, otherwise the last one set, kept in range. */
    val position: Int get() = if (following && !held) maxScroll else offset.coerceIn(0, maxScroll)

    /** Whole items hidden below the viewport (rounded up), for a "N newer" badge. */
    val itemsBelow: Int get() = (maxScroll - position + itemHeight - 1) / itemHeight

    internal fun update(
        count: Int,
        itemHeight: Int,
        verticalPadding: Int,
    ) {
        itemCount = count
        this.itemHeight = itemHeight
        this.verticalPadding = verticalPadding
    }

    /** Turns follow mode on or off; turning it off leaves the view where it is. */
    fun setFollow(on: Boolean) {
        if (!on && following && !held) offset = maxScroll
        following = on
    }

    /** Holds the view in place (or lets it follow again); it stays where it was when held. */
    fun setFrozen(on: Boolean) {
        if (on && following && !held) offset = maxScroll
        held = on
    }

    /** Scrolls to [pixels] from the top, kept in range. Follow mode is left as it is. */
    fun scrollTo(pixels: Int) {
        offset = pixels.coerceIn(0, maxScroll)
    }

    /**
     * Moves the view for a wheel turn of [dy] (positive is up) by [step] pixels. Moving off the
     * end turns follow mode off; arriving at it turns follow back on when [resumeAtBottom].
     */
    internal fun wheel(
        dy: Double,
        step: Int,
    ) {
        val max = maxScroll
        val next = (position - dy * step).roundToInt().coerceIn(0, max)
        offset = next
        if (next < max) {
            following = false
        } else if (resumeAtBottom) {
            following = true
        }
    }

    /** The layout moved the content (it clamped the offset to a viewport that changed). */
    internal fun layoutScrolled(pixels: Int) {
        offset = pixels
    }
}

@Composable
fun rememberLazyListState(
    follow: Boolean = false,
    resumeAtBottom: Boolean = false,
): LazyListState = remember { LazyListState(follow, resumeAtBottom) }

/**
 * A vertical list of [count] items, each [itemHeight] pixels tall, that only composes the items in
 * view plus [buffer] more on each side, so thousands of rows cost what a screenful does. The rest
 * of the height is held by two spacers, which keeps the scrollbar and clamping of a normal scroll
 * container. [itemContent] draws item `index`; it should fill the row it is given (`fillMaxSize`).
 *
 * The wheel moves [scrollStep] pixels a notch (the dispatcher's default for 0). [drawOver] paints on
 * top of the list and its scrollbar, such as a fade or a badge, using the list's bounds. Vertical
 * padding in [mod] is allowed; the list counts it into its height.
 *
 * Give the list a [state] to follow its end or to read where it is scrolled. The viewport height
 * arrives from layout, so the first frame composes a few rows and the host settles the rest in the
 * same frame.
 */
@Composable
fun LazyColumn(
    count: Int,
    itemHeight: Int,
    mod: Mod = Mod,
    state: LazyListState = rememberLazyListState(),
    scrollStep: Int = 0,
    scrollbar: Boolean = true,
    buffer: Int = DEFAULT_BUFFER,
    drawOver: ((DrawScope) -> Unit)? = null,
    itemContent: @Composable (index: Int) -> Unit,
) {
    require(itemHeight > 0) { "itemHeight must be positive" }
    val padding = mod.spec.padding
    state.update(count, itemHeight, padding.vertical)
    val step = scrollStep.takeIf { it > 0 } ?: InputDispatcher.SCROLL_STEP
    val position = state.position
    val top = position - padding.top
    val first = (top / itemHeight - buffer).coerceIn(0, count)
    val last = ((top + state.viewportHeight + itemHeight - 1) / itemHeight + buffer).coerceIn(first, count)
    val wheel =
        mod.onScroll { dy ->
            state.wheel(dy, step)
            true
        }
    val style = wheel.spec.toStyle(NodeStyle(direction = Direction.Column, scrollable = true))
    ComposeNode<CanvasNode, VenusApplier>(
        factory = ::CanvasNode,
        update = {
            set(style) { this.style = it }
            set(wheel.spec) { it.applyTo(this) }
            set(position) { this.scrollY = it }
            set(scrollbar) { this.showScrollbar = it }
            set(state) {
                this.onScrollChange = { value -> it.layoutScrolled(value) }
                this.onResize = { _, height -> it.viewportHeight = height }
            }
            set(drawOver) { this.onDrawOver = it }
        },
        content = {
            if (first > 0) Spacer(Mod.fillWidth().height(first * itemHeight))
            for (index in first until last) {
                key(index) { Box(Mod.fillWidth().height(itemHeight)) { itemContent(index) } }
            }
            if (last < count) Spacer(Mod.fillWidth().height((count - last) * itemHeight))
        },
    )
}

/** Items composed beyond the viewport on each side: enough to hide the edge while scrolling a notch. */
private const val DEFAULT_BUFFER = 3
