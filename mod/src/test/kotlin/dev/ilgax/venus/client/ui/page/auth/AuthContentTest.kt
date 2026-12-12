package dev.ilgax.venus.client.ui.page.auth

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthContentTest {
    private val made = mutableListOf<AuthHarness>()

    private fun harness(width: Int = 560) = AuthHarness(width).also { made += it }

    @AfterTest
    fun tearDown() = made.forEach(AuthHarness::dispose)

    private fun withRequests(h: AuthHarness) {
        h.session.pending = listOf(authRequest("1", "Steve"), authRequest("2", "Alex"))
        h.frame()
    }

    // ---- Session status ----

    @Test
    fun `an active session shows its status and history`() {
        val h = harness()
        assertTrue(h.hasText("Current Session"))
        assertTrue(h.hasText("Active"))
        assertTrue(h.hasText("Session authenticated and active"))
        assertTrue(h.hasLabel("Details"))
        assertTrue(h.hasLabel("Recent History"))
        assertEquals(listOf(true), h.draw().pulses)
    }

    @Test
    fun `every handshake state is presented`() {
        val h = harness()
        h.session.handshake = AuthHandshake.EXPECTING_READY
        h.frame()
        assertTrue(h.hasText("Authenticating"))
        assertTrue(h.hasText("Awaiting server ready signal"))
        assertEquals(listOf(true), h.draw().pulses)

        h.session.handshake = AuthHandshake.IDLE
        h.frame()
        assertTrue(h.hasText("Idle"))
        assertTrue(h.hasText("No active session"))
        assertFalse(h.hasText("Active"))
        assertEquals(listOf(false), h.draw().pulses)
    }

    // ---- Pending requests ----

    @Test
    fun `with no requests the list says so and the count is zero`() {
        val h = harness()
        assertEquals(listOf("No pending requests"), h.draw().empties)
        assertTrue(h.hasLabel("0"))
        assertFalse(h.hasButton("Approve"))
    }

    @Test
    fun `requests are listed with a count and a pending status`() {
        val h = harness()
        withRequests(h)
        assertTrue(h.hasText("Steve"))
        assertTrue(h.hasText("Alex"))
        assertEquals(2, h.texts().count { it == "Pending" })
        assertTrue(h.hasLabel("2"))
        assertTrue(h.draw().empties.isEmpty())
        assertNull(h.state.selected)
    }

    @Test
    fun `picking a request shows its details with the three actions`() {
        val h = harness()
        withRequests(h)
        assertTrue(h.click(h.row("Alex")))
        assertEquals("2", h.state.selectedRequestId)
        assertTrue(h.hasText("Player: Alex"))
        assertTrue(h.hasText("UUID: uuid-2"))
        assertTrue(h.hasText("Time: 12:30"))
        assertTrue(h.hasText("Reason: Wants to join"))
        assertFalse(h.hasText("Current Session"))
        assertTrue(h.hasButton("Approve") && h.hasButton("Deny") && h.hasButton("Trust"))
    }

    @Test
    fun `Approve, Deny and Trust act on the picked request`() {
        val h = harness()
        withRequests(h)
        h.click(h.row("Steve"))
        h.click("Approve")
        h.click("Deny")
        h.click("Trust")
        assertEquals(listOf("1"), h.approved)
        assertEquals(listOf("1"), h.denied)
        assertEquals(listOf("1"), h.trusted)
        h.click(h.row("Alex"))
        h.click("Deny")
        assertEquals(listOf("1", "2"), h.denied)
    }

    @Test
    fun `without a pick the actions do nothing`() {
        val h = harness()
        withRequests(h)
        h.state.approve()
        h.state.deny()
        h.state.trust()
        assertTrue(h.approved.isEmpty() && h.denied.isEmpty() && h.trusted.isEmpty())
    }

    @Test
    fun `a request that leaves the list returns the details to the session status`() {
        val h = harness()
        withRequests(h)
        h.click(h.row("Steve"))
        h.session.pending = listOf(authRequest("2", "Alex"))
        h.frame()
        assertNull(h.state.selected)
        assertTrue(h.hasText("Current Session"))
    }

    @Test
    fun `a narrow page uses the short labels`() {
        val h = harness(width = 200)
        assertTrue(h.hasText("Session"))
        assertFalse(h.hasText("Current Session"))
        assertTrue(h.hasLabel("History"))
        assertEquals(AuthHandshake.ACTIVE, h.state.snapshot().handshake)
    }
}
