package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.ModalKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModalGlyphTest {
    @Test
    fun `each kind of dialog gets its own shape`() {
        assertEquals(ModalGlyph.INFO, ModalGlyph.of(ModalKind.INFO))
        assertEquals(ModalGlyph.QUESTION, ModalGlyph.of(ModalKind.CONFIRM))
        assertEquals(ModalGlyph.WARNING, ModalGlyph.of(ModalKind.WARN))
        assertEquals(ModalGlyph.STOP, ModalGlyph.of(ModalKind.DANGER))
        assertEquals(ModalGlyph.STOP, ModalGlyph.of(ModalKind.IRREVERSIBLE))
    }

    @Test
    fun `warnings and stops are filled shapes, the others sit on a disc`() {
        assertTrue(ModalGlyph.WARNING.filled && ModalGlyph.STOP.filled)
        assertFalse(ModalGlyph.INFO.filled || ModalGlyph.QUESTION.filled)
    }
}
