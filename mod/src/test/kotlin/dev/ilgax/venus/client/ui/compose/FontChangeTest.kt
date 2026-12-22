package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.UiTestSupport
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import net.minecraft.client.gui.components.EditBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Venus builds another font for another GUI scale, with other glyph widths. */
class FontChangeTest : UiTestFixture() {
    @Test
    fun `a new font measures the page again and keeps the focused box and its text`() {
        var builds = 0
        var typed by mutableStateOf("")
        val page =
            ComposePage(
                content = {
                    remember { builds++ }
                    // Room a composable reserves by measuring while it composes.
                    val room = UiRuntime.font().width("name")
                    Row {
                        Text("On")
                        TextField("box.1", typed, { typed = it }, Mod.width(room))
                    }
                },
                fields = listOf(TextFieldSpec("box", pooled = true)),
            )
        page.layout(Bounds(0, 0, 200, 100))

        fun render() = page.render(graphics, UiRuntime.font(), -1, -1, 0f)

        render()
        val box = page.takeNewWidgets().single() as EditBox
        page.setFieldFocused("box.1", true)
        box.value = "typed"
        render()
        render()
        assertEquals(1, builds)
        val x = box.x
        val width = box.width

        val wider = UiTestSupport.font(characterWidth = 9)
        UiRuntime.fontProvider = { wider }
        render()
        assertEquals(x + "On".length * 3, box.x, "the text before the box is measured again")
        assertEquals(width + "name".length * 3, box.width, "and so is the room composed for it")
        assertSame(box, page.widgets().single())
        assertTrue(box.isFocused)
        assertEquals("typed", box.value)
        assertEquals("typed", typed)

        render()
        assertEquals(2, builds)
        page.dispose()
    }
}
