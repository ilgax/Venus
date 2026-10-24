package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Plugins / Mods tab of Server Settings: plugin and mod config files as forms. The server finds the
 * files, reads one into values (with the comment written above each key), and writes changed values back
 * in place, keeping comments and layout. Changes apply on restart or the plugin's own reload command.
 */

/** A config file the panel can open. */
@Serializable
data class ConfigFile(
    /** Relative to the server folder, with / between folders. */
    val path: String,
    /** The plugin or mod it belongs to, e.g. EssentialsX; "Server" for Paper's own files. */
    val owner: String,
    /** See [CONFIG_FORMATS]. */
    val format: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    /** Too big for a form; open it in Files. */
    @SerialName("too_big") val tooBig: Boolean = false,
)

@Serializable
data class ConfigFilesGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

@Serializable
data class ConfigFilesPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val files: List<ConfigFile>,
    /** More files were found than fit; the list is cut short. */
    val truncated: Boolean = false,
    /** plugin or mod, so the tab can say Plugins or Mods. */
    @SerialName("addon_kind") val addonKind: String = "plugin",
)

/** One key of a config file, or a section heading. */
@Serializable
data class ConfigValue(
    /** The keys from the top of the file down to this one. */
    val path: List<String>,
    /** See [CONFIG_KINDS]. */
    val kind: String,
    /** A scalar's value as text; blank for sections and lists. */
    val value: String = "",
    /** A list's items. */
    val items: List<String> = emptyList(),
    /** The comment written above the key (or after it on the same line), without the comment marks. */
    val comment: String = "",
    /** False when the form can't change it safely: it must be edited in Files. */
    val editable: Boolean = true,
)

/** Reads [path]; a big file comes in pages, from [offset] values in. */
@Serializable
data class ConfigReadPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val path: String,
    val offset: Int = 0,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(path.length <= MAX_CONFIG_PATH_LENGTH) { "path is too long" }
        require(offset >= 0) { "offset is invalid" }
    }
}

@Serializable
data class ConfigContentPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val path: String,
    /** The file's last-modified time; a save made against another one is refused. */
    @SerialName("modified_at") val modifiedAt: Long = 0,
    /** The values from [offset] on. */
    val values: List<ConfigValue> = emptyList(),
    val offset: Int = 0,
    /** All the values in the file. */
    val total: Int = 0,
    /** The offset to ask for next, or null when this page is the last. */
    val next: Int? = null,
    /** Why the file couldn't be read. */
    val problem: String? = null,
)

/** A new value for one key: [value] for a scalar, [items] for a list. */
@Serializable
data class ConfigChange(
    val path: List<String>,
    val value: String = "",
    val items: List<String>? = null,
)

@Serializable
data class ConfigSavePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val path: String,
    @SerialName("modified_at") val modifiedAt: Long,
    val changes: List<ConfigChange>,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(path.length <= MAX_CONFIG_PATH_LENGTH) { "path is too long" }
        require(changes.size <= MAX_CONFIG_CHANGES) { "too many changes" }
    }
}

@Serializable
data class ConfigResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val path: String,
    val success: Boolean,
    val message: String,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

const val CONFIG_FORMAT_YAML = "yaml"
const val CONFIG_FORMAT_JSON = "json"
const val CONFIG_FORMAT_PROPERTIES = "properties"
const val CONFIG_FORMAT_TOML = "toml"
val CONFIG_FORMATS: List<String> = listOf(CONFIG_FORMAT_YAML, CONFIG_FORMAT_JSON, CONFIG_FORMAT_PROPERTIES, CONFIG_FORMAT_TOML)

const val CONFIG_KIND_SECTION = "section"
const val CONFIG_KIND_BOOLEAN = "boolean"
const val CONFIG_KIND_INTEGER = "integer"
const val CONFIG_KIND_DECIMAL = "decimal"
const val CONFIG_KIND_TEXT = "text"
const val CONFIG_KIND_LIST = "list"

/** Something the form only shows, e.g. a list of sections. */
const val CONFIG_KIND_OTHER = "other"
val CONFIG_KINDS: List<String> =
    listOf(
        CONFIG_KIND_SECTION,
        CONFIG_KIND_BOOLEAN,
        CONFIG_KIND_INTEGER,
        CONFIG_KIND_DECIMAL,
        CONFIG_KIND_TEXT,
        CONFIG_KIND_LIST,
        CONFIG_KIND_OTHER,
    )

const val MAX_CONFIG_PATH_LENGTH: Int = 512
const val MAX_CONFIG_CHANGES: Int = 256
const val MAX_CONFIG_VALUE_LENGTH: Int = 2048
const val MAX_CONFIG_COMMENT_LENGTH: Int = 600
const val MAX_CONFIG_FILE_BYTES: Long = 512L * 1024

/**
 * Why [change] can't be saved over a key of [kind], worded for the panel, or null when it can. [label]
 * names the key.
 */
fun configChangeProblem(
    kind: String,
    change: ConfigChange,
    label: String,
): String? {
    val items = change.items
    if (kind == CONFIG_KIND_LIST) {
        if (items == null) return "$label is a list."
        if (items.size > MAX_CONFIG_CHANGES) return "$label has too many items."
        if (items.any {
                it.length > MAX_CONFIG_VALUE_LENGTH || '\n' in it || '\r' in it
            }
        ) {
            return "An item of $label is too long or has a line break."
        }
        return null
    }
    if (items != null) return "$label isn't a list."
    val value = change.value
    if (value.length > MAX_CONFIG_VALUE_LENGTH) return "$label is longer than $MAX_CONFIG_VALUE_LENGTH characters."
    if ('\n' in value || '\r' in value) return "$label can't hold a line break here. Edit it in Files."
    return when (kind) {
        CONFIG_KIND_BOOLEAN -> if (value != "true" && value != "false") "$label must be true or false." else null
        CONFIG_KIND_INTEGER -> if (value.trim().toLongOrNull() == null) "$label must be a whole number." else null
        CONFIG_KIND_DECIMAL -> if (value.trim().toDoubleOrNull()?.isFinite() != true) "$label must be a number." else null
        CONFIG_KIND_TEXT -> null
        else -> "$label can't be changed here. Edit it in Files."
    }
}

/** A key as a label: max-entity-cramming, max_entity_cramming and maxEntityCramming all read "Max entity cramming". */
fun configKeyLabel(key: String): String {
    val words =
        key
            .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
            .split('-', '_', '.', ' ')
            .filter { it.isNotEmpty() }
    if (words.isEmpty()) return key
    return words
        .mapIndexed { i, word ->
            val lower = if (word.length > 1 && word.all { it.isUpperCase() || it.isDigit() }) word else word.lowercase()
            if (i == 0) lower.replaceFirstChar(Char::uppercase) else lower
        }.joinToString(" ")
}
