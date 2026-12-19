package dev.ilgax.venus.client.ui.page.settings

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ServerProperties
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsResultPacket
import dev.ilgax.venus.protocol.ServerSettingsTab
import dev.ilgax.venus.protocol.serverPropertyProblem
import dev.ilgax.venus.state.ServerSettingsView

/**
 * What the Server Settings page reads from the live session. In the game this is `SessionState` and
 * `ServerSettingsState`; tests use a fake. Reads must be cheap: [ServerSettingsFormState.poll] makes them
 * every frame.
 */
interface ServerSettingsSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean

    /** Whether the server's Venus has the Server Settings page. */
    val supported: Boolean

    /** Whether it also has the Plugins / Mods config forms. */
    val configFilesSupported: Boolean

    /** The server's last answer about server.properties. */
    val status: ServerSettingsView

    /** The newest answer to a save. */
    val result: ServerSettingsResultPacket?
}

/** What the Server Settings page shows right now. */
enum class SettingsView {
    /** No live session: asks to authenticate. */
    INACTIVE,

    /** The server's Venus has no Server Settings page. */
    UNSUPPORTED,

    /** Waiting for server.properties. */
    LOADING,

    /** The file could not be read, or the server never answered. */
    WARNING,

    /** The server could not answer the request. */
    ERROR,

    /** The server.properties form. */
    FORM,

    /** The Plugins / Mods tab. */
    CONFIGS,
}

/** A plain copy of the page's state, for tests. */
data class SettingsUiSnapshot(
    val view: SettingsView,
    val tab: ServerSettingsTab,
    val configsOpen: Boolean,
    val query: String,
    val draft: Map<String, String>,
    val pendingRequestId: String?,
    val requested: Boolean,
    val configDraft: Map<String, ConfigChange>,
    val openConfig: String?,
)

/**
 * Everything the Compose Server Settings page knows and does, apart from drawing it: the tabs, the search,
 * the server.properties draft (a gold dot marks each changed key), validation, the save with its
 * confirmation, and, in [configs], the Plugins / Mods tab. The fields are Compose state, so the composables
 * read them and recompose when they change; the methods are what clicks and keys call.
 *
 * The session is not Compose state, so [poll] copies what the page shows from it each frame. It also does
 * what the classic page did while drawing: asks for server.properties, takes a newer answer (which drops the
 * draft after a save or a refresh) and settles the answer to a save. Requests and callbacks are injected like
 * the classic page's; the state has no Minecraft in it.
 */
class ServerSettingsFormState(
    private val session: ServerSettingsSession,
    configSession: ConfigFormsSession,
    private val requestSettings: () -> String,
    /** changed keys and their new values, the file's modified time they were loaded at */
    private val saveSettings: (Map<String, String>, Long) -> String,
    requestConfigFiles: () -> String,
    /** file path, offset of the first value wanted */
    readConfig: (String, Int) -> String,
    /** file path, modified time it was read at, changes */
    saveConfig: (String, Long, List<ConfigChange>) -> String,
    /** Asks before dropping changes or saving something risky (title, message, action, kind). */
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    /** kind, title, message */
    private val toast: (ToastKind, String, String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    var supported by mutableStateOf(false)
        private set
    var configFilesSupported by mutableStateOf(false)
        private set

    /** The answer the draft was made against; a newer one with a different file drops the draft. */
    var packet by mutableStateOf<ServerSettingsPacket?>(null, referentialEqualityPolicy())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Whether the server has stayed silent too long: the page suggests Refresh. */
    var timedOut by mutableStateOf(false)
        private set

    // ---- The page itself ----
    var tab by mutableStateOf(ServerSettingsTab.GENERAL)
        private set
    var configsOpen by mutableStateOf(false)
        private set

    /** What the search box holds; [query] is it without the spaces around. */
    var searchText by mutableStateOf("")
        private set

    /** Changed values by key, in the order they were made; the rest are as the server sent them. */
    var draft by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var pendingRequestId by mutableStateOf<String?>(null)
        private set

    /** What the bar says about the row the pointer is on. */
    var hoveredHint by mutableStateOf<String?>(null)
        private set

    /** The row the pointer is on, which the list highlights. */
    var hoveredKey by mutableStateOf<String?>(null)
        private set

    /** Scroll position of the server.properties list. */
    val list = LazyListState()

    /** The Plugins / Mods tab. */
    val configs: ConfigFormsState =
        ConfigFormsState(configSession, requestConfigFiles, readConfig, saveConfig, confirm, toast) { query }

    var requested = false
        private set
    private var requestedAt = 0L
    private var clearDraftOnReload = false

    private val originals = derivedStateOf { packet?.properties?.associate { it.key to it.value }.orEmpty() }
    private val shownRows =
        derivedStateOf { packet?.takeIf { it.problem == null }?.let { ServerSettingsModel.rows(it, tab, query) }.orEmpty() }

    private val rowsWithErrors = derivedStateOf { ServerSettingsModel.withErrors(shownRows.value, ::problem) }

    /** The search text, trimmed. */
    val query: String get() = searchText.trim()

    /** The rows of the open tab that match the search, with a line under each one that can't be saved. */
    val rows: List<SettingsRow> get() = rowsWithErrors.value

    /** What the page shows right now. */
    val view: SettingsView
        get() {
            val answer = packet
            return when {
                !sessionActive && answer == null -> SettingsView.INACTIVE
                sessionActive && !supported -> SettingsView.UNSUPPORTED
                configsOpen && configFilesSupported -> SettingsView.CONFIGS
                answer == null || answer.problem != null ->
                    when {
                        answer?.problem != null -> SettingsView.WARNING
                        error != null -> SettingsView.ERROR
                        timedOut -> SettingsView.WARNING
                        else -> SettingsView.LOADING
                    }
                else -> SettingsView.FORM
            }
        }

    /** The message of the loading, warning and error views. */
    val notice: String
        get() = packet?.problem ?: error ?: if (timedOut) "The server didn't answer; try Refresh" else "Reading server.properties..."

    /** The tab labels, with Plugins or Mods last when the server has them. */
    val tabLabels: List<String>
        get() = ServerSettingsModel.tabLabels(configs.tabLabel.takeIf { configFilesSupported })

    /** Which of the [tabLabels] is picked. */
    val selectedTab: Int get() = if (configsOpen && configFilesSupported) ServerSettingsTab.entries.size else tab.ordinal

    val emptyText: String get() = ServerSettingsModel.emptyText(query)

    // ---- Per frame ----

    /** Copies the session into state and does what the page owes the server. Call once per frame while the page shows. */
    fun poll() {
        val active = session.active
        if (active != sessionActive) sessionActive = active
        val serverSupported = session.supported
        if (serverSupported != supported) supported = serverSupported
        val withConfigs = session.configFilesSupported
        if (withConfigs != configFilesSupported) configFilesSupported = withConfigs
        if (!withConfigs && configsOpen) configsOpen = false
        this.configs.poll(active && serverSupported && configsOpen)
        if (!active) {
            requested = false
            return
        }
        if (!serverSupported) return
        requestIfNeeded()
        resolveResult()
        val status = session.status
        status.packet?.let(::syncBase)
        if (status.error != error) error = status.error
        val late = packet == null && clock() - requestedAt > ServerSettingsModel.LOAD_TIMEOUT_MS
        if (late != timedOut) timedOut = late
    }

    /** The page became active: ask for server.properties again. */
    fun onEnter() {
        requested = false
        requestIfNeeded()
    }

    private fun requestIfNeeded() {
        if (!session.active || !session.supported) {
            requested = false
            return
        }
        if (!requested) request()
    }

    private fun request() {
        requested = true
        requestedAt = clock()
        requestSettings()
    }

    /** Takes a newer answer; the draft survives a refresh of the same file. */
    private fun syncBase(answer: ServerSettingsPacket) {
        if (answer === packet) return
        if (clearDraftOnReload) draft = emptyMap()
        clearDraftOnReload = false
        packet = answer
    }

    // ---- Header ----

    /** Picks the [index]th of the [tabLabels]. */
    fun selectTab(index: Int) {
        if (index == ServerSettingsTab.entries.size) {
            configsOpen = true
            configs.onEnter()
        } else {
            configsOpen = false
            tab = ServerSettingsTab.entries[index]
            list.scrollTo(0)
        }
    }

    fun updateSearch(text: String) {
        searchText = text
    }

    /** Whether Refresh may be pressed: not while a save is in flight. */
    val canRefresh: Boolean get() = pendingRequestId == null

    /** Reads the open tab again, asking first when it has unsaved changes. */
    fun refresh() {
        if (configsOpen) {
            if (!configs.hasDraft) {
                configs.refresh()
            } else {
                confirm("Refresh and drop your changes?", "Your changes to this file aren't saved yet.", configs::refresh, ModalKind.WARN)
            }
        } else if (draft.isEmpty()) {
            request()
        } else {
            confirm("Refresh and drop your changes?", "${changesLabel()} not saved yet.", {
                clearDraftOnReload = true
                request()
            }, ModalKind.WARN)
        }
    }

    // ---- The draft ----

    private fun original(key: String): String? = originals.value[key]

    /** [key]'s value: changed, or as the server sent it. */
    fun value(key: String): String = draft[key] ?: original(key).orEmpty()

    /** What a text box shows for [key]: colour codes as &, the MOTD's line break as \n. */
    fun shown(key: String): String = ServerSettingsModel.toField(key, value(key))

    fun isChanged(key: String): Boolean = key in draft

    /** Sets [key] to [value]; a value equal to the file's drops the change. */
    fun edit(
        key: String,
        value: String,
    ) {
        val property = packet?.properties?.firstOrNull { it.key == key } ?: return
        // A secret's original is blank; leaving the field blank keeps it.
        val next = LinkedHashMap(draft)
        if (value == property.value) next.remove(key) else next[key] = value
        draft = next
    }

    /** A text box now holds [text] for [key]. Rebinding a box echoes the value back; only typing changes the draft. */
    fun typed(
        key: String,
        text: String,
    ) {
        if (text != shown(key)) edit(key, ServerSettingsModel.fromField(key, text))
    }

    /** Why [key]'s changed value can't be saved, or null. */
    fun problem(key: String): String? {
        val changed = draft[key] ?: return null
        return serverPropertyProblem(key, changed, original(key))
    }

    /** The first problem among the changes, or null when all can be saved. */
    val firstProblem: String? get() = draft.keys.firstNotNullOfOrNull(::problem)

    /** The labels of the changed settings that can't be saved, on any tab. */
    private val wrong: List<String>
        get() = draft.keys.filter { problem(it) != null }.map { ServerProperties.spec(it)?.label ?: it }

    val dirty: Boolean get() = draft.isNotEmpty()

    fun changesLabel(): String = ServerSettingsModel.changesLabel(draft.size)

    /** Drops every change. */
    fun discard() {
        draft = emptyMap()
    }

    /** The pointer is on or left the row of [key], whose hover text is [hint]. */
    fun hover(
        key: String,
        hint: String,
        on: Boolean,
    ) {
        if (on) {
            hoveredKey = key
            hoveredHint = hint
        } else if (hoveredKey == key) {
            hoveredKey = null
            hoveredHint = null
        }
    }

    /** The bar's line. */
    val barLine: BarLine get() = ServerSettingsModel.barLine(wrong, hoveredHint, draft.keys.toList())

    val saving: Boolean get() = pendingRequestId != null

    /** Whether Save may be pressed. */
    val canSave: Boolean get() = !saving && firstProblem == null

    // ---- Saving ----

    /** Sends the changes, after a confirmation when one of them decides how players reach the server. */
    fun save() {
        val answer = packet ?: return
        if (saving || draft.isEmpty()) return
        val changes = LinkedHashMap(draft)
        val send = { pendingRequestId = saveSettings(changes, answer.modifiedAt).ifBlank { null } }
        val warning = ServerSettingsModel.saveWarning(changes)
        if (warning == null) {
            send()
        } else {
            confirm("Save these settings?", warning.message, send, if (warning.danger) ModalKind.DANGER else ModalKind.WARN)
        }
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = session.result?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        if (result.success) {
            clearDraftOnReload = true
            toast(ToastKind.SUCCESS, "Server settings saved", result.message)
        } else {
            toast(ToastKind.DANGER, "Couldn't save", result.message)
        }
        request()
    }

    /** A plain copy of the page's state. */
    fun snapshot(): SettingsUiSnapshot =
        SettingsUiSnapshot(
            view = view,
            tab = tab,
            configsOpen = configsOpen,
            query = query,
            draft = draft,
            pendingRequestId = pendingRequestId,
            requested = requested,
            configDraft = configs.draft,
            openConfig = configs.openPath,
        )
}
