package dev.ilgax.venus.client.ui.page.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.shell.ConnectionProblem

/**
 * What the Auth page reads from the live session. In the game this is `SessionState`; tests use a
 * fake. Reads must be cheap: [AuthPageState.poll] makes them every frame.
 */
interface AuthSession {
    /** How far the handshake has got. */
    val handshake: AuthHandshake

    /** Why the session isn't coming up, when the server has answered. */
    val problem: ConnectionProblem? get() = null

    /** Opens the trust dialog again for a declined server key. */
    fun reviewKey() {}

    /** Access requests waiting for a decision, as the server last sent them. */
    val pending: List<AuthRequest> get() = emptyList()
}

/** A plain copy of the page's state, for tests. */
data class AuthUiSnapshot(
    val handshake: AuthHandshake,
    val pending: List<AuthRequest>,
    val selectedRequestId: String?,
)

/**
 * Everything the Compose Auth page knows and does, apart from drawing it: which request is picked and
 * the Approve, Deny and Trust actions on it. The fields are Compose state, so the composables read
 * them and recompose when they change; the session is not, so [poll] copies it in each frame.
 */
class AuthPageState(
    private val session: AuthSession,
    private val onApprove: (String) -> Unit,
    private val onDeny: (String) -> Unit,
    private val onTrust: (String) -> Unit,
) {
    var handshake by mutableStateOf(AuthHandshake.IDLE)
        private set
    var pending by mutableStateOf<List<AuthRequest>>(emptyList())
        private set
    var problem by mutableStateOf<ConnectionProblem?>(null)
        private set
    var selectedRequestId by mutableStateOf<String?>(null)
        private set

    /** The picked request, or null when none is picked (or it has gone from the list). */
    val selected: AuthRequest? get() = pending.firstOrNull { it.id == selectedRequestId }

    /** Copies the session into state. Call once per frame while the page shows. */
    fun poll() {
        if (session.handshake != handshake) handshake = session.handshake
        val current = session.pending
        if (current != pending) pending = current
        val why = session.problem
        if (why != problem) problem = why
    }

    /** Shows the request with [id] in the details card. */
    fun select(id: String) {
        selectedRequestId = id
    }

    fun reviewKey() = session.reviewKey()

    fun approve() {
        selected?.let { onApprove(it.id) }
    }

    fun deny() {
        selected?.let { onDeny(it.id) }
    }

    fun trust() {
        selected?.let { onTrust(it.id) }
    }

    /** A plain copy of the page's state. */
    fun snapshot(): AuthUiSnapshot = AuthUiSnapshot(handshake, pending, selectedRequestId)
}
