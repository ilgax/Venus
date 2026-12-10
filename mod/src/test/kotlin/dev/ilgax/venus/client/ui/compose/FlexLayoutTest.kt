package dev.ilgax.venus.client.ui.compose

import dev.ilgax.venus.client.ui.compose.layout.FlexLayout
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.Dimension.Fill
import dev.ilgax.venus.client.ui.compose.node.Dimension.Fixed
import dev.ilgax.venus.client.ui.compose.node.Dimension.Percent
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.Insets
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.RootNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FlexLayoutTest {
    private fun layout(
        root: VNode,
        width: Int = 200,
        height: Int = 100,
    ) = FlexLayout.layout(root, 0, 0, width, height, FakeMeasurer)

    private fun fixed(
        w: Int,
        h: Int,
        extra: NodeStyle = NodeStyle(),
    ) = node(extra.copy(width = Fixed(w), height = Fixed(h)))

    private fun row(
        style: NodeStyle = NodeStyle(),
        vararg kids: VNode,
    ) = node(style.copy(direction = Direction.Row), *kids)

    @Test
    fun columnStacksChildrenVertically() {
        val a = fixed(50, 10)
        val b = fixed(30, 20)
        val root = node(NodeStyle(), a, b)
        layout(root)
        assertEquals(Bounds(0, 0, 50, 10), a.bounds)
        assertEquals(Bounds(0, 10, 30, 20), b.bounds)
        assertEquals(Bounds(0, 0, 200, 100), root.bounds)
    }

    @Test
    fun rowPlacesChildrenSideBySideWithGapAndPadding() {
        val a = fixed(50, 10)
        val b = fixed(30, 20)
        val root = row(NodeStyle(gap = 5, padding = Insets(4, 6, 0, 0)), a, b)
        layout(root)
        assertEquals(Bounds(4, 6, 50, 10), a.bounds)
        assertEquals(Bounds(59, 6, 30, 20), b.bounds)
    }

    @Test
    fun justifyModesDistributeLeftoverSpace() {
        fun xs(justify: Justify): List<Int> {
            val kids = listOf(fixed(20, 10), fixed(20, 10), fixed(20, 10))
            layout(row(NodeStyle(justify = justify), *kids.toTypedArray()), width = 100)
            return kids.map { it.bounds.x }
        }
        assertEquals(listOf(0, 20, 40), xs(Justify.Start))
        assertEquals(listOf(20, 40, 60), xs(Justify.Center))
        assertEquals(listOf(40, 60, 80), xs(Justify.End))
        assertEquals(listOf(0, 40, 80), xs(Justify.SpaceBetween))
        // 40 spare split into three: 6.67 around each child.
        assertEquals(listOf(7, 40, 73), xs(Justify.SpaceAround))
    }

    @Test
    fun alignItemsPlacesChildrenOnTheCrossAxis() {
        fun child(
            align: Align,
            self: Align? = null,
        ): VNode {
            val c = fixed(10, 20, NodeStyle(alignSelf = self))
            layout(row(NodeStyle(alignItems = align), c), height = 100)
            return c
        }
        assertEquals(0, child(Align.Start).bounds.y)
        assertEquals(40, child(Align.Center).bounds.y)
        assertEquals(80, child(Align.End).bounds.y)
        assertEquals(80, child(Align.Start, self = Align.End).bounds.y)
    }

    @Test
    fun stretchFillsCrossAxisOnlyForContentSizedChildren() {
        val wrap = node()
        val sized = fixed(10, 20)
        val root = row(NodeStyle(alignItems = Align.Stretch), wrap, sized)
        layout(root, height = 100)
        assertEquals(100, wrap.bounds.height)
        assertEquals(20, sized.bounds.height)
    }

    @Test
    fun fillChildrenShareFreeSpaceByWeight() {
        val a = node(NodeStyle(width = Fill(1f), height = Fixed(10)))
        val b = node(NodeStyle(width = Fill(2f), height = Fixed(10)))
        val fixed = fixed(40, 10)
        layout(row(NodeStyle(), fixed, a, b), width = 160)
        assertEquals(40, a.bounds.width)
        assertEquals(80, b.bounds.width)
        assertEquals(40, a.bounds.x)
        assertEquals(80, b.bounds.x)
    }

    @Test
    fun weightModifierOverridesMainAxisSize() {
        val a = node(NodeStyle(weight = 1f, height = Fixed(10)))
        val b = node(NodeStyle(weight = 3f, height = Fixed(10)))
        layout(row(NodeStyle(), a, b), width = 100)
        assertEquals(25, a.bounds.width)
        assertEquals(75, b.bounds.width)
    }

    @Test
    fun roundingKeepsFlexedRowsExactlyFull() {
        val kids = List(3) { node(NodeStyle(width = Fill(1f), height = Fixed(10))) }
        layout(row(NodeStyle(), *kids.toTypedArray()), width = 100)
        assertEquals(100, kids.sumOf { it.bounds.width })
        assertEquals(100, kids.last().bounds.right)
    }

    @Test
    fun fillRespectsMinAndMaxByRedistributing() {
        val capped = node(NodeStyle(width = Fill(1f), maxWidth = 20, height = Fixed(5)))
        val open = node(NodeStyle(width = Fill(1f), height = Fixed(5)))
        layout(row(NodeStyle(), capped, open), width = 100)
        assertEquals(20, capped.bounds.width)
        assertEquals(80, open.bounds.width)

        val floored = node(NodeStyle(width = Fill(1f), minWidth = 70, height = Fixed(5)))
        val other = node(NodeStyle(width = Fill(1f), height = Fixed(5)))
        layout(row(NodeStyle(), floored, other), width = 100)
        assertEquals(70, floored.bounds.width)
        assertEquals(30, other.bounds.width)
    }

    @Test
    fun minAndMaxClampFixedAndWrapSizes() {
        val big = node(NodeStyle(width = Fixed(500), maxWidth = 120, height = Fixed(5)))
        val small = node(NodeStyle(width = Fixed(5), minWidth = 30, height = Fixed(5)))
        layout(row(NodeStyle(), big, small), width = 300)
        assertEquals(120, big.bounds.width)
        assertEquals(30, small.bounds.width)
    }

    @Test
    fun shrinkTakesSpaceFromOverflowingChildrenInProportion() {
        val a = node(NodeStyle(width = Fixed(100), height = Fixed(5), shrink = 1f))
        val b = node(NodeStyle(width = Fixed(50), height = Fixed(5), shrink = 1f))
        val stiff = node(NodeStyle(width = Fixed(50), height = Fixed(5)))
        layout(row(NodeStyle(), a, b, stiff), width = 150)
        // 200 wanted, 150 available: 50 missing split 2:1 between a and b.
        assertEquals(67, a.bounds.width)
        assertEquals(33, b.bounds.width)
        assertEquals(50, stiff.bounds.width)
    }

    @Test
    fun overflowWithoutShrinkKeepsSizes() {
        val a = fixed(100, 5)
        val b = fixed(100, 5)
        layout(row(NodeStyle(), a, b), width = 150)
        assertEquals(100, b.bounds.width)
        assertEquals(100, b.bounds.x)
    }

    @Test
    fun wrapSizesFromTextMeasurer() {
        val hello = textNode("Hello")
        val root = row(NodeStyle(gap = 2, padding = Insets.all(3)), hello, textNode("ab"))
        layout(root)
        assertEquals(Bounds(3, 3, 30, 9), hello.bounds)
        assertEquals(Bounds(35, 3, 12, 9), root.children[1].bounds)
    }

    @Test
    fun wrapParentSizesToItsContent() {
        val inner = row(NodeStyle(padding = Insets.symmetric(4, 2)), textNode("abc"), fixed(10, 20))
        val root = node(NodeStyle(), inner)
        layout(root)
        assertEquals(Bounds(0, 0, 18 + 10 + 8, 20 + 4), inner.bounds)
    }

    @Test
    fun percentSizesAreFractionsOfInnerSpace() {
        val a = node(NodeStyle(width = Percent(0.25f), height = Percent(0.5f)))
        val root = row(NodeStyle(padding = Insets.all(10)), a)
        layout(root, width = 220, height = 120)
        assertEquals(50, a.bounds.width)
        assertEquals(50, a.bounds.height)
    }

    @Test
    fun nestedContainersLayOutRecursively() {
        val leaf = node(NodeStyle(width = Fill(1f), height = Fixed(10)))
        val inner = row(NodeStyle(width = Fill(1f), height = Fixed(30), padding = Insets.all(5)), leaf)
        val side = fixed(40, 30)
        val root = row(NodeStyle(gap = 10), side, inner)
        layout(root, width = 200)
        assertEquals(Bounds(50, 0, 150, 30), inner.bounds)
        assertEquals(Bounds(55, 5, 140, 10), leaf.bounds)
    }

    @Test
    fun scrollContainerKeepsFullContentHeightAndShiftsChildren() {
        val kids = List(5) { fixed(50, 40) }
        val scroller = node(NodeStyle(height = Fixed(100), scrollable = true, gap = 0), *kids.toTypedArray())
        val root = node(NodeStyle(), scroller)
        layout(root)
        assertEquals(200, scroller.contentHeight)
        assertEquals(100, scroller.maxScrollY)
        assertEquals(40, kids[1].bounds.y)

        scroller.scrollY = 30
        layout(root)
        assertEquals(-30, kids[0].bounds.y)
        assertEquals(10, kids[1].bounds.y)
    }

    @Test
    fun scrollOffsetIsClampedToContent() {
        val kids = List(3) { fixed(50, 40) }
        val scroller = node(NodeStyle(height = Fixed(100), scrollable = true), *kids.toTypedArray())
        var reported = -1
        scroller.onScrollChange = { reported = it }
        scroller.scrollY = 500
        layout(node(NodeStyle(), scroller))
        assertEquals(20, scroller.scrollY)
        assertEquals(20, reported)
        assertEquals(-20, kids[0].bounds.y)
    }

    @Test
    fun fillChildrenInScrollContainerAreContentSized() {
        val tall = node(NodeStyle(height = Fill(1f), width = Fixed(10)), fixed(5, 150))
        val scroller = node(NodeStyle(height = Fixed(100), scrollable = true), tall)
        layout(node(NodeStyle(), scroller))
        assertEquals(150, tall.bounds.height)
    }

    @Test
    fun layoutOnlyRerunsForDirtyNodes() {
        val a = textNode("a")
        val b = textNode("b")
        val root = node(NodeStyle(), a, b)
        layout(root)
        assertFalse(root.layoutDirty)
        assertFalse(a.layoutDirty)

        val oldB = b.bounds
        a.text = "abcd"
        assertTrue(a.layoutDirty)
        assertTrue(root.layoutDirty)
        assertFalse(b.layoutDirty)
        layout(root)
        assertEquals(24, a.bounds.width)
        assertFalse(root.layoutDirty)
        // b was clean and not moved (it is below a, same height): its bounds object is untouched.
        assertTrue(oldB === b.bounds)
    }

    @Test
    fun movingTheRootRepositionsCleanDescendants() {
        val a = fixed(10, 10)
        val root = RootNode().also { it.insertChild(0, node(NodeStyle(), a)) }
        FlexLayout.layout(root, 0, 0, 100, 100, FakeMeasurer)
        assertEquals(Bounds(0, 0, 10, 10), a.bounds)
        FlexLayout.layout(root, Bounds(20, 30, 100, 100), FakeMeasurer)
        assertEquals(Bounds(20, 30, 10, 10), a.bounds)
    }
}
