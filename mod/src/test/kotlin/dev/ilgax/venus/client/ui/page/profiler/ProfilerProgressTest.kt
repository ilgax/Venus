package dev.ilgax.venus.client.ui.page.profiler

import dev.ilgax.venus.protocol.PROFILE_KIND_CPU
import dev.ilgax.venus.protocol.PROFILE_STATE_RUNNING
import dev.ilgax.venus.protocol.ProfileRunPacket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProfilerProgressTest {
    private val run =
        ProfileRunPacket("p", PROFILE_KIND_CPU, "Admin", 0, durationSeconds = 60, state = PROFILE_STATE_RUNNING, remainingSeconds = 45)

    @Test
    fun `a timed profile's bar counts on between status answers`() {
        assertEquals(0.25f, ProfilerModel.activeFraction(run, receivedAt = 1_000, now = 1_000))
        assertEquals(0.5f, ProfilerModel.activeFraction(run, receivedAt = 1_000, now = 16_000))
        assertEquals(1f, ProfilerModel.activeFraction(run, receivedAt = 1_000, now = 200_000))
    }

    @Test
    fun `a profile that runs until stopped has no bar`() {
        assertNull(ProfilerModel.activeFraction(run.copy(durationSeconds = 0, remainingSeconds = null), 0, 0))
    }
}
