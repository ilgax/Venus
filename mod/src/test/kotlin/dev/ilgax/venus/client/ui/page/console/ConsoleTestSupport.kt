package dev.ilgax.venus.client.ui.page.console

import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.SpacerNode
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.page.ConsoleParts

/** A session whose lines and state the test sets directly. */
class FakeConsoleSession : ConsoleSession {
    override var active = true
    val all = mutableListOf<String>()
    var clears = 0
    override var completions: dev.ilgax.venus.protocol.CommandCompletionsPacket? = null

    override val lines: List<String> get() = all.toList()

    override fun clear() {
        all.clear()
        clears++
    }
}

/** One log line the console drew, and where. */
data class DrawnLine(
    val line: ConsoleLineParser.Parsed,
    val selected: Boolean,
    val y: Int,
    val height: Int,
)

/** Remembers what the console asked its canvas to draw. */
class ConsoleRecorder : NodeCanvas {
    val lines = ArrayList<DrawnLine>()
    val badges = ArrayList<String>()
    val empties = ArrayList<String>()
    val dots = ArrayList<Pair<Int, Boolean>>()
    val eyebrows = ArrayList<String>()

    override fun width(text: String): Int = FakeMeasurer.width(text)

    override val lineHeight: Int get() = FakeMeasurer.lineHeight

    override fun box(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fill: Int,
        fillEnd: Int,
        border: Int,
        borderWidth: Int,
        glass: Float,
    ) {}

    override fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    ) {}

    override fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {}

    override fun popClip() {}

    override fun chip(
        label: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        badges += label
    }

    override fun eyebrow(
        text: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        eyebrows += text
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

    override fun consoleLine(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        line: ConsoleLineParser.Parsed,
        selected: Boolean,
        hovered: Boolean,
    ) {
        lines += DrawnLine(line, selected, y, height)
    }

    override fun pulseDot(
        x: Int,
        y: Int,
        color: Int,
        live: Boolean,
    ) {
        dots += color to live
    }
}

/**
 * The real Console page content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Input goes through the host's dispatcher like the game's would.
 */
class ConsoleHarness(
    parts: ConsoleParts = ConsoleParts.FULL,
    width: Int = 560,
    height: Int = 340,
    historyLimit: Int = 500,
) {
    val session = FakeConsoleSession()
    val sent = mutableListOf<String>()
    val copied = mutableListOf<String>()
    var subscriptions = 0
    var blurs = 0

    /** Whether the native command box has focus, as the page would report it. */
    var inputFocused = true

    val state =
        ConsoleState(
            session = session,
            sendCommand = { sent += it },
            subscribeLogs = { subscriptions++ },
            copyToClipboard = { copied += it },
            historyLimit = { historyLimit },
            parts = parts,
            inputFocused = { inputFocused },
            blurInput = {
                blurs++
                inputFocused = false
            },
        )
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        host.setContent { ConsoleContent(state, LINE_HEIGHT) }
        host.setBounds(Bounds(0, 0, width, height))
        frame()
    }

    /** One render frame: poll the session, recompose, lay out. */
    fun frame() {
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    /** Adds log lines and renders a frame. */
    fun add(vararg lines: String) {
        session.all += lines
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

    /** The button labelled [label]. */
    fun button(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? Pair<*, *>)?.first == label }

    fun hasButton(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { (it.layoutKey as? Pair<*, *>)?.first == label }

    fun field(): TextFieldNode? = all().filterIsInstance<TextFieldNode>().firstOrNull { it.key == ConsoleFields.INPUT }

    /** The log's scrolling list, when it is showing lines. */
    fun list(): CanvasNode? = all().filterIsInstance<CanvasNode>().firstOrNull { it.style.scrollable }

    /** The rows composed in the list. */
    fun rows(): List<VNode> = list()?.children?.filter { it is BoxNode }.orEmpty()

    fun spacers(): List<VNode> = list()?.children?.filterIsInstance<SpacerNode>().orEmpty()

    /** Draws the tree and reports what the console asked for. */
    fun draw(): ConsoleRecorder = ConsoleRecorder().also { NodeRenderer.draw(host.root, it) }

    /** The message of each line composed and drawn, in order, including the few rows kept past the edges. */
    fun drawnLines(): List<String> = draw().lines.map { it.line.message }

    /** The message of each line that shows in the log's viewport, top to bottom (the top one may be cut off). */
    fun visibleLines(): List<String> {
        val view = list()!!.bounds
        return draw().lines.filter { it.y + it.height <= view.bottom && it.y + it.height > view.y }.map { it.line.message }
    }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    /** One wheel notch over the log; positive [dy] scrolls up. */
    fun wheel(dy: Double): Boolean {
        val b = list()!!.bounds
        val handled = host.input.mouseScrolled(b.centerX, b.centerY, dy)
        frame()
        return handled
    }

    fun type(text: String) {
        field()!!.onValueChange!!.invoke(text)
        frame()
    }

    fun press(
        key: Int,
        modifiers: Int = 0,
    ): Boolean {
        val handled = host.input.keyPressed(key, modifiers)
        frame()
        return handled
    }

    fun dispose() = host.dispose()

    companion object {
        /** Font height 9 plus the 2 px gap, as in the game. */
        const val LINE_HEIGHT = 11
    }
}

fun lines(count: Int): List<String> = (1..count).map { "[12:00:%02d] [INFO] line $it".format(it % 60) }
