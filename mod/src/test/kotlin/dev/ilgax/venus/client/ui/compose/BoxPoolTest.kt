package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.compose.runtime.BoxPool
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NativeFieldHost
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.ScrollColumn
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import net.minecraft.client.gui.components.EditBox
import kotlin.test.Test
import kotlin.test.assertEquals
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
        assertTrue(!box.visible && box.isFocused)
        assertEquals("box.1", fields.focusedKey())
        assertTrue(!fields.visibleFocused())
        assertTrue(fields.widgets().size <= 12, "${fields.widgets().size} boxes")

        compose.input.mouseScrolled(10, 50, 1_000.0)
        sync()
        assertSame(box, fields.widgets()[1])
        assertTrue(box.visible && box.isFocused)
        assertEquals("typed", box.value)
        assertEquals(2, box.cursorPosition)
        compose.dispose()
    }

    private companion object {
        const val FIELDS = 300
    }
}
