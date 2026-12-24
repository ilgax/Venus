package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.UiTestSupport
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.EditBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A text size, GUI scale or face change makes Venus build new fonts. Text boxes made before it held the
 * old font, whose glyph atlas was then freed: their text garbled and the game crashed. They must move to
 * the new font and keep what was typed, the caret, the selection and focus.
 */
class TextBoxFontChangeTest : UiTestFixture() {
    @Test
    fun `boxes move to the new fonts and keep their text, caret, selection and focus`() {
        val small = UiTestSupport.font(characterWidth = 5)
        val smallConsole = UiTestSupport.font(characterWidth = 5)
        UiRuntime.fontProvider = { small }
        UiRuntime.consoleFontProvider = { smallConsole }
        var typed by mutableStateOf("")
        val page =
            ComposePage(
                content = { TextField("box.1", typed, { typed = it }, Mod.width(120)) },
                fields = listOf(TextFieldSpec("box", pooled = true), TextFieldSpec("cmd", consoleFont = true)),
            )
        page.layout(Bounds(0, 0, 200, 100))

        fun render() = page.render(graphics, UiRuntime.font(), -1, -1, 0f)

        val console = page.widgets().single() as EditBox
        render()
        val box = page.takeNewWidgets().single() as EditBox
        assertSame(small, fontOf(box))
        assertSame(smallConsole, fontOf(console))
        page.setFieldFocused("box.1", true)
        box.value = "hello world"
        box.setCursorPosition(3)
        box.setHighlightPos(8)
        render()

        val large = UiTestSupport.font(lineHeight = 11, characterWidth = 7)
        val largeConsole = UiTestSupport.font(lineHeight = 11, characterWidth = 7)
        UiRuntime.fontProvider = { large }
        UiRuntime.consoleFontProvider = { largeConsole }
        render()
        render()

        assertSame(large, fontOf(box), "the box draws with the new font")
        assertSame(largeConsole, fontOf(console), "a box not on screen moves too, to the console font")
        assertTrue(page.takeNewWidgets().isEmpty(), "no box was made again")
        assertTrue(box.isFocused)
        assertEquals("hello world", box.value)
        assertEquals("hello world", typed)
        assertEquals(3, box.cursorPosition)
        assertEquals("lo wo", box.highlighted)
        page.dispose()
    }

    private fun fontOf(box: EditBox): Font =
        EditBox::class.java.getDeclaredField("font").run {
            isAccessible = true
            get(box) as Font
        }
}
