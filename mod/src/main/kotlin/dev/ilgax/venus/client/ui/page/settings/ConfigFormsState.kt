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
import dev.ilgax.venus.protocol.ConfigFile
import dev.ilgax.venus.protocol.ConfigResultPacket
import dev.ilgax.venus.protocol.ConfigValue
import dev.ilgax.venus.state.ConfigContentView
import dev.ilgax.venus.state.ConfigFilesView

/**
 * What the Plugins / Mods tab reads from the live session. In the game this is `ConfigState`; tests use a
 * fake. Reads must be cheap: [ConfigFormsState.poll] makes them every frame.
 */
interface ConfigFormsSession {
    /** The config files the server offers. */
    val files: ConfigFilesView

    /** The open file's values, gathered page by page. */
    val content: ConfigContentView

    /** The newest answer to a save. */
    val result: ConfigResultPacket?
}

/**
 * The Plugins / Mods tab of the Compose Server Settings page, apart from drawing it: the file list, the
 * open file as a form, its draft (changed values by path), and saving it. The fields are Compose state;
 * the methods are what clicks and keys call. [query] is the page's search text, read live.
 *
 * Like [ServerSettingsFormState] it has no Minecraft in it; requests and callbacks are injected.
 */
class ConfigFormsState(
    private val session: ConfigFormsSession,
    private val requestFiles: () -> String,
    /** file path, offset of the first value wanted */
    private val readFile: (String, Int) -> String,
    /** file path, modified time it was read at, changes */
    private val saveFile: (String, Long, List<ConfigChange>) -> String,
    /** Asks before changes are dropped (title, message, action, kind). */
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    /** kind, title, message */
    private val toast: (ToastKind, String, String) -> Unit,
    private val query: () -> String,
) {
    var files by mutableStateOf(ConfigFilesView(), referentialEqualityPolicy())
        private set
    var content by mutableStateOf(ConfigContentView(), referentialEqualityPolicy())
        private set

    /** The file shown as a form, or null while the list is. */
    var openPath by mutableStateOf<String?>(null)
        private set

    /** Changed values of the open file, by [ConfigFormsModel.keyOf] their path, in the order they were made. */
    var draft by mutableStateOf<Map<String, ConfigChange>>(emptyMap())
        private set
    var pendingSave by mutableStateOf<String?>(null)
        private set

    /** What the bar says about the row the pointer is on. */
    var hoveredHint by mutableStateOf<String?>(null)
        private set

    /** The row the pointer is on, which the list highlights. */
    var hoveredKey by mutableStateOf<String?>(null)
        private set

    /** Scroll position of the file list. */
    val fileList = LazyListState()

    /** Scroll position of the open file's form. */
    val formList = LazyListState()

    private var requestedFiles = false

    /** The open file's values, once they are being read. */
    val openContent: ConfigContentView? get() = content.takeIf { openPath != null && it.path == openPath }

    private val shownFileRows = derivedStateOf { ConfigFormsModel.fileRows(files.packet, fileQuery()) }
    private val shownFormRows = derivedStateOf { ConfigFormsModel.formRows(openContent?.values.orEmpty(), query()) }

    private val rowsWithErrors = derivedStateOf { ConfigFormsModel.withErrors(shownFormRows.value, ::problem) }

    /** While no file is open the search narrows the file list; once one is, it narrows the form. */
    private fun fileQuery(): String = if (openPath == null) query() else ""

    val fileRows: List<ConfigFileRow> get() = shownFileRows.value
    val formRows: List<ConfigValueRow> get() = rowsWithErrors.value

    /** "Plugins" or "Mods". */
    val tabLabel: String get() = ConfigFormsModel.tabLabel(files.packet?.addonKind)

    val hasDraft: Boolean get() = draft.isNotEmpty()

    val saving: Boolean get() = pendingSave != null

    /** The first problem among the changes, or null when all can be saved. */
    val firstProblem: String? get() = ConfigFormsModel.firstProblem(draft, content.values)

    /** Whether Save may be pressed: the whole file is read and nothing is wrong or in flight. */
    val canSave: Boolean
        get() {
            val open = openContent
            return !saving && firstProblem == null && open != null && open.complete && open.problem == null
        }

    val emptyFilesText: String get() = ConfigFormsModel.emptyFilesText(files.error, files.packet, fileQuery())

    val emptyFormText: String get() = ConfigFormsModel.emptyFormText(openPath.orEmpty(), openContent, query())

    /** The bar's line for the open file. */
    val barLine: BarLine
        get() =
            ConfigFormsModel.barLine(
                ConfigFormsModel.wrong(draft, content.values),
                hoveredHint,
                openContent,
                draft.size,
                files.packet?.addonKind,
            )

    // ---- Per frame ----

    /** Copies the session into state and settles the answer to a save. With [shown], the next page of a big file is asked for too. */
    fun poll(shown: Boolean) {
        if (session.files !== files) files = session.files
        if (session.content !== content) content = session.content
        resolveSave()
        // Big files come in pages; ask for the next as soon as the last arrives.
        if (shown) openContent?.let { if (!it.waiting && it.next != null) readFile(it.path.orEmpty(), it.next) }
    }

    /** The tab was opened: ask for the files once. */
    fun onEnter() {
        if (!requestedFiles) refreshFiles()
    }

    /** Reloads the list and the open file, dropping the draft. */
    fun refresh() {
        draft = emptyMap()
        refreshFiles()
        openPath?.let { readFile(it, 0) }
    }

    private fun refreshFiles() {
        requestedFiles = true
        requestFiles()
    }

    // ---- The list ----

    /** Opens [file] as a form, asking first when the open one has changes. */
    fun open(file: ConfigFile) {
        if (file.path == openPath) return
        if (file.tooBig) {
            toast(ToastKind.WARN, "Too big for a form", "Open ${file.path} in Files to edit it.")
            return
        }
        val go = {
            draft = emptyMap()
            formList.scrollTo(0)
            openPath = file.path
            readFile(file.path, 0)
            Unit
        }
        if (draft.isEmpty()) {
            go()
        } else {
            confirm("Open another file?", "${ServerSettingsModel.changesLabel(draft.size)} in $openPath not saved yet.", go, ModalKind.WARN)
        }
    }

    /** Back to the list, asking first when the open file has changes. */
    fun close() {
        val go = {
            draft = emptyMap()
            openPath = null
        }
        if (draft.isEmpty()) {
            go()
        } else {
            confirm(
                "Close this file?",
                "${ServerSettingsModel.changesLabel(draft.size)} not saved yet.",
                go,
                ModalKind.WARN,
            )
        }
    }

    // ---- The draft ----

    /** What a text box shows for [value]. */
    fun shown(value: ConfigValue): String = ConfigFormsModel.shown(value, draft[ConfigFormsModel.keyOf(value)])

    fun isChanged(value: ConfigValue): Boolean = ConfigFormsModel.keyOf(value) in draft

    fun problem(value: ConfigValue): String? = ConfigFormsModel.problem(value, draft[ConfigFormsModel.keyOf(value)])

    /** [value] was edited to [text] by a toggle. */
    fun edit(
        value: ConfigValue,
        text: String,
    ) {
        draft = ConfigFormsModel.edited(draft, value, text)
    }

    /** A text box now holds [text] for [value]. Rebinding a box echoes the value back; only typing changes the draft. */
    fun typed(
        value: ConfigValue,
        text: String,
    ) {
        if (text != shown(value)) edit(value, text)
    }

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

    // ---- Saving ----

    fun save() {
        val path = openPath ?: return
        val open = openContent ?: return
        if (saving || draft.isEmpty()) return
        pendingSave = saveFile(path, open.modifiedAt, draft.values.toList()).ifBlank { null }
    }

    private fun resolveSave() {
        val requestId = pendingSave ?: return
        val result = session.result?.takeIf { it.requestId == requestId } ?: return
        pendingSave = null
        if (result.success) {
            draft = emptyMap()
            toast(ToastKind.SUCCESS, "Config saved", result.message)
            openPath?.let { readFile(it, 0) }
        } else {
            toast(ToastKind.DANGER, "Couldn't save", result.message)
        }
    }
}
