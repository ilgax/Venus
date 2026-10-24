package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.module.ConfigFileServices
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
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
import dev.ilgax.venus.protocol.MAX_CONFIG_VALUE_LENGTH
import dev.ilgax.venus.protocol.configChangeProblem
import dev.ilgax.venus.protocol.configKeyLabel
import dev.ilgax.venus.state.ConfigContentView
import dev.ilgax.venus.state.ConfigState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Plugins / Mods tab of [ServerSettingsPage]: the config files the server offers, grouped by plugin or
 * mod, and the open file as a form. Each key shows its label, the comment the file has above it, and a
 * control; changes collect in a draft saved from the bar at the bottom. The page owns the header, search and
 * click routing; this panel draws below it into the [buttons] it is handed.
 */
class ConfigFilesPanel(
    private val services: ConfigFileServices,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    private val toast: (ToastKind, String, String) -> Unit,
    private val hovers: HoverSet,
    private val buttons: MutableList<Pair<Bounds, () -> Unit>>,
) {
    private var fileList: VenusList? = null
    private var form: VenusList? = null
    private val thumbs = HashMap<String, SegmentThumb>()

    private var requestedFiles = false
    private var openPath: String? = null
    private var pendingSave: String? = null
    private var hoveredHint: String? = null

    /** Changed values of the open file, by [keyOf] their path. */
    private val draft = linkedMapOf<String, ConfigChange>()

    private sealed interface FileRow {
        class Owner(
            val name: String,
        ) : FileRow

        class Entry(
            val file: ConfigFile,
            val name: String,
        ) : FileRow
    }

    private var fileRows: List<FileRow> = emptyList()
    private var fileRowsFor: Pair<ConfigFilesPacket?, String>? = null
    private var formRows: List<ConfigValue> = emptyList()
    private var formRowsFor: Pair<List<ConfigValue>, String>? = null

    private val fields = List(FIELD_POOL) { pooledField(it) }
    private val fieldKeys = arrayOfNulls<String>(FIELD_POOL)
    private val fieldUsed = BooleanArray(FIELD_POOL)

    fun widgets(): List<AbstractWidget> = fields.map { it.editBox }

    fun hideFields() {
        fields.forEach { it.setVisible(false) }
    }

    /** "Plugins" or "Mods", once the server has said which it runs. */
    fun tabLabel(): String = if (ConfigState.files.packet?.addonKind == "mod") "Mods" else "Plugins"

    fun hasDraft(): Boolean = draft.isNotEmpty()

    fun onEnter() {
        if (!requestedFiles) refreshFiles()
    }

    /** Reloads the list and the open file, dropping the draft. */
    fun refresh() {
        draft.clear()
        fieldKeys.fill(null)
        refreshFiles()
        openPath?.let { services.read(it, 0) }
    }

    private fun refreshFiles() {
        requestedFiles = true
        services.requestFiles()
    }

    private fun pooledField(slot: Int): VenusTextField =
        VenusTextField(UiRuntime.font(), width = 100).also { field ->
            field.editBox.setMaxLength(MAX_CONFIG_VALUE_LENGTH)
            field.editBox.setResponder { text ->
                val key = fieldKeys[slot] ?: return@setResponder
                val value = formRows.firstOrNull { keyOf(it) == key } ?: return@setResponder
                // Rebinding a field echoes the value back; only typing changes the draft.
                if (text != shown(value)) edit(value, text)
            }
        }

    // ---- The draft ----

    private fun keyOf(value: ConfigValue): String = value.path.joinToString("\u0000")

    private fun shown(value: ConfigValue): String {
        val change = draft[keyOf(value)]
        return if (value.kind == CONFIG_KIND_LIST) (change?.items ?: value.items).joinToString(", ") else change?.value ?: value.value
    }

    private fun edit(
        value: ConfigValue,
        text: String,
    ) {
        val key = keyOf(value)
        if (value.kind == CONFIG_KIND_LIST) {
            val items = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (items == value.items) draft.remove(key) else draft[key] = ConfigChange(value.path, items = items)
        } else {
            if (text == value.value) draft.remove(key) else draft[key] = ConfigChange(value.path, text)
        }
    }

    private fun problem(value: ConfigValue): String? {
        val change = draft[keyOf(value)] ?: return null
        return configChangeProblem(value.kind, change, label(value))
    }

    private fun label(value: ConfigValue): String = configKeyLabel(value.path.last())

    /** A list edits as one comma-separated field, so items holding a comma are left to Files. */
    private fun editable(value: ConfigValue): Boolean =
        value.editable && value.kind != CONFIG_KIND_SECTION && (value.kind != CONFIG_KIND_LIST || value.items.none { ',' in it })

    // ---- Rendering ----

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        area: Bounds,
        query: String,
        mouseX: Int,
        mouseY: Int,
    ) {
        fieldUsed.fill(false)
        hoveredHint = null
        resolveSave()
        val content = ConfigState.content.takeIf { it.path == openPath && openPath != null }
        // Big files come in pages; ask for the next as soon as the last arrives.
        content?.let { if (!it.waiting && it.next != null) services.read(it.path.orEmpty(), it.next) }
        val wide = area.width >= WIDE_W
        val listW = if (wide) (area.width * 0.32f).toInt().coerceIn(MIN_LIST_W, MAX_LIST_W) else area.width
        val showList = wide || openPath == null
        if (showList) {
            renderFiles(g, font, Bounds(area.x, area.y, listW, area.height), if (openPath == null) query else "", mouseX, mouseY)
        }
        if (openPath != null) {
            val formArea =
                if (wide) {
                    Bounds(
                        area.x + listW + VenusSpacing.SM,
                        area.y,
                        area.width - listW - VenusSpacing.SM,
                        area.height,
                    )
                } else {
                    area
                }
            renderForm(g, font, formArea, content, query, !wide, mouseX, mouseY)
        } else if (wide) {
            val hint = Bounds(area.x + listW + VenusSpacing.SM, area.y, area.width - listW - VenusSpacing.SM, area.height)
            VenusDraw.card(g, hint, VenusTheme.SURFACE, VenusTheme.BORDER)
            VenusDraw.textTruncated(
                g,
                font,
                "Pick a config file to edit it here.",
                hint.x + 10,
                hint.y + 10,
                hint.width - 20,
                VenusTheme.TEXT_MUTED,
            )
        }
        for (slot in 0 until FIELD_POOL) if (!fieldUsed[slot]) fields[slot].setVisible(false)
    }

    private fun renderFiles(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        query: String,
        mouseX: Int,
        mouseY: Int,
    ) {
        val view = ConfigState.files
        val rows = fileRows(view.packet, query)
        val list =
            fileList?.takeIf { it.bounds == bounds }
                ?: VenusList(bounds, rowHeight = FILE_ROW).also { fresh ->
                    fresh.scrollOffset = fileList?.scrollOffset ?: 0
                    fileList = fresh
                }
        val empty =
            when {
                view.error != null -> view.error
                view.packet == null -> "Looking for config files..."
                query.isNotEmpty() -> "No file matches \"$query\"."
                else -> "No config files found."
            }
        list.render(g, mouseX, mouseY, rows.size, scrollbarForList(list) { rows.size }, empty) { index, rb, hovered ->
            when (val row = rows[index]) {
                is FileRow.Owner ->
                    VenusDraw.eyebrow(
                        g,
                        font,
                        row.name,
                        rb.x + 6,
                        rb.centerY - font.lineHeight / 2 + 1,
                        VenusTheme.TEXT_MUTED,
                    )
                is FileRow.Entry -> {
                    val selected = row.file.path == openPath
                    if (selected) {
                        VenusDraw.roundRect(g, rb, VenusTheme.ACTIVE)
                    } else if (hovered) {
                        VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
                    }
                    val color =
                        when {
                            row.file.tooBig -> VenusTheme.TEXT_DISABLED
                            selected -> VenusTheme.TEXT
                            else -> VenusTheme.TEXT_MUTED
                        }
                    VenusDraw.textTruncated(g, font, row.name, rb.x + 14, rb.centerY - font.lineHeight / 2 + 1, rb.width - 20, color)
                    if (list.bounds.contains(rb.centerX, rb.centerY)) buttons += rb to { open(row.file) }
                }
            }
        }
    }

    private fun fileRows(
        packet: ConfigFilesPacket?,
        query: String,
    ): List<FileRow> {
        val built = fileRowsFor
        if (built != null && built.first === packet && built.second == query) return fileRows
        fileRowsFor = packet to query
        val needle = query.lowercase()
        val files =
            packet?.files.orEmpty().filter { needle.isEmpty() || needle in it.path.lowercase() || needle in it.owner.lowercase() }
        fileRows =
            files.groupBy { it.owner }.flatMap { (owner, inGroup) ->
                listOf<FileRow>(FileRow.Owner(owner)) +
                    inGroup.map { file ->
                        val name =
                            file.path.substringAfter("/$owner/", file.path).takeIf { it != file.path } ?: file.path.substringAfterLast('/')
                        FileRow.Entry(file, name + if (file.tooBig) "  (too big)" else "")
                    }
            }
        return fileRows
    }

    private fun open(file: ConfigFile) {
        if (file.path == openPath) return
        if (file.tooBig) {
            toast(ToastKind.WARN, "Too big for a form", "Open ${file.path} in Files to edit it.")
            return
        }
        val go = {
            draft.clear()
            fieldKeys.fill(null)
            form?.let { it.scroll(-it.scrollOffset, 0) }
            openPath = file.path
            services.read(file.path, 0)
            Unit
        }
        if (draft.isEmpty()) {
            go()
        } else {
            confirm("Open another file?", "${changesLabel()} in $openPath not saved yet.", go, ModalKind.WARN)
        }
    }

    private fun renderForm(
        g: GuiGraphicsExtractor,
        font: Font,
        area: Bounds,
        content: ConfigContentView?,
        query: String,
        withBack: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        val path = openPath ?: return
        var x = area.x
        if (withBack) {
            val back = Bounds(x, area.y, font.width("< Files") + 16, CONTROL_H)
            button(g, font, back, "< Files", "back", mouseX, mouseY, VenusControls.Style.GHOST) {
                val go = {
                    draft.clear()
                    openPath = null
                }
                if (draft.isEmpty()) go() else confirm("Close this file?", "${changesLabel()} not saved yet.", go, ModalKind.WARN)
            }
            x = back.right + VenusSpacing.SM
        }
        VenusDraw.textTruncated(g, font, path, x, area.y + 5, area.right - x, VenusTheme.TEXT)
        val barTop = area.bottom - BAR_HEIGHT
        val top = area.y + CONTROL_H + VenusSpacing.SM
        val listBounds = Bounds(area.x, top, area.width, (barTop - VenusSpacing.SM - top).coerceAtLeast(FORM_ROW))
        val values = content?.values.orEmpty()
        val rows = formRows(values, query)
        val list =
            form?.takeIf { it.bounds == listBounds }
                ?: VenusList(listBounds, rowHeight = FORM_ROW).also { fresh ->
                    fresh.scrollOffset = form?.scrollOffset ?: 0
                    form = fresh
                    fieldKeys.fill(null)
                }
        val empty =
            when {
                content == null || (!content.complete && values.isEmpty()) -> "Reading $path..."
                content.problem != null -> content.problem
                content.error != null -> content.error
                query.isNotEmpty() -> "No setting matches \"$query\"."
                else -> "This file has no settings."
            }
        list.render(g, mouseX, mouseY, rows.size, scrollbarForList(list) { rows.size }, empty) { index, rb, hovered ->
            renderValue(g, font, rb, rows[index], index - list.scrollOffset, hovered, mouseX, mouseY)
        }
        renderBar(g, font, Bounds(area.x, barTop, area.width, BAR_HEIGHT), content, mouseX, mouseY)
    }

    private fun formRows(
        values: List<ConfigValue>,
        query: String,
    ): List<ConfigValue> {
        val built = formRowsFor
        if (built != null && built.first === values && built.second == query) return formRows
        formRowsFor = values to query
        val needle = query.lowercase()
        formRows =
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
        fieldKeys.fill(null)
        return formRows
    }

    private fun renderValue(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        value: ConfigValue,
        slot: Int,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        val key = keyOf(value)
        val section = value.kind == CONFIG_KIND_SECTION
        if (hovered && !section) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        if (hovered) hoveredHint = value.comment.takeIf { it.isNotEmpty() } ?: value.path.joinToString(".")
        val problem = problem(value)
        if (key in
            draft
        ) {
            VenusDraw.roundRect(
                g,
                Bounds(rb.x + 5, rb.y + 8, 4, 4),
                if (problem !=
                    null
                ) {
                    VenusTheme.DANGER
                } else {
                    VenusTheme.ACCENT
                },
                2,
            )
        }
        val indent = ((value.path.size - 1) * INDENT).coerceAtMost(MAX_INDENT)
        val textX = rb.x + 14 + indent
        val controlW = if (section) 0 else (rb.width * 0.42f).toInt().coerceIn(MIN_CONTROL_W, MAX_CONTROL_W)
        val control = Bounds(rb.right - 6 - controlW, rb.centerY - CONTROL_H / 2, controlW, CONTROL_H)
        val room = (if (section) rb.right - 6 else control.x - 8) - textX
        val labelY = rb.y + 5
        val label = label(value)
        val labelColor =
            when {
                problem != null -> VenusTheme.DANGER
                section -> VenusTheme.ACCENT
                else -> VenusTheme.TEXT
            }
        VenusDraw.textTruncated(g, font, label, textX, labelY, room, labelColor)
        val raw = value.path.last()
        val rawX = textX + font.width(label) + 6
        if (raw != label && rawX + font.width(raw) <= textX + room) VenusDraw.text(g, font, raw, rawX, labelY, VenusTheme.TEXT_DISABLED)
        if (value.comment.isNotEmpty()) {
            VenusDraw.textTruncated(g, font, value.comment, textX, labelY + font.lineHeight + 3, room, VenusTheme.TEXT_MUTED)
        }
        if (section) return
        // Fields are widgets drawn over the page, so only rows fully inside the list get controls.
        val list = form ?: return
        if (rb.y < list.bounds.y || rb.bottom > list.bounds.bottom) return
        val textY = control.centerY - font.lineHeight / 2 + 1
        if (!editable(value)) {
            VenusDraw.textRight(g, font, "edit in Files", control.right, textY, VenusTheme.TEXT_MUTED)
            return
        }
        when (value.kind) {
            CONFIG_KIND_BOOLEAN -> {
                val labels = BOOLEAN_LABELS
                val width = VenusControls.segmentedWidth(font, labels)
                val bounds = Bounds(control.right - width, control.y, width, control.height)
                val on = shown(value).equals("true", ignoreCase = true)
                val thumb = thumbs.getOrPut(key) { SegmentThumb() }
                VenusControls.segmented(g, font, bounds, labels, if (on) 1 else 0, thumb, hovers, mouseX, mouseY).forEachIndexed { i, b ->
                    buttons += b to { edit(value, if (i == 1) "true" else "false") }
                }
            }
            CONFIG_KIND_INTEGER, CONFIG_KIND_DECIMAL -> {
                val width = NUMBER_W.coerceAtMost(control.width)
                bindField(slot, key, Bounds(control.right - width, control.y, width, control.height), value, g, mouseX, mouseY)
            }
            CONFIG_KIND_TEXT, CONFIG_KIND_LIST -> bindField(slot, key, control, value, g, mouseX, mouseY)
            else -> VenusDraw.textRight(g, font, "edit in Files", control.right, textY, VenusTheme.TEXT_MUTED)
        }
    }

    private fun bindField(
        slot: Int,
        key: String,
        bounds: Bounds,
        value: ConfigValue,
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (slot !in 0 until FIELD_POOL) return
        val field = fields[slot]
        if (fieldKeys[slot] != key) {
            fieldKeys[slot] = key
            field.setFocused(false)
            field.setValue(shown(value))
        }
        field.placeholder = if (value.kind == CONFIG_KIND_LIST) "item, item" else ""
        if (field.bounds != bounds) field.layout(bounds)
        field.setVisible(true)
        field.renderBackground(g, mouseX, mouseY)
        fieldUsed[slot] = true
    }

    private fun renderBar(
        g: GuiGraphicsExtractor,
        font: Font,
        bar: Bounds,
        content: ConfigContentView?,
        mouseX: Int,
        mouseY: Int,
    ) {
        val dirty = draft.isNotEmpty()
        VenusDraw.card(
            g,
            bar,
            if (dirty) VenusTheme.RAISED else VenusTheme.SURFACE,
            if (dirty) VenusTheme.BORDER_BRIGHT else VenusTheme.BORDER,
        )
        val firstProblem = formRowsProblem()
        var textRight = bar.right - 8
        if (dirty) {
            val saveW = font.width("Save") + 24
            val save = Bounds(bar.right - 8 - saveW, bar.centerY - CONTROL_H / 2, saveW, CONTROL_H)
            val discardW = font.width("Discard") + 20
            val discard = Bounds(save.x - 4 - discardW, save.y, discardW, CONTROL_H)
            val saving = pendingSave != null
            val ready = !saving && firstProblem == null && content?.complete == true && content.problem == null
            button(
                g,
                font,
                save,
                if (saving) "..." else "Save",
                "config-save",
                mouseX,
                mouseY,
                VenusControls.Style.PRIMARY,
                ready,
            ) { save(content) }
            button(g, font, discard, "Discard", "config-discard", mouseX, mouseY, VenusControls.Style.GHOST, !saving) {
                draft.clear()
                fieldKeys.fill(null)
            }
            textRight = discard.x - 8
        }
        var x = bar.x + 10
        if (dirty) {
            VenusDraw.roundRect(g, Bounds(x, bar.centerY - 3, 6, 6), if (firstProblem != null) VenusTheme.DANGER else VenusTheme.ACCENT, 3)
            x += 12
        }
        val owner = if (ConfigState.files.packet?.addonKind == "mod") "the mod" else "the plugin"
        val (text, color) =
            when {
                firstProblem != null -> firstProblem to VenusTheme.DANGER
                hoveredHint != null -> hoveredHint.orEmpty() to VenusTheme.TEXT_MUTED
                content != null && !content.complete -> "Reading ${content.values.size} of ${content.total}..." to VenusTheme.TEXT_MUTED
                dirty -> "${changesLabel()}. Applies after a restart or $owner's reload command." to VenusTheme.TEXT
                else -> "Changes apply after a restart or $owner's reload command." to VenusTheme.TEXT_MUTED
            }
        VenusDraw.textTruncated(g, font, text, x, bar.centerY - font.lineHeight / 2 + 1, textRight - x, color)
    }

    private fun formRowsProblem(): String? {
        if (draft.isEmpty()) return null
        val values = ConfigState.content.values
        return draft.keys.firstNotNullOfOrNull { key -> values.firstOrNull { keyOf(it) == key }?.let(::problem) }
    }

    private fun changesLabel(): String = if (draft.size == 1) "1 unsaved change" else "${draft.size} unsaved changes"

    // ---- Requests ----

    private fun save(content: ConfigContentView?) {
        val path = openPath ?: return
        if (content == null || pendingSave != null || draft.isEmpty()) return
        pendingSave = services.save(path, content.modifiedAt, draft.values.toList())
    }

    private fun resolveSave() {
        val requestId = pendingSave ?: return
        val result = ConfigState.result?.takeIf { it.requestId == requestId } ?: return
        pendingSave = null
        if (result.success) {
            draft.clear()
            fieldKeys.fill(null)
            toast(ToastKind.SUCCESS, "Config saved", result.message)
            openPath?.let { services.read(it, 0) }
        } else {
            toast(ToastKind.DANGER, "Couldn't save", result.message)
        }
    }

    // ---- Helpers and input ----

    private fun button(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style = VenusControls.Style.SECONDARY,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) {
        VenusControls.button(g, font, bounds, label, hovers.value(key, bounds.contains(mouseX, mouseY)), style, enabled)
        if (enabled) buttons += bounds to onClick
    }

    fun mouseScrolled(
        mouseX: Int,
        mouseY: Int,
        scrollY: Double,
    ): Boolean {
        form?.takeIf { openPath != null && it.bounds.contains(mouseX, mouseY) }?.let {
            it.scroll(-scrollY.toInt(), formRows.size)
            return true
        }
        fileList?.takeIf { it.bounds.contains(mouseX, mouseY) }?.let {
            it.scroll(-scrollY.toInt(), fileRows.size)
            return true
        }
        return false
    }

    internal companion object {
        const val FILE_ROW = 18
        const val FORM_ROW = 30
        const val CONTROL_H = 18
        const val BAR_HEIGHT = 30
        const val WIDE_W = 440
        const val MIN_LIST_W = 140
        const val MAX_LIST_W = 220
        const val MIN_CONTROL_W = 100
        const val MAX_CONTROL_W = 240
        const val NUMBER_W = 80
        const val INDENT = 10
        const val MAX_INDENT = 60
        const val FIELD_POOL = 24
        val BOOLEAN_LABELS = listOf("Off", "On")
    }
}
