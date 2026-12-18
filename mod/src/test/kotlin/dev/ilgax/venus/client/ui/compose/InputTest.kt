package dev.ilgax.venus.client.ui.compose

import dev.ilgax.venus.client.ui.compose.layout.FlexLayout
import dev.ilgax.venus.client.ui.compose.node.Dimension.Fixed
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.InputDispatcher
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InputTest {
    private fun sized(
        w: Int,
        h: Int,
        style: NodeStyle = NodeStyle(),
        vararg kids: VNode,
    ) = node(style.copy(width = Fixed(w), height = Fixed(h)), *kids)

    private fun lay(root: VNode) = FlexLayout.layout(root, 0, 0, 200, 200, FakeMeasurer)

    @Test
    fun clickHitsDeepestClickableNode() {
        val clicks = ArrayList<String>()
        val inner = sized(20, 20).also { it.onClick = { b -> clicks += "inner$b" } }
        val outer = sized(60, 60, NodeStyle(), inner).also { it.onClick = { clicks += "outer" } }
        val root = node(NodeStyle(), outer)
        lay(root)
        val input = InputDispatcher(root)

        assertTrue(input.mouseClicked(5.0, 5.0, 1))
        assertEquals(listOf("inner1"), clicks)
        assertTrue(input.mouseClicked(40.0, 40.0, 0))
        assertEquals(listOf("inner1", "outer"), clicks)
        assertFalse(input.mouseClicked(100.0, 100.0, 0))
    }

    @Test
    fun smallControlsReactToTheMinimumHitSize() {
        val hits = ArrayList<String>()
        val small = sized(8, 8).also { it.onClick = { hits += "small" } }
        val big = sized(30, 30).also { it.onClick = { hits += "big" } }
        val root = node(NodeStyle(direction = Direction.Row), small, big)
        lay(root)
        val input = InputDispatcher(root)
        assertFalse(input.mouseClicked(4.0, 9.0, 0))

        input.minHitProvider = { 12 }
        assertTrue(input.mouseClicked(4.0, 9.0, 0))
        // The neighbour keeps every point it is drawn on.
        assertTrue(input.mouseClicked(8.0, 4.0, 0))
        assertFalse(input.mouseClicked(4.0, 12.0, 0))
        assertEquals(listOf("small", "big"), hits)

        assertEquals(listOf(12, 6, 4, 3), listOf(1, 2, 3, 4).map(::minHitUnits))
    }

    @Test
    fun aSmallControlInsideAClickableRowWinsJustOutsideItsEdge() {
        val hits = ArrayList<String>()
        val icon = sized(8, 8).also { it.onClick = { hits += "icon" } }
        val row = sized(60, 30, NodeStyle(), icon).also { it.onClick = { hits += "row" } }
        val root = node(NodeStyle(), row)
        lay(root)
        val input = InputDispatcher(root).also { it.minHitProvider = { 12 } }
        input.mouseClicked(9.0, 4.0, 0)
        input.mouseClicked(20.0, 4.0, 0)
        assertEquals(listOf("icon", "row"), hits)
    }

    @Test
    fun laterSiblingsAreOnTop() {
        val hits = ArrayList<String>()
        val a = sized(20, 20).also { it.onClick = { hits += "a" } }
        val b = sized(20, 20).also { it.onClick = { hits += "b" } }
        val root = node(NodeStyle(direction = Direction.Row), a, b)
        lay(root)
        // Overlap them by moving b over a.
        b.bounds = a.bounds
        InputDispatcher(root).mouseClicked(5.0, 5.0, 0)
        assertEquals(listOf("b"), hits)
    }

    @Test
    fun clippedOutChildrenAreNotHit() {
        var hit = false
        val child = sized(30, 100).also { it.onClick = { hit = true } }
        val clipper = sized(30, 30, NodeStyle(clip = true), child)
        val loose = sized(30, 30, NodeStyle(), sized(30, 100).also { it.onClick = { hit = true } })
        val root = node(NodeStyle(direction = Direction.Row), clipper, loose)
        lay(root)
        val input = InputDispatcher(root)

        assertFalse(input.mouseClicked(10.0, 60.0, 0))
        assertFalse(hit)
        // Without clip the overflowing child is reachable.
        assertTrue(input.mouseClicked(40.0, 60.0, 0))
        assertTrue(hit)
    }

    @Test
    fun releaseGoesToTheNodeThatWasPressed() {
        val events = ArrayList<String>()
        val btn =
            sized(20, 20).also {
                it.onPress = { b -> events += "press$b" }
                it.onRelease = { b -> events += "release$b" }
            }
        val root = node(NodeStyle(), btn)
        lay(root)
        val input = InputDispatcher(root)
        input.mouseClicked(5.0, 5.0, 0)
        assertTrue(input.mouseReleased(150.0, 150.0, 0))
        assertFalse(input.mouseReleased(150.0, 150.0, 0))
        assertEquals(listOf("press0", "release0"), events)
    }

    @Test
    fun scrollContainerReceivesWheelAndClamps() {
        val kids = List(5) { sized(50, 40) }
        val scroller = node(NodeStyle(height = Fixed(100), scrollable = true), *kids.toTypedArray())
        val root = node(NodeStyle(), scroller)
        lay(root)
        val input = InputDispatcher(root)
        var reported = 0
        scroller.onScrollChange = { reported = it }

        assertTrue(input.mouseScrolled(10, 10, -1.0))
        assertEquals(InputDispatcher.SCROLL_STEP, scroller.scrollY)
        assertEquals(InputDispatcher.SCROLL_STEP, reported)

        repeat(20) { input.mouseScrolled(10, 10, -1.0) }
        assertEquals(100, scroller.scrollY)
        lay(root)
        assertEquals(100, scroller.scrollY)
        assertEquals(-100, kids[0].bounds.y)

        repeat(20) { input.mouseScrolled(10, 10, 1.0) }
        assertEquals(0, scroller.scrollY)
    }

    @Test
    fun wheelOutsideAnyScrollContainerIsNotConsumed() {
        val root = node(NodeStyle(), sized(20, 20))
        lay(root)
        assertFalse(InputDispatcher(root).mouseScrolled(5, 5, 1.0))
    }

    @Test
    fun nodeScrollHandlerWinsOverContainer() {
        val inner = sized(20, 20).also { it.onScroll = { true } }
        val scroller = node(NodeStyle(height = Fixed(10), scrollable = true), inner)
        val root = node(NodeStyle(), scroller)
        lay(root)
        InputDispatcher(root).mouseScrolled(5, 5, -1.0)
        assertEquals(0, scroller.scrollY)
    }

    @Test
    fun hoverFiresEnterAndLeaveOnTheDeepestHoverableNode() {
        val log = ArrayList<String>()
        val a = sized(20, 20).also { it.onHoverChange = { h -> log += "a$h" } }
        val b = sized(20, 20).also { it.onHoverChange = { h -> log += "b$h" } }
        val root = node(NodeStyle(direction = Direction.Row), a, b)
        lay(root)
        val input = InputDispatcher(root)

        input.mouseMoved(5, 5)
        input.mouseMoved(6, 6)
        assertTrue(a.hovered)
        input.mouseMoved(25, 5)
        assertFalse(a.hovered)
        assertTrue(b.hovered)
        input.mouseMoved(100, 100)
        input.mouseMoved(25, 5)
        input.mouseMoved(25, 5, inside = false)
        assertEquals(listOf("atrue", "afalse", "btrue", "bfalse", "btrue", "bfalse"), log)
    }

    @Test
    fun tabCyclesFocusInTreeOrderAndWraps() {
        val a = sized(10, 10).also { it.focusable = true }
        val skip = sized(10, 10)
        val b = sized(10, 10).also { it.focusable = true }
        val root = node(NodeStyle(), a, skip, node(NodeStyle(), b))
        lay(root)
        val input = InputDispatcher(root)

        assertEquals(a, input.focusNext())
        assertTrue(a.focused)
        assertEquals(b, input.focusNext())
        assertFalse(a.focused)
        assertEquals(a, input.focusNext())
        assertEquals(b, input.focusNext(backwards = true))
        input.clearFocus()
        assertEquals(InputDispatcher.NO_FOCUS, input.focusedId)
        assertFalse(b.focused)
    }

    @Test
    fun activateFocusedFiresClick() {
        var clicked = false
        val a =
            sized(10, 10).also {
                it.focusable = true
                it.onClick = { clicked = true }
            }
        val root = node(NodeStyle(), a)
        lay(root)
        val input = InputDispatcher(root)
        assertFalse(input.activateFocused())
        input.focusNext()
        assertTrue(input.activateFocused())
        assertTrue(clicked)
    }

    @Test
    fun hitTestFindsNothingOutsideTheTree() {
        val root = node(NodeStyle(), sized(10, 10))
        lay(root)
        assertNull(InputDispatcher(root).hitTest(500, 500) { true })
    }

    @Test
    fun rendererClipsScrollContainersAndOutlinesFocus() {
        val child = textNode("hi")
        val scroller = node(NodeStyle(height = Fixed(20), scrollable = true), child)
        val root = node(NodeStyle(), scroller)
        lay(root)
        val canvas = RecordingCanvas()
        NodeRenderer.draw(root, canvas)
        assertEquals(listOf("push 0,0 12x20", "text 'hi' 0,0 max=12", "pop"), canvas.calls)
    }
}
