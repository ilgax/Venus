package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.page.auth.AccessContent
import dev.ilgax.venus.client.ui.page.auth.AccessKeysPageState
import dev.ilgax.venus.client.ui.page.auth.AccessKeysSession
import dev.ilgax.venus.client.ui.page.auth.AuthHandshake
import dev.ilgax.venus.client.ui.page.auth.AuthModel
import dev.ilgax.venus.client.ui.page.auth.AuthPageState
import dev.ilgax.venus.client.ui.page.auth.AuthRequest
import dev.ilgax.venus.client.ui.page.auth.AuthSession
import dev.ilgax.venus.client.ui.page.auth.AuthUiSnapshot
import dev.ilgax.venus.client.ui.shell.ConnectionProblem
import dev.ilgax.venus.client.ui.shell.ConnectionStatus
import dev.ilgax.venus.protocol.AccessKeyEntry
import dev.ilgax.venus.protocol.AccessRequestEntry
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.AccessKeysState
import dev.ilgax.venus.state.AccessState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The Auth page built with Compose: the pending requests list, the picked request with Approve, Deny
 * and Trust, and the session status with its recent history, as the classic `AuthPage` does and with the same
 * constructor. All the logic lives in [AuthPageState] and `AuthModel`; `AuthContent` draws it. This
 * class connects them to the screen: it feeds the handshake state into the state every frame. The
 * page has no text boxes.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeAuthPage(
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
    onTrust: (String) -> Unit,
    onRequestKeys: () -> Unit = {},
    onRevoke: (AccessKeyEntry) -> Unit = {},
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: AuthPageState = AuthPageState(AuthSessionView, onApprove, onDeny, onTrust)
    private val width = mutableIntStateOf(0)
    private val measurer: TextMeasurer = AuthFontMeasurer()
    private val keys = AccessKeysPageState(AccessKeysSessionView, onRequestKeys, onRevoke)
    private val page: ComposePage = ComposePage({ AccessContent(state, keys, width.intValue, measurer) })

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): AuthUiSnapshot = state.snapshot()

    override fun layout(contentBounds: Bounds) {
        width.intValue = contentBounds.width
        page.layout(contentBounds)
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        state.poll()
        keys.poll()
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() = page.onEnter()

    override fun onLeave() = page.onLeave()

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean = page.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseClicked(mouseX, mouseY, button)

    override fun mouseReleased(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseReleased(mouseX, mouseY, button)

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

private object AccessKeysSessionView : AccessKeysSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.ACCESS_KEYS)
    override val keys: List<AccessKeyEntry>? get() = AccessKeysState.keys
    override val total: Int get() = AccessKeysState.total
}

/** Measures text with the game's font, for the labels that give way to shorter ones. */
private class AuthFontMeasurer : TextMeasurer {
    override fun width(text: String): Int = UiRuntime.font().width(text)

    override val lineHeight: Int get() = UiRuntime.font().lineHeight
}

/** The session as the Auth page reads it: straight from [SessionState]. */
private object AuthSessionView : AuthSession {
    override val handshake: AuthHandshake
        get() =
            when (SessionState.handshakeState) {
                SessionState.HandshakeState.ACTIVE -> AuthHandshake.ACTIVE
                SessionState.HandshakeState.EXPECTING_READY -> AuthHandshake.EXPECTING_READY
                SessionState.HandshakeState.IDLE -> AuthHandshake.IDLE
            }

    override val problem: ConnectionProblem?
        get() = ConnectionStatus.problem(SessionState.signInError, SessionState.untrustedKey)

    override fun reviewKey() = SessionState.reviewTrust()

    private var source: List<AccessRequestEntry>? = null
    private var mapped: List<AuthRequest> = emptyList()

    // Mapped once per list the server sends, so the page sees the same list until it changes.
    override val pending: List<AuthRequest>
        get() {
            val current = AccessState.requests
            if (current !== source) {
                source = current
                mapped = current.map(AuthModel::request)
            }
            return mapped
        }
}
