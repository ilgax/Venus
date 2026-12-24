package dev.ilgax.venus.state

import dev.ilgax.venus.client.ui.core.AlertSettings
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.protocol.ALERT_BACKUP_FAILED
import dev.ilgax.venus.protocol.ALERT_LOW_TPS
import dev.ilgax.venus.protocol.AccessRequestEntry
import dev.ilgax.venus.protocol.AlertPacket
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class AlertStateTest {
    private val shown = mutableListOf<AlertNotice>()
    private var open = false
    private var now = 0L

    @BeforeTest
    fun setup() {
        val folder = createTempDirectory("venus-alerts")
        UiRuntime.gameDirectoryProvider = { folder }
        AlertSettings.resetForTest()
        AlertState.reset()
        AlertState.present = { shown += it }
        AlertState.panelOpen = { open }
        AlertState.clock = { now }
    }

    @AfterTest
    fun tearDown() {
        AlertState.reset()
        AlertState.present = {}
        AlertState.panelOpen = { false }
        AlertState.clock = System::currentTimeMillis
        AlertSettings.resetForTest()
        UiRuntime.gameDirectoryProvider = { createTempDirectory("venus-unused") }
    }

    private fun request(
        id: String,
        name: String,
    ) = AccessRequestEntry(id, name, "SHA256:$id", 0)

    @Test
    fun `new access requests are told of together, each once`() {
        AlertState.onAccessRequests(listOf(request("1", "Steve")))
        AlertState.onAccessRequests(listOf(request("1", "Steve")))
        AlertState.onAccessRequests(listOf(request("1", "Steve"), request("2", "Alex")))

        assertEquals(listOf("Steve asks to use Venus.", "2 people ask to use Venus."), shown.map { it.message })
        assertEquals(AlertKind.ACCESS, AlertState.takePending())
        assertNull(AlertState.takePending())
    }

    @Test
    fun `nothing is shown while the panel is open, and what was seen there stays quiet`() {
        open = true
        AlertState.onAccessRequests(listOf(request("1", "Steve")))
        AlertState.onAlert(AlertPacket("alert", ALERT_LOW_TPS, "slow"))
        open = false
        AlertState.onAccessRequests(listOf(request("1", "Steve")))

        assertEquals(emptyList(), shown)
        assertNull(AlertState.takePending())
    }

    @Test
    fun `each switch silences its own kind and is saved`() {
        AlertSettings.set(AlertKind.LOW_TPS, false)
        AlertSettings.setTpsThreshold(50)
        AlertSettings.resetForTest()

        assertFalse(AlertSettings.isOn(AlertKind.LOW_TPS))
        assertEquals(19, AlertSettings.tpsThreshold)
        AlertState.onAlert(AlertPacket("alert", ALERT_LOW_TPS, "slow"))
        AlertState.onAlert(AlertPacket("alert", ALERT_BACKUP_FAILED, "no space"))
        AlertState.onAlert(AlertPacket("alert", "something_new", "?"))
        assertEquals(listOf(AlertKind.BACKUP_FAILED), shown.map { it.kind })
    }

    @Test
    fun `an old notice no longer decides the page`() {
        AlertState.onAlert(AlertPacket("alert", ALERT_BACKUP_FAILED, "no space"))
        now = AlertState.PENDING_MS + 1
        assertNull(AlertState.takePending())
    }
}
