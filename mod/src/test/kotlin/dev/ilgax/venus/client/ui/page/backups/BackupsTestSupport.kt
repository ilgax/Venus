package dev.ilgax.venus.client.ui.page.backups

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.BACKUP_STATE_PREPARING
import dev.ilgax.venus.protocol.BACKUP_STATE_ZIPPING
import dev.ilgax.venus.protocol.BackupEntry
import dev.ilgax.venus.protocol.BackupItem
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupRestoreState
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.BackupRunPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.BackupStatusPacket
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.state.BackupStatusView

/** A session whose values the test sets directly. */
class FakeBackupsSession : BackupsSession {
    override var active = true
    override var supported = true
    override var eventsSupported = true
    override var status = BackupStatusView()
    override var result: BackupResultPacket? = null
    override var ruleResult: EventResultPacket? = null
    override var restoreSupported = true
    override var restorePreview: BackupRestoreInfoPacket? = null
    override var rules: List<EventRule> = emptyList()
    override var rulesKnown = true
}

val BACKUP_ITEMS: List<BackupItem> =
    listOf(
        BackupItem("world", "world", true),
        BackupItem("world_nether", "world", true),
        BackupItem("plugins", "folder", true),
        BackupItem("server.properties", "file", false),
    )

fun backupEntry(
    name: String,
    createdAt: Long = 1_700_000_000_000L,
    sizeBytes: Long = 3L shl 20,
    startedBy: String = "Admin",
    kept: Boolean = false,
    files: Int = 120,
    skipped: Int = 0,
) = BackupEntry(name, createdAt, sizeBytes, startedBy, kept, files, skipped)

fun backupRun(
    state: String = BACKUP_STATE_ZIPPING,
    name: String = "backup-1.zip",
    done: Long = 5L shl 20,
    total: Long = 20L shl 20,
    message: String = "",
) = BackupRunPacket(name, "Admin", 1_700_000_000_000L, state, done, total, 12, 48, message)

fun backupStatus(
    backups: List<BackupEntry> = emptyList(),
    settings: BackupSettings = BackupSettings(selection = listOf("world"), keep = 10),
    items: List<BackupItem> = BACKUP_ITEMS,
    active: BackupRunPacket? = null,
    lastFailure: String? = null,
    freeBytes: Long? = 40L shl 30,
    totalBytes: Long = backups.sumOf { it.sizeBytes },
    restore: BackupRestoreState? = null,
) = BackupStatusPacket(
    "backup_status",
    "status-1",
    settings,
    items,
    backups,
    backups.size,
    active,
    lastFailure,
    "backups",
    freeBytes,
    totalBytes,
    restore,
)

/** One action request the page sent. */
data class BackupActionCall(
    val action: String,
    val name: String,
)

/** Records the progress bars the page asked for. */
class ProgressRecorder : RecordingCanvas() {
    val bars = mutableListOf<Float>()
    val empties = mutableListOf<String>()

    override fun progress(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        progress: Float,
        color: Int,
    ) {
        bars += progress
    }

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
 * The real Backups page content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Clicks go through the host's input dispatcher like the game's would.
 */
class BackupsHarness(
    status: BackupStatusPacket? = backupStatus(),
    val width: Int = 560,
    val height: Int = 340,
    active: Boolean = true,
) {
    val session = FakeBackupsSession()
    var statusRequests = 0
    val saves = mutableListOf<BackupSettings>()
    val actions = mutableListOf<BackupActionCall>()
    val rules = mutableListOf<EventRule>()
    var ruleRequests = 0
    val confirms = mutableListOf<Triple<String, String, ModalKind>>()
    val previews = mutableListOf<String>()
    val toasts = mutableListOf<Triple<ToastKind, String, String>>()
    var now = 1_000_000L

    /** What the confirm callback does with the action; null runs it at once. */
    var confirmHook: ((() -> Unit) -> Unit)? = null

    /** The id the next request answers with; blank means nothing was sent. */
    var requestId: (Int) -> String = { "request-$it" }
    private var requests = 0

    val state =
        BackupsState(
            session = session,
            requestStatus = {
                statusRequests++
                "status-$statusRequests"
            },
            saveSettings = {
                saves += it
                requestId(++requests)
            },
            action = { action, name ->
                actions += BackupActionCall(action, name)
                requestId(++requests)
            },
            saveRule = {
                rules += it
                requestId(++requests)
            },
            requestRules = {
                ruleRequests++
                "rules-$ruleRequests"
            },
            confirm = { title, message, action, kind: ModalKind ->
                confirms += Triple(title, message, kind)
                confirmHook?.invoke(action) ?: action()
            },
            toast = { kind, title, message -> toasts += Triple(kind, title, message) },
            clock = { now },
            restorePreview = {
                previews += it
                requestId(++requests)
            },
        )
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        session.active = active
        if (status != null) session.status = BackupStatusView("status-1", status)
        host.setContent { BackupsContent(state, width, height, FakeMeasurer) }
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

    fun field(key: String): TextFieldNode? = all().filterIsInstance<TextFieldNode>().firstOrNull { it.key == key }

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

    fun type(
        key: String,
        text: String,
    ) {
        field(key)!!.onValueChange!!.invoke(text)
        frame()
    }

    /** Draws the tree onto a canvas that records what it was asked for. */
    fun draw(): ProgressRecorder = ProgressRecorder().also { NodeRenderer.draw(host.root, it) }

    /** Shows a new status from the server. */
    fun answerStatus(packet: BackupStatusPacket) {
        session.status = BackupStatusView(packet.requestId, packet)
        frame()
    }

    /** Answers the request the page is waiting on. */
    fun answer(
        success: Boolean = true,
        message: String = "Done.",
    ) {
        session.result = BackupResultPacket("backup_result", state.pendingRequestId!!, "start", success, message)
        frame()
    }

    fun dispose() = host.dispose()
}

/** A preparing run, for tests that need the other headline. */
fun preparingRun(message: String = ""): BackupRunPacket = backupRun(BACKUP_STATE_PREPARING, done = 0, total = 0, message = message)
