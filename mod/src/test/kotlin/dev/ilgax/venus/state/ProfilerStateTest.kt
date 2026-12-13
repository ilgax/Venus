package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.PROFILE_STATE_RUNNING
import dev.ilgax.venus.protocol.ProfileRunPacket
import dev.ilgax.venus.protocol.ProfilerStatusPacket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfilerStateTest {
    @AfterTest
    fun reset() = ProfilerState.reset()

    private fun run() =
        ProfileRunPacket("abc", "cpu", "Admin", 0L, 60, onlySpikes = true, state = PROFILE_STATE_RUNNING, remainingSeconds = 42)

    @Test
    fun `only the latest status answer counts and errors land where they belong`() {
        ProfilerState.beginStatus("s1")
        ProfilerState.beginStatus("s2")
        ProfilerState.updateStatus(ProfilerStatusPacket("profiler_status", "s1", true))
        assertFalse(ProfilerState.status.loaded)
        ProfilerState.updateStatus(ProfilerStatusPacket("profiler_status", "s2", true, active = run()))
        assertTrue(ProfilerState.status.loaded)
        assertEquals(
            42,
            ProfilerState.status.packet
                ?.active
                ?.remainingSeconds,
        )

        ProfilerState.updateError("s2", "nope")
        assertEquals("nope", ProfilerState.status.error)
        assertNull(ProfilerState.result)
        ProfilerState.updateError("start-1", "busy")
        assertEquals("busy", ProfilerState.result?.message)
    }
}
