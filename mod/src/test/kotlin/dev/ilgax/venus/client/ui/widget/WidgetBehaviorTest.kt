package dev.ilgax.venus.client.ui.widget

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.UiTestSupport
import dev.ilgax.venus.client.ui.core.Bounds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WidgetBehaviorTest : UiTestFixture() {
    @Test
    fun `button keyboard activation respects focus and enabled state`() {
        var presses = 0
        val button = VenusButton(width = 80, text = "Run") { presses++ }

        assertFalse(button.keyPressed(UiTestSupport.key(InputConstants.KEY_RETURN)))
        button.isFocused = true
        assertTrue(button.keyPressed(UiTestSupport.key(InputConstants.KEY_RETURN)))
        assertEquals(1, presses)

        button.enabled = false
        assertFalse(button.keyPressed(UiTestSupport.key(InputConstants.KEY_RETURN)))
        assertEquals(1, presses)
    }

    @Test
    fun `button mouse press requires visibility left button and bounds`() {
        val button = VenusButton(10, 20, 80, text = "Run") {}

        assertFalse(button.mouseClicked(UiTestSupport.mouse(20.0, 25.0, InputConstants.MOUSE_BUTTON_RIGHT), false))
        assertFalse(button.mouseClicked(UiTestSupport.mouse(200.0, 25.0, InputConstants.MOUSE_BUTTON_LEFT), false))
        assertTrue(button.mouseClicked(UiTestSupport.mouse(20.0, 25.0, InputConstants.MOUSE_BUTTON_LEFT), false))
        assertFalse(button.mouseReleased(UiTestSupport.mouse(200.0, 25.0, InputConstants.MOUSE_BUTTON_LEFT)))

        button.visible = false
        assertFalse(button.mouseClicked(UiTestSupport.mouse(20.0, 25.0, InputConstants.MOUSE_BUTTON_LEFT), false))
    }

    @Test
    fun `list clamps scroll and rejects scrollbar hit area`() {
        val list = VenusList(Bounds(10, 10, 100, 60), rowHeight = 20)
        list.scroll(99, 10)
        assertEquals(7, list.scrollOffset)
        assertEquals(7, list.hitTest(20, 15, 10))
        assertEquals(-1, list.hitTest(109, 15, 10))
        list.clampScroll(1)
        assertEquals(0, list.scrollOffset)
    }

    @Test
    fun `scrollbar drag maps thumb position to caller scroll`() {
        var scroll = 0
        val scrollbar =
            VenusScrollbar(
                x = 100,
                y = 10,
                height = 100,
                totalItems = { 20 },
                visibleItems = { 5 },
                maxScroll = { 15 },
                getScroll = { scroll },
                setScroll = { scroll = it },
            )
        val x = scrollbar.bounds.x.toDouble()

        assertTrue(scrollbar.mouseClicked(UiTestSupport.mouse(x, 50.0, InputConstants.MOUSE_BUTTON_LEFT), false))
        assertTrue(scrollbar.mouseDragged(UiTestSupport.mouse(x, 100.0, InputConstants.MOUSE_BUTTON_LEFT), 0.0, 50.0))
        assertTrue(scroll > 0)
        assertTrue(scrollbar.mouseReleased(UiTestSupport.mouse(x, 100.0, InputConstants.MOUSE_BUTTON_LEFT)))
        assertFalse(scrollbar.mouseDragged(UiTestSupport.mouse(x, 50.0, InputConstants.MOUSE_BUTTON_LEFT), 0.0, 0.0))
    }

    @Test
    fun `interactive widgets render stable visual state branches`() {
        VenusButton(10, 10, 100, text = "Run") {}
            .apply {
                isFocused = true
                leadingIcon = "run"
            }.renderVenus(graphics, 20, 15, 0f)
        VenusButton.Variant.entries.forEach { variant ->
            VenusButton(10, 10, 100, text = variant.name) {}
                .apply {
                    this.variant = variant
                    enabled = variant != VenusButton.Variant.DANGER
                }.renderVenus(graphics, 0, 0, 0f)
        }
    }
}
