package dev.ilgax.venus.client.ui.page.profiler

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.ActionResult
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.PROFILE_DURATIONS
import dev.ilgax.venus.protocol.ProfileRunPacket
import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.state.ProfilerStatusView

/**
 * What the Profiler page reads from the live session. In the game this is `SessionState` and
 * `ProfilerState`; tests use a fake. Reads must be cheap: [ProfilerPageState.poll] makes them every frame.
 */
interface ProfilerSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean

    /** Whether the server's Venus has the Profiler page. */
    val supported: Boolean

    /** The server's last status answer. */
    val status: ProfilerStatusView

    /** The newest answer to a start, stop, cancel or heap summary. */
    val result: ProfilerResultPacket?
}

/** What the Profiler page shows right now. */
enum class ProfilerView {
    /** No live session: asks to authenticate. */
    INACTIVE,

    /** The server's Venus has no Profiler. */
    UNSUPPORTED,

    /** The controls, the profile in progress and the recent ones. */
    READY,
}

/** A plain copy of the page's state, for tests. */
data class ProfilerUiSnapshot(
    val view: ProfilerView,
    val duration: Int,
    val onlySpikes: Boolean,
    val saveToFile: Boolean,
    val pendingKey: String?,
    val pendingRequestId: String?,
)

/**
 * Everything the Compose Profiler page knows and does, apart from drawing it: the length and the two
 * options, Start, Heap summary, Stop and Cancel with their confirmation and toast, and Open and Copy
 * on a recent profile. The fields are Compose state, so the composables read them and recompose when
 * they change; the methods are what clicks call.
 *
 * The session is not Compose state, so [poll] copies what the page shows from it each frame. It also
 * does what the classic page did while drawing: asks for the status now and then, keeps the countdown
 * of a timed profile and settles the answer to a request. Requests and callbacks are injected like the
 * classic page's; the state has no Minecraft in it.
 */
class ProfilerPageState(
    private val session: ProfilerSession,
    private val requestStatus: () -> String,
    /** action (start, stop, cancel, heap), duration seconds (0 until stopped), only spikes, save to file */
    private val action: (String, Int, Boolean, Boolean) -> String,
    /** Asks before a destructive action (title, message, action, kind). */
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    /** kind, title, message */
    private val toast: (ToastKind, String, String) -> Unit,
    private val copyToClipboard: (String) -> Unit,
    private val openUrl: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    var supported by mutableStateOf(true)
        private set
    var status by mutableStateOf(ProfilerStatusView(), referentialEqualityPolicy())
        private set

    /** Whether the first status has been asked for so long that the server is not going to answer. */
    var waitedOut by mutableStateOf(false)
        private set

    /** What the progress card says; it changes as a timed profile counts down. */
    var activeHeadline by mutableStateOf("")
        private set

    /** How far a timed profile has got, for its bar; null when it has no end. */
    var activeFraction by mutableStateOf<Float?>(null)
        private set

    // ---- The page itself ----

    /** The length of the next CPU profile in seconds; 0 runs until stopped. */
    var duration by mutableStateOf(PROFILE_DURATIONS[1])
        private set
    var onlySpikes by mutableStateOf(false)
        private set
    var saveToFile by mutableStateOf(false)
        private set
    var pendingKey by mutableStateOf<String?>(null)
        private set
    var pendingRequestId by mutableStateOf<String?>(null)
        private set

    /** How the last request ended, so its button can flash a ✓ or ✗. */
    var lastResult by mutableStateOf<ActionResult?>(null)
        private set

    /** Scroll position of the recent profiles. */
    val list = LazyListState()

    private var requested = false
    private var requestedAt = 0L

    /** What the page shows right now. */
    val view: ProfilerView
        get() =
            when {
                !sessionActive && status.packet == null -> ProfilerView.INACTIVE
                sessionActive && !supported -> ProfilerView.UNSUPPORTED
                else -> ProfilerView.READY
            }

    /** Whether spark is there on the server. */
    val available: Boolean get() = status.packet?.available ?: false

    /** The profile in progress, if any. */
    val active: ProfileRunPacket? get() = status.packet?.active

    /** Whether a profile or heap summary can start now. */
    val canStart: Boolean get() = available && active == null

    // ---- Per frame ----

    /** Copies the session into state and does what the page owes the server. Call once per frame while the page shows. */
    fun poll() {
        if (session.active != sessionActive) sessionActive = session.active
        if (session.supported != supported) supported = session.supported
        if (!sessionActive || !supported) {
            requested = false
            return
        }
        requestIfNeeded()
        resolveResult()
        val current = session.status
        if (current !== status) status = current
        val timedOut = current.packet == null && clock() - requestedAt > ProfilerModel.LOAD_TIMEOUT_MS
        if (timedOut != waitedOut) waitedOut = timedOut
        val headline =
            current.packet
                ?.active
                ?.let { ProfilerModel.activeHeadline(it, current.receivedAt, clock()) }
                .orEmpty()
        if (headline != activeHeadline) activeHeadline = headline
        val fraction = current.packet?.active?.let { ProfilerModel.activeFraction(it, current.receivedAt, clock()) }
        if (fraction != activeFraction) activeFraction = fraction
    }

    /** The page became active: ask for the status again. */
    fun onEnter() {
        requested = false
        requestIfNeeded()
    }

    private fun requestIfNeeded() {
        if (!session.active || !session.supported) {
            requested = false
            return
        }
        val every = ProfilerModel.refreshEveryMs(session.status.packet)
        if (!requested || clock() - requestedAt > every) refresh()
    }

    /** Asks the server for the status. */
    fun refresh() {
        requested = true
        requestedAt = clock()
        requestStatus()
    }

    // ---- Options ----

    fun pickDuration(seconds: Int) {
        duration = seconds
    }

    fun toggleSpikes() {
        onlySpikes = !onlySpikes
    }

    fun toggleSaveToFile() {
        saveToFile = !saveToFile
    }

    // ---- Actions ----

    /** Starts a CPU profile of the picked length. */
    fun start() = send("start", "start", duration)

    /** Asks, then takes a heap summary. */
    fun heapSummary() = confirm(ProfilerModel.HEAP_TITLE, ProfilerModel.HEAP_MESSAGE, { send("heap", "heap", 0) }, ModalKind.WARN)

    /** Stops the running profile and uploads or saves it. */
    fun stop() = send("stop", "stop", 0)

    /** Asks, then throws the running profile away. */
    fun cancel() = confirm(ProfilerModel.CANCEL_TITLE, ProfilerModel.CANCEL_MESSAGE, { send("cancel", "cancel", 0) }, ModalKind.DANGER)

    /** Puts the viewer link of [link] on the clipboard. */
    fun copyLink(link: String) {
        copyToClipboard(link)
        toast(ToastKind.SUCCESS, "Link copied", link)
    }

    /** Opens the viewer link in the browser. */
    fun openLink(link: String) = openUrl(link)

    /** Puts the file path of a saved profile on the clipboard. */
    fun copyPath(path: String) {
        copyToClipboard(path)
        toast(ToastKind.SUCCESS, "Path copied", ProfilerModel.PATH_COPIED_MESSAGE)
    }

    private fun send(
        key: String,
        verb: String,
        seconds: Int,
    ) {
        if (pendingRequestId != null) return
        pendingKey = key
        // A blank id means nothing was sent, so there is nothing to wait for.
        pendingRequestId = action(verb, seconds, onlySpikes && verb == "start", saveToFile).ifBlank { null }
        if (pendingRequestId == null) pendingKey = null
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = session.result?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        pendingKey?.let { lastResult = ActionResult(it, result.success) }
        pendingKey = null
        if (result.success) {
            toast(ToastKind.SUCCESS, "Profiler", result.message)
        } else {
            toast(ToastKind.DANGER, "Couldn't do that", result.message)
        }
        refresh()
    }

    /** A plain copy of the page's state. */
    fun snapshot(): ProfilerUiSnapshot =
        ProfilerUiSnapshot(
            view = view,
            duration = duration,
            onlySpikes = onlySpikes,
            saveToFile = saveToFile,
            pendingKey = pendingKey,
            pendingRequestId = pendingRequestId,
        )
}
