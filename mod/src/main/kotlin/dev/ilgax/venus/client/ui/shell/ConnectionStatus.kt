package dev.ilgax.venus.client.ui.shell

import dev.ilgax.venus.state.SessionState
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

/** Where the panel's link to the server stands, as the top bar's status pill and the content banner show it. */
enum class ConnectionPhase { OFFLINE, AUTHENTICATING, CONNECTED }

/** Why the session isn't coming up although the server has answered: shown instead of waiting for it. */
data class ConnectionProblem(
    /** The status pill's word. */
    val word: String,
    val title: String,
    val detail: String,
    /** True when the trust dialog can be opened again from here. */
    val reviewKey: Boolean = false,
)

/** What the panel says about the connection. Pure, so the words can be tested without Minecraft. */
object ConnectionStatus {
    fun phase(handshake: SessionState.HandshakeState): ConnectionPhase =
        when (handshake) {
            SessionState.HandshakeState.ACTIVE -> ConnectionPhase.CONNECTED
            SessionState.HandshakeState.EXPECTING_READY -> ConnectionPhase.AUTHENTICATING
            SessionState.HandshakeState.IDLE -> ConnectionPhase.OFFLINE
        }

    fun word(
        phase: ConnectionPhase,
        problem: ConnectionProblem? = null,
    ): String =
        when (phase) {
            ConnectionPhase.CONNECTED -> "Connected"
            ConnectionPhase.AUTHENTICATING -> "Authenticating"
            ConnectionPhase.OFFLINE -> problem?.word ?: "Offline"
        }

    /** What stands in the way of the session: an untrusted key, or why the last sign-in failed; null when neither. */
    fun problem(
        signInError: String?,
        untrustedKey: SessionState.PendingTrust? = null,
    ): ConnectionProblem? =
        when {
            untrustedKey?.changed == true ->
                ConnectionProblem(
                    "Key changed",
                    "This server's key has changed",
                    "Blocked until you trust the new key.",
                    reviewKey = true,
                )
            untrustedKey != null ->
                ConnectionProblem(
                    "Not trusted",
                    "Waiting for you to trust this server",
                    "Venus connects once you trust the server's key.",
                    reviewKey = true,
                )
            else -> signInError?.let { ConnectionProblem("Not signed in", "Couldn't sign in to this server", it) }
        }

    /** The server's tick rate for the pill, such as "19.8 TPS"; null when there's no live number to show. */
    fun tps(
        phase: ConnectionPhase,
        tps: Double?,
    ): String? {
        if (phase != ConnectionPhase.CONNECTED || tps == null || tps.isNaN()) return null
        return String.format(Locale.ROOT, "%.1f TPS", tps.coerceIn(0.0, 20.0))
    }

    /** The lines the pill shows on hover. */
    fun details(
        phase: ConnectionPhase,
        serverName: String?,
        address: String?,
        protocol: Int?,
        pingMs: Int?,
        keyFingerprint: String?,
        problem: ConnectionProblem? = null,
    ): List<String> =
        buildList {
            add(serverName ?: address ?: "Not on a server")
            if (serverName != null && address != null && address != serverName) add(address)
            add("Status: ${word(phase, problem)}")
            if (phase == ConnectionPhase.OFFLINE && problem != null) add(problem.detail)
            if (phase == ConnectionPhase.CONNECTED && protocol != null) add("Venus protocol v$protocol")
            if (pingMs != null && pingMs > 0) add("Ping: $pingMs ms")
            add(if (keyFingerprint != null) "Server key: $keyFingerprint" else "Server key: not trusted yet")
            add("Click for the Dashboard")
        }

    /** The banner over the content while the session isn't active: a title and a line under it; null when connected. */
    fun banner(
        phase: ConnectionPhase,
        onServer: Boolean,
        problem: ConnectionProblem? = null,
    ): Pair<String, String>? =
        when {
            phase == ConnectionPhase.CONNECTED -> null
            phase == ConnectionPhase.AUTHENTICATING -> "Authenticating…" to "Checking the server's key. Last known data is shown below."
            !onServer -> "Not connected to a server" to "Join a server running Venus to manage it. Last known data is shown below."
            problem != null -> problem.title to problem.detail
            else -> "Waiting for the server…" to "Venus on this server hasn't answered yet. Check Access if it's a new server."
        }

    /**
     * A short fingerprint for a trusted server key as [ServerKeyStore][dev.ilgax.venus.auth.ServerKeyStore]
     * stores it (the Base64 public key): the start of its SHA-256, enough to recognise it. Null when unreadable.
     */
    fun shortFingerprint(storedKey: String?): String? {
        val bytes = storedKey?.trim()?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: return null
        if (bytes.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return "SHA256:" + Base64.getEncoder().encodeToString(digest).take(FINGERPRINT_CHARS)
    }

    private const val FINGERPRINT_CHARS = 12
}
