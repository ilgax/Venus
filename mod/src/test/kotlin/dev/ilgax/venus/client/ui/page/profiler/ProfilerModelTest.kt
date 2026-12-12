package dev.ilgax.venus.client.ui.page.profiler

import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.PROFILE_KIND_HEAP
import dev.ilgax.venus.protocol.PROFILE_STATE_CANCELLED
import dev.ilgax.venus.protocol.PROFILE_STATE_FAILED
import dev.ilgax.venus.protocol.PROFILE_STATE_STARTING
import dev.ilgax.venus.protocol.PROFILE_STATE_UPLOADING
import dev.ilgax.venus.state.ProfilerStatusView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProfilerModelTest {
    @Test
    fun `lengths and clocks read the way the classic page wrote them`() {
        assertEquals("Until stopped", ProfilerModel.durationLabel(0))
        assertEquals("30s", ProfilerModel.durationLabel(30))
        assertEquals("5 min", ProfilerModel.durationLabel(300))
        assertEquals("1:05", ProfilerModel.clock(65))
        assertEquals("0:00", ProfilerModel.clock(0))
        assertEquals("12:09", ProfilerModel.clock(729))
    }

    @Test
    fun `details say who started it and with which options`() {
        val plain = profileRun()
        assertEquals("by Admin", ProfilerModel.details(plain, withTime = false))
        assertEquals("by Admin at ${RunTimes.formatWhen(plain.startedAt)}", ProfilerModel.details(plain, withTime = true))
        assertEquals(
            "by Admin  ·  only lag spikes  ·  to a file",
            ProfilerModel.details(profileRun(onlySpikes = true, saveToFile = true), withTime = false),
        )
    }

    @Test
    fun `the caption explains why nothing runs, or where results go`() {
        fun caption(
            view: ProfilerStatusView,
            waitedOut: Boolean = false,
            file: Boolean = false,
        ) = ProfilerModel.caption(view, waitedOut, file)

        assertEquals("Asking the server about spark...", caption(ProfilerStatusView()).text)
        assertEquals(VenusTheme.TEXT_DISABLED, caption(ProfilerStatusView()).color)
        assertEquals("The server didn't answer; try Refresh", caption(ProfilerStatusView(), waitedOut = true).text)
        assertEquals(VenusTheme.WARNING, caption(ProfilerStatusView(), waitedOut = true).color)
        assertEquals("Nope", caption(ProfilerStatusView(error = "Nope")).text)
        assertEquals(VenusTheme.DANGER, caption(ProfilerStatusView(error = "Nope")).color)

        val missing = ProfilerStatusView("a", profilerStatus(available = false, reason = "spark isn't installed"))
        assertEquals("spark isn't installed", caption(missing).text)
        assertEquals(VenusTheme.WARNING, caption(missing).color)
        val noReason = ProfilerStatusView("a", profilerStatus(available = false))
        assertEquals("spark isn't available here.", caption(noReason).text)

        val ready = ProfilerStatusView("a", profilerStatus())
        assertEquals("spark uploads the result and gives a link to its viewer", caption(ready).text)
        assertEquals("spark saves the result in its folder on the server; open it at spark.lucko.me", caption(ready, file = true).text)
    }

    @Test
    fun `only a started CPU profile can be stopped`() {
        assertTrue(ProfilerModel.stoppable(runningProfile()))
        assertTrue(ProfilerModel.stoppable(profileRun(state = PROFILE_STATE_STARTING)))
        assertFalse(ProfilerModel.stoppable(profileRun(state = PROFILE_STATE_UPLOADING)))
        assertFalse(ProfilerModel.stoppable(profileRun(kind = PROFILE_KIND_HEAP, state = "running")))
    }

    @Test
    fun `Stop saves when the profile goes to a file`() {
        assertEquals("Stop & upload", ProfilerModel.stopLabel(runningProfile(), saveToFile = false))
        assertEquals("Stop & save", ProfilerModel.stopLabel(runningProfile(), saveToFile = true))
        assertEquals("Stop & save", ProfilerModel.stopLabel(runningProfile().copy(saveToFile = true), saveToFile = false))
    }

    @Test
    fun `the headline counts a timed profile down between answers`() {
        val run = runningProfile(remaining = 90)
        assertEquals("CPU profile running, 1:30 left", ProfilerModel.activeHeadline(run, receivedAt = 10_000, now = 10_000))
        assertEquals("CPU profile running, 1:20 left", ProfilerModel.activeHeadline(run, receivedAt = 10_000, now = 20_900))
        assertEquals("CPU profile running, 0:00 left", ProfilerModel.activeHeadline(run, receivedAt = 10_000, now = 500_000))
    }

    @Test
    fun `the headline counts up for a profile that runs until stopped`() {
        val run = runningProfile(remaining = null, startedAt = 100_000)
        assertEquals("CPU profile running for 1:05, until stopped", ProfilerModel.activeHeadline(run, 0, 165_000))
        assertEquals("CPU profile running for 0:00, until stopped", ProfilerModel.activeHeadline(run, 0, 50_000))
    }

    @Test
    fun `the headline for starting, uploading and a heap summary`() {
        assertEquals("Starting the CPU profile...", ProfilerModel.activeHeadline(profileRun(state = PROFILE_STATE_STARTING), 0, 0))
        assertEquals(
            "Starting the heap summary...",
            ProfilerModel.activeHeadline(profileRun(kind = PROFILE_KIND_HEAP, state = PROFILE_STATE_STARTING), 0, 0),
        )
        assertEquals("Uploading...", ProfilerModel.activeHeadline(profileRun(state = PROFILE_STATE_UPLOADING), 0, 0))
        assertEquals(
            "Sending to bytebin",
            ProfilerModel.activeHeadline(profileRun(state = PROFILE_STATE_UPLOADING, message = "Sending to bytebin"), 0, 0),
        )
        assertEquals("Reading the heap...", ProfilerModel.activeHeadline(profileRun(kind = PROFILE_KIND_HEAP, state = "running"), 0, 0))
    }

    @Test
    fun `recent profiles are coloured by how they ended`() {
        assertEquals(VenusTheme.SUCCESS, ProfilerModel.dotColor(profileRun()))
        assertEquals(VenusTheme.DANGER, ProfilerModel.dotColor(profileRun(state = PROFILE_STATE_FAILED)))
        assertEquals(VenusTheme.TEXT_DISABLED, ProfilerModel.dotColor(profileRun(state = PROFILE_STATE_CANCELLED)))
        assertEquals(VenusTheme.ACCENT, ProfilerModel.dotColor(runningProfile()))
    }

    @Test
    fun `a recent profile's title and details`() {
        assertEquals("CPU profile, 1 min", ProfilerModel.recentTitle(profileRun(durationSeconds = 60)))
        assertEquals("CPU profile, until stopped", ProfilerModel.recentTitle(profileRun(durationSeconds = 0)))
        assertEquals("Heap summary", ProfilerModel.recentTitle(profileRun(kind = PROFILE_KIND_HEAP)))

        assertEquals(
            "by Admin  ·  https://spark.lucko.me/abc",
            ProfilerModel.recentDetails(profileRun(link = "https://spark.lucko.me/abc", file = "ignored.sparkprofile")),
        )
        assertEquals(
            "by Admin  ·  to a file  ·  Saved: p.sparkprofile",
            ProfilerModel.recentDetails(profileRun(file = "p.sparkprofile", saveToFile = true)),
        )
        assertEquals("by Admin  ·  uploaded", ProfilerModel.recentDetails(profileRun(message = "uploaded")))
        assertEquals(
            "by Admin  ·  Timed out",
            ProfilerModel.recentDetails(profileRun(state = PROFILE_STATE_FAILED, message = "Timed out", link = "x")),
        )
        assertEquals(VenusTheme.DANGER, ProfilerModel.recentDetailsColor(profileRun(state = PROFILE_STATE_FAILED)))
        assertEquals(VenusTheme.TEXT_DISABLED, ProfilerModel.recentDetailsColor(profileRun()))
    }

    @Test
    fun `refresh is quicker while a profile runs`() {
        assertEquals(ProfilerModel.IDLE_REFRESH_MS, ProfilerModel.refreshEveryMs(null))
        assertEquals(ProfilerModel.ACTIVE_REFRESH_MS, ProfilerModel.refreshEveryMs(profilerStatus(active = runningProfile())))
    }

    @Test
    fun `Refresh and the buttons need room`() {
        assertTrue(ProfilerModel.refreshFits(532, 250))
        assertFalse(ProfilerModel.refreshFits(300, 250))
        assertTrue(ProfilerModel.buttonsShareRow(532, 300, 200))
        assertFalse(ProfilerModel.buttonsShareRow(532, 400, 200))
        assertEquals("Only lag spikes (> 50 ms)", ProfilerModel.spikesLabel(50))
    }
}
