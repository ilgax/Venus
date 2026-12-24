package dev.ilgax.venus.client.ui.page.backups

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.ActionResult
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.compose.ui.RowSelection
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.BackupEntry
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.backupSettingsProblem
import dev.ilgax.venus.state.BackupStatusView

/**
 * What the Backups page reads from the live session. In the game this is `SessionState`,
 * `BackupState` and `EventState`; tests use a fake. Reads must be cheap: [BackupsState.poll] makes
 * them every frame.
 */
interface BackupsSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean

    /** Whether the server's Venus has the Backups page. */
    val supported: Boolean

    /** Whether the server's Venus has Events, which the nightly backup rule needs. */
    val eventsSupported: Boolean

    /** The server's last status answer. */
    val status: BackupStatusView

    /** The newest answer to a save, start, keep, unkeep or delete. */
    val result: BackupResultPacket?

    /** The newest answer to an Events rule save, which settles the nightly backup. */
    val ruleResult: EventResultPacket?

    /** The Events rules the panel knows, for when the next scheduled backup runs. */
    val rules: List<EventRule> get() = emptyList()

    /** Whether the server's Venus can restore a backup. */
    val restoreSupported: Boolean get() = true

    /** The newest answer to what a restore would replace. */
    val restorePreview: BackupRestoreInfoPacket? get() = null

    /** Whether [rules] holds the server's current list, rather than nothing yet or a list being fetched again. */
    val rulesKnown: Boolean get() = true

    /** The server's clock and time zone as Events sends it, e.g. "14:05 Europe/Istanbul". */
    val serverTime: String get() = ""
}

/** What the Backups page shows right now. */
enum class BackupsView {
    /** No live session: asks to authenticate. */
    INACTIVE,

    /** The server's Venus has no Backups. */
    UNSUPPORTED,

    /** Waiting for the first status, or it failed; only the header shows. */
    LOADING,

    /** The settings, the active backup and the list of backups. */
    READY,
}

/** A plain copy of the page's state, for tests. */
data class BackupsUiSnapshot(
    val view: BackupsView,
    val selection: Set<String>,
    val includeJars: Boolean,
    val keepText: String,
    val capText: String,
    val dirty: Boolean,
    val pendingKey: String?,
    val pendingRequestId: String?,
    val ruleRequestId: String?,
)

/**
 * Everything the Compose Backups page knows and does, apart from drawing it: what goes in the
 * backup, the Keep and Cap numbers with their Save, Back up now, Keep and Delete on a backup and
 * the nightly Events rule, each with its confirmation and toast. The fields are Compose state, so
 * the composables read them and recompose when they change; the methods are what clicks call.
 *
 * The session is not Compose state, so [poll] copies what the page shows from it each frame. It also
 * does what the classic page did while drawing: asks for the status now and then, takes the server's
 * settings when the panel has no edits of its own, and settles the answers to requests. Requests
 * and callbacks are injected like the classic page's; the state has no Minecraft in it.
 */
class BackupsState(
    private val session: BackupsSession,
    private val requestStatus: () -> String,
    private val saveSettings: (BackupSettings) -> String,
    /** action (start, delete, keep, unkeep), backup file name */
    private val action: (String, String) -> String,
    private val saveRule: (EventRule) -> String,
    private val requestRules: () -> String = { "" },
    /** Asks before a destructive action (title, message, action, kind). */
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    /** kind, title, message */
    private val toast: (ToastKind, String, String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** An error toast that offers to run the failed request again (title, message, retry). */
    private val failed: (String, String, () -> Unit) -> Unit = { title, message, _ -> toast(ToastKind.DANGER, title, message) },
    private val restorePreview: (String) -> String = { "" },
    /** The restore dialog (title, message, action), which asks for the backup's name. */
    private val confirmRestore: (String, String, () -> Unit) -> Unit = { title, message, action ->
        confirm(title, message, action, ModalKind.IRREVERSIBLE)
    },
) {
    /** Sends the last request again, for the error toast's Retry. */
    private var lastSend: (() -> Unit)? = null

    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    var supported by mutableStateOf(true)
        private set
    var eventsSupported by mutableStateOf(false)
        private set
    var restoreSupported by mutableStateOf(true)
        private set
    var status by mutableStateOf(BackupStatusView(), referentialEqualityPolicy())
        private set

    /** Whether the first status has been asked for so long that the server is not going to answer. */
    var waitedOut by mutableStateOf(false)
        private set

    /** When the next scheduled backup runs ("Next backup tomorrow at 03:00"), or null when none is scheduled. */
    var nextBackup by mutableStateOf<String?>(null)
        private set

    /** Whether to offer the nightly rule: only once the server's rules are known and none backs up on a schedule. */
    var offerNightly by mutableStateOf(false)
        private set
    private var rulesRequested = false

    /** The server took the nightly rule, which the list of rules may not show yet. */
    private var nightlyAdded = false

    // ---- The panel's edits on top of the server's settings ----

    /** What goes in the backup; the order the user picked them in. */
    var selection by mutableStateOf<Set<String>>(emptySet())
        private set
    var includeJars by mutableStateOf(false)
        private set
    var keepText by mutableStateOf("")
        private set
    var capText by mutableStateOf("")
        private set
    var pendingKey by mutableStateOf<String?>(null)
        private set

    /** Which column the backup list is sorted by. */
    var sort by mutableStateOf(BackupsModel.DEFAULT_SORT)

    /** The backups picked with Ctrl/Shift-click, for deleting several at once. */
    val picked = RowSelection<String>()

    /** Backups still to delete in a bulk delete, and how many went so far. */
    private var bulkQueue = ArrayDeque<String>()
    private var bulkDeleted = 0
    private var bulkFailed = 0

    /** Whether a bulk delete is working through its backups. */
    var bulkRunning by mutableStateOf(false)
        private set

    /** The server's backups in the order the list shows them. */
    fun sortedBackups(backups: List<BackupEntry>): List<BackupEntry> = BackupsModel.sorted(backups, sort)

    /** A click on [backup]'s row with [modifiers]: true when it was a Ctrl/Shift pick. */
    fun pick(
        backup: BackupEntry,
        modifiers: Int,
    ): Boolean = picked.click(backup.name, modifiers, sortedBackups(status.packet?.backups.orEmpty()).map { it.name })

    /** Asks once, then deletes every picked backup, one request after another. */
    fun deletePicked() {
        val names = picked.selected.toList()
        if (names.isEmpty() || bulkRunning) return
        confirm(
            BackupsModel.bulkDeleteTitle(names.size),
            BackupsModel.BULK_DELETE_MESSAGE,
            {
                bulkQueue = ArrayDeque(names)
                bulkDeleted = 0
                bulkFailed = 0
                bulkRunning = true
                picked.clear()
                sendNextBulk()
            },
            ModalKind.IRREVERSIBLE,
        )
    }

    private fun sendNextBulk() {
        val next = bulkQueue.removeFirstOrNull()
        if (next == null) {
            bulkRunning = false
            val failed = if (bulkFailed > 0) ", $bulkFailed failed" else ""
            toast(if (bulkFailed > 0) ToastKind.WARN else ToastKind.SUCCESS, "Backups", "Deleted $bulkDeleted backups$failed")
            refresh()
            return
        }
        send("delete:$next") { action("delete", next) }
        // Nothing was sent (no session): stop rather than spin.
        if (pendingRequestId == null) {
            bulkQueue.clear()
            bulkRunning = false
        }
    }

    var pendingRequestId by mutableStateOf<String?>(null)
        private set

    /** How the last request ended, so its button can flash a ✓ or ✗. */
    var lastResult by mutableStateOf<ActionResult?>(null)
        private set

    /** The request that adds the nightly rule, while it waits for an answer. */
    var ruleRequestId by mutableStateOf<String?>(null)
        private set

    /** Scroll position of the list of backups. */
    val list = LazyListState()

    /** The settings as the server last sent them. */
    private var loaded by mutableStateOf<BackupSettings?>(null, referentialEqualityPolicy())
    private var requested = false
    private var requestedAt = 0L

    /** What the page shows right now. */
    val view: BackupsView
        get() =
            when {
                !sessionActive && status.packet == null -> BackupsView.INACTIVE
                sessionActive && !supported -> BackupsView.UNSUPPORTED
                status.packet == null -> BackupsView.LOADING
                else -> BackupsView.READY
            }

    /** The settings the panel would save, or null while the numbers don't parse (or nothing has loaded). */
    val draft: BackupSettings? get() = loaded?.let { BackupsModel.draft(it, selection, includeJars, keepText, capText) }

    /** Whether the panel has edits the server doesn't know yet. */
    val dirty: Boolean get() = loaded?.let { BackupsModel.isDirty(it, draft) } ?: false

    /** What is wrong with the draft's numbers, or null when it is fine (or its numbers don't parse yet). */
    val draftProblem: String? get() = draft?.let(::backupSettingsProblem)

    /** Why the draft can't be saved, or null when it can (or nothing has loaded). */
    val problem: String?
        get() = draftProblem ?: BackupsModel.ENTER_NUMBERS.takeIf { loaded != null && draft == null }

    /** Whether the nightly rule request is waiting for its answer. */
    val ruleRunning: Boolean get() = ruleRequestId != null

    // ---- Per frame ----

    /** Copies the session into state and does what the page owes the server. Call once per frame while the page shows. */
    fun poll() {
        if (session.active != sessionActive) sessionActive = session.active
        if (session.supported != supported) supported = session.supported
        if (session.eventsSupported != eventsSupported) eventsSupported = session.eventsSupported
        if (session.restoreSupported != restoreSupported) restoreSupported = session.restoreSupported
        if (!sessionActive || !supported) {
            requested = false
            rulesRequested = false
            return
        }
        requestIfNeeded()
        if (eventsSupported && !rulesRequested) {
            rulesRequested = true
            requestRules()
        }
        resolveResult()
        resolvePreview()
        resolveRule()
        val current = session.status
        if (current !== status) status = current
        current.packet?.let { syncSettings(it.settings) }
        val timedOut = current.packet == null && clock() - requestedAt > BackupsModel.LOAD_TIMEOUT_MS
        if (timedOut != waitedOut) waitedOut = timedOut
        val next = if (eventsSupported) BackupsModel.nextBackup(session.rules, session.serverTime, clock()) else null
        if (next != nextBackup) nextBackup = next
        val offer = eventsSupported && session.rulesKnown && !nightlyAdded && session.rules.none(BackupsModel::backsUpOnSchedule)
        if (offer != offerNightly) offerNightly = offer
    }

    /** The page became active: ask for the status and the rules again. */
    fun onEnter() {
        rulesRequested = false
        nightlyAdded = false
        requested = false
        requestIfNeeded()
    }

    private fun requestIfNeeded() {
        if (!session.active || !session.supported) {
            requested = false
            return
        }
        val every = BackupsModel.refreshEveryMs(session.status.packet)
        if (!requested || clock() - requestedAt > every) refresh()
    }

    /** Asks the server for the status. */
    fun refresh() {
        requested = true
        requestedAt = clock()
        requestStatus()
    }

    /** Takes the server's settings when the panel has no edits of its own. */
    private fun syncSettings(settings: BackupSettings) {
        if (settings == loaded) return
        if (loaded != null && dirty) return
        loaded = settings
        selection = settings.selection.toCollection(linkedSetOf())
        includeJars = settings.includeJars
        keepText = settings.keep.toString()
        capText = BackupsModel.capText(settings)
    }

    // ---- Edits ----

    /** Adds [path] to what goes in the backup, or takes it out. */
    fun togglePick(path: String) {
        selection = if (path in selection) selection - path else selection + path
    }

    fun toggleJars() {
        includeJars = !includeJars
    }

    fun updateKeep(value: String) {
        keepText = value
    }

    fun updateCap(value: String) {
        capText = value
    }

    // ---- Actions ----

    /** Saves the draft, or says what is wrong with it. */
    fun save() {
        val draft = draft
        if (draft == null || backupSettingsProblem(draft) != null) {
            toast(ToastKind.DANGER, "Can't save", problem.orEmpty())
        } else {
            send("save") { saveSettings(draft) }
        }
    }

    /** Starts a backup; warns first when the picks on screen are not the saved ones. */
    fun start() {
        if (dirty) toast(ToastKind.WARN, "Unsaved picks", "Save what goes in first, or the backup uses the saved picks.")
        send("start") { action("start", "") }
    }

    /** Keeps [backup] from being pruned, or lets it be pruned again. */
    fun toggleKept(backup: BackupEntry) {
        val verb = BackupsModel.keepAction(backup)
        send("$verb:${backup.name}") { action(verb, backup.name) }
    }

    /** Asks, then deletes [backup]. */
    fun delete(backup: BackupEntry) {
        confirm(
            BackupsModel.deleteTitle(backup),
            BackupsModel.DELETE_MESSAGE,
            { send("delete:${backup.name}") { action("delete", backup.name) } },
            ModalKind.IRREVERSIBLE,
        )
    }

    /** Asks what restoring [backup] would replace; the answer opens the dialog. */
    fun restore(backup: BackupEntry) {
        send("restore-preview:${backup.name}") { restorePreview(backup.name) }
    }

    fun cancelRestore() = send("restore_cancel") { action("restore_cancel", "") }

    fun dismissRestore() = send("restore_dismiss") { action("restore_dismiss", "") }

    private fun resolvePreview() {
        val requestId = pendingRequestId ?: return
        val info = session.restorePreview?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        pendingKey = null
        if (!info.success) {
            toast(ToastKind.DANGER, "Can't restore that backup", info.message)
            return
        }
        confirmRestore(RestoreModel.title(info.name), RestoreModel.confirmMessage(info)) {
            send("restore:${info.name}") { action("restore", info.name) }
        }
    }

    /** Asks, then adds the nightly backup rule to Events. */
    fun addNightly() {
        if (ruleRequestId != null) return
        confirm(
            BackupsModel.NIGHTLY_TITLE,
            BackupsModel.NIGHTLY_MESSAGE,
            { if (ruleRequestId == null && !nightlyAdded) ruleRequestId = saveRule(BackupsModel.nightlyRule()).ifBlank { null } },
            ModalKind.INFO,
        )
    }

    private fun send(
        key: String,
        request: () -> String,
    ) {
        if (pendingRequestId != null) return
        lastSend = { send(key, request) }
        pendingKey = key
        // A blank id means nothing was sent, so there is nothing to wait for.
        pendingRequestId = request().ifBlank { null }
        if (pendingRequestId == null) pendingKey = null
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = session.result?.takeIf { it.requestId == requestId } ?: return
        val key = pendingKey
        pendingRequestId = null
        pendingKey = null
        if (key != null) lastResult = ActionResult(key, result.success)
        if (bulkRunning) {
            if (result.success) bulkDeleted++ else bulkFailed++
            sendNextBulk()
            return
        }
        if (result.success) {
            // A saved change becomes the new baseline, so the next status replaces the draft.
            if (key == "save") loaded = null
            toast(ToastKind.SUCCESS, "Backups", result.message)
        } else {
            val again = lastSend
            if (again !=
                null
            ) {
                failed("Couldn't do that", result.message, again)
            } else {
                toast(ToastKind.DANGER, "Couldn't do that", result.message)
            }
        }
        refresh()
    }

    private fun resolveRule() {
        val requestId = ruleRequestId ?: return
        val result = session.ruleResult?.takeIf { it.requestId == requestId } ?: return
        ruleRequestId = null
        if (result.success) {
            nightlyAdded = true
            // For the next run's line.
            requestRules()
            toast(ToastKind.SUCCESS, "Nightly backup added", BackupsModel.NIGHTLY_ADDED_MESSAGE)
        } else {
            toast(ToastKind.DANGER, "Couldn't add the rule", result.message)
        }
    }

    /** A plain copy of the page's state. */
    fun snapshot(): BackupsUiSnapshot =
        BackupsUiSnapshot(
            view = view,
            selection = selection,
            includeJars = includeJars,
            keepText = keepText,
            capText = capText,
            dirty = dirty,
            pendingKey = pendingKey,
            pendingRequestId = pendingRequestId,
            ruleRequestId = ruleRequestId,
        )
}
