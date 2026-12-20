package dev.ilgax.venus.client.ui.page.settings

import dev.ilgax.venus.protocol.ServerProperties
import dev.ilgax.venus.protocol.ServerProperty
import dev.ilgax.venus.protocol.ServerPropertyKind
import dev.ilgax.venus.protocol.ServerPropertySpec
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsTab

/** How a row of the Server Settings form is edited. */
enum class SettingsControl {
    /** Too long to send; it can only be changed in Files. */
    READ_ONLY,
    BOOLEAN,

    /** A few named values: segments, or a dropdown when there are many or they do not fit. */
    CHOICE,

    /** A slider with minus and plus buttons. */
    RANGE,

    /** A number in a text box, with its unit after it. */
    NUMBER,
    TEXT,
}

/** What the colour of a status line says. */
enum class BarTone { TEXT, MUTED, DANGER }

/** The line the bottom bar shows: a message and how loudly. */
data class BarLine(
    val text: String,
    val tone: BarTone,
)

/**
 * One row of the server.properties list: a key, the MOTD preview under it, or the [error] line under a key
 * whose value can't be saved. [field] names the native text box that edits the row (see [SettingsFields]);
 * null for rows without one.
 */
data class SettingsRow(
    val property: ServerProperty,
    val spec: ServerPropertySpec?,
    val kind: ServerPropertyKind,
    val preview: Boolean = false,
    val field: String? = null,
    val error: String? = null,
) {
    val key: String get() = property.key

    val label: String get() = spec?.label ?: property.key

    val control: SettingsControl get() = ServerSettingsModel.controlOf(this)
}

/** A warning shown before saving keys that decide how players reach the server. */
data class SaveWarning(
    val message: String,
    /** Online mode is being turned off: the strongest wording. */
    val danger: Boolean,
)

/**
 * The names of the native text boxes the settings page declares. A list shows many rows but only the ones in
 * view need a box, so the page declares a fixed pool of boxes and gives each row one by its position: the
 * boxes of rows that are composed at the same time never share a name. Secrets have their own pools because
 * their placeholder says whether a value is set, config files because their values may be longer, and lists in
 * config files because their placeholder says how to type one.
 */
object SettingsFields {
    const val SEARCH = "search"
    const val VALUE_POOL = 48
    const val CONFIG_POOL = 48
    const val SECRET_POOL = 4
    const val LIST_POOL = 24
    const val SECRET_HIDDEN_PLACEHOLDER = "Hidden. Type to replace it."
    const val SECRET_UNSET_PLACEHOLDER = "Not set"
    const val LIST_PLACEHOLDER = "item, item"

    fun value(slot: Int): String = "value$slot"

    fun hidden(slot: Int): String = "hidden$slot"

    fun unset(slot: Int): String = "unset$slot"

    /** A text or number box of the Plugins / Mods form; its values may be longer than server.properties ones. */
    fun config(slot: Int): String = "config$slot"

    fun list(slot: Int): String = "list$slot"
}

/**
 * The Server Settings page's decisions that need no screen: which keys a tab lists, how a key is edited, how
 * values read in a text box, the wording of the bar and of the save warning. Both the classic and the Compose
 * page use it, so they stay in step.
 */
object ServerSettingsModel {
    /** How long the page waits for the server's answer before it suggests Refresh. */
    const val LOAD_TIMEOUT_MS = 6_000L

    /** "survival" becomes "Survival". */
    fun choiceLabel(choice: String): String = choice.replaceFirstChar(Char::uppercase)

    /** Colour codes can't be typed in Minecraft, so fields show § as & and the MOTD's line break as \n. */
    fun toField(
        key: String,
        value: String,
    ): String {
        val coded = value.replace('§', '&')
        return if (key == "motd") coded.replace("\n", "\\n") else coded
    }

    /** The reverse of [toField]: &x before a colour or format code becomes §x. */
    fun fromField(
        key: String,
        text: String,
    ): String {
        val coded = text.replace(CODE) { "§" + it.groupValues[1] }
        return if (key == "motd") coded.replace("\\n", "\n") else coded
    }

    private val CODE = Regex("&([0-9a-fk-orA-FK-OR])")

    /** "1 unsaved change" or "3 unsaved changes". */
    fun changesLabel(count: Int): String = if (count == 1) "1 unsaved change" else "$count unsaved changes"

    /** How a key without a spec is edited: guessed from its value; a secret is always text. */
    fun kindOf(property: ServerProperty): ServerPropertyKind =
        ServerProperties.spec(property.key)?.kind
            ?: if (property.secret) ServerPropertyKind.TEXT else ServerProperties.guessKind(property.value)

    fun controlOf(row: SettingsRow): SettingsControl =
        when {
            row.property.readOnly -> SettingsControl.READ_ONLY
            row.kind == ServerPropertyKind.BOOLEAN -> SettingsControl.BOOLEAN
            row.kind == ServerPropertyKind.CHOICE && row.spec != null -> SettingsControl.CHOICE
            row.kind == ServerPropertyKind.RANGE && row.spec != null -> SettingsControl.RANGE
            row.kind == ServerPropertyKind.INTEGER -> SettingsControl.NUMBER
            else -> SettingsControl.TEXT
        }

    /**
     * The rows of [tab] for [query] (matched against key and label, case-insensitively). A tab lists its known
     * keys in the spec's order; All keys lists the whole file. The MOTD gets a preview row under it.
     */
    fun rows(
        packet: ServerSettingsPacket,
        tab: ServerSettingsTab,
        query: String,
    ): List<SettingsRow> {
        val byKey = packet.properties.associateBy { it.key }
        val picked =
            if (tab == ServerSettingsTab.ALL) {
                packet.properties.map { SettingsRow(it, ServerProperties.spec(it.key), kindOf(it)) }
            } else {
                ServerProperties.SPECS
                    .filter { it.tab == tab }
                    .mapNotNull { spec -> byKey[spec.key]?.let { SettingsRow(it, spec, spec.kind) } }
            }
        val needle = query.lowercase()
        val matching =
            if (needle.isEmpty()) {
                picked
            } else {
                picked.filter {
                    needle in it.key.lowercase() ||
                        needle in
                        it.spec
                            ?.label
                            .orEmpty()
                            .lowercase()
                }
            }
        val expanded =
            matching.flatMap { row ->
                if (row.key == "motd" && !row.property.readOnly) listOf(row, row.copy(preview = true)) else listOf(row)
            }
        return assignFields(expanded)
    }

    /** [rows] with a line under each key that [problem] says can't be saved. */
    fun withErrors(
        rows: List<SettingsRow>,
        problem: (String) -> String?,
    ): List<SettingsRow> =
        rows.flatMap { row ->
            val error = if (row.preview) null else problem(row.key)
            if (error == null) listOf(row) else listOf(row, row.copy(field = null, error = error))
        }

    /** Gives each row with a text box the next name of its pool, so neighbours never share one. */
    private fun assignFields(rows: List<SettingsRow>): List<SettingsRow> {
        var values = 0
        var hidden = 0
        var unset = 0
        return rows.map { row ->
            if (row.preview) return@map row
            val field =
                when {
                    row.control == SettingsControl.TEXT && row.property.secret ->
                        if (row.property.hasValue) {
                            SettingsFields.hidden(hidden++ % SettingsFields.SECRET_POOL)
                        } else {
                            SettingsFields.unset(unset++ % SettingsFields.SECRET_POOL)
                        }
                    row.control == SettingsControl.NUMBER || row.control == SettingsControl.TEXT ->
                        SettingsFields.value(values++ % SettingsFields.VALUE_POOL)
                    else -> null
                }
            if (field == null) row else row.copy(field = field)
        }
    }

    /** The tab labels: the server.properties tabs, then Plugins or Mods when [configsLabel] is given. */
    fun tabLabels(configsLabel: String?): List<String> = ServerSettingsTab.entries.map { it.label } + listOfNotNull(configsLabel)

    /** What the empty list says. */
    fun emptyText(query: String): String =
        if (query.isEmpty()) "Nothing on this tab in this server's server.properties." else "No setting matches \"$query\"."

    /** The text under a row's hover: the spec's hint, or the key itself. */
    fun hint(row: SettingsRow): String = row.spec?.hint?.takeIf { it.isNotEmpty() } ?: row.key

    // ---- Range keys ----

    /** The value of a range key as the slider shows it: inside its limits, the minimum when it is not a number. */
    fun rangeValue(
        value: String,
        spec: ServerPropertySpec,
    ): Long = value.toLongOrNull()?.coerceIn(spec.min, spec.max) ?: spec.min

    /** "12 chunks". */
    fun rangeCaption(
        current: Long,
        spec: ServerPropertySpec,
    ): String = "$current ${spec.unit}".trim()

    /** The widest caption the slider shows, which the caption's room is sized to. */
    fun rangeCaptionMax(spec: ServerPropertySpec): String = rangeCaption(spec.max, spec)

    /** Where [current] sits between the limits, from 0 to 1. */
    fun rangeFraction(
        current: Long,
        spec: ServerPropertySpec,
    ): Float = (current - spec.min).toFloat() / (spec.max - spec.min).coerceAtLeast(1)

    /** The value a click [fraction] of the way along the track picks. */
    fun rangeAt(
        spec: ServerPropertySpec,
        fraction: Float,
    ): Long = spec.min + Math.round(fraction.coerceIn(0f, 1f) * (spec.max - spec.min).coerceAtLeast(1))

    /** [current] moved one step in [direction] (-1 or 1), kept inside the key's limits. */
    fun step(
        current: Long,
        direction: Int,
        spec: ServerPropertySpec,
    ): Long {
        if (direction > 0 && current >= spec.max) return spec.max
        if (direction < 0 && current <= spec.min) return spec.min
        return (current + direction).coerceIn(spec.min, spec.max)
    }

    // ---- Saving ----

    /** The warning to confirm before saving [changes] (key to new value), or null when none is risky. */
    fun saveWarning(changes: Map<String, String>): SaveWarning? {
        val risky = changes.keys.mapNotNull { ServerProperties.spec(it)?.takeIf(ServerPropertySpec::risky) }
        if (risky.isEmpty()) return null
        if (changes["online-mode"] == "false") {
            return SaveWarning(
                "Online mode off lets anyone join with any name, even yours, unless the server is behind a proxy that checks accounts.",
                danger = true,
            )
        }
        return SaveWarning(
            "${risky.joinToString(
                ", ",
            ) { it.label }} decide how players reach the server. A wrong value can lock everyone out after the restart.",
            danger = false,
        )
    }

    /** "1 setting needs fixing: View distance"; each one says what is wrong under its field. */
    fun problemsLabel(labels: List<String>): String =
        (if (labels.size == 1) "1 setting needs fixing" else "${labels.size} settings need fixing") + ": ${labels.joinToString(", ")}"

    /** The bar's line: the [wrong] settings by name, else what a hovered row says, else the draft or the saved state. */
    fun barLine(
        wrong: List<String>,
        hint: String?,
        changed: List<String>,
    ): BarLine =
        when {
            wrong.isNotEmpty() -> BarLine(problemsLabel(wrong), BarTone.DANGER)
            hint != null -> BarLine(hint, BarTone.MUTED)
            changed.isNotEmpty() ->
                BarLine("${changesLabel(changed.size)}: ${changed.joinToString(", ")}. Applied on the next restart.", BarTone.TEXT)
            else -> BarLine("Saved to server.properties. Most settings apply on the next restart.", BarTone.MUTED)
        }
}
