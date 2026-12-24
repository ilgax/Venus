package dev.ilgax.venus.client.ui.page.auth

import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.eyebrowWidth
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.client.ui.shell.ConnectionProblem
import dev.ilgax.venus.protocol.AccessRequestEntry

/** Where the handshake with the server has got to; the Auth page's only live input today. */
enum class AuthHandshake {
    IDLE,
    EXPECTING_READY,
    ACTIVE,
}

/** An access request waiting for a decision. */
data class AuthRequest(
    val id: String,
    val playerName: String,
    val playerUuid: String,
    val time: String,
    val reason: String,
)

/** A line of text with the colour the page draws it in. */
data class AuthStatus(
    val label: String,
    val color: Int,
)

/**
 * The Auth page's decisions that need no screen: the wording and colours of each handshake state
 * and which eyebrow label fits. Both the classic and the Compose Auth page use it, so they stay in
 * step.
 */
object AuthModel {
    const val HEADER_HEIGHT = 24
    const val LINE_PAD = Space.XS
    const val PENDING_TITLE = "Pending Requests"
    const val EMPTY_MESSAGE = "No pending requests"
    const val EMPTY_SUBTEXT = "New access requests will appear here"

    /** A request as the server sends it, as the page shows it: the key's fingerprint in place of a reason. */
    fun request(entry: AccessRequestEntry): AuthRequest =
        AuthRequest(entry.id, entry.playerName, entry.id, RunTimes.formatWhen(entry.requestedAt), entry.fingerprint)

    /** The current session's label ("Active") and the colour that goes with it. */
    fun status(
        handshake: AuthHandshake,
        problem: ConnectionProblem? = null,
    ): AuthStatus =
        when (handshake) {
            AuthHandshake.ACTIVE -> AuthStatus("Active", VenusTheme.SUCCESS)
            AuthHandshake.EXPECTING_READY -> AuthStatus("Authenticating", VenusTheme.WARNING)
            AuthHandshake.IDLE ->
                if (problem == null) {
                    AuthStatus("Idle", VenusTheme.TEXT_MUTED)
                } else {
                    AuthStatus(problem.word, VenusTheme.WARNING)
                }
        }

    /** Recent auth history, derived from the handshake: no history is invented. */
    fun history(
        handshake: AuthHandshake,
        problem: ConnectionProblem? = null,
    ): List<String> =
        when (handshake) {
            AuthHandshake.ACTIVE -> listOf("Session authenticated and active")
            AuthHandshake.EXPECTING_READY -> listOf("Awaiting server ready signal")
            // One line each sentence: the card is narrow.
            AuthHandshake.IDLE -> problem?.detail?.split(". ")?.map { it.removeSuffix(".") } ?: listOf("No active session")
        }

    /** Whether the status medallion pulses: only while a session is coming up or live. */
    fun pulses(handshake: AuthHandshake): Boolean = handshake != AuthHandshake.IDLE

    /** The pending list's width for a page area [inner] wide with [gap] between the two cards: three fifths. */
    fun listWidth(
        inner: Int,
        gap: Int,
    ): Int = (inner - gap) * 3 / 5

    /** The full eyebrow label when it fits in [maxWidth], otherwise the shorter [fallback]. */
    fun fitLabel(
        measurer: TextMeasurer,
        label: String,
        fallback: String,
        maxWidth: Int,
    ): String = if (measurer.eyebrowWidth(label) <= maxWidth) label else fallback

    /** The caption over the status: "Current Session", or "Session" when it does not fit in [maxWidth]. */
    fun captionFor(
        measurer: TextMeasurer,
        maxWidth: Int,
    ): String = if (measurer.width("Current Session") <= maxWidth) "Current Session" else "Session"
}
