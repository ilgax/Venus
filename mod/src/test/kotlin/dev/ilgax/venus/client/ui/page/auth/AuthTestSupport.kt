package dev.ilgax.venus.client.ui.page.auth

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds

/** A session whose values the test sets directly. */
class FakeAuthSession : AuthSession {
    override var handshake: AuthHandshake = AuthHandshake.ACTIVE
    override var pending: List<AuthRequest> = emptyList()
}

fun authRequest(
    id: String = "req-1",
    name: String = "Steve",
) = AuthRequest(id, name, "uuid-$id", "12:30", "Wants to join")

/** Records the empty-state messages and pulse dots the page asked for. */
class AuthRecorder : RecordingCanvas() {
    val empties = mutableListOf<String>()
    val pulses = mutableListOf<Boolean>()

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

    override fun pulseDot(
        x: Int,
        y: Int,
        color: Int,
        live: Boolean,
    ) {
        pulses += live
    }
}

/** The real Auth page content on a [ComposeHost] with a fixed-width font, driven by a fake session. */
class AuthHarness(
    val width: Int = 560,
    val height: Int = 340,
) {
    val session = FakeAuthSession()
    val approved = mutableListOf<String>()
    val denied = mutableListOf<String>()
    val trusted = mutableListOf<String>()
    val state = AuthPageState(session, { approved += it }, { denied += it }, { trusted += it })
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        host.setContent { AuthContent(state, width, FakeMeasurer) }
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

    /** The text node showing [text], whose row is the request row. */
    fun row(name: String): VNode = all().filterIsInstance<TextNode>().first { it.text == name }.parent!!

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    fun click(label: String): Boolean = click(button(label))

    fun draw(): AuthRecorder = AuthRecorder().also { NodeRenderer.draw(host.root, it) }

    fun dispose() = host.dispose()
}
