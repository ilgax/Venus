package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventHistoryGetPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.PROFILE_KIND_HEAP
import dev.ilgax.venus.protocol.PROFILE_STATE_CANCELLED
import dev.ilgax.venus.protocol.PROFILE_STATE_DONE
import dev.ilgax.venus.protocol.PROFILE_STATE_FAILED
import dev.ilgax.venus.protocol.PROFILE_STATE_RUNNING
import dev.ilgax.venus.protocol.PROFILE_STATE_UPLOADING
import dev.ilgax.venus.protocol.ProfilerActionPacket
import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.protocol.ProfilerStatusGetPacket
import dev.ilgax.venus.protocol.ProfilerStatusPacket
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendProfilerHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private val commands = mutableListOf<String>()
    private val later = mutableListOf<() -> Unit>()
    private var sparkInstalled = true
    private var now = 1_000_000L
    private lateinit var dir: Path
    private lateinit var platform: BackendPlatform
    private lateinit var handler: BackendProfilerHandler

    @BeforeTest
    fun setup() {
        dir = createTempDirectory("venus-profiler-test")
        platform = mockk(relaxed = true)
        every { platform.dataDirectory } returns dir
        every { platform.config } returns BackendConfig()
        every { platform.hasCommand("spark") } answers { sparkInstalled }
        every { platform.captureServerCommand(any(), any()) } answers {
            commands += firstArg<String>()
            true
        }
        every { platform.sendData(player, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        every { platform.scheduler } returns
            object : BackendScheduler {
                override fun runLater(
                    delayTicks: Long,
                    task: () -> Unit,
                ): BackendTask {
                    later += task
                    return BackendTask { later.remove(task) }
                }

                override fun runRepeating(
                    delayTicks: Long,
                    periodTicks: Long,
                    task: () -> Unit,
                ) = BackendTask { }
            }
        handler = BackendProfilerHandler(platform, json) { now }
    }

    private fun act(
        action: String,
        seconds: Int = 0,
        spikes: Boolean = false,
        save: Boolean = false,
    ): ProfilerResultPacket {
        handler.handleAction(player, ProfilerActionPacket("profiler_action", "a${sent.size}", action, seconds, spikes, save))
        return json.decodeFromString(sent.last())
    }

    private fun status(): ProfilerStatusPacket {
        handler.handleStatusGet(player, ProfilerStatusGetPacket("profiler_status_get", "s${sent.size}"))
        return json.decodeFromString(sent.last())
    }

    private fun spark(vararg lines: String) = lines.forEach(handler::onConsoleLine)

    private fun runLater() {
        while (later.isNotEmpty()) later.removeAt(0)()
    }

    @Test
    fun `nothing is logged while spark's last line is being read, as that can be inside the log appender`() {
        val logger = mockk<BackendLogger>(relaxed = true)
        val logged = mutableListOf<String>()
        val finished = mutableListOf<String?>()
        every { platform.logger } returns logger
        every { logger.info(any()) } answers {
            logged += firstArg<String>()
            Unit
        }
        assertNull(handler.startForEvent(30, false, "rule") { finished += it.link })
        logged.clear()

        spark("[\u26A1] Profiler stopped & upload complete!", "https://spark.lucko.me/abc123")
        assertEquals(emptyList(), logged)
        assertEquals(emptyList(), finished)
        assertNull(status().active)

        runLater()
        assertEquals(listOf("Venus spark CPU profile done: https://spark.lucko.me/abc123"), logged)
        assertEquals(listOf<String?>("https://spark.lucko.me/abc123"), finished)
    }

    @Test
    fun `a timed profile follows spark to its link and is remembered`() {
        assertTrue(act("start", 30, spikes = true).success)
        assertEquals(listOf("spark profiler start --timeout 30 --only-ticks-over 50"), commands)

        spark("\u00A78[\u00A7e\u00A7l\u26A1\u00A78] \u00A77Profiler is now running! (async)")
        now += 10_000
        val running = status().active!!
        assertEquals(PROFILE_STATE_RUNNING, running.state)
        assertEquals(20, running.remainingSeconds)
        assertEquals("Admin", running.startedBy)

        // A link before spark says the upload is done belongs to someone else.
        spark("https://example.com/not-ours")
        spark("[\u26A1] The active profiler has completed! Uploading results...")
        assertEquals(PROFILE_STATE_UPLOADING, status().active!!.state)
        spark("\u001B[33m[\u26A1] Profiler stopped & upload complete!\u001B[0m", "https://spark.lucko.me/abc123")
        // The console copy of the same answer changes nothing.
        spark("[\u26A1] Profiler stopped & upload complete!", "https://spark.lucko.me/zzz")

        val done = status()
        assertNull(done.active)
        assertEquals(PROFILE_STATE_DONE, done.recent.single().state)
        assertEquals("https://spark.lucko.me/abc123", done.recent.single().link)
        assertTrue(done.recent.single().onlySpikes)

        val reloaded = BackendProfilerHandler(platform, json) { now }
        reloaded.handleStatusGet(player, ProfilerStatusGetPacket("profiler_status_get", "again"))
        val fromDisk = json.decodeFromString<ProfilerStatusPacket>(sent.last())
        assertEquals("https://spark.lucko.me/abc123", fromDisk.recent.single().link)
    }

    @Test
    fun `a timed profile going to a file says it is saving`() {
        act("start", 60, save = true)
        spark("[\u26A1] Profiler is now running! (async)")
        spark("[\u26A1] The active profiler has completed! Uploading results...")
        assertEquals("Saving...", status().active!!.message)
    }

    @Test
    fun `one profile at a time`() {
        act("start", 60)
        val second = act("heap")
        assertFalse(second.success)
        assertTrue(second.message.contains("already running"))
        assertEquals(1, commands.size)
    }

    @Test
    fun `an open-ended profile is stopped to a file`() {
        act("start")
        assertEquals("spark profiler start", commands.last())
        spark("[\u26A1] Profiler is now running!")
        assertNull(status().active!!.remainingSeconds)
        assertTrue(act("stop", save = true).success)
        assertEquals("spark profiler stop --save-to-file", commands.last())
        spark(
            "[\u26A1] Stopping the profiler & saving results, please wait...",
            "[\u26A1] Profiler stopped & save complete!",
            "[\u26A1] Data has been written to: C:\\srv\\plugins\\spark\\profile-2026.sparkprofile",
        )
        val profile = status().recent.single()
        assertEquals(PROFILE_STATE_DONE, profile.state)
        assertEquals("C:\\srv\\plugins\\spark\\profile-2026.sparkprofile", profile.file)
        assertTrue(profile.saveToFile)
    }

    @Test
    fun `spark refusing or going quiet ends the profile`() {
        act("start", 30, spikes = true)
        spark("[\u26A1] Tick counting is not supported!")
        assertEquals(PROFILE_STATE_FAILED, status().recent.first().state)

        act("start", 30)
        now += 25_000
        handler.tick()
        val quiet = status().recent.first()
        assertEquals(PROFILE_STATE_FAILED, quiet.state)
        assertTrue(quiet.message.contains("didn't report"))

        act("start", 30)
        spark("[\u26A1] Profiler is already running!")
        assertTrue(
            status()
                .recent
                .first()
                .message
                .contains("wasn't started here"),
        )
    }

    @Test
    fun `cancel and heap summaries`() {
        act("start")
        spark("[\u26A1] Profiler is now running!")
        assertTrue(act("cancel").success)
        assertEquals("spark profiler cancel", commands.last())
        assertEquals(PROFILE_STATE_CANCELLED, status().recent.first().state)

        assertTrue(act("heap").success)
        assertEquals("spark heapsummary", commands.last())
        assertFalse(act("stop").success)
        spark(
            "[\u26A1] Creating a new heap dump summary, please wait...",
            "[\u26A1] Heap dump summmary output:",
            "https://spark.lucko.me/heap1",
        )
        val heap = status().recent.first()
        assertEquals(PROFILE_KIND_HEAP, heap.kind)
        assertEquals("https://spark.lucko.me/heap1", heap.link)
    }

    @Test
    fun `without spark the page says so and starts nothing`() {
        sparkInstalled = false
        val status = status()
        assertFalse(status.available)
        assertTrue(status.reason!!.contains("spark"))
        assertFalse(act("start", 30).success)
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `an event rule waits for the profile and passes on its link`() {
        val ran = mutableListOf<String>()
        every { platform.runServerCommand(any()) } answers {
            ran += firstArg<String>()
            true
        }
        val events = BackendEventsHandler(platform, json, profiler = handler)
        val rule =
            EventRule(
                "",
                "Lag check",
                true,
                EventTrigger("player_join"),
                listOf(EventAction(EVENT_ACTION_PROFILE, seconds = 60, onlySpikes = true), EventAction(EVENT_ACTION_COMMAND, "say {link}")),
            )
        events.handleSave(player, EventRuleSavePacket("event_rule_save", "save", rule))
        val id = json.decodeFromString<EventResultPacket>(sent.last()).ruleId!!
        events.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        runLater()

        assertEquals("spark profiler start --timeout 60 --only-ticks-over 50", commands.single())
        assertEquals("Event \"Lag check\"", status().active!!.startedBy)
        assertTrue(ran.isEmpty())

        spark(
            "[\u26A1] Profiler is now running!",
            "[\u26A1] The active profiler has completed! Uploading results...",
            "[\u26A1] Profiler stopped & upload complete!",
            "https://spark.lucko.me/lag",
        )
        runLater()

        assertEquals(listOf("say https://spark.lucko.me/lag"), ran)
        events.handleHistoryGet(player, EventHistoryGetPacket("event_history_get", "h"))
        val run = json.decodeFromString<EventHistoryPacket>(sent.last()).runs.single()
        assertEquals(true, run.success)
        assertEquals("https://spark.lucko.me/lag", run.link)
    }

    @Test
    fun `lines are read the way spark words them`() {
        assertEquals(
            "Profiler is now running!",
            BackendProfilerHandler.normalize("\u00A78[\u00A7e\u26A1\u00A78] \u00A77Profiler is now running!"),
        )
        assertEquals("https://spark.lucko.me/x", BackendProfilerHandler.normalize("  https://spark.lucko.me/x "))
        assertEquals(
            BackendProfilerHandler.Signal.SavingInstead,
            BackendProfilerHandler.interpret(
                "cpu",
                "An error occurred whilst uploading the results. Attempting to save to disk instead.",
            ),
        )
        assertNull(BackendProfilerHandler.interpret("cpu", "You can view the profile file using the web app @ https://spark.lucko.me/"))
    }
}
