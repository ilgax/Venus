package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.layout.FlexLayout
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.Dimension.Fill
import dev.ilgax.venus.client.ui.compose.node.Dimension.Fixed
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.InputDispatcher
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldScan
import dev.ilgax.venus.client.ui.compose.ui.Box
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Overlay
import dev.ilgax.venus.client.ui.compose.ui.ScrollColumn
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.onHover
import dev.ilgax.venus.client.ui.compose.ui.onPointerDown
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OverlayAndKeysTest {
    private fun lay(root: VNode) = FlexLayout.layout(root, 0, 0, 200, 100, FakeMeasurer)

    private fun field(key: String): TextFieldNode =
        TextFieldNode().also {
            it.key = key
            it.style = NodeStyle(width = Fixed(50), height = Fixed(20))
        }

    // ---- Absolute (overlay) layout ----

    @Test
    fun absoluteChildCoversTheParentAndLeavesTheFlowAlone() {
        val a = node(NodeStyle(width = Fixed(10), height = Fixed(10)))
        val b = node(NodeStyle(width = Fixed(10), height = Fixed(10)))
        val inner = node(NodeStyle(width = Fixed(20), height = Fixed(20)))
        val overlay =
            node(
                NodeStyle(absolute = true, justify = Justify.Center, alignItems = Align.Center, width = Fixed(5), height = Fixed(5)),
                inner,
            )
        val container = node(NodeStyle(width = Fixed(100), height = Fixed(60), gap = 4), a, overlay, b)
        lay(node(NodeStyle(), container))
        // The overlay takes no space in the row: b follows a directly.
        assertEquals(Bounds(0, 10 + 4, 10, 10), b.bounds)
        // Its own size rules are ignored, it covers the parent, and its content is centered.
        assertEquals(Bounds(0, 0, 100, 60), overlay.bounds)
        assertEquals(Bounds(40, 20, 20, 20), inner.bounds)
        // Wrap parents are not sized by it either.
        assertEquals(10 + 4 + 10, container.contentHeight)
    }

    @Test
    fun aParentWithOnlyAnOverlayStillPlacesIt() {
        val overlay = node(NodeStyle(absolute = true))
        lay(node(NodeStyle(), node(NodeStyle(width = Fixed(50), height = Fixed(30)), overlay)))
        assertEquals(Bounds(0, 0, 50, 30), overlay.bounds)
    }

    @Test
    fun overlayComposableBlocksClicksHoverAndWheelBelow() {
        val host = ComposeHost(FakeMeasurer)
        var open by mutableStateOf(false)
        val log = ArrayList<String>()
        val hovers = ArrayList<Boolean>()
        host.setContent {
            Box(Mod.fillMaxSize()) {
                Box(Mod.size(50, 50).clickable { log += "under" }.onHover { hovers += it }) {}
                if (open) Overlay { Box(Mod.size(20, 20).clickable { log += "card" }) {} }
            }
        }
        host.setBounds(Bounds(0, 0, 200, 100))
        host.frame(0)
        assertTrue(host.input.mouseClicked(5.0, 5.0, 0))
        assertEquals(listOf("under"), log)

        open = true
        host.frame(1)
        log.clear()
        // The card is centered; a click beside it hits the scrim and nothing underneath.
        assertTrue(host.input.mouseClicked(5.0, 5.0, 0))
        assertTrue(host.input.mouseScrolled(5, 5, 1.0))
        host.input.mouseMoved(5, 5)
        assertTrue(log.isEmpty())
        assertTrue(hovers.isEmpty())
        assertTrue(host.input.mouseClicked(100.0, 50.0, 0))
        assertEquals(listOf("card"), log)

        open = false
        host.frame(2)
        log.clear()
        host.input.mouseClicked(5.0, 5.0, 0)
        assertEquals(listOf("under"), log)
        host.dispose()
    }

    // ---- Keys ----

    @Test
    fun focusedNodeAndAncestorsSeeKeysBeforeGlobalHandlers() {
        val log = ArrayList<String>()
        val leaf = node().also { it.focusable = true }
        val parent = node(NodeStyle(width = Fixed(10), height = Fixed(10)), leaf)
        val global =
            node().also {
                it.keyGlobal = true
                it.onKey = { k, _ -> log.add("global$k").let { false } }
            }
        val root = node(NodeStyle(), parent, global)
        leaf.onKey = { k, _ -> log.add("leaf$k").let { false } }
        parent.onKey = { k, _ -> log.add("parent$k").let { true } }
        lay(root)
        val input = InputDispatcher(root)
        input.requestFocus(leaf)
        assertTrue(input.keyPressed(65))
        assertEquals(listOf("leaf65", "parent65"), log)
        log.clear()
        input.clearFocus()
        assertFalse(input.keyPressed(66))
        assertEquals(listOf("global66"), log)
    }

    @Test
    fun topmostGlobalHandlerWinsAndOthersDoNotRun() {
        val log = ArrayList<String>()
        val under =
            node().also {
                it.keyGlobal = true
                it.onKey = { _, _ -> log.add("under").let { true } }
            }
        val over =
            node().also {
                it.keyGlobal = true
                it.onKey = { _, _ -> log.add("over").let { true } }
            }
        val root = node(NodeStyle(), under, over)
        lay(root)
        assertTrue(InputDispatcher(root).keyPressed(Keys.ENTER))
        assertEquals(listOf("over"), log)
    }

    @Test
    fun keyModifierReachesTheOverlayHandlerThroughTheHost() {
        val host = ComposeHost(FakeMeasurer)
        val keys = ArrayList<Int>()
        host.setContent {
            Box(Mod.fillMaxSize()) {
                Overlay(onKey = { key, _ -> keys.add(key).let { key == Keys.ESCAPE } }) {}
            }
        }
        host.setBounds(Bounds(0, 0, 100, 100))
        host.frame(0)
        assertTrue(host.input.keyPressed(Keys.ESCAPE))
        assertFalse(host.input.keyPressed(Keys.TAB))
        assertEquals(listOf(Keys.ESCAPE, Keys.TAB), keys)
        assertTrue(Keys.isEnter(Keys.KEYPAD_ENTER))
        assertFalse(Keys.isEnter(Keys.ESCAPE))
        host.dispose()
    }

    // ---- Pointer position, native input ----

    @Test
    fun pointerCallbackReceivesPosition() {
        val host = ComposeHost(FakeMeasurer)
        val seen = ArrayList<Triple<Int, Int, Int>>()
        host.setContent { Box(Mod.size(40, 40).onPointerDown { x, y, b -> seen += Triple(x, y, b) }) {} }
        host.setBounds(Bounds(0, 0, 100, 100))
        host.frame(0)
        assertTrue(host.input.mouseClicked(12.0, 7.0, 0))
        assertEquals(listOf(Triple(12, 7, 0)), seen)
        host.dispose()
    }

    @Test
    fun clicksOnATextFieldPassThroughToTheNativeBox() {
        val host = ComposeHost(FakeMeasurer)
        var below = 0
        host.setContent {
            Column(Mod.fillMaxSize().clickable { below++ }) {
                TextField("a", "", {}, Mod.width(100))
            }
        }
        host.setBounds(Bounds(0, 0, 200, 100))
        host.frame(0)
        // The page leaves the click to the screen, which hands it to the real text box.
        assertFalse(host.input.mouseClicked(10.0, 5.0, 0))
        assertEquals(0, below)
        assertTrue(host.input.mouseClicked(150.0, 50.0, 0))
        assertEquals(1, below)
        host.dispose()
    }

    @Test
    fun textFieldDefaultsToInputHeight() {
        val host = ComposeHost(FakeMeasurer)
        host.setContent { Column { TextField("a", "", {}, Mod.width(100)) } }
        host.setBounds(Bounds(0, 0, 200, 100))
        host.frame(0)
        val field = host.root.children[0].children[0] as TextFieldNode
        assertEquals(20, field.bounds.height)
        host.dispose()
    }

    // ---- Text field placement ----

    @Test
    fun fieldsHideWhenClippedOrOutsideThePage() {
        val inside = field("inside")
        val clipped = field("clipped")
        val scroller = node(NodeStyle(height = Fixed(30), scrollable = true), node(NodeStyle(height = Fixed(40))), clipped)
        val root = node(NodeStyle(), inside, scroller)
        lay(root)
        val found = TextFieldScan.scan(root, Bounds(0, 0, 200, 100))
        assertTrue(found.getValue("inside").visible)
        // The second field starts below the scroller's visible 30 px.
        assertFalse(found.getValue("clipped").visible)
        // A smaller page area hides what does not fit entirely.
        assertFalse(TextFieldScan.scan(root, Bounds(0, 0, 40, 100)).getValue("inside").visible)
    }

    @Test
    fun repeatedKeysKeepTheLastField() {
        val a = field("k")
        val b = field("k")
        val root = node(NodeStyle(), a, b)
        lay(root)
        assertTrue(TextFieldScan.scan(root, Bounds(0, 0, 200, 100)).getValue("k").node === b)
        assertNull(TextFieldScan.scan(root, Bounds(0, 0, 200, 100))["other"])
    }

    // ---- Rendering and scrolling ----

    @Test
    fun rowsFarOutsideAScrollerAreNotDrawn() {
        val rows = (0 until 100).map { textNode("row$it") }
        val scroller = node(NodeStyle(height = Fixed(18), scrollable = true), *rows.toTypedArray())
        val root = node(NodeStyle(), scroller)
        lay(root)
        val canvas = RecordingCanvas()
        NodeRenderer.draw(root, canvas)
        val drawn = canvas.calls.count { it.startsWith("text") }
        assertTrue(drawn in 2..4, "drew $drawn rows")
    }

    @Test
    fun scrollStepSetsHowFarTheWheelMoves() {
        val host = ComposeHost(FakeMeasurer)
        host.setContent {
            ScrollColumn(Mod.fillMaxSize().height(50), scrollStep = 7) { Box(Mod.height(500)) {} }
        }
        host.setBounds(Bounds(0, 0, 100, 50))
        host.frame(0)
        assertTrue(host.input.mouseScrolled(5, 5, -2.0))
        host.frame(1)
        val scroller = host.root.children[0] as BoxNode
        assertEquals(14, scroller.scrollY)
        host.dispose()
    }

    @Test
    fun hiddenScrollbarIsNotDrawn() {
        val child = node(NodeStyle(height = Fixed(100)))
        val scroller = node(NodeStyle(height = Fixed(20), scrollable = true, width = Fill()), child)
        val log = ArrayList<String>()
        val canvas =
            object : NodeCanvas by RecordingCanvas() {
                override fun scrollbar(
                    x: Int,
                    y: Int,
                    width: Int,
                    height: Int,
                    scroll: Int,
                    contentHeight: Int,
                ) {
                    log += "bar $contentHeight"
                }
            }
        val root = node(NodeStyle(), scroller)
        lay(root)
        NodeRenderer.draw(root, canvas)
        assertEquals(listOf("bar 100"), log)
        log.clear()
        scroller.showScrollbar = false
        NodeRenderer.draw(root, canvas)
        assertTrue(log.isEmpty())
    }

    // ---- Segment maths ----

    @Test
    fun segmentsSplitTheWidthAndEndAtTheEdge() {
        val bounds = Bounds(10, 20, 200, 22)
        val segments = SegmentMath.bounds(bounds, listOf(30, 40, 50))
        assertEquals(3, segments.size)
        assertEquals(12, segments.first().x)
        assertEquals(bounds.right - 2, segments.last().right)
        assertEquals(22, segments.first().y)
        assertEquals(18, segments.first().height)
        assertEquals(segments[0].right, segments[1].x)
        assertEquals(emptyList(), SegmentMath.bounds(bounds, emptyList()))
        assertEquals(30 + 40 + 3 * 16 + 4, SegmentMath.width(listOf(30, 40, 0)))
    }

    @Test
    fun tightSegmentsShrinkTheirPaddingInsteadOfSpilling() {
        val segments = SegmentMath.bounds(Bounds(0, 0, 80, 22), listOf(30, 30, 30))
        assertEquals(78, segments.last().right)
        assertTrue(segments.all { it.width >= 0 })
    }
}
