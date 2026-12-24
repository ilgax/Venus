package dev.ilgax.venus.client.ui.shell

import dev.ilgax.venus.state.SessionState
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectionStatusTest {
    @Test
    fun `the handshake maps to one word`() {
        assertEquals(ConnectionPhase.CONNECTED, ConnectionStatus.phase(SessionState.HandshakeState.ACTIVE))
        assertEquals(ConnectionPhase.AUTHENTICATING, ConnectionStatus.phase(SessionState.HandshakeState.EXPECTING_READY))
        assertEquals(ConnectionPhase.OFFLINE, ConnectionStatus.phase(SessionState.HandshakeState.IDLE))
        assertEquals("Connected", ConnectionStatus.word(ConnectionPhase.CONNECTED))
        assertEquals("Offline", ConnectionStatus.word(ConnectionPhase.OFFLINE))
    }

    @Test
    fun `tps only shows while connected and is capped at twenty`() {
        assertEquals("19.8 TPS", ConnectionStatus.tps(ConnectionPhase.CONNECTED, 19.84))
        assertEquals("20.0 TPS", ConnectionStatus.tps(ConnectionPhase.CONNECTED, 20.3))
        assertNull(ConnectionStatus.tps(ConnectionPhase.OFFLINE, 19.8))
        assertNull(ConnectionStatus.tps(ConnectionPhase.CONNECTED, null))
    }

    @Test
    fun `the banner explains every state but connected`() {
        assertNull(ConnectionStatus.banner(ConnectionPhase.CONNECTED, onServer = true))
        assertEquals("Not connected to a server", ConnectionStatus.banner(ConnectionPhase.OFFLINE, onServer = false)?.first)
        assertEquals("Waiting for the server…", ConnectionStatus.banner(ConnectionPhase.OFFLINE, onServer = true)?.first)
        assertEquals("Authenticating…", ConnectionStatus.banner(ConnectionPhase.AUTHENTICATING, onServer = true)?.first)
    }

    @Test
    fun `a refused sign-in says why instead of waiting`() {
        val problem = ConnectionStatus.problem("This server's key list is full. Ask a server admin.")
        val banner = ConnectionStatus.banner(ConnectionPhase.OFFLINE, onServer = true, problem)
        assertEquals("Couldn't sign in to this server" to "This server's key list is full. Ask a server admin.", banner)
        assertEquals("Not signed in", ConnectionStatus.word(ConnectionPhase.OFFLINE, problem))
        assertEquals("Connected", ConnectionStatus.word(ConnectionPhase.CONNECTED, problem))
        assertNull(ConnectionStatus.problem(null))
    }

    @Test
    fun `a changed key stays blocked and offers the dialog again`() {
        val trust = SessionState.PendingTrust("play.example.net:25565", "SHA256:new", "SHA256:old", {}, {})
        val problem = assertNotNull(ConnectionStatus.problem("Server denied access.", trust))
        assertTrue(problem.reviewKey)
        assertEquals("Key changed", problem.word)
        assertEquals(
            "This server's key has changed",
            ConnectionStatus.banner(ConnectionPhase.OFFLINE, onServer = true, problem)?.first,
        )
    }

    @Test
    fun `a new server's key waits on the player, not on the server`() {
        val trust = SessionState.PendingTrust("play.example.net:25565", "SHA256:new", null, {}, {})
        val problem = ConnectionStatus.problem(null, trust)
        assertEquals("Not trusted", ConnectionStatus.word(ConnectionPhase.OFFLINE, problem))
        assertEquals(
            "Waiting for you to trust this server",
            ConnectionStatus.banner(ConnectionPhase.OFFLINE, onServer = true, problem)?.first,
        )
    }

    @Test
    fun `details name the server, the ping and the key`() {
        val lines = ConnectionStatus.details(ConnectionPhase.CONNECTED, "Survival", "play.example.net", 7, 42, "SHA256:abc")
        assertEquals("Survival", lines.first())
        assertTrue("play.example.net" in lines)
        assertTrue("Venus protocol v7" in lines)
        assertTrue("Ping: 42 ms" in lines)
        assertTrue("Server key: SHA256:abc" in lines)
        val offline = ConnectionStatus.details(ConnectionPhase.OFFLINE, null, null, null, null, null)
        assertEquals("Not on a server", offline.first())
        assertTrue("Server key: not trusted yet" in offline)
    }

    @Test
    fun `fingerprints are short and stable`() {
        val key = Base64.getEncoder().encodeToString(ByteArray(44) { it.toByte() })
        val print = assertNotNull(ConnectionStatus.shortFingerprint(key))
        assertTrue(print.startsWith("SHA256:"))
        assertEquals(19, print.length)
        assertEquals(print, ConnectionStatus.shortFingerprint(" $key\n"))
        assertNull(ConnectionStatus.shortFingerprint("not base64!"))
        assertNull(ConnectionStatus.shortFingerprint(null))
    }
}
