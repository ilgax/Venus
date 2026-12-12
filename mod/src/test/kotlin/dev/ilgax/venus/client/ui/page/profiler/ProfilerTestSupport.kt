package dev.ilgax.venus.client.ui.page.profiler

import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.PROFILE_KIND_CPU
import dev.ilgax.venus.protocol.PROFILE_STATE_DONE
import dev.ilgax.venus.protocol.PROFILE_STATE_RUNNING
import dev.ilgax.venus.protocol.ProfileRunPacket
import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.protocol.ProfilerStatusPacket
import dev.ilgax.venus.state.ProfilerStatusView

/** A session whose values the test sets directly. */
class FakeProfilerSession : ProfilerSession {
    override var active = true
    override var supported = true
    override var status = ProfilerStatusView()
    override var result: ProfilerResultPacket? = null
}

fun profileRun(
    id: String = "run-1",
    kind: String = PROFILE_KIND_CPU,
    state: String = PROFILE_STATE_DONE,
    startedAt: Long = 1_700_000_000_000L,
    durationSeconds: Int = 60,
    link: String? = null,
    file: String? = null,
    message: String = "",
    remainingSeconds: Int? = null,
    onlySpikes: Boolean = false,
    saveToFile: Boolean = false,
) = ProfileRunPacket(
    id,
    kind,
    "Admin",
    startedAt,
    durationSeconds,
    onlySpikes,
    saveToFile,
    state,
    link,
    file,
    message,
    remainingSeconds,
)

fun runningProfile(
    remaining: Int? = 90,
    duration: Int = 120,
    startedAt: Long = 1_700_000_000_000L,
) = profileRun("live", state = PROFILE_STATE_RUNNING, durationSeconds = duration, remainingSeconds = remaining, startedAt = startedAt)

fun profilerStatus(
    recent: List<ProfileRunPacket> = emptyList(),
    active: ProfileRunPacket? = null,
    available: Boolean = true,
    reason: String? = null,
) = ProfilerStatusPacket("profiler_status", "status-1", available, reason, active, recent)

/** One action request the page sent. */
data class ProfilerActionCall(
    val action: String,
    val seconds: Int,
    val onlySpikes: Boolean,
    val saveToFile: Boolean,
)

/** Records the empty-state messages the page asked for. */
class EmptyRecorder : RecordingCanvas() {
    val empties = mutableListOf<String>()

    override fun emptyState(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        empties += message
    }
}

/**
 * The real Profiler page content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Clicks go through the host's input dispatcher like the game's would.
 */
class ProfilerHarness(
    status: ProfilerStatusPacket? = profilerStatus(),
    val width: Int = 560,
    val height: Int = 340,
    active: Boolean = true,
    receivedAt: Long = 1_000_000L,
) {
    val session = FakeProfilerSession()
    var statusRequests = 0
    val actions = mutableListOf<ProfilerActionCall>()
    val confirms = mutableListOf<Triple<String, String, ModalKind>>()
    val toasts = mutableListOf<Triple<ToastKind, String, String>>()
    val clipboard = mutableListOf<String>()
    val opened = mutableListOf<String>()
    var now = 1_000_000L

    /** What the confirm callback does with the action; null runs it at once. */
    var confirmHook: ((() -> Unit) -> Unit)? = null

    /** The id the next action request answers with; blank means nothing was sent. */
    var requestId: (Int) -> String = { "request-$it" }

    val state =
        ProfilerPageState(
            session = session,
            requestStatus = {
                statusRequests++
                "status-$statusRequests"
            },
            action = { action, seconds, spikes, file ->
                actions += ProfilerActionCall(action, seconds, spikes, file)
                requestId(actions.size)
            },
            confirm = { title, message, action, kind: ModalKind ->
                confirms += Triple(title, message, kind)
                confirmHook?.invoke(action) ?: action()
            },
            toast = { kind, title, message -> toasts += Triple(kind, title, message) },
            copyToClipboard = { clipboard += it },
            openUrl = { opened += it },
            clock = { now },
        )
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        session.active = active
        if (status != null) session.status = ProfilerStatusView("status-1", status, receivedAt = receivedAt)
        host.setContent { ProfilerContent(state, width, FakeMeasurer) }
        host.setBounds(Bounds(0, 0, width, height))
        frame()
    }

    /** One render frame: poll the session, recompose, lay out. */
    fun frame() {
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    /** Moves the clock on and runs a frame. */
    fun advance(ms: Long) {
        now += ms
        frame()
    }

    /** Every node in the tree, parents before children. */
    fun all(): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out.asSequence()
    }

    private fun CanvasNode.isButton(label: String): Boolean {
        val key = layoutKey as? Pair<*, *> ?: return false
        return key.first == label && key.second !is Boolean
    }

    /** The button labelled [label]. */
    fun button(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.isButton(label) }

    fun hasButton(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.isButton(label) }

    /** Every button labelled [label] (rows repeat theirs), top to bottom. */
    fun buttons(label: String): List<CanvasNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .filter { it.isButton(label) }
            .sortedBy { it.bounds.y }
            .toList()

    /** Whether the button reacts to clicks (disabled buttons do not). */
    fun enabled(label: String): Boolean = button(label).onClick != null

    /** The chip labelled [label]. */
    fun chip(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.layoutKey == label }

    fun hasChip(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.layoutKey == label }

    fun texts(): List<String> = all().filterIsInstance<TextNode>().map { it.text }.toList()

    fun hasText(text: String): Boolean = texts().any { it == text }

    /** The rows of the list showing, top to bottom. */
    fun rows(): List<BoxNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .firstOrNull { it.style.scrollable }
            ?.children
            ?.filterIsInstance<BoxNode>()
            .orEmpty()
            .sortedBy { it.bounds.y }

    /** What each row says, joined. */
    fun rowTexts(): List<String> =
        rows().map { row ->
            val out = ArrayList<String>()

            fun walk(node: VNode) {
                if (node is TextNode) out += node.text
                node.children.forEach(::walk)
            }
            walk(row)
            out.joinToString(" | ")
        }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    /** Clicks the button labelled [label]. */
    fun click(label: String): Boolean = click(button(label))

    fun clickChip(label: String): Boolean = click(chip(label))

    /** Clicks the length segment [index]. */
    fun pickLength(index: Int) {
        val control = all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? List<*>)?.contains("Until stopped") == true }
        RecordingCanvas().also { NodeRenderer.draw(host.root, it) }

        @Suppress("UNCHECKED_CAST")
        val labels = control.layoutKey as List<String>
        val segment = SegmentMath.bounds(control.bounds, labels.map(FakeMeasurer::width))[index]
        host.input.mouseClicked(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        frame()
    }

    /** Draws the tree onto a canvas that records what it was asked for. */
    fun draw(): EmptyRecorder = EmptyRecorder().also { NodeRenderer.draw(host.root, it) }

    /** Shows a new status from the server. */
    fun answerStatus(
        packet: ProfilerStatusPacket,
        receivedAt: Long = now,
    ) {
        session.status = ProfilerStatusView(packet.requestId, packet, receivedAt = receivedAt)
        frame()
    }

    /** Answers the request the page is waiting on. */
    fun answer(
        success: Boolean = true,
        message: String = "Done.",
    ) {
        session.result = ProfilerResultPacket("profiler_result", state.pendingRequestId!!, "start", success, message)
        frame()
    }

    fun dispose() = host.dispose()
}
