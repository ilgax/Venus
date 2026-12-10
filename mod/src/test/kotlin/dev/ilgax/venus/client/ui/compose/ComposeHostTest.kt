package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.ScrollColumn
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ComposeHostTest {
    private fun dump(node: VNode): String =
        when (node) {
            is TextNode -> "T:${node.text}"
            else -> node.children.joinToString(",", "[", "]") { dump(it) }
        }

    private class CountingMeasurer : TextMeasurer {
        val measured = ArrayList<String>()

        override fun width(text: String): Int {
            measured += text
            return FakeMeasurer.width(text)
        }

        override val lineHeight: Int = 9
    }

    @Test
    fun setContentBuildsTheExpectedNodeTree() {
        val host = ComposeHost(FakeMeasurer)
        host.setContent {
            Column(Mod.fillMaxSize().padding(2)) {
                Text("title")
                Row(gap = 3) {
                    Text("a")
                    Spacer(Mod.width(4).height(4))
                    Text("b")
                }
            }
        }
        assertEquals("[[T:title,[T:a,[],T:b]]]", dump(host.root))
        host.setBounds(Bounds(0, 0, 100, 50))
        assertTrue(host.frame(0))
        val column = host.root.children[0]
        assertEquals(Bounds(0, 0, 100, 50), column.bounds)
        assertEquals(Bounds(2, 2, 30, 9), column.children[0].bounds)
        host.dispose()
    }

    @Test
    fun changingStateUpdatesOnlyTheChangedText() {
        val measurer = CountingMeasurer()
        val host = ComposeHost(measurer)
        var label by mutableStateOf("one")
        host.setContent {
            Column {
                Text(label)
                Text("static")
            }
        }
        host.setBounds(Bounds(0, 0, 100, 50))
        host.frame(0)
        val column = host.root.children[0]
        val changing = column.children[0] as TextNode
        val staticNode = column.children[1] as TextNode
        assertEquals("one", changing.text)
        measurer.measured.clear()

        label = "three"
        assertTrue(host.frame(16_000_000))
        assertSame(changing, column.children[0])
        assertSame(staticNode, column.children[1])
        assertEquals("three", changing.text)
        assertEquals("static", staticNode.text)
        // Only the changed node was measured again.
        assertEquals(listOf("three"), measurer.measured)
        assertEquals(30, changing.bounds.width)

        assertFalse(host.frame(32_000_000))
        host.dispose()
    }

    @Test
    fun conditionalContentInsertsAndRemovesNodes() {
        val host = ComposeHost(FakeMeasurer)
        var show by mutableStateOf(false)
        host.setContent {
            Column {
                Text("head")
                if (show) Text("extra")
                Text("tail")
            }
        }
        host.frame(0)
        assertEquals("[[T:head,T:tail]]", dump(host.root))

        show = true
        host.frame(1)
        assertEquals("[[T:head,T:extra,T:tail]]", dump(host.root))

        show = false
        host.frame(2)
        assertEquals("[[T:head,T:tail]]", dump(host.root))
        host.dispose()
    }

    @Test
    fun effectsRunOnTheFrameThread() {
        val host = ComposeHost(FakeMeasurer)
        var value by mutableStateOf("before")
        host.setContent {
            LaunchedEffect(Unit) { value = "after" }
            Text(value)
        }
        host.frame(0)
        assertEquals("[T:after]", dump(host.root))
        host.dispose()
    }

    @Test
    fun scrollColumnKeepsItsOffsetAcrossRecomposition() {
        val host = ComposeHost(FakeMeasurer)
        var extra by mutableStateOf(0)
        host.setContent {
            ScrollColumn(Mod.height(20)) {
                repeat(4 + extra) { Text("row $it") }
            }
        }
        host.setBounds(Bounds(0, 0, 100, 100))
        host.frame(0)
        val scroller = host.root.children[0]
        assertEquals(36, scroller.contentHeight)
        host.input.mouseScrolled(1, 1, -1.0)
        assertEquals(16, scroller.scrollY)

        extra = 1
        host.frame(1)
        assertEquals(16, scroller.scrollY)
        assertEquals(45, scroller.contentHeight)
        host.dispose()
    }

    @Test
    fun disposeRemovesNodesAndStopsFrames() {
        val host = ComposeHost(FakeMeasurer)
        var label by mutableStateOf("x")
        host.setContent { Column { Text(label) } }
        host.frame(0)
        assertEquals(1, host.root.children.size)

        host.dispose()
        assertTrue(host.root.children.isEmpty())
        label = "y"
        assertFalse(host.frame(1))
        assertTrue(host.root.children.isEmpty())
        host.dispose()
    }
}
