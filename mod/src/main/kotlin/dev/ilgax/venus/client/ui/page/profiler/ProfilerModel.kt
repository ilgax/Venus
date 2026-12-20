package dev.ilgax.venus.client.ui.page.profiler

import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.PROFILE_KIND_HEAP
import dev.ilgax.venus.protocol.PROFILE_STATE_CANCELLED
import dev.ilgax.venus.protocol.PROFILE_STATE_DONE
import dev.ilgax.venus.protocol.PROFILE_STATE_FAILED
import dev.ilgax.venus.protocol.PROFILE_STATE_RUNNING
import dev.ilgax.venus.protocol.PROFILE_STATE_STARTING
import dev.ilgax.venus.protocol.PROFILE_STATE_UPLOADING
import dev.ilgax.venus.protocol.ProfileRunPacket
import dev.ilgax.venus.protocol.ProfilerStatusPacket
import dev.ilgax.venus.state.ProfilerStatusView

/** A line of text with the colour the page draws it in. */
data class ProfilerLine(
    val text: String,
    val color: Int,
)

/**
 * The Profiler page's decisions that need no screen: wording, colours, which buttons a run shows and
 * when the header's pieces fit. Both the classic and the Compose Profiler page use it, so they stay in
 * step.
 */
object ProfilerModel {
    const val HEADER_HEIGHT = 22
    const val LINE_HEIGHT = 12
    const val ROW_HEIGHT = 32
    const val BUTTON_H = 18
    const val CHIP_H = 14
    const val CHIP_GAP = Space.XS
    const val ACTIVE_HEIGHT = 36
    const val SMALL_W = 44
    const val CANCEL_W = 52
    const val REFRESH_W = 70

    /** Width the button labels add to their text, as on the classic page. */
    const val BUTTON_PAD = Space.XL

    /** How long the page waits for the first status before it says the server didn't answer. */
    const val LOAD_TIMEOUT_MS = 6_000L

    /** How often the status is asked again while a profile runs. */
    const val ACTIVE_REFRESH_MS = 2_000L

    /** How often the status is asked again otherwise. */
    const val IDLE_REFRESH_MS = 15_000L
    const val NO_PROFILES = "No profiles yet. Start one above."
    const val HEAP_TITLE = "Take a heap summary?"
    const val HEAP_MESSAGE = "spark counts what fills the server's memory. The server can pause for a moment while it does."
    const val CANCEL_TITLE = "Cancel the profile?"
    const val CANCEL_MESSAGE = "spark throws it away; nothing is uploaded or saved."
    const val PATH_COPIED_MESSAGE = "Download it in Files and open it at spark.lucko.me."

    fun durationLabel(seconds: Int): String = if (seconds == 0) "Until stopped" else RunTimes.formatSeconds(seconds)

    fun kindLabel(run: ProfileRunPacket): String = if (run.kind == PROFILE_KIND_HEAP) "heap summary" else "CPU profile"

    /** m:ss */
    fun clock(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

    /** Who started it, and the options it ran with. */
    fun details(
        run: ProfileRunPacket,
        withTime: Boolean,
    ): String =
        listOfNotNull(
            "by ${run.startedBy}" + if (withTime) " at ${RunTimes.formatWhen(run.startedAt)}" else "",
            "only lag spikes".takeIf { run.onlySpikes },
            "to a file".takeIf { run.saveToFile },
        ).joinToString("  ·  ")

    /** How often to ask for the status: faster while [packet] says a profile is running. */
    fun refreshEveryMs(packet: ProfilerStatusPacket?): Long = if (packet?.active != null) ACTIVE_REFRESH_MS else IDLE_REFRESH_MS

    /** Width of a button that sizes to [label]. */
    fun buttonWidth(labelWidth: Int): Int = labelWidth + BUTTON_PAD

    // ---- Header ----

    /** The text of the "only spikes" option. */
    fun spikesLabel(millis: Int): String = "Only lag spikes (> $millis ms)"

    /** Whether Refresh has room right of the length control, which is [segmentsWidth] wide, on a page [innerWidth] wide. */
    fun refreshFits(
        innerWidth: Int,
        segmentsWidth: Int,
    ): Boolean = innerWidth - REFRESH_W > segmentsWidth + VenusSpacing.SM

    /**
     * Whether Start and Heap summary ([buttonsWidth] together, with their gap) fit on the row of the two
     * option chips ([chipsWidth] together, with their gap) rather than below it.
     */
    fun buttonsShareRow(
        innerWidth: Int,
        chipsWidth: Int,
        buttonsWidth: Int,
    ): Boolean = chipsWidth + VenusSpacing.SM + buttonsWidth <= innerWidth

    /** The line under the buttons while no profile runs: why nothing can start, or where results go. */
    fun caption(
        view: ProfilerStatusView,
        waitedOut: Boolean,
        saveToFile: Boolean,
    ): ProfilerLine {
        val packet = view.packet
        return when {
            view.error != null -> ProfilerLine(view.error, VenusTheme.DANGER)
            packet == null && waitedOut -> ProfilerLine("The server didn't answer; try Refresh", VenusTheme.WARNING)
            packet == null -> ProfilerLine("Asking the server about spark...", VenusTheme.TEXT_DISABLED)
            !packet.available -> ProfilerLine(packet.reason ?: "spark isn't available here.", VenusTheme.WARNING)
            saveToFile ->
                ProfilerLine("spark saves the result in its folder on the server; open it at spark.lucko.me", VenusTheme.TEXT_DISABLED)
            else -> ProfilerLine("spark uploads the result and gives a link to its viewer", VenusTheme.TEXT_DISABLED)
        }
    }

    // ---- The profile in progress ----

    /** Whether the profile can be stopped (and so cancelled): a CPU profile that has started. */
    fun stoppable(run: ProfileRunPacket): Boolean =
        run.kind != PROFILE_KIND_HEAP && (run.state == PROFILE_STATE_RUNNING || run.state == PROFILE_STATE_STARTING)

    /** The Stop button's label: a profile that goes to a file is saved, otherwise uploaded. */
    fun stopLabel(
        run: ProfileRunPacket,
        saveToFile: Boolean,
    ): String = if (run.saveToFile || saveToFile) "Stop & save" else "Stop & upload"

    /**
     * What the progress card says. [receivedAt] is when the status arrived, so a timed profile counts down
     * between answers; [now] is the clock, both in epoch milliseconds.
     */
    fun activeHeadline(
        run: ProfileRunPacket,
        receivedAt: Long,
        now: Long,
    ): String {
        val remaining = run.remainingSeconds
        return when {
            run.state == PROFILE_STATE_STARTING -> "Starting the ${kindLabel(run)}..."
            run.state == PROFILE_STATE_UPLOADING -> run.message.ifBlank { "Uploading..." }
            run.kind == PROFILE_KIND_HEAP -> "Reading the heap..."
            remaining != null -> {
                val left = (remaining - ((now - receivedAt) / 1000).toInt()).coerceAtLeast(0)
                "CPU profile running, ${clock(left)} left"
            }
            else -> "CPU profile running for ${clock(((now - run.startedAt) / 1000).toInt().coerceAtLeast(0))}, until stopped"
        }
    }

    /** How far a timed CPU profile has got, from 0 to 1; null for one that runs until stopped or is not running. */
    fun activeFraction(
        run: ProfileRunPacket,
        receivedAt: Long,
        now: Long,
    ): Float? {
        val remaining = run.remainingSeconds ?: return null
        if (run.kind == PROFILE_KIND_HEAP || run.state != PROFILE_STATE_RUNNING || run.durationSeconds <= 0) return null
        val left = (remaining - ((now - receivedAt) / 1000).toInt()).coerceAtLeast(0)
        return (1f - left.toFloat() / run.durationSeconds).coerceIn(0f, 1f)
    }

    // ---- Recent profiles ----

    /** The shape before a recent profile, so its result reads without colour. */
    enum class RunMark { DONE, FAILED, CANCELLED, RUNNING }

    /** Done is a tick, failed a cross, cancelled a dash; one still running is a plain dot. */
    fun mark(run: ProfileRunPacket): RunMark =
        when (run.state) {
            PROFILE_STATE_DONE -> RunMark.DONE
            PROFILE_STATE_FAILED -> RunMark.FAILED
            PROFILE_STATE_CANCELLED -> RunMark.CANCELLED
            else -> RunMark.RUNNING
        }

    /** The colour of the dot before a recent profile. */
    fun dotColor(run: ProfileRunPacket): Int =
        when (run.state) {
            PROFILE_STATE_DONE -> VenusTheme.SUCCESS
            PROFILE_STATE_FAILED -> VenusTheme.DANGER
            PROFILE_STATE_CANCELLED -> VenusTheme.TEXT_DISABLED
            else -> VenusTheme.ACCENT
        }

    /** The first line of a recent profile's row. */
    fun recentTitle(run: ProfileRunPacket): String =
        if (run.kind == PROFILE_KIND_HEAP) {
            "Heap summary"
        } else {
            "CPU profile, ${if (run.durationSeconds > 0) RunTimes.formatSeconds(run.durationSeconds) else "until stopped"}"
        }

    /** The second line of a recent profile's row: its options, then the link, the file or spark's last word. */
    fun recentDetails(run: ProfileRunPacket): String {
        val outcome =
            when (run.state) {
                PROFILE_STATE_DONE -> run.link ?: run.file?.let { "Saved: $it" } ?: run.message
                else -> run.message
            }
        return listOf(details(run, withTime = false), outcome).filter { it.isNotBlank() }.joinToString("  ·  ")
    }

    fun recentDetailsColor(run: ProfileRunPacket): Int =
        if (run.state ==
            PROFILE_STATE_FAILED
        ) {
            VenusTheme.DANGER
        } else {
            VenusTheme.TEXT_DISABLED
        }

    fun recentTime(run: ProfileRunPacket): String = RunTimes.formatWhen(run.startedAt)
}
