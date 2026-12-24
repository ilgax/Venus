package dev.ilgax.venus.client.ui.page.uisettings

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.ui.SwitchKey
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.state.AlertKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlertsCardTest {
    private class FakeAlerts : AlertsSession {
        val on = AlertKind.entries.associateWith { true }.toMutableMap()

        override fun isOn(kind: AlertKind) = on.getValue(kind)

        override fun set(
            kind: AlertKind,
            on: Boolean,
        ) {
            this.on[kind] = on
        }

        override var tpsThreshold = 15
        override var serverTooOld = false
    }

    @Test
    fun `the card has a switch per alert and a threshold`() {
        val session = FakeAlerts()
        var sent = 0
        val state = AlertsCardState(session) { sent++ }
        state.poll()
        val host = ComposeHost(FakeMeasurer)
        host.setContent { AlertsCard(state, 260) }
        host.setBounds(Bounds(0, 0, 260, 240))
        host.frame(16_000_000)

        fun all(): List<VNode> {
            val out = ArrayList<VNode>()

            fun walk(node: VNode) {
                out += node
                node.children.forEach(::walk)
            }
            walk(host.root)
            return out
        }
        val keys = all().filterIsInstance<CanvasNode>().map { it.layoutKey }
        listOf("Access requests", "Low TPS", "Failed backups").forEach { assertTrue(SwitchKey(true, it) in keys, "$it in $keys") }
        assertTrue(all().filterIsInstance<TextNode>().any { it.text == "15" })
        NodeRenderer.draw(host.root, RecordingCanvas())

        state.set(AlertKind.LOW_TPS, false)
        state.step(1)
        assertEquals(false, session.on[AlertKind.LOW_TPS])
        assertEquals(16, session.tpsThreshold)
        assertEquals(1, sent)
        host.dispose()
    }
}
