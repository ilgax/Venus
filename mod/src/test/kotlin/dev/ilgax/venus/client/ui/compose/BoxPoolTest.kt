package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.BoxPool
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NativeFieldHost
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Overlay
import dev.ilgax.venus.client.ui.compose.ui.ScrollColumn
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BoxPoolTest : UiTestFixture() {
    @Test
    fun `boxes are made only when none is free and a name keeps its box`() {
        var made = 0
        val pool = BoxPool { ++made }
        val freed = mutableListOf<Int>()

        assertEquals(setOf("a", "b"), pool.update(listOf("a", "b"), { _, _ -> false }, freed::add))
        assertEquals(2, made)
        // "b" stays, "a" gives its box to "c".
        assertEquals(setOf("c"), pool.update(listOf("b", "c"), { _, _ -> false }, freed::add))
        assertEquals(listOf(1), freed)
        assertEquals(1, pool["c"])
        assertEquals(2, pool["b"])
        assertNull(pool["a"])
        assertEquals(2, made)

        // A kept box isn't handed on.
        pool.update(listOf("d"), { key, _ -> key == "b" }, freed::add)
        assertEquals(2, pool["b"])
        assertEquals(1, pool["d"])
    }

    @Test
    fun `a focused box keeps its text and caret while scrolling, and only the fields on screen get boxes`() {
        val texts = mutableStateMapOf<Int, String>()
        val compose = ComposeHost(FakeMeasurer)
        compose.setContent {
            ScrollColumn(Mod.fillMaxSize()) {
                for (index in 0 until FIELDS) {
                    TextField("box.$index", texts[index] ?: "text $index", { texts[index] = it }, Mod.width(80).height(20))
                }
            }
        }
        val area = Bounds(0, 0, 200, 100)
        compose.setBounds(area)
        compose.frame(16_000_000)
        val fields = NativeFieldHost(listOf(TextFieldSpec("box", pooled = true)), font)

        var frame = 1

        fun sync() {
            compose.frame(16_000_000L * ++frame)
            fields.sync(compose.root, area, graphics, 0, 0)
        }

        sync()
        assertEquals(5, fields.widgets().size)
        assertEquals(5, fields.takeNew().size)
        assertTrue(fields.takeNew().isEmpty())

        val box = fields.widgets()[1] as EditBox
        fields.setFocused("box.1", true)
        box.value = "typed"
        box.moveCursorTo(2, false)
        sync()
        assertEquals("typed", texts[1])

        compose.input.mouseScrolled(10, 50, -20.0)
        sync()
        assertTrue(box.isFocused)
        assertEquals("box.1", fields.focusedKey())
        assertTrue(fields.typingFocused())
        assertTrue(fields.widgets().size <= 12, "${fields.widgets().size} boxes")

        compose.input.mouseScrolled(10, 50, 1_000.0)
        sync()
        assertSame(box, fields.widgets()[1])
        assertTrue(box.visible && box.isFocused)
        assertEquals("typed", box.value)
        assertEquals(2, box.cursorPosition)
        compose.dispose()
    }

    @Test
    fun `typing in a box scrolled off screen reaches its field and scrolls it back`() {
        val page = Page()
        val box = page.focusSecondBox()
        val x = box.x + 1.0
        val y = box.y + 1.0
        assertTrue(box.isMouseOver(x, y))

        page.scrollAway()
        assertFalse(box.isMouseOver(x, y))
        assertFalse(box.isMouseOver(box.x.toDouble() - x, y))
        assertTrue(box.x + box.width < 0 && box.y + box.height < 0, "parked at ${box.x}, ${box.y}")
        assertEquals("text 1", box.value)
        assertEquals(2, box.cursorPosition)
        // Waiting there doesn't pull the list back.
        page.sync()
        assertTrue(box.x < 0)

        assertTrue(box.charTyped(CharacterEvent('Q'.code)))
        assertEquals("teQxt 1", page.texts[1])
        page.sync()
        page.sync()
        assertTrue(box.x >= 0 && box.isMouseOver(box.x + 1.0, box.y + 1.0))
        assertTrue(box.isFocused)
        assertEquals("teQxt 1", box.value)
        assertEquals(3, box.cursorPosition)

        // A key that only moves the caret brings it back too.
        page.scrollAway()
        assertTrue(box.keyPressed(KeyEvent(InputConstants.KEY_LEFT, SDL_LEFT, 0)))
        assertEquals(2, box.cursorPosition)
        page.sync()
        page.sync()
        assertTrue(box.x >= 0)
        page.dispose()
    }

    @Test
    fun `a box under a dialog takes no typing`() {
        val page = Page()
        val box = page.focusSecondBox()
        page.dialog = true
        page.sync()
        assertTrue(box.isFocused)
        assertFalse(box.charTyped(CharacterEvent('Q'.code)))
        assertEquals("text 1", box.value)
        page.dispose()
    }

    @Test
    fun `a parked box whose field leaves the tree is hidden and unfocused`() {
        val page = Page()
        val box = page.focusSecondBox()
        page.scrollAway()
        page.count = 0
        page.sync()
        assertFalse(box.visible)
        assertFalse(box.isFocused)
        assertNull(page.fields.focusedKey())
        page.dispose()
    }

    @Test
    fun `free boxes stay out of sight when the screen shows every widget again`() {
        val page = Page()
        page.count = 2
        page.sync()
        // What activating the page or laying the screen out again does.
        page.fields.widgets().forEach { it.visible = true }
        page.sync()
        assertEquals(2, page.shown().size)

        // The page is left and entered again, and a field has moved by then.
        page.fields.hideAll()
        page.fields.widgets().forEach { it.visible = true }
        page.gap = 30
        page.sync()
        assertEquals(2, page.shown().size)
        val nodes = page.nodes()
        for (box in page.shown()) assertTrue(nodes.any { it.bounds.contains(box.x, box.y) }, "box at ${box.x}, ${box.y}")

        page.count = 0
        page.sync()
        page.fields.widgets().forEach { it.visible = true }
        page.fields.hideAll()
        assertTrue(page.shown().isEmpty())
        page.dispose()
    }

    @Test
    fun `a field that gives up its box is no longer painted with it`() {
        val page = Page()
        assertTrue(page.nodes().first().painter != null)
        page.scrollAway()
        assertNull(page.nodes().first().painter)
        page.dispose()
    }

    /** A scrolled list of pooled fields, two containers deep. */
    private inner class Page {
        val texts = mutableStateMapOf<Int, String>()
        var count by mutableStateOf(30)
        var dialog by mutableStateOf(false)

        /** Room above the first field, to move them all down. */
        var gap by mutableStateOf(0)
        private val compose = ComposeHost(FakeMeasurer)
        private val area = Bounds(0, 0, 200, 100)
        private var frame = 0
        val fields: NativeFieldHost

        init {
            compose.setContent {
                ScrollColumn(Mod.fillMaxSize()) {
                    ScrollColumn(Mod.width(200).height(150)) {
                        Spacer(Mod.height(gap))
                        for (index in 0 until count) {
                            TextField("box.$index", texts[index] ?: "text $index", { texts[index] = it }, Mod.width(80).height(20))
                        }
                    }
                }
                if (dialog) Overlay { Spacer() }
            }
            compose.setBounds(area)
            fields = NativeFieldHost(listOf(TextFieldSpec("box", pooled = true)), font)
            sync()
        }

        fun sync() {
            compose.frame(16_000_000L * ++frame)
            fields.sync(compose.root, area, graphics, 0, 0)
        }

        fun shown() = fields.widgets().filter { it.visible }

        fun nodes() = descendants(compose.root).filterIsInstance<TextFieldNode>().toList()

        private fun descendants(node: VNode): Sequence<VNode> = sequenceOf(node) + node.children.asSequence().flatMap { descendants(it) }

        fun focusSecondBox(): EditBox {
            val box = fields.widgets()[1] as EditBox
            fields.setFocused("box.1", true)
            box.moveCursorTo(2, false)
            return box
        }

        fun scrollAway() {
            compose.input.mouseScrolled(10, 50, -20.0)
            sync()
        }

        fun dispose() = compose.dispose()
    }

    private companion object {
        /** SDL's key code for the left arrow, which `EditBox` reads. */
        const val SDL_LEFT = 1073741904

        const val FIELDS = 300
    }
}
