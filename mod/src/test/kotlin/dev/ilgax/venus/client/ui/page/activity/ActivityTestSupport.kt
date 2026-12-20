package dev.ilgax.venus.client.ui.page.activity

import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.state.ActivityView

/** A session whose values the test sets directly. */
class FakeActivitySession : ActivitySession {
    override var active = true
    override var supported = true
    override var view = ActivityView()
}

fun activityEntry(
    id: Long,
    actor: String = "Admin",
    category: String = "console",
    summary: String = "ran a command",
    time: Long = 1_700_000_000_000L,
    key: String? = null,
    uuid: String? = null,
) = ActivityEntry(id, time, actor, uuid, key, category, summary)

/** One request the page sent. */
data class ActivityCall(
    val beforeId: Long?,
    val query: String,
    val categories: String,
)

/** Records the empty-state messages and tooltips the page asked for. */
class ActivityRecorder : RecordingCanvas() {
    val empties = mutableListOf<String>()
    val tooltips = mutableListOf<List<String>>()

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

    override fun tooltip(
        lines: List<String>,
        x: Int,
        y: Int,
    ) {
        tooltips += lines
    }
}

/**
 * The real Activity page content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Clicks go through the host's input dispatcher like the game's would.
 */
class ActivityHarness(
    val width: Int = 560,
    val height: Int = 340,
    active: Boolean = true,
    view: ActivityView = ActivityView(loaded = true),
    showHeads: Boolean = true,
) {
    val session = FakeActivitySession()
    val calls = mutableListOf<ActivityCall>()
    var now = 1_700_000_100_000L
    var heads = showHeads

    val state =
        ActivityPageState(
            session = session,
            request = { before, query, categories ->
                calls += ActivityCall(before, query, categories)
                "request-${calls.size}"
            },
            showPlayerHeads = { heads },
            clock = { now },
        )
    val menu = MenuState()
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        session.active = active
        session.view = view
        host.setContent { WithMenu(menu) { ActivityContent(state, width, FakeMeasurer) } }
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

    fun all(): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out.asSequence()
    }

    fun texts(): List<String> = all().filterIsInstance<TextNode>().map { it.text }.toList()

    fun hasText(text: String): Boolean = texts().any { it == text }

    /** Whether a chip or eyebrow label with this text is on the page. */
    fun hasLabel(text: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.layoutKey == text }

    private fun CanvasNode.isButton(label: String): Boolean {
        val key = layoutKey as? Pair<*, *> ?: return false
        return key.first == label && key.second !is Boolean
    }

    fun hasButton(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.isButton(label) }

    fun button(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.isButton(label) }

    fun hasSearchBox(): Boolean = all().any { it is TextFieldNode && it.key == ActivityFields.SEARCH }

    /** The entry rows of the list showing, top to bottom; day headings are left out. */
    fun rows(): List<BoxNode> = items().filter { it.hasText() }

    /** The day headings showing, top to bottom. */
    fun days(): List<String> =
        items().filterNot { it.hasText() }.mapNotNull { row ->
            (row.children.firstOrNull() as? CanvasNode)?.layoutKey as? String
        }

    private fun items(): List<BoxNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .firstOrNull { it.style.scrollable }
            ?.children
            ?.filterIsInstance<BoxNode>()
            .orEmpty()
            .sortedBy { it.bounds.y }

    private fun VNode.hasText(): Boolean = this is TextNode || children.any { it.hasText() }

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

    /** The chip labels in the rows showing. */
    fun rowChips(): List<String> =
        rows().flatMap { row ->
            val out = ArrayList<String>()

            fun walk(node: VNode) {
                if (node is CanvasNode && node.layoutKey is String) out += node.layoutKey as String
                node.children.forEach(::walk)
            }
            walk(row)
            out
        }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    fun click(label: String): Boolean = click(button(label))

    /** Opens the dropdown saying [label] with a click and picks option [index] of its menu. */
    fun choose(
        label: String,
        index: Int,
    ) {
        click(all().dropdown(label)!!)
        check(menu.isOpen) { "the menu of $label did not open" }
        menu.pick(index)
        frame()
    }

    /** Clicks the filter segment [index]. */
    fun pickFilter(index: Int) {
        val control = all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? List<*>)?.contains("Console") == true }
        // The control learns where its segments are when it draws.
        RecordingCanvas().also { NodeRenderer.draw(host.root, it) }
        val segment = SegmentMath.bounds(control.bounds, ActivityModel.FILTER_LABELS.map(FakeMeasurer::width))[index]
        host.input.mouseClicked(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        frame()
    }

    fun hasFilterSegments(): Boolean = all().filterIsInstance<CanvasNode>().any { (it.layoutKey as? List<*>)?.contains("Console") == true }

    /** Puts the pointer over row [index] of those showing. */
    fun hover(index: Int) {
        val b = rows()[index].bounds
        host.input.mouseMoved(b.centerX, b.centerY)
        frame()
    }

    /** Shows a new list from the server. */
    fun answer(
        entries: List<ActivityEntry>,
        next: Long? = null,
        loading: Boolean = false,
        error: String? = null,
        loaded: Boolean = true,
    ) {
        session.view = ActivityView("request-${calls.size}", false, entries, next, loading, loaded, error)
        frame()
    }

    /** Draws the tree onto a canvas that records what it was asked for. */
    fun draw(): ActivityRecorder = ActivityRecorder().also { NodeRenderer.draw(host.root, it) }

    fun dispose() = host.dispose()
}
