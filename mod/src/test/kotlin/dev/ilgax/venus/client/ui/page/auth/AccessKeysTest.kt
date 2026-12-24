package dev.ilgax.venus.client.ui.page.auth

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.protocol.AccessKeyEntry
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeKeys : AccessKeysSession {
    override var active = true
    override var supported = true
    override var keys: List<AccessKeyEntry>? = null
    override var total = 0
}

private class KeysHarness(
    width: Int,
) {
    val session = FakeKeys()
    var requests = 0
    val revoked = mutableListOf<AccessKeyEntry>()
    var now = 1_000_000L
    val state = AccessKeysPageState(session, { requests++ }, { revoked += it }, { now })
    private val auth = AuthPageState(FakeAuthSession(), {}, {}, {})
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        host.setContent { AccessContent(auth, state, width, FakeMeasurer) }
        host.setBounds(Bounds(0, 0, width, 280))
        frame()
    }

    fun frame() {
        repeat(2) {
            state.poll()
            nanos += 16_000_000
            host.frame(nanos)
        }
    }

    fun all(): List<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out
    }

    fun texts(): List<String> = all().filterIsInstance<TextNode>().map { it.text }

    fun buttons(label: String): List<CanvasNode> =
        all().filterIsInstance<CanvasNode>().filter { (it.layoutKey as? Pair<*, *>)?.first == label }

    fun click(node: VNode) {
        host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
    }
}

class AccessKeysTest {
    private val made = mutableListOf<KeysHarness>()

    @AfterTest
    fun tearDown() = made.forEach { it.host.dispose() }

    private fun harness(width: Int = 560) = KeysHarness(width).also { made += it }

    private val own = AccessKeyEntry("SHA256:abcdefghijklmnopqrstuvwx", "Admin", online = true, you = true)
    private val other = AccessKeyEntry("SHA256:zyxwvutsrqponmlkjihgfedc", "Steve", 0, "console")

    private fun KeysHarness.showKeys(vararg keys: AccessKeyEntry) {
        session.keys = keys.toList()
        session.total = keys.size
        state.pickTab(AccessKeysPageState.TAB_KEYS)
        frame()
    }

    @Test
    fun `keys are asked for when shown and again after a while`() {
        val h = harness()
        assertEquals(0, h.requests)
        h.state.pickTab(AccessKeysPageState.TAB_KEYS)
        h.frame()
        assertEquals(1, h.requests)
        h.now += AccessKeysModel.REFRESH_MS
        h.frame()
        assertEquals(2, h.requests)
    }

    @Test
    fun `each key is listed with its marks, short fingerprint and unknowns`() {
        for (width in listOf(560, 260)) {
            val h = harness(width)
            h.showKeys(other, own)
            val texts = h.texts()
            assertTrue("Admin" in texts && "Steve" in texts)
            assertTrue("online now" in texts)
            assertTrue("used: unknown" in texts)
            assertTrue(texts.any { it.startsWith("abcd efgh ijkl mnop · approved: unknown") }, "$texts")
            val canvases = h.all().filterIsInstance<CanvasNode>().map { it.layoutKey }
            assertTrue("you" in canvases)
            assertEquals(2, h.buttons("Revoke").size)
            NodeRenderer.draw(h.host.root, RecordingCanvas())
        }
    }

    @Test
    fun `revoke hands over the key of its row`() {
        val h = harness()
        h.showKeys(own, other)
        // Most recently used first, so the signed-in key leads.
        h.click(h.buttons("Revoke")[1])
        assertEquals(listOf(other), h.revoked)
    }

    @Test
    fun `the last key cannot be revoked here`() {
        val h = harness()
        h.showKeys(own)
        h.click(h.buttons("Revoke").single())
        assertTrue(h.revoked.isEmpty())
    }

    @Test
    fun `an older server says it needs a newer Venus`() {
        val h = harness()
        h.session.supported = false
        h.state.pickTab(AccessKeysPageState.TAB_KEYS)
        h.frame()
        assertEquals(AccessKeysScreen.UNSUPPORTED, h.state.screen)
        assertEquals(0, h.requests)
    }

    @Test
    fun `revoking your own key asks for your name, another's only to confirm`() {
        val mine = AccessKeysModel.revokeRequest(own) {}
        assertEquals("Admin", mine.requiredText)
        assertTrue("lose access" in mine.message)
        val theirs = AccessKeysModel.revokeRequest(other) {}
        assertNull(theirs.requiredText)
        assertEquals("Revoke Steve's key?", theirs.title)
        assertEquals(other.fingerprint, theirs.fingerprints.single().second)
    }
}
