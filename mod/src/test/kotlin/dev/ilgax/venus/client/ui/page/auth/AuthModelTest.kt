package dev.ilgax.venus.client.ui.page.auth

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.core.VenusTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuthModelTest {
    @Test
    fun `each handshake state has its label and colour`() {
        assertEquals(AuthStatus("Active", VenusTheme.SUCCESS), AuthModel.status(AuthHandshake.ACTIVE))
        assertEquals(AuthStatus("Authenticating", VenusTheme.WARNING), AuthModel.status(AuthHandshake.EXPECTING_READY))
        assertEquals(AuthStatus("Idle", VenusTheme.TEXT_MUTED), AuthModel.status(AuthHandshake.IDLE))
    }

    @Test
    fun `history is derived from the handshake and invents nothing`() {
        assertEquals(listOf("Session authenticated and active"), AuthModel.history(AuthHandshake.ACTIVE))
        assertEquals(listOf("Awaiting server ready signal"), AuthModel.history(AuthHandshake.EXPECTING_READY))
        assertEquals(listOf("No active session"), AuthModel.history(AuthHandshake.IDLE))
    }

    @Test
    fun `only a session coming up or live pulses`() {
        assertTrue(AuthModel.pulses(AuthHandshake.ACTIVE))
        assertTrue(AuthModel.pulses(AuthHandshake.EXPECTING_READY))
        assertFalse(AuthModel.pulses(AuthHandshake.IDLE))
    }

    @Test
    fun `the list takes three fifths of the width left after the gap`() {
        assertEquals(300, AuthModel.listWidth(512, 12))
        assertEquals(0, AuthModel.listWidth(12, 12))
    }

    @Test
    fun `labels give way to the short ones when they do not fit`() {
        // An eyebrow letter is 6 px plus 1 px spacing with the fixed font.
        assertEquals("Pending Requests", AuthModel.fitLabel(FakeMeasurer, "Pending Requests", "Pending", 200))
        assertEquals("Pending", AuthModel.fitLabel(FakeMeasurer, "Pending Requests", "Pending", 50))
        assertEquals("Current Session", AuthModel.captionFor(FakeMeasurer, 90))
        assertEquals("Session", AuthModel.captionFor(FakeMeasurer, 89))
    }
}
