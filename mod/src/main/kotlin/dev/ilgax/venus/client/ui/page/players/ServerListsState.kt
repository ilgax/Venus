package dev.ilgax.venus.client.ui.page.players

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.RowSelection
import dev.ilgax.venus.client.ui.compose.ui.TableSort
import dev.ilgax.venus.client.ui.module.ServerListServices
import dev.ilgax.venus.protocol.LIST_IP_BANS
import dev.ilgax.venus.protocol.LIST_OPERATORS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.MAX_LIST_QUERY_LENGTH
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.SORT_NAME
import dev.ilgax.venus.protocol.ServerListEntry
import dev.ilgax.venus.protocol.ServerListPacket

/** What the list tabs read from the live session; tests use a fake. */
interface ServerListsSession {
    val active: Boolean

    /** Whether the server's Venus has the lists. */
    val supported: Boolean

    /** The newest list the server sent, and the newest request it couldn't answer. */
    val list: ServerListPacket?
    val failure: Pair<String, String>?

    /** The newest answer to a change. */
    val actionResult: PlayerActionResultPacket?
}

/**
 * Everything the Whitelist, Operators and Bans tabs know and do, apart from drawing it. [poll] runs
 * each frame the page is drawn: it takes in answers, asks for more rows as the list is scrolled and
 * asks again every few seconds, so changes made from the console or by another admin show up.
 */
class ServerListsState(
    private val session: ServerListsSession,
    private val services: ServerListServices,
    private val sendPlayerAction: (String, String, Any?) -> String,
    /** Asks before a change (title, message, action). */
    private val confirm: (String, String, () -> Unit) -> Unit,
    /** A toast saying what was taken off a list, with Undo to put it back (message, undo). */
    private val undo: (String, () -> Unit) -> Unit = { _, _ -> },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var tab by mutableStateOf(PlayersTab.PLAYERS)
        private set

    /** On the Bans tab, whether IP bans show instead of player bans. */
    var ips by mutableStateOf(false)
        private set
    var active by mutableStateOf(false)
        private set
    var supported by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var sort by mutableStateOf(TableSort(SORT_NAME, true))
        private set

    var entries by mutableStateOf<List<ServerListEntry>>(emptyList(), referentialEqualityPolicy())
        private set
    var total by mutableIntStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var whitelistOn by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    /** The whitelist switch is waiting for the server. */
    var togglePending by mutableStateOf(false)
        private set

    /** Wall clock in whole minutes, for "3 hours ago" and ban ends. */
    var clockMinutes by mutableLongStateOf(0L)
        private set

    // ---- The add dialog ----
    var dialogOpen by mutableStateOf(false)
        private set
    var targetInput by mutableStateOf("")
        private set
    var reasonInput by mutableStateOf("")
        private set
    var durationIndex by mutableIntStateOf(0)
        private set
    var dialogError by mutableStateOf<String?>(null)
        private set
    var addPending by mutableStateOf(false)
        private set
    private var addRequestId: String? = null

    val picked = RowSelection<String>()

    private var viewerListed = false
    private var viewerName = ""
    private var viewerIp: String? = null
    private var defaultOpLevel: Int? = null

    private var revision: String? = null
    private var wanted = PAGE
    private var requestId: String? = null
    private var requestOffset = 0
    private var requestedAt = 0L
    private var buffer: List<ServerListEntry> = emptyList()
    private var bufferRevision: String? = null
    private var stale = true

    /** A change sent and not yet answered: when, and how to put it back. */
    private class Sent(
        val at: Long,
        val undo: (() -> Unit)?,
        val toggle: Boolean = false,
    )

    private val sent = HashMap<String, Sent>()
    private val noticeTimer = PlayersNotice()

    val listId: String? get() = ServerListsModel.listId(tab, ips)

    /** A row's identity: the player, or the address. */
    fun keyOf(entry: ServerListEntry): String = entry.uuid.ifEmpty { entry.name }

    fun selectTab(value: PlayersTab) {
        if (value == tab) return
        tab = value
        switchList()
    }

    fun selectBanKind(index: Int) {
        val value = index == 1
        if (value == ips) return
        ips = value
        switchList()
    }

    private fun switchList() {
        closeDialog()
        query = ""
        sort = TableSort(SORT_NAME, true)
        entries = emptyList()
        total = 0
        loaded = false
        error = null
        notice = null
        picked.clear()
        reload()
    }

    private fun reload() {
        revision = null
        requestId = null
        wanted = PAGE
        stale = true
    }

    fun updateQuery(value: String) {
        query = value.take(MAX_LIST_QUERY_LENGTH)
        picked.clear()
        reload()
    }

    fun updateSort(value: TableSort) {
        sort = value
        reload()
    }

    /** The last loaded row came into view. */
    fun reachedEnd() {
        if (entries.size < total && wanted <= entries.size) wanted = entries.size + PAGE
    }

    // ---- Per frame ----

    fun poll() {
        val now = clock()
        if (session.active != active) active = session.active
        if (session.supported != supported) supported = session.supported
        if (now / 60_000 != clockMinutes) clockMinutes = now / 60_000
        resolve(now)
        val text = noticeTimer.current(now)
        if (text != notice) notice = text
        val list = listId
        if (list == null || !active || !supported) return
        receive(list)
        if (requestId != null && now - requestedAt > TIMEOUT_MS) requestId = null
        if (requestId != null) return
        when {
            stale -> request(list, 0, now)
            wanted > entries.size && entries.size < total -> {
                buffer = entries
                bufferRevision = revision
                request(list, entries.size, now)
            }
            now - requestedAt >= REFRESH_MS -> request(list, 0, now)
        }
    }

    private fun request(
        list: String,
        offset: Int,
        now: Long,
    ) {
        if (offset == 0) stale = false
        requestedAt = now
        requestOffset = offset
        requestId = services.request(list, query.trim(), sort.column, sort.ascending, offset).ifBlank { null }
    }

    private fun receive(list: String) {
        val failed = session.failure
        if (failed != null && failed.first == requestId) {
            requestId = null
            // A failed refresh keeps what is shown and tries again later.
            if (!loaded) error = failed.second
        }
        val packet = session.list ?: return
        if (packet.requestId != requestId || packet.list != list) return
        requestId = null
        error = null
        whitelistOn = packet.whitelistOn
        viewerListed = packet.viewerListed
        viewerName = packet.viewerName
        viewerIp = packet.viewerIp
        defaultOpLevel = packet.defaultOpLevel
        if (requestOffset == 0) {
            if (packet.revision == revision) return
            buffer = packet.entries
            bufferRevision = packet.revision
        } else if (packet.revision == bufferRevision) {
            buffer = buffer + packet.entries
        } else {
            // It changed between pages; start over.
            revision = null
            stale = true
            return
        }
        if (buffer.size < minOf(wanted, packet.total) && packet.entries.isNotEmpty()) {
            request(list, buffer.size, clock())
            return
        }
        entries = buffer
        total = packet.total
        revision = bufferRevision
        loaded = true
        if (packet.entries.isEmpty()) wanted = minOf(wanted, buffer.size.coerceAtLeast(PAGE))
        if (!picked.isEmpty) picked.retain(entries.map(::keyOf))
    }

    private fun resolve(now: Long) {
        val result = session.actionResult
        val change = result?.let { sent.remove(it.requestId) }
        if (result != null && change != null) {
            if (change.toggle) togglePending = false
            val back = change.undo
            if (result.success && back != null) {
                undo(result.message, back)
            } else {
                show(result.message, now)
            }
            stale = true
        }
        if (result != null && result.requestId == addRequestId) {
            addRequestId = null
            addPending = false
            if (result.success) {
                show(result.message, now)
                closeDialog()
                stale = true
            } else {
                dialogError = result.message
            }
        }
        val expired = sent.filterValues { now - it.at > TIMEOUT_MS }
        if (expired.isNotEmpty()) {
            if (expired.values.any { it.toggle }) togglePending = false
            expired.keys.forEach(sent::remove)
        }
    }

    private fun show(
        message: String,
        now: Long,
    ) {
        noticeTimer.show(message, now)
        notice = message
    }

    private fun track(
        id: String,
        back: (() -> Unit)? = null,
        toggle: Boolean = false,
    ) {
        if (id.isBlank()) return
        sent[id] = Sent(clock(), back, toggle)
        if (toggle) togglePending = true
    }

    // ---- Changes ----

    fun setWhitelist(enabled: Boolean) {
        if (togglePending || !loaded || enabled == whitelistOn) return
        val send = { track(services.setWhitelist(enabled), { setAfterUndo(!enabled) }, toggle = true) }
        if (enabled && !viewerListed) {
            confirm(
                "Turn the whitelist on?",
                "You aren't on it. Unless you are an operator you won't be able to join, and you may be kicked now.",
                send,
            )
        } else {
            send()
        }
    }

    /** Undo of the switch. The list may not have been read again yet, so it does not go by [whitelistOn]. */
    private fun setAfterUndo(enabled: Boolean) {
        if (togglePending) return
        val send = { track(services.setWhitelist(enabled), toggle = true) }
        if (enabled && !viewerListed) {
            confirm("Turn the whitelist on?", "You aren't on it and could be locked out.", send)
        } else {
            send()
        }
    }

    /** Takes [targets] off the list in view, asking first where that is hard to take back. */
    fun remove(targets: List<ServerListEntry>) {
        val list = listId ?: return
        if (targets.isEmpty()) return
        val level = defaultOpLevel
        val action =
            when (list) {
                LIST_WHITELIST -> "set_whitelisted"
                LIST_OPERATORS -> "set_operator"
                else -> null
            }
        val undoable = action != null && (list != LIST_OPERATORS || ServerListsModel.keepsLevel(targets, level))
        val send = {
            val putBack = { targets.forEach { track(sendPlayerAction(it.uuid, action.orEmpty(), true)) } }
            val single = targets.size == 1
            for (entry in targets) {
                val id =
                    when {
                        action != null -> sendPlayerAction(entry.uuid, action, false)
                        list == LIST_IP_BANS -> services.ipBan(entry.name, false, null, null)
                        else -> sendPlayerAction(entry.uuid, "set_blocked", false)
                    }
                track(id, putBack.takeIf { undoable && single })
            }
            if (undoable && !single) {
                val from = if (list == LIST_WHITELIST) "the whitelist" else "the operators"
                undo("Removed ${targets.size} players from $from", putBack)
            }
            picked.clear()
            stale = true
        }
        val question = ServerListsModel.removeQuestion(list, targets, level)
        if (question == null) send() else confirm(question.title, question.message, send)
    }

    fun pickedEntries(): List<ServerListEntry> = entries.filter { keyOf(it) in picked.selected }

    /** A click on a row with [modifiers]: true when it was a Ctrl/Shift pick rather than an open. */
    fun pick(
        entry: ServerListEntry,
        modifiers: Int,
    ): Boolean = picked.click(keyOf(entry), modifiers, entries.map(::keyOf))

    // ---- The add dialog ----

    fun openDialog() {
        if (listId == null) return
        dialogOpen = true
        targetInput = ""
        reasonInput = ""
        durationIndex = 0
        dialogError = null
        addRequestId = null
        addPending = false
    }

    fun closeDialog() {
        dialogOpen = false
        dialogError = null
        addRequestId = null
        addPending = false
    }

    fun updateTarget(value: String) {
        targetInput = value
    }

    fun updateReason(value: String) {
        reasonInput = value
    }

    fun chooseDuration(index: Int) {
        durationIndex = index
    }

    fun submitDialog() {
        val list = listId ?: return
        if (!dialogOpen || addPending) return
        val minutes = PlayersModel.BAN_DURATIONS[durationIndex].minutes
        val reason = reasonInput.trim().ifEmpty { null }
        dialogError = null
        if (list == LIST_IP_BANS) {
            ServerListsModel.checkIp(targetInput)?.let {
                dialogError = it
                return
            }
            val ip = targetInput.trim()
            val send = { await(services.ipBan(ip, true, reason, minutes)) }
            if (ip == viewerIp) {
                confirm("Ban your own address?", "You would be kicked and could not join again from here.", send)
            } else {
                send()
            }
            return
        }
        val addList =
            when (list) {
                LIST_WHITELIST -> "whitelist"
                LIST_OPERATORS -> "operator"
                else -> "ban"
            }
        val index = PlayersModel.ADD_LISTS.indexOfFirst { it.id == addList }
        when (val check = PlayersModel.checkAdd(targetInput, index, reasonInput)) {
            is AddCheck.Invalid -> dialogError = check.message
            is AddCheck.Ready -> {
                val send = {
                    await(services.add(check.name, check.list, check.reason, minutes.takeIf { check.list == "ban" }))
                }
                if (check.list == "ban" && check.name.equals(viewerName, ignoreCase = true)) {
                    confirm("Ban yourself?", "You would be kicked and could not join again.", send)
                } else {
                    send()
                }
            }
        }
    }

    private fun await(id: String) {
        addRequestId = id.ifBlank { null }
        addPending = addRequestId != null
    }

    companion object {
        /** Rows asked for at a time. */
        const val PAGE = 100
        const val REFRESH_MS = 4_000L
        const val TIMEOUT_MS = 15_000L
    }
}
