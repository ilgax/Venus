package dev.ilgax.venus.backend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerKeyNoticeTest {
    @Test
    fun `the startup line and the command show the fingerprint as given`() {
        assertTrue("SHA256:abcd" in ServerKeyNotice.startupLine("SHA256:abcd"))
        assertEquals("Venus server key: SHA256:abcd", ServerKeyNotice.commandLines("SHA256:abcd").first())
    }
}
