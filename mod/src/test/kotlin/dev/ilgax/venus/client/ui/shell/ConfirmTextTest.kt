package dev.ilgax.venus.client.ui.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfirmTextTest {
    private val roomy: (String) -> Boolean = { true }

    @Test
    fun `the button repeats the question's action and object`() {
        assertEquals("Delete world.zip", ConfirmText.label("Delete world.zip?", roomy))
        assertEquals("Ban Steve", ConfirmText.label("Ban Steve?", roomy))
        assertEquals("Run Nightly", ConfirmText.label("Run Nightly now?", roomy))
    }

    @Test
    fun `a long question keeps only its verb, and a statement says Confirm`() {
        assertEquals("Refresh", ConfirmText.label("Refresh and drop your changes?") { it.length < 12 })
        assertEquals("Confirm", ConfirmText.label("Writable root", roomy))
    }

    @Test
    fun `an irreversible action asks for its object's name`() {
        assertEquals("backup-2026-12-18.zip", ConfirmText.required("Delete backup-2026-12-18.zip?"))
        assertEquals("server.properties", ConfirmText.required("Delete server.properties?"))
        assertNull(ConfirmText.required("Delete?"))
    }

    @Test
    fun `typing matches without case or surrounding spaces`() {
        assertTrue(ConfirmText.matches("  World.ZIP ", "world.zip"))
        assertFalse(ConfirmText.matches("world", "world.zip"))
    }
}
