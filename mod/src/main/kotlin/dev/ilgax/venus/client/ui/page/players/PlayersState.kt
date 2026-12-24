package dev.ilgax.venus.client.ui.page.players

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.ActionResult
import dev.ilgax.venus.client.ui.compose.ui.RowSelection
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket

/**
 * What the Players page reads from the live session. In the game this is `SessionState`; tests
 * use a fake. Reads must be cheap: [PlayersState.poll] makes them every frame.
 */
interface PlayersSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean
    val playerList: PlayerListPacket?
    val playerDetail: PlayerDetail?
    val playerListError: String?
    val playerDetailError: String?

    /** The newest answer to a player action or add request. */
    val actionResult: PlayerActionResultPacket?

    /** Forgets an old detail error so a new profile starts clean. */
    fun clearDetailError()
}

/** The two dialogs the page can show. */
enum class PlayersDialog { ADD, BAN }

/** A plain copy of the page's state, for tests and the screen's checks. */
data class PlayersUiSnapshot(
    val query: String,
    val filter: PlayerFilter,
    val selectedUuid: String?,
    val pendingAction: String?,
    val pendingRequestId: String?,
    val requestedList: Boolean,
    val visiblePlayerUuids: List<String>,
    val dialog: PlayersDialog?,
)

/**
 * Everything the Compose Players page knows and does, apart from drawing it: the search and
 * filter, which profile is open, the action in flight, the Ban and Add player dialogs and the
 * notice after an add. The fields are Compose state, so the composables read them and recompose
 * when they change; the methods are what clicks and keys call.
 *
 * The session is not Compose state, so [poll] copies what the page shows from it each frame
 * (a handful of reference checks), and also resolves answers that arrive for the request in
 * flight. Callbacks are injected like the classic page's; the state has no Minecraft in it.
 */
class PlayersState(
    private val session: PlayersSession,
    private val requestPlayerList: () -> Unit,
    private val requestPlayerDetail: (String) -> Unit,
    private val sendPlayerAction: (String, String, Any?) -> String,
    /** Asks before a destructive action (title, message, action). */
    private val confirm: (String, String, () -> Unit) -> Unit,
    /** name, list (whitelist, ban or operator), reason */
    private val sendPlayerAdd: (String, String, String?) -> String,
    private val historySupported: () -> Boolean,
    private val showPlayerHeads: () -> Boolean = { true },
    private val glowEnabled: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
    /** A toast saying what a whitelist or operator change did, with Undo to put it back (message, undo). */
    private val undo: (String, () -> Unit) -> Unit = { _, _ -> },
) {
    /** The last whitelist or operator change sent: player, action and the value it set, for Undo. */
    private var lastToggle: Triple<String, String, Boolean>? = null

    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    var playerList by mutableStateOf<PlayerListPacket?>(null, referentialEqualityPolicy())
        private set
    var playerDetail by mutableStateOf<PlayerDetail?>(null, referentialEqualityPolicy())
        private set
    var playerListError by mutableStateOf<String?>(null)
        private set
    var playerDetailError by mutableStateOf<String?>(null)
        private set

    /** Whether the server keeps player history (more filters, tiles and actions, and the Add player button). */
    var history by mutableStateOf(false)
        private set
    var showHeads by mutableStateOf(true)
        private set
    var glow by mutableStateOf(true)
        private set

    /** Wall clock in whole seconds, so times on a profile ("3 minutes ago") move on while it is open. */
    var clockSeconds by mutableLongStateOf(0L)
        private set

    // ---- The page itself ----
    var query by mutableStateOf("")
        private set
    var filter by mutableStateOf(PlayerFilter.ALL)
        private set
    var selectedUuid by mutableStateOf<String?>(null)
        private set
    var pendingAction by mutableStateOf<String?>(null)
        private set
    var pendingRequestId by mutableStateOf<String?>(null)
        private set

    /** How the last request ended, so its button can flash a ✓ or ✗. */
    var lastResult by mutableStateOf<ActionResult?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var requestedList = false
        private set
    private var awaitingSession = false

    // ---- Dialogs ----
    var dialog by mutableStateOf<PlayersDialog?>(null)
        private set
    var nameInput by mutableStateOf("")
        private set
    var reasonInput by mutableStateOf("")
        private set
    var addListIndex by mutableIntStateOf(0)
        private set
    var banDurationIndex by mutableIntStateOf(0)
        private set
    var dialogError by mutableStateOf<String?>(null)
        private set

    /** True while an add request waits for the server's answer. */
    var addPending by mutableStateOf(false)
        private set

    private var addRequestId: String? = null
    private val noticeTimer = PlayersNotice()

    /** The player the ban dialog is for when it was opened from the list; null for the open profile. */
    private var banTarget: PlayerSummaryPacket? = null

    private val minutes = derivedStateOf { clockSeconds / 60 }

    /** Wall clock in whole minutes, for the rows' "last seen", so they don't redraw every second. */
    val clockMinutes: Long get() = minutes.value

    /** Which column the list is sorted by. */
    var sort by mutableStateOf(PlayersSort.DEFAULT)

    /** The players picked with Ctrl/Shift-click for an action on all of them. */
    val picked = RowSelection<String>()

    private val visible =
        derivedStateOf { PlayersSort.sorted(PlayersModel.visiblePlayers(playerList, effectiveFilter(), query), sort) }

    /** The players the list shows for the current filter and search. */
    val visiblePlayers: List<PlayerSummaryPacket> get() = visible.value

    /** The filters on offer for this server. */
    val filters: List<PlayerFilter> get() = PlayersModel.filters(history)

    /** The filter in force: the chosen one, unless it needs history the server does not keep. */
    val activeFilter: PlayerFilter get() = effectiveFilter()

    private fun effectiveFilter(): PlayerFilter = filter.takeIf { !it.needsHistory || history } ?: PlayerFilter.ALL

    init {
        poll()
    }

    // ---- Per frame ----

    /** Copies the session into state and settles requests whose answer has come. Call once per frame. */
    fun poll() {
        val now = clock()
        if (session.active != sessionActive) sessionActive = session.active
        // The page can be open before the session is live: ask once it comes up.
        if (!sessionActive) {
            awaitingSession = true
            requestedList = false
        } else if (awaitingSession) {
            awaitingSession = false
            onEnter()
        }
        if (session.playerList !== playerList) playerList = session.playerList
        if (session.playerDetail !== playerDetail) playerDetail = session.playerDetail
        if (session.playerListError != playerListError) playerListError = session.playerListError
        if (session.playerDetailError != playerDetailError) playerDetailError = session.playerDetailError
        val supported = historySupported()
        if (supported != history) history = supported
        val heads = showPlayerHeads()
        if (heads != showHeads) showHeads = heads
        val glowing = glowEnabled()
        if (glowing != glow) glow = glowing
        if (now / 1000 != clockSeconds) clockSeconds = now / 1000
        val text = noticeTimer.current(now)
        if (text != notice) notice = text

        val result = session.actionResult
        val pending = pendingRequestId
        if (pending != null && result?.requestId == pending) {
            pendingAction?.let { lastResult = ActionResult(it, result.success) }
            val toggle = lastToggle?.takeIf { it.second == pendingAction }
            pendingAction = null
            pendingRequestId = null
            lastToggle = null
            if (result.success && toggle != null) {
                val (uuid, actionId, value) = toggle
                undo(result.message) { if (pendingRequestId == null) sendAction(uuid, actionId, !value) }
            }
            // An action from the list has no profile to show its outcome on.
            if (selectedUuid == null) {
                if (!result.success || toggle == null) {
                    noticeTimer.show(result.message, now)
                    notice = result.message
                }
                requestPlayerList()
            }
        }
        resolveAdd(result)
        if (!picked.isEmpty) picked.retain(visiblePlayers.map { it.uuid })
    }

    /** A click on [uuid]'s row with [modifiers]: true when it was a Ctrl/Shift pick rather than an open. */
    fun pick(
        uuid: String,
        modifiers: Int,
    ): Boolean = picked.click(uuid, modifiers, visiblePlayers.map { it.uuid })

    /** The picked players a bulk [actionId] applies to: kick only reaches those online. */
    fun bulkTargets(actionId: String): List<PlayerSummaryPacket> {
        val chosen = visiblePlayers.filter { it.uuid in picked.selected }
        return if (actionId == BULK_KICK) chosen.filter { it.online } else chosen
    }

    /** Sends [actionId] for every picked player it applies to, then clears the pick. */
    fun runBulk(actionId: String) {
        val targets = bulkTargets(actionId)
        if (targets.isEmpty()) return
        val value = if (actionId == BULK_KICK) null else true
        targets.forEach { sendPlayerAction(it.uuid, actionId, value) }
        val verb = if (actionId == BULK_KICK) "Kicked" else "Whitelisted"
        noticeTimer.show("$verb ${targets.size} player${if (targets.size == 1) "" else "s"}", clock())
        picked.clear()
        requestPlayerList()
    }

    /** Closes the add dialog once the server has answered it, or shows why it refused. */
    private fun resolveAdd(result: PlayerActionResultPacket?) {
        val id = addRequestId ?: return
        if (result == null || result.requestId != id) return
        addRequestId = null
        addPending = false
        if (result.success) {
            noticeTimer.show(result.message, clock())
            notice = result.message
            nameInput = ""
            closeDialog()
        } else {
            dialogError = result.message
        }
    }

    // ---- Page lifecycle ----

    /** The page became active: ask for the player list once, as soon as the session is live. */
    fun onEnter() {
        if (session.active && !requestedList) {
            requestPlayerList()
            requestedList = true
        }
    }

    // ---- List ----

    fun updateQuery(value: String) {
        query = value
    }

    fun selectFilter(value: PlayerFilter) {
        filter = value
    }

    /** Opens [uuid]'s profile and asks the server for its details. */
    fun select(uuid: String) {
        selectedUuid = uuid
        session.clearDetailError()
        requestPlayerDetail(uuid)
    }

    /** Whether the panel's top bar shows the way back here, so the page needs no Back button of its own. */
    var pathShown by mutableStateOf(false)

    /** Leaves the profile for the list. */
    fun back() {
        selectedUuid = null
        pendingAction = null
        pendingRequestId = null
    }

    // ---- Profile ----

    /** The profile of the open player, once the server has sent it. */
    fun openDetail(): PlayerDetail? = selectedUuid?.let { uuid -> playerDetail?.takeIf { it.uuid == uuid } }

    private fun sendAction(
        uuid: String,
        actionId: String,
        value: Boolean?,
    ) {
        val id = sendPlayerAction(uuid, actionId, value)
        // A blank id means nothing was sent, so there is nothing to wait for.
        pendingRequestId = id.ifBlank { null }
        pendingAction = if (id.isBlank()) null else actionId
        lastToggle = if (value != null && actionId in UNDOABLE) Triple(uuid, actionId, value) else null
    }

    /** What a click on [action] does: sends it, asks first, or opens the ban dialog. */
    fun runAction(action: PlayerAction) {
        val uuid = selectedUuid ?: return
        val detail = session.playerDetail?.takeIf { it.uuid == uuid } ?: return
        if (pendingRequestId != null) return
        val value = PlayersModel.actionValue(action.id, detail)
        val send = { sendAction(uuid, action.id, value) }
        when (PlayersModel.route(action.id, value, historySupported())) {
            ActionRoute.BAN_DIALOG -> openDialog(PlayersDialog.BAN)
            ActionRoute.CONFIRM_BAN ->
                confirm("Ban ${detail.name}?", "They will be kicked and blocked from joining until unbanned.", send)
            ActionRoute.SEND -> send()
        }
    }

    /** Runs [action] on [player] straight from the list's right-click menu; asks first where the profile would. */
    fun runRowAction(
        player: PlayerSummaryPacket,
        action: PlayerAction,
    ) {
        if (pendingRequestId != null) return
        val value = PlayersModel.rowActionValue(action.id, player)
        val send = { sendAction(player.uuid, action.id, value) }
        when (PlayersModel.route(action.id, value, historySupported())) {
            ActionRoute.BAN_DIALOG -> openDialog(PlayersDialog.BAN, player)
            ActionRoute.CONFIRM_BAN ->
                confirm("Ban ${player.displayName}?", "They will be kicked and blocked from joining until unbanned.", send)
            ActionRoute.SEND -> send()
        }
    }

    // ---- Dialogs ----

    /** Opens the dialog of [kind]; a ban is for [target], or for the open profile without one. */
    fun openDialog(
        kind: PlayersDialog,
        target: PlayerSummaryPacket? = null,
    ) {
        dialog = kind
        banTarget = target
        dialogError = null
        addRequestId = null
        addPending = false
        banDurationIndex = 0
        reasonInput = ""
        if (kind == PlayersDialog.ADD) {
            addListIndex = 0
            nameInput = ""
        }
    }

    /** Closes the dialog and forgets what it was waiting for. */
    fun closeDialog() {
        dialog = null
        addRequestId = null
        addPending = false
        dialogError = null
    }

    fun updateName(value: String) {
        nameInput = value
    }

    fun updateReason(value: String) {
        reasonInput = value
    }

    fun chooseAddList(index: Int) {
        addListIndex = index
        dialogError = null
    }

    fun chooseBanDuration(index: Int) {
        banDurationIndex = index
    }

    /** The dialog's title: "Add player", or "Ban <name>" for the open profile. */
    fun dialogTitle(): String =
        when (dialog) {
            PlayersDialog.ADD -> "Add player"
            PlayersDialog.BAN -> "Ban ${banTarget?.displayName ?: openDetail()?.name ?: "player"}"
            null -> ""
        }

    /** Sends the open dialog: checks an add and asks the server, or bans the open player. */
    fun submitDialog() {
        when (dialog) {
            PlayersDialog.ADD -> {
                if (addRequestId != null) return
                when (val check = PlayersModel.checkAdd(nameInput, addListIndex, reasonInput)) {
                    is AddCheck.Invalid -> dialogError = check.message
                    is AddCheck.Ready -> {
                        dialogError = null
                        addRequestId = sendPlayerAdd(check.name, check.list, check.reason).ifBlank { null }
                        addPending = addRequestId != null
                    }
                }
            }
            PlayersDialog.BAN -> {
                val uuid = banTarget?.uuid ?: selectedUuid ?: return
                if (pendingRequestId != null) return
                val id = sendPlayerAction(uuid, "set_blocked", PlayersModel.banValue(reasonInput, banDurationIndex))
                pendingRequestId = id.ifBlank { null }
                pendingAction = if (id.isBlank()) null else "set_blocked"
                closeDialog()
            }
            null -> Unit
        }
    }

    /** A plain copy of the page's state. */
    fun snapshot(): PlayersUiSnapshot =
        PlayersUiSnapshot(
            query = query,
            filter = activeFilter,
            selectedUuid = selectedUuid,
            pendingAction = pendingAction,
            pendingRequestId = pendingRequestId,
            requestedList = requestedList,
            visiblePlayerUuids = visiblePlayers.map { it.uuid },
            dialog = dialog,
        )

    companion object {
        /** Changes a click can put back, so their success toast offers Undo. */
        private val UNDOABLE = setOf("set_whitelisted", "set_operator")
        const val BULK_KICK = "kick"
        const val BULK_WHITELIST = "set_whitelisted"
    }
}
