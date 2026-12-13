package dev.ilgax.venus.client.ui.compose.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class ActionResultTest {
    @Test
    fun `a result flashes for a moment and then is over`() {
        val result = ActionResult("save", ok = true, at = 1_000)
        assertEquals(0f, result.flash(now = 1_000))
        assertEquals(0.5f, result.flash(now = 1_000 + ActionResult.FLASH_MS / 2))
        assertNull(result.flash(now = 1_000 + ActionResult.FLASH_MS))
        assertNull(result.flash(now = 999))
    }

    @Test
    fun `only the button it belongs to shows it`() {
        val result = ActionResult("start", ok = false)
        assertSame(result, result.forKey("start"))
        assertNull(result.forKey("stop"))
    }
}
