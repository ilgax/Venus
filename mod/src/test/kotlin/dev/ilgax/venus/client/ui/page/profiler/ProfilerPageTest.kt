package dev.ilgax.venus.client.ui.page.profiler

import dev.ilgax.venus.client.ui.compose.switch
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.PROFILE_KIND_HEAP
import dev.ilgax.venus.protocol.PROFILE_STATE_FAILED
import dev.ilgax.venus.protocol.PROFILE_STATE_STARTING
import dev.ilgax.venus.protocol.PROFILE_STATE_UPLOADING
import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.state.ProfilerStatusView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfilerPageTest {
    private val made = mutableListOf<ProfilerHarness>()

    private fun harness(
        status: dev.ilgax.venus.protocol.ProfilerStatusPacket? = profilerStatus(),
        width: Int = 560,
        height: Int = 340,
        active: Boolean = true,
    ) = ProfilerHarness(status, width, height, active).also { made += it }

    @AfterTest
    fun tearDown() = made.forEach(ProfilerHarness::dispose)

    private val linked = profileRun("a", link = "https://spark.lucko.me/abc", durationSeconds = 300)
    private val saved = profileRun("b", file = "plugins/spark/profile.sparkprofile", saveToFile = true)

    // ---- Requests and states ----

    @Test
    fun `an active session asks for the status and keeps asking`() {
        val h = harness(status = null)
        assertEquals(1, h.statusRequests)
        h.advance(5_000)
        assertEquals(1, h.statusRequests)
        h.advance(11_000)
        assertEquals(2, h.statusRequests)
        h.state.onEnter()
        assertEquals(3, h.statusRequests)
    }

    @Test
    fun `it asks more often while a profile runs`() {
        val h = harness(profilerStatus(active = runningProfile()))
        assertEquals(1, h.statusRequests)
        h.advance(2_500)
        assertEquals(2, h.statusRequests)
    }

    @Test
    fun `without a session nothing is requested and it asks to authenticate`() {
        val h = harness(status = null, active = false)
        assertEquals(ProfilerView.INACTIVE, h.state.view)
        assertEquals(0, h.statusRequests)
        assertEquals(emptyList<String>(), h.draw().empties)
        assertFalse(h.hasButton("Refresh"))
        assertFalse(h.hasButton("Start profiler"))
    }

    @Test
    fun `losing the session asks again when it returns`() {
        val h = harness()
        h.session.active = false
        h.frame()
        assertEquals(ProfilerView.READY, h.state.view)
        h.session.active = true
        h.frame()
        assertEquals(2, h.statusRequests)
    }

    @Test
    fun `a server without the profiler says so and asks nothing`() {
        val h = harness(status = null)
        h.session.supported = false
        h.frame()
        assertEquals(ProfilerView.UNSUPPORTED, h.state.view)
        assertEquals(listOf("This server's Venus doesn't have the Profiler"), h.draw().empties)
        h.advance(60_000)
        assertEquals(1, h.statusRequests)
    }

    @Test
    fun `waiting for the first status shows the controls disabled and an empty list`() {
        val h = harness(status = null)
        assertEquals(ProfilerView.READY, h.state.view)
        assertTrue(h.hasText("Asking the server about spark..."))
        assertFalse(h.enabled("Start profiler"))
        assertFalse(h.enabled("Heap summary"))
        assertTrue(h.enabled("Refresh"))
        assertTrue(h.draw().empties.isEmpty())
        assertEquals(0, h.rows().size)

        h.advance(6_500)
        assertTrue(h.hasText("The server didn't answer; try Refresh"))
    }

    @Test
    fun `an error from the server replaces the caption`() {
        val h = harness(status = null)
        h.session.status = ProfilerStatusView("status-1", null, error = "Server said no")
        h.frame()
        assertTrue(h.hasText("Server said no"))
        assertFalse(h.hasText("Asking the server about spark..."))
    }

    @Test
    fun `Refresh asks for the status now`() {
        val h = harness()
        h.click("Refresh")
        assertEquals(2, h.statusRequests)
    }

    @Test
    fun `spark missing on the server says why and blocks starting`() {
        val h = harness(profilerStatus(available = false, reason = "spark isn't installed"))
        assertTrue(h.hasText("spark isn't installed"))
        assertFalse(h.enabled("Start profiler"))
        assertFalse(h.enabled("Heap summary"))
        val noReason = harness(profilerStatus(available = false))
        assertTrue(noReason.hasText("spark isn't available here."))
    }

    // ---- Options ----

    @Test
    fun `a ready server says where results go and the option changes it`() {
        val h = harness()
        assertTrue(h.hasText("spark uploads the result and gives a link to its viewer"))
        assertTrue(h.enabled("Start profiler"))
        assertTrue(h.enabled("Heap summary"))
        h.click(h.all().switch("Save to file instead"))
        assertTrue(h.state.saveToFile)
        assertTrue(h.hasText("spark saves the result in its folder on the server; open it at spark.lucko.me"))
        h.click(h.all().switch("Save to file instead"))
        assertFalse(h.state.saveToFile)
    }

    @Test
    fun `the length control picks the length of the next profile`() {
        val h = harness()
        assertEquals(60, h.state.duration)
        h.pickLength(2)
        assertEquals(300, h.state.duration)
        h.pickLength(3)
        assertEquals(0, h.state.duration)
        h.pickLength(0)
        assertEquals(30, h.state.duration)
    }

    @Test
    fun `Refresh is left out when the page is too narrow`() {
        assertTrue(harness().hasButton("Refresh"))
        assertFalse(harness(width = 320).hasButton("Refresh"))
    }

    @Test
    fun `Start and Heap summary move below the options when the page is narrow`() {
        val wide = harness(width = 640)
        assertTrue(
            wide.button("Start profiler").bounds.y <
                wide
                    .all()
                    .switch("Save to file instead")
                    .bounds.bottom,
        )
        val narrow = harness(width = 420)
        assertTrue(
            narrow.button("Start profiler").bounds.y >
                narrow
                    .all()
                    .switch("Save to file instead")
                    .bounds.bottom,
        )
        assertEquals(narrow.button("Start profiler").bounds.y, narrow.button("Heap summary").bounds.y)
    }

    // ---- Start, heap, stop, cancel ----

    @Test
    fun `Start sends the picked length and the options`() {
        val h = harness()
        h.pickLength(2)
        h.click(h.all().switch("Only lag spikes (> 50 ms)"))
        h.click(h.all().switch("Save to file instead"))
        h.click("Start profiler")
        assertEquals(listOf(ProfilerActionCall("start", 300, true, true)), h.actions)
        assertEquals("start", h.state.pendingKey)
        assertTrue(h.hasButton("..."))
        assertFalse(h.enabled("Heap summary"))
        assertFalse(h.enabled("..."))
    }

    @Test
    fun `an answer ends the wait with a toast and a fresh status`() {
        val h = harness()
        h.click("Start profiler")
        h.answer(message = "Profiler started.")
        assertEquals(listOf(Triple(ToastKind.SUCCESS, "Profiler", "Profiler started.")), h.toasts)
        assertEquals(2, h.statusRequests)
        assertNull(h.state.pendingRequestId)
        assertTrue(h.enabled("Start profiler"))
    }

    @Test
    fun `a failed request says why`() {
        val h = harness()
        h.click("Start profiler")
        h.answer(success = false, message = "spark is busy")
        assertEquals(listOf(Triple(ToastKind.DANGER, "Couldn't do that", "spark is busy")), h.toasts)
    }

    @Test
    fun `an answer to another request is ignored`() {
        val h = harness()
        h.click("Start profiler")
        h.session.result = ProfilerResultPacket("profiler_result", "someone-else", "start", true, "x")
        h.frame()
        assertNotNull(h.state.pendingRequestId)
        assertTrue(h.toasts.isEmpty())
    }

    @Test
    fun `a request that was not sent does not wait`() {
        val h = harness()
        h.requestId = { "" }
        h.click("Start profiler")
        assertNull(h.state.pendingRequestId)
        assertTrue(h.enabled("Start profiler"))
    }

    @Test
    fun `the lag spike option only applies to a profile`() {
        val h = harness()
        h.click(h.all().switch("Only lag spikes (> 50 ms)"))
        h.click("Heap summary")
        assertEquals(listOf(ProfilerActionCall("heap", 0, false, false)), h.actions)
    }

    @Test
    fun `Heap summary asks first and only then sends`() {
        val h = harness()
        var run: (() -> Unit)? = null
        h.confirmHook = { run = it }
        h.click("Heap summary")
        assertEquals(listOf(Triple(ProfilerModel.HEAP_TITLE, ProfilerModel.HEAP_MESSAGE, ModalKind.WARN)), h.confirms)
        assertTrue(h.actions.isEmpty())
        run!!.invoke()
        h.frame()
        assertEquals(listOf(ProfilerActionCall("heap", 0, false, false)), h.actions)
        assertEquals("heap", h.state.pendingKey)
    }

    @Test
    fun `a declined heap summary sends nothing`() {
        val h = harness()
        h.confirmHook = { }
        h.click("Heap summary")
        assertEquals(1, h.confirms.size)
        assertTrue(h.actions.isEmpty())
    }

    // ---- The profile in progress ----

    @Test
    fun `a running profile shows its countdown, Stop and Cancel, and blocks starting`() {
        val h = harness(profilerStatus(active = runningProfile(remaining = 90)))
        assertTrue(h.hasText("CPU profile running, 1:30 left"))
        assertTrue(h.texts().any { it.startsWith("by Admin at ") })
        assertTrue(h.hasButton("Stop & upload"))
        assertTrue(h.hasButton("Cancel"))
        assertFalse(h.enabled("Start profiler"))
        assertFalse(h.enabled("Heap summary"))
        assertFalse(h.hasText("spark uploads the result and gives a link to its viewer"))
    }

    @Test
    fun `the countdown ticks with the clock`() {
        val h = harness(profilerStatus(active = runningProfile(remaining = 90)))
        h.advance(10_500)
        assertTrue(h.hasText("CPU profile running, 1:20 left"))
        h.advance(100_000)
        assertTrue(h.hasText("CPU profile running, 0:00 left"))
    }

    @Test
    fun `a profile with no end counts up`() {
        val h = harness(profilerStatus(active = runningProfile(remaining = null, startedAt = 1_000_000L - 65_000)))
        assertTrue(h.hasText("CPU profile running for 1:05, until stopped"))
    }

    @Test
    fun `Stop says save when results go to a file`() {
        val h = harness(profilerStatus(active = runningProfile()))
        h.click(h.all().switch("Save to file instead"))
        assertTrue(h.hasButton("Stop & save"))
        val run = harness(profilerStatus(active = runningProfile().copy(saveToFile = true)))
        assertTrue(run.hasButton("Stop & save"))
    }

    @Test
    fun `Stop sends the stop action`() {
        val h = harness(profilerStatus(active = runningProfile()))
        h.click("Stop & upload")
        assertEquals(listOf(ProfilerActionCall("stop", 0, false, false)), h.actions)
        assertEquals("stop", h.state.pendingKey)
        assertTrue(h.hasButton("..."))
        assertFalse(h.enabled("Cancel"))
    }

    @Test
    fun `Cancel asks first and only then throws the profile away`() {
        val h = harness(profilerStatus(active = runningProfile()))
        var run: (() -> Unit)? = null
        h.confirmHook = { run = it }
        h.click("Cancel")
        assertEquals(listOf(Triple(ProfilerModel.CANCEL_TITLE, ProfilerModel.CANCEL_MESSAGE, ModalKind.DANGER)), h.confirms)
        assertTrue(h.actions.isEmpty())
        run!!.invoke()
        h.frame()
        assertEquals(listOf(ProfilerActionCall("cancel", 0, false, false)), h.actions)
        h.answer(message = "Cancelled.")
        assertEquals(Triple(ToastKind.SUCCESS, "Profiler", "Cancelled."), h.toasts.last())
    }

    @Test
    fun `starting and uploading show no Stop or Cancel`() {
        val starting = harness(profilerStatus(active = profileRun(state = PROFILE_STATE_STARTING)))
        assertTrue(starting.hasText("Starting the CPU profile..."))
        assertTrue(starting.hasButton("Cancel"))
        val uploading = harness(profilerStatus(active = profileRun(state = PROFILE_STATE_UPLOADING, message = "Uploading to bytebin")))
        assertTrue(uploading.hasText("Uploading to bytebin"))
        assertFalse(uploading.hasButton("Cancel"))
        assertFalse(uploading.hasButton("Stop & upload"))
    }

    @Test
    fun `a heap summary in progress has no Stop`() {
        val h = harness(profilerStatus(active = profileRun(kind = PROFILE_KIND_HEAP, state = "running")))
        assertTrue(h.hasText("Reading the heap..."))
        assertFalse(h.hasButton("Cancel"))
    }

    // ---- Recent profiles ----

    @Test
    fun `no recent profiles says to start one`() {
        val h = harness(profilerStatus())
        assertEquals(listOf("No profiles yet. Start one above."), h.draw().empties)
        assertEquals(0, h.rows().size)
    }

    @Test
    fun `a recent profile with a link shows when, what and Open and Copy`() {
        val h = harness(profilerStatus(recent = listOf(linked)))
        assertEquals(1, h.rows().size)
        val row = h.rowTexts()[0]
        assertTrue(row.contains("CPU profile, 5 min"), row)
        assertTrue(row.contains(RunTimes.formatWhen(linked.startedAt)), row)
        assertTrue(row.contains("by Admin  ·  https://spark.lucko.me/abc"), row)
        assertTrue(h.hasButton("Open"))
        assertTrue(h.hasButton("Copy"))
        assertFalse(h.hasButton("Copy path"))
    }

    @Test
    fun `Open opens the link and Copy copies it`() {
        val h = harness(profilerStatus(recent = listOf(linked)))
        h.click("Open")
        assertEquals(listOf("https://spark.lucko.me/abc"), h.opened)
        h.click("Copy")
        assertEquals(listOf("https://spark.lucko.me/abc"), h.clipboard)
        assertEquals(listOf(Triple(ToastKind.SUCCESS, "Link copied", "https://spark.lucko.me/abc")), h.toasts)
        // They only read, so they work while a request waits.
        h.click("Heap summary")
        h.click("Open")
        assertEquals(2, h.opened.size)
    }

    @Test
    fun `a saved profile offers Copy path`() {
        val h = harness(profilerStatus(recent = listOf(saved)))
        assertTrue(h.rowTexts()[0].contains("Saved: plugins/spark/profile.sparkprofile"))
        assertFalse(h.hasButton("Open"))
        h.click("Copy path")
        assertEquals(listOf("plugins/spark/profile.sparkprofile"), h.clipboard)
        assertEquals(listOf(Triple(ToastKind.SUCCESS, "Path copied", ProfilerModel.PATH_COPIED_MESSAGE)), h.toasts)
    }

    @Test
    fun `a failed profile shows spark's message and no buttons`() {
        val h = harness(profilerStatus(recent = listOf(profileRun("f", state = PROFILE_STATE_FAILED, message = "Timed out"))))
        assertTrue(h.rowTexts()[0].contains("by Admin  ·  Timed out"))
        assertFalse(h.hasButton("Open"))
        assertFalse(h.hasButton("Copy path"))
    }

    @Test
    fun `a heap summary row is titled so`() {
        val h = harness(profilerStatus(recent = listOf(profileRun("h", kind = PROFILE_KIND_HEAP, link = "https://spark.lucko.me/h"))))
        assertTrue(h.rowTexts()[0].contains("Heap summary"))
    }

    @Test
    fun `a long list only composes the rows in view`() {
        val recent = (1..200).map { profileRun("r$it", link = "https://spark.lucko.me/$it") }
        val h = harness(profilerStatus(recent = recent))
        assertTrue(h.rows().size < 30, "rows ${h.rows().size}")
        h.host.input.mouseScrolled(100, 250, -5.0)
        h.frame()
        assertTrue(h.state.list.position > 0)
    }

    // ---- Snapshot ----

    @Test
    fun `the snapshot copies the page's state`() {
        val h = harness()
        h.pickLength(3)
        h.click(h.all().switch("Only lag spikes (> 50 ms)"))
        h.click("Start profiler")
        val snap = h.state.snapshot()
        assertEquals(ProfilerView.READY, snap.view)
        assertEquals(0, snap.duration)
        assertTrue(snap.onlySpikes)
        assertFalse(snap.saveToFile)
        assertEquals("start", snap.pendingKey)
        assertEquals("request-1", snap.pendingRequestId)
    }
}
