package dev.ilgax.venus.client.ui.page.settings

import dev.ilgax.venus.protocol.CONFIG_KIND_BOOLEAN
import dev.ilgax.venus.protocol.CONFIG_KIND_DECIMAL
import dev.ilgax.venus.protocol.CONFIG_KIND_INTEGER
import dev.ilgax.venus.protocol.CONFIG_KIND_LIST
import dev.ilgax.venus.protocol.CONFIG_KIND_SECTION
import dev.ilgax.venus.protocol.CONFIG_KIND_TEXT
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ConfigFile
import dev.ilgax.venus.protocol.ConfigFilesPacket
import dev.ilgax.venus.protocol.ConfigValue
import dev.ilgax.venus.protocol.configChangeProblem
import dev.ilgax.venus.protocol.configKeyLabel
import dev.ilgax.venus.state.ConfigContentView

/** One row of the config file list: a plugin or mod heading, or one of its files. */
sealed interface ConfigFileRow {
    class Owner(
        val name: String,
    ) : ConfigFileRow

    class Entry(
        val file: ConfigFile,
        /** The file's path inside its owner's folder, with "(too big)" when it can't open. */
        val name: String,
    ) : ConfigFileRow
}

/** How a key of a config file is edited. */
enum class ConfigControl {
    /** A heading; it has no control. */
    SECTION,

    /** Shown but not editable here. */
    READ_ONLY,
    BOOLEAN,
    NUMBER,
    TEXT,
    LIST,
}

/**
 * One row of the open config file: a value and the native text box that edits it ([field], when it has one),
 * or the [error] line under a value that can't be saved.
 */
data class ConfigValueRow(
    val value: ConfigValue,
    val control: ConfigControl,
    val field: String? = null,
    val error: String? = null,
) {
    val key: String get() = ConfigFormsModel.keyOf(value)
}

/**
 * The Plugins / Mods tab's decisions that need no screen: the file list's grouping and search, which
 * control edits a key, how an edit lands in the draft and the wording of the bar. Both the classic and the
 * Compose page use it, so they stay in step.
 */
object ConfigFormsModel {
    /** The draft's key for a value: its path. */
    fun keyOf(value: ConfigValue): String = value.path.joinToString("\u0000")

    /** "Plugins" or "Mods", once the server has said which it runs. */
    fun tabLabel(addonKind: String?): String = if (addonKind == "mod") "Mods" else "Plugins"

    fun label(value: ConfigValue): String = configKeyLabel(value.path.last())

    /** A list edits as one comma-separated field, so items holding a comma are left to Files. */
    fun editable(value: ConfigValue): Boolean =
        value.editable && value.kind != CONFIG_KIND_SECTION && (value.kind != CONFIG_KIND_LIST || value.items.none { ',' in it })

    fun controlOf(value: ConfigValue): ConfigControl =
        when {
            value.kind == CONFIG_KIND_SECTION -> ConfigControl.SECTION
            !editable(value) -> ConfigControl.READ_ONLY
            value.kind == CONFIG_KIND_BOOLEAN -> ConfigControl.BOOLEAN
            value.kind == CONFIG_KIND_INTEGER || value.kind == CONFIG_KIND_DECIMAL -> ConfigControl.NUMBER
            value.kind == CONFIG_KIND_TEXT -> ConfigControl.TEXT
            value.kind == CONFIG_KIND_LIST -> ConfigControl.LIST
            else -> ConfigControl.READ_ONLY
        }

    /** What a text box shows for [value] given the draft's [change] for it, if any. */
    fun shown(
        value: ConfigValue,
        change: ConfigChange?,
    ): String = if (value.kind == CONFIG_KIND_LIST) (change?.items ?: value.items).joinToString(", ") else change?.value ?: value.value

    /** The draft after [value] was edited to [text]: an edit back to the original drops the change. */
    fun edited(
        draft: Map<String, ConfigChange>,
        value: ConfigValue,
        text: String,
    ): Map<String, ConfigChange> {
        val key = keyOf(value)
        val next = LinkedHashMap(draft)
        if (value.kind == CONFIG_KIND_LIST) {
            val items = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (items == value.items) next.remove(key) else next[key] = ConfigChange(value.path, items = items)
        } else {
            if (text == value.value) next.remove(key) else next[key] = ConfigChange(value.path, text)
        }
        return next
    }

    /** Why [change] to [value] can't be saved, or null. */
    fun problem(
        value: ConfigValue,
        change: ConfigChange?,
    ): String? = change?.let { configChangeProblem(value.kind, it, label(value)) }

    /** The first problem among the draft's changes, in the order they were made. */
    fun firstProblem(
        draft: Map<String, ConfigChange>,
        values: List<ConfigValue>,
    ): String? = draft.keys.firstNotNullOfOrNull { key -> values.firstOrNull { keyOf(it) == key }?.let { problem(it, draft[key]) } }

    /** The labels of the changed values that can't be saved, in the order they were changed. */
    fun wrong(
        draft: Map<String, ConfigChange>,
        values: List<ConfigValue>,
    ): List<String> =
        draft.keys.mapNotNull { key ->
            values.firstOrNull { keyOf(it) == key && problem(it, draft[key]) != null }?.let(::label)
        }

    /** [rows] with a line under each value that [problem] says can't be saved. */
    fun withErrors(
        rows: List<ConfigValueRow>,
        problem: (ConfigValue) -> String?,
    ): List<ConfigValueRow> =
        rows.flatMap { row ->
            val error = problem(row.value)
            if (error == null) listOf(row) else listOf(row, row.copy(field = null, error = error))
        }

    /** The files grouped by plugin or mod, those matching [query] on path or owner. */
    fun fileRows(
        packet: ConfigFilesPacket?,
        query: String,
    ): List<ConfigFileRow> {
        val needle = query.lowercase()
        val files =
            packet?.files.orEmpty().filter { needle.isEmpty() || needle in it.path.lowercase() || needle in it.owner.lowercase() }
        return files.groupBy { it.owner }.flatMap { (owner, inGroup) ->
            listOf<ConfigFileRow>(ConfigFileRow.Owner(owner)) +
                inGroup.map { file ->
                    val name =
                        file.path.substringAfter("/$owner/", file.path).takeIf { it != file.path } ?: file.path.substringAfterLast('/')
                    ConfigFileRow.Entry(file, name + if (file.tooBig) "  (too big)" else "")
                }
        }
    }

    /**
     * The values of the open file matching [query] (key, label or comment); with a query, headings are left
     * out. Each editable value gets the next name of its text box pool.
     */
    fun formRows(
        values: List<ConfigValue>,
        query: String,
    ): List<ConfigValueRow> {
        val needle = query.lowercase()
        val matching =
            if (needle.isEmpty()) {
                values
            } else {
                values.filter { value ->
                    value.kind != CONFIG_KIND_SECTION &&
                        (
                            value.path.any { needle in it.lowercase() } ||
                                needle in label(value).lowercase() ||
                                needle in value.comment.lowercase()
                        )
                }
            }
        var texts = 0
        var lists = 0
        return matching.map { value ->
            val control = controlOf(value)
            val field =
                when (control) {
                    ConfigControl.NUMBER, ConfigControl.TEXT -> SettingsFields.config(texts++ % SettingsFields.CONFIG_POOL)
                    ConfigControl.LIST -> SettingsFields.list(lists++ % SettingsFields.LIST_POOL)
                    else -> null
                }
            ConfigValueRow(value, control, field)
        }
    }

    /** What the empty file list says. */
    fun emptyFilesText(
        error: String?,
        packet: ConfigFilesPacket?,
        query: String,
    ): String =
        when {
            error != null -> error
            packet == null -> "Looking for config files..."
            query.isNotEmpty() -> "No file matches \"$query\"."
            else -> "No config files found."
        }

    /** What the empty form says: why the open file shows no keys. */
    fun emptyFormText(
        path: String,
        content: ConfigContentView?,
        query: String,
    ): String =
        when {
            content == null || (!content.complete && content.values.isEmpty()) -> "Reading $path..."
            content.problem != null -> content.problem
            content.error != null -> content.error
            query.isNotEmpty() -> "No setting matches \"$query\"."
            else -> "This file has no settings."
        }

    /** The bar's line: the [wrong] settings by name, a hovered key's comment, the read progress, the draft or the idle note. */
    fun barLine(
        wrong: List<String>,
        hint: String?,
        content: ConfigContentView?,
        changes: Int,
        addonKind: String?,
    ): BarLine {
        val owner = if (addonKind == "mod") "the mod" else "the plugin"
        return when {
            wrong.isNotEmpty() -> BarLine(ServerSettingsModel.problemsLabel(wrong), BarTone.DANGER)
            hint != null -> BarLine(hint, BarTone.MUTED)
            content != null && !content.complete -> BarLine("Reading ${content.values.size} of ${content.total}...", BarTone.MUTED)
            changes > 0 ->
                BarLine("${ServerSettingsModel.changesLabel(changes)}. Applies after a restart or $owner's reload command.", BarTone.TEXT)
            else -> BarLine("Changes apply after a restart or $owner's reload command.", BarTone.MUTED)
        }
    }

    /** Raw key under a label, or null when it would repeat the label. */
    fun rawKey(value: ConfigValue): String? = value.path.last().takeIf { it != label(value) }

    /** A key's hint while hovered: its comment, or its dotted path. */
    fun hint(value: ConfigValue): String = value.comment.takeIf { it.isNotEmpty() } ?: value.path.joinToString(".")
}
