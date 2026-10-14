package dev.ilgax.venus.client.ui.render.font

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConsoleShaperTest {
    @Test
    fun `lines stay plain text until the console font can draw glyphs by index`() {
        // No Minecraft font has loaded in a JVM test, so nothing maps the glyph range.
        assertEquals("william_mill", ConsoleShaper.heal("william_mill", ConsoleFace.NEON))
    }

    @Test
    fun `only the bundled console face gets its glyphs mapped`() {
        assertTrue(ConsoleShaper.isConsoleFamily("Monaspace Neon Frozen"))
        assertTrue(ConsoleShaper.isConsoleFamily("Monaspace Krypton Frozen"))
        assertFalse(ConsoleShaper.isConsoleFamily("Mona Sans"))
        assertFalse(ConsoleShaper.isConsoleFamily(null))
    }

    @Test
    fun `the glyph range fits in the private-use area`() {
        assertEquals(0xF8FF, ConsoleShaper.GLYPH_BASE + ConsoleShaper.GLYPH_SLOTS - 1)
    }
}
