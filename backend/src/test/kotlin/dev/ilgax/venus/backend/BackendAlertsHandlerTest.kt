package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ALERT_BACKUP_FAILED
import dev.ilgax.venus.protocol.ALERT_LOW_TPS
import dev.ilgax.venus.protocol.AlertPacket
import dev.ilgax.venus.protocol.AlertSubscribePacket
import dev.ilgax.venus.protocol.PeerProtocol
import dev.ilgax.venus.protocol.VenusProtocol
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.UUID
import kotlin.test.assertEquals

class BackendAlertsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val platform = mockk<BackendPlatform>(relaxed = true)
    private val scheduler = mockk<BackendScheduler>(relaxed = true)
    private val task = mockk<BackendTask>(relaxed = true)
    private val sessions = SessionManager()
    private val sent = mutableListOf<String>()
    private val admin = BackendPlayer(UUID.randomUUID(), "Admin")
    private var now = 0L
    private var tps = 20.0
    private var sample: () -> Unit = {}
    private lateinit var alerts: BackendAlertsHandler

    @Before
    fun setup() {
        every { platform.scheduler } returns scheduler
        every { scheduler.runRepeating(any(), any(), any()) } answers {
            sample = thirdArg()
            task
        }
        every { scheduler.runLater(any(), any()) } answers {
            secondArg<() -> Unit>()()
            task
        }
        every { platform.buildStatsJson(any()) } answers { """{"type":"stats","tps":$tps}""" }
        every { platform.sendData(any(), capture(sent)) } returns Unit
        every { platform.player(admin.uuid) } returns admin
        sessions.activate(admin.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        sessions.setPeerProtocol(admin.uuid, PeerProtocol(VenusProtocol.VERSION, setOf(VenusProtocol.ALERTS)))
        alerts = BackendAlertsHandler(platform, json, sessions, clock = { now })
        alerts.handleSubscribe(admin, AlertSubscribePacket("alert_subscribe", 15))
    }

    private fun run(
        seconds: Int,
        at: Double,
    ) {
        tps = at
        repeat(seconds) {
            now += 1_000
            sample()
        }
    }

    private fun kinds() = sent.map { json.decodeFromString<AlertPacket>(it).kind }

    @Test
    fun `low TPS alerts once after thirty seconds`() {
        run(29, 10.0)
        assertEquals(emptyList(), kinds())
        run(200, 10.0)
        assertEquals(listOf(ALERT_LOW_TPS), kinds())
    }

    @Test
    fun `a dip that recovers in time does not count`() {
        run(29, 10.0)
        run(1, 20.0)
        run(29, 10.0)
        assertEquals(emptyList(), kinds())
    }

    @Test
    fun `a new episode needs a real recovery and waits for the cooldown`() {
        run(30, 10.0)
        // Just over the line is not a recovery.
        run(600, 15.5)
        run(30, 10.0)
        assertEquals(1, kinds().size)

        run(30, 20.0)
        run(30, 10.0)
        assertEquals(2, kinds().size)

        // Straight after, the cooldown holds the third one back.
        run(30, 20.0)
        run(30, 10.0)
        assertEquals(2, kinds().size)
        run((BackendAlertsHandler.COOLDOWN_MS / 1000).toInt(), 10.0)
        assertEquals(3, kinds().size)
    }

    @Test
    fun `a failed backup reaches subscribers until they leave`() {
        alerts.backupFailed("Not enough free space")
        assertEquals(listOf(ALERT_BACKUP_FAILED), kinds())

        alerts.unsubscribe(admin.uuid)
        alerts.backupFailed("again")
        assertEquals(1, sent.size)
        verify { task.cancel() }
    }

    @Test
    fun `nothing goes to a session that has ended`() {
        sessions.deactivate(admin.uuid)
        alerts.backupFailed("failed")
        assertEquals(emptyList(), sent)
    }
}
