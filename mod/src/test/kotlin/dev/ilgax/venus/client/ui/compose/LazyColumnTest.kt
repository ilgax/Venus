package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.SpacerNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LazyColumnTest {
    private var count by mutableIntStateOf(0)
    private val composed = HashSet<Int>()
    private var calls = 0
    private lateinit var host: ComposeHost
    private var nanos = 0L

    @AfterTest
    fun tearDown() = host.dispose()

    /** A 100 px tall list of 10 px items inside a 200 x 100 area. */
    private fun list(
        items: Int,
        state: LazyListState = LazyListState(),
        mod: Mod = Mod.fillMaxSize(),
        step: Int = 0,
    ): LazyListState {
        count = items
        host = ComposeHost(FakeMeasurer)
        host.setContent {
            LazyColumn(count, ITEM, mod, state, scrollStep = step) { index ->
                composed += index
                calls++
                Canvas(Mod.fillMaxSize(), onDraw = {})
            }
        }
        host.setBounds(Bounds(0, 0, 200, VIEWPORT))
        frame()
        return state
    }

    private fun frame() {
        nanos += 16_000_000
        host.frame(nanos)
    }

    private fun node(): CanvasNode =
        host.root.children
            .filterIsInstance<CanvasNode>()
            .first()

    /** The rows in the tree: the list's children that are not spacers. */
    private fun rows(): List<VNode> = node().children.filter { it !is SpacerNode }

    private fun wheel(
        dy: Double,
        y: Int = 50,
    ) = assertTrue(host.input.mouseScrolled(10, y, dy)).also { frame() }

    @Test
    fun `thousands of items compose only the visible ones and a small buffer`() {
        list(5000)
        // Scrolled to the top: 10 items fit, plus the buffer below (nothing above).
        assertTrue(rows().size <= VIEWPORT / ITEM + 3 + 1, "composed ${rows().size}")
        assertEquals(0, composed.min())
        assertTrue(composed.max() < 20, "never composed past the buffer: ${composed.max()}")
        // The spacers keep the full height, so the scrollbar and clamping see 5000 items.
        assertEquals(5000 * ITEM, node().contentHeight)
    }

    @Test
    fun `scrolling swaps the composed rows and lays them at their place`() {
        val state = list(5000)
        calls = 0
        repeat(20) { wheel(-1.0) }
        val offset = state.position
        assertEquals(20 * 18, offset)
        assertTrue(rows().size <= VIEWPORT / ITEM + 2 * 3 + 2, "composed ${rows().size}")
        // Twenty notches cost a few dozen rows, not the thousands in the list.
        assertTrue(calls < 20 * 8, "composed $calls rows while scrolling")
        // A row inside the viewport sits where its index says: the spacer above it holds the rest.
        val inView = rows().first { it.bounds.bottom > 0 }
        val index = (inView.bounds.y + offset) / ITEM
        assertEquals(index * ITEM - offset, inView.bounds.y)
        assertTrue(index in offset / ITEM - 4..offset / ITEM)
    }

    @Test
    fun `scroll is clamped to the content`() {
        val state = list(30)
        repeat(50) { wheel(-1.0) }
        assertEquals(30 * ITEM - VIEWPORT, state.position)
        repeat(50) { wheel(1.0) }
        assertEquals(0, state.position)
        count = 5
        frame()
        assertEquals(0, state.maxScroll, "everything fits")
    }

    @Test
    fun `scroll is pulled back when the content shrinks`() {
        val state = list(100)
        repeat(100) { wheel(-1.0) }
        assertEquals(100 * ITEM - VIEWPORT, state.position)
        count = 40
        frame()
        assertEquals(40 * ITEM - VIEWPORT, state.position)
        assertEquals(40 * ITEM - VIEWPORT, node().scrollY)
    }

    @Test
    fun `an empty list composes nothing`() {
        val state = list(0)
        assertTrue(rows().isEmpty())
        assertEquals(0, state.maxScroll)
        wheel(-1.0)
        assertEquals(0, state.position)
    }

    @Test
    fun `wheel moves by the step and rounds to whole pixels`() {
        val state = list(100, step = 30)
        wheel(-1.0)
        assertEquals(30, state.position)
        wheel(1.0)
        assertEquals(0, state.position)
    }

    @Test
    fun `follow mode sticks to the end as items arrive`() {
        val state = list(100, LazyListState(follow = true))
        assertEquals(100 * ITEM - VIEWPORT, state.position)
        count = 150
        frame()
        assertEquals(150 * ITEM - VIEWPORT, state.position)
        assertEquals(state.position, node().scrollY)
        // The newest item is composed, the oldest are not.
        assertTrue(149 in composed)
        assertTrue(rows().size <= VIEWPORT / ITEM + 2 * 3 + 1)
        assertEquals(0, state.itemsBelow)
    }

    @Test
    fun `scrolling up turns follow off and new items do not move the view`() {
        val state = list(100, LazyListState(follow = true))
        wheel(1.0)
        assertFalse(state.follow)
        val held = state.position
        assertEquals(100 * ITEM - VIEWPORT - 18, held)
        count = 400
        frame()
        assertEquals(held, state.position, "the view stays on the same items")
        assertEquals(held, node().scrollY)
        // What came in below the view is counted for the badge (rounded up to whole items).
        assertEquals((400 * ITEM - VIEWPORT - held + ITEM - 1) / ITEM, state.itemsBelow)
    }

    @Test
    fun `scrolling down to the end resumes follow only when asked`() {
        val plain = list(100, LazyListState(follow = true))
        wheel(1.0)
        repeat(10) { wheel(-1.0) }
        assertEquals(plain.maxScroll, plain.position)
        assertFalse(plain.follow, "the end does not switch follow back on by default")
        host.dispose()

        val resuming = list(100, LazyListState(follow = true, resumeAtBottom = true))
        wheel(1.0)
        assertFalse(resuming.follow)
        repeat(10) { wheel(-1.0) }
        assertTrue(resuming.follow)
        count = 120
        frame()
        assertEquals(resuming.maxScroll, resuming.position)
    }

    @Test
    fun `wheel with nothing to scroll leaves follow on`() {
        val state = list(3, LazyListState(follow = true))
        wheel(1.0)
        assertTrue(state.follow)
        assertEquals(0, state.position)
    }

    @Test
    fun `follow can be switched off and keeps the view where it was`() {
        val state = list(100, LazyListState(follow = true))
        state.setFollow(false)
        frame()
        assertEquals(100 * ITEM - VIEWPORT, state.position)
        count = 130
        frame()
        assertEquals(100 * ITEM - VIEWPORT, state.position)
        state.setFollow(true)
        frame()
        assertEquals(130 * ITEM - VIEWPORT, state.position)
    }

    @Test
    fun `a frozen list holds still while following and catches up when released`() {
        val state = list(100, LazyListState(follow = true))
        state.setFrozen(true)
        count = 200
        frame()
        assertTrue(state.follow, "the mode is remembered")
        assertEquals(100 * ITEM - VIEWPORT, state.position)
        state.setFrozen(false)
        frame()
        assertEquals(200 * ITEM - VIEWPORT, state.position)
    }

    @Test
    fun `vertical padding counts into the content`() {
        val state = list(100, LazyListState(follow = true), Mod.fillMaxSize().padding(0, 3, 0, 1))
        assertEquals(100 * ITEM + 4, node().contentHeight)
        assertEquals(100 * ITEM + 4 - VIEWPORT, state.position)
        assertEquals(state.position, node().scrollY)
        // Rows start below the top padding.
        count = 3
        frame()
        assertEquals(3, rows().size)
        assertEquals(3, rows().first().bounds.y)
    }

    @Test
    fun `the viewport height is known after the first frame`() {
        val state = list(100)
        assertEquals(VIEWPORT, state.viewportHeight)
        assertNotNull(node())
        assertTrue(rows().all { it is BoxNode })
    }

    private companion object {
        const val ITEM = 10
        const val VIEWPORT = 100
    }
}
