package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.module.ServerListServices
import dev.ilgax.venus.client.ui.page.players.PlayersFields
import dev.ilgax.venus.client.ui.page.players.PlayersModel
import dev.ilgax.venus.client.ui.page.players.PlayersPageHandle
import dev.ilgax.venus.client.ui.page.players.PlayersSession
import dev.ilgax.venus.client.ui.page.players.PlayersState
import dev.ilgax.venus.client.ui.page.players.PlayersTab
import dev.ilgax.venus.client.ui.page.players.PlayersTabs
import dev.ilgax.venus.client.ui.page.players.ServerListFields
import dev.ilgax.venus.client.ui.page.players.ServerListsSession
import dev.ilgax.venus.client.ui.page.players.ServerListsState
import dev.ilgax.venus.client.ui.shell.QuickAction
import dev.ilgax.venus.protocol.MAX_IP_LENGTH
import dev.ilgax.venus.protocol.MAX_LIST_QUERY_LENGTH
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.ServerListPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.ServerListState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Players page built with Compose: the same search, filters, profiles, actions and dialogs as
 * the classic `PlayersPage`, with the same constructor callbacks. All the logic lives in [PlayersState] and
 * [PlayersModel]; [PlayersContent] draws it. This class connects them to the screen: it feeds
 * `SessionState` into the state every frame, hosts the three native text boxes (search, name,
 * reason) and routes keys.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposePlayersPage(
    requestPlayerList: () -> Unit,
    requestPlayerDetail: (String) -> Unit,
    sendPlayerAction: (String, String, Any?) -> String,
    showPlayerHeads: () -> Boolean = { true },
    /** Asks before a destructive action (title, message, action); runs it directly when no confirm UI is wired. */
    confirm: (String, String, () -> Unit) -> Unit = { _, _, action -> action() },
    /** name, list (whitelist, ban or operator), reason */
    sendPlayerAdd: (String, String, String?) -> String = { _, _, _ -> "" },
    /** Whether the server keeps player history: gates the extra filters, tiles, actions and the Add player button. */
    historySupported: () -> Boolean = { SessionState.serverProtocol.supports(VenusProtocol.PLAYER_HISTORY) },
    /** A toast for a whitelist or operator change, with Undo (message, undo). */
    undo: (String, () -> Unit) -> Unit = { _, _ -> },
    serverLists: ServerListServices = ServerListServices(),
) : VenusPageContract,
    PlayersPageHandle {
    override val compose: ComposePage get() = page

    private val state =
        PlayersState(
            session = SessionStateView,
            requestPlayerList = requestPlayerList,
            requestPlayerDetail = requestPlayerDetail,
            sendPlayerAction = sendPlayerAction,
            confirm = confirm,
            sendPlayerAdd = sendPlayerAdd,
            historySupported = historySupported,
            showPlayerHeads = showPlayerHeads,
            glowEnabled = { VenusEffects.glow },
            undo = undo,
        )
    private val lists =
        ServerListsState(
            session = ServerListsSessionView,
            services = serverLists,
            sendPlayerAction = sendPlayerAction,
            confirm = confirm,
            undo = undo,
        )
    private val width = mutableIntStateOf(0)
    private val page =
        ComposePage(
            { PlayersTabs(state, lists, width.intValue) },
            listOf(
                TextFieldSpec(PlayersFields.SEARCH, "Search players...", search = true),
                TextFieldSpec(PlayersFields.NAME, "Player name", maxLength = PlayersModel.MAX_NAME_LENGTH),
                TextFieldSpec(PlayersFields.REASON, "Reason (optional)"),
                TextFieldSpec(ServerListFields.SEARCH, "Search this list...", maxLength = MAX_LIST_QUERY_LENGTH, search = true),
                TextFieldSpec(ServerListFields.NAME, "Player name", maxLength = PlayersModel.MAX_NAME_LENGTH),
                TextFieldSpec(ServerListFields.IP, "203.0.113.5", maxLength = MAX_IP_LENGTH),
                TextFieldSpec(ServerListFields.REASON, "Reason (optional)"),
            ),
        )

    /** The page's native text boxes, for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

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
        lists.poll()
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() {
        state.onEnter()
        page.onEnter()
    }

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

    /** Enter in a dialog submits it; the dialog's own key handler does the work. */
    fun keyPressed(
        key: Int,
        scanCode: Int,
        modifiers: Int,
    ): Boolean = page.keyPressed(key, scanCode, modifiers)

    /** Escape closes the dialog before it closes the panel. Returns whether there was one to close. */
    override fun dismissModal(): Boolean = page.composeKeyPressed(Keys.ESCAPE)

    override fun selectAndNavigate(uuid: String) = state.select(uuid)

    override fun trail(): List<String> = if (state.selectedUuid == null) emptyList() else listOf(state.openDetail()?.name ?: "Profile")

    override fun quickActions(): List<QuickAction> =
        PlayersTab.entries.drop(1).map { tab ->
            QuickAction(if (tab == PlayersTab.BANS) "Ban list" else tab.label) {
                state.back()
                lists.selectTab(tab)
            }
        }

    override fun back(): Boolean {
        if (state.selectedUuid == null) return false
        state.back()
        return true
    }

    override fun showPath(shown: Boolean) {
        state.pathShown = shown
    }

    override fun selectedPlayerUuid(): String? = state.selectedUuid

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

/** The session as the Players page reads it: straight from [SessionState]. */
private object SessionStateView : PlayersSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val playerList: PlayerListPacket? get() = SessionState.latestPlayerList
    override val playerDetail: PlayerDetail? get() = SessionState.latestPlayerDetail
    override val playerListError: String? get() = SessionState.playerListError
    override val playerDetailError: String? get() = SessionState.playerDetailError
    override val actionResult: PlayerActionResultPacket? get() = SessionState.latestPlayerActionResult

    override fun clearDetailError() = SessionState.clearPlayerDetailError()
}

/** The session as the list tabs read it. */
private object ServerListsSessionView : ServerListsSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.SERVER_LISTS)
    override val list: ServerListPacket? get() = ServerListState.latest
    override val failure: Pair<String, String>? get() = ServerListState.failure
    override val actionResult: PlayerActionResultPacket? get() = SessionState.latestPlayerActionResult
}
