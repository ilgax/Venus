package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.module.ConfigFileServices
import dev.ilgax.venus.client.ui.module.ServerSettingsServices
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusSearchField
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.MAX_SERVER_PROPERTY_VALUE_LENGTH
import dev.ilgax.venus.protocol.ServerProperties
import dev.ilgax.venus.protocol.ServerProperty
import dev.ilgax.venus.protocol.ServerPropertyKind
import dev.ilgax.venus.protocol.ServerPropertySpec
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsTab
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.protocol.serverPropertyProblem
import dev.ilgax.venus.state.ServerSettingsState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Server Settings page: server.properties as a form, by tab, with a search. Changes collect in a draft
 * (a gold dot marks each changed key) and are saved together from the bar at the bottom. The server writes
 * them in place and applies most on the next restart; this page only sends requests and shows
 * [ServerSettingsState].
 */
class ServerSettingsPage(
    private val services: ServerSettingsServices,
    configServices: ConfigFileServices = ConfigFileServices(),
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    private val toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
) : VenusPageContract {
    private var contentBounds = Bounds(0, 0, 0, 0)
    private val hovers = HoverSet()

    /** Clickable areas drawn this frame. */
    private val buttons = mutableListOf<Pair<Bounds, () -> Unit>>()

    /** The Plugins / Mods tab, after the server.properties ones. */
    private val configs = ConfigFilesPanel(configServices, confirm, toast, hovers, buttons)
    private var configsOpen = false
    private val tabThumb = SegmentThumb()
    private val thumbs = HashMap<String, SegmentThumb>()
    private var list: VenusList? = null

    private var tab = ServerSettingsTab.GENERAL
    private var query = ""
    private val search = VenusSearchField(UiRuntime.font(), width = 140, placeholder = "Search settings") { query = it.trim() }

    /** Changed values by key; the rest are as the server sent them. */
    private val draft = linkedMapOf<String, String>()

    /** The answer the draft was made against; a newer one with a different file drops the draft. */
    private var base: ServerSettingsPacket? = null
    private var clearDraftOnReload = false

    /** One row of the list: a key, or the MOTD preview under it. */
    private class Row(
        val property: ServerProperty,
        val spec: ServerPropertySpec?,
        val kind: ServerPropertyKind,
        val preview: Boolean = false,
    )

    private var rows: List<Row> = emptyList()
    private var rowsFor: Triple<ServerSettingsPacket?, ServerSettingsTab, String>? = null

    /** Text fields reused by the visible rows; [fieldKeys] says which key each one shows. */
    private val fields = List(FIELD_POOL) { pooledField(it) }
    private val fieldKeys = arrayOfNulls<String>(FIELD_POOL)
    private val fieldUsed = BooleanArray(FIELD_POOL)

    private var requested = false
    private var requestedAt = 0L
    private var pendingRequestId: String? = null
    private var hoveredHint: String? = null

    /** Where the last click landed, for controls that read the position. */
    private var clickX = 0

    fun widgets(): List<AbstractWidget> = listOf(search.editBox()) + fields.map { it.editBox } + configs.widgets()

    private fun pooledField(slot: Int): VenusTextField =
        VenusTextField(UiRuntime.font(), width = 100).also { field ->
            field.editBox.setMaxLength(MAX_SERVER_PROPERTY_VALUE_LENGTH)
            field.editBox.setResponder { text ->
                val key = fieldKeys[slot] ?: return@setResponder
                // Rebinding a field echoes the value back; only typing changes the draft.
                if (text != shown(key)) edit(key, fromField(key, text))
            }
        }

    private fun inner(): Bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
    }

    override fun onEnter() {
        hideFields()
        requested = false
        requestIfNeeded()
    }

    override fun onLeave() {
        hideFields()
    }

    private fun hideFields() {
        widgets().forEach { it.visible = false }
    }

    private fun supported(): Boolean = SessionState.serverProtocol.supports(VenusProtocol.SERVER_SETTINGS)

    private fun requestIfNeeded() {
        if (!SessionState.sessionActive || !supported()) {
            requested = false
            return
        }
        if (!requested) request()
    }

    private fun request() {
        requested = true
        requestedAt = System.currentTimeMillis()
        services.request()
    }

    // ---- The draft ----

    private fun original(key: String): String? = base?.properties?.firstOrNull { it.key == key }?.value

    private fun value(key: String): String = draft[key] ?: original(key).orEmpty()

    private fun edit(
        key: String,
        value: String,
    ) {
        val property = base?.properties?.firstOrNull { it.key == key } ?: return
        // A secret's original is blank; leaving the field blank keeps it.
        if (value == property.value) draft.remove(key) else draft[key] = value
    }

    private fun problem(key: String): String? {
        val changed = draft[key] ?: return null
        return serverPropertyProblem(key, changed, original(key))
    }

    /** What a text field shows for [key]: colour codes as &, the MOTD's line break as \n. */
    private fun shown(key: String): String = toField(key, value(key))

    /** Takes a newer answer; the draft survives a refresh of the same file. */
    private fun syncBase(packet: ServerSettingsPacket) {
        val old = base
        if (old === packet) return
        if (clearDraftOnReload) draft.clear()
        clearDraftOnReload = false
        base = packet
        fieldKeys.fill(null)
    }

    // ---- Rendering ----

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        buttons.clear()
        fieldUsed.fill(false)
        hoveredHint = null
        val inner = inner()
        if (!SessionState.sessionActive) {
            requested = false
            hideFields()
            emptyCard(g, font, inner, "access", "Authenticate to change server settings", "Your session is not active yet")
            return
        }
        if (!supported()) {
            hideFields()
            emptyCard(
                g,
                font,
                inner,
                "server",
                "This server's Venus doesn't have Server Settings",
                "Update Venus on the server to edit server.properties here",
            )
            return
        }
        requestIfNeeded()
        resolveResult()
        val view = ServerSettingsState.status
        view.packet?.let(::syncBase)
        val packet = base
        var y = inner.y

        // Tabs, then search and Refresh on the right; search drops below when they don't fit.
        val withConfigs = SessionState.serverProtocol.supports(VenusProtocol.CONFIG_FILES)
        if (!withConfigs) configsOpen = false
        val labels = ServerSettingsTab.entries.map { it.label } + listOfNotNull(configs.tabLabel().takeIf { withConfigs })
        val tabs = Bounds(inner.x, y, VenusControls.segmentedWidth(font, labels), HEADER_HEIGHT)
        val picked = if (configsOpen) ServerSettingsTab.entries.size else tab.ordinal
        VenusControls.segmented(g, font, tabs, labels, picked, tabThumb, hovers, mouseX, mouseY).forEachIndexed { i, b ->
            buttons += b to {
                configsOpen = i == ServerSettingsTab.entries.size
                if (configsOpen) {
                    configs.onEnter()
                } else {
                    tab = ServerSettingsTab.entries[i]
                    list?.scroll(-Int.MAX_VALUE / 2, 0)
                }
            }
        }
        val refresh = Bounds(inner.right - REFRESH_W, y, REFRESH_W, HEADER_HEIGHT)
        button(g, font, refresh, "Refresh", "refresh", mouseX, mouseY, VenusControls.Style.GHOST, pendingRequestId == null) {
            if (configsOpen) {
                if (!configs.hasDraft()) {
                    configs.refresh()
                } else {
                    confirm(
                        "Refresh and drop your changes?",
                        "Your changes to this file aren't saved yet.",
                        configs::refresh,
                        ModalKind.WARN,
                    )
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
        var searchBounds =
            Bounds(tabs.right + VenusSpacing.SM, y, refresh.x - VenusSpacing.SM - tabs.right - VenusSpacing.SM, HEADER_HEIGHT)
        if (searchBounds.width < MIN_SEARCH_W) {
            y += HEADER_HEIGHT + VenusSpacing.SM
            searchBounds = Bounds(inner.x, y, inner.width, HEADER_HEIGHT)
        }
        if (search.bounds != searchBounds) search.layout(searchBounds)
        search.setVisible(true)
        search.render(g, mouseX, mouseY)
        y += HEADER_HEIGHT + VenusSpacing.SM

        if (configsOpen) {
            hideRowFields()
            configs.render(g, font, Bounds(inner.x, y, inner.width, inner.bottom - y), query, mouseX, mouseY)
            return
        }
        configs.hideFields()

        val barTop = inner.bottom - BAR_HEIGHT
        if (packet == null || packet.problem != null) {
            hideRowFields()
            val (message, color) =
                when {
                    packet?.problem != null -> packet.problem to VenusTheme.WARNING
                    view.error != null -> view.error to VenusTheme.DANGER
                    System.currentTimeMillis() - requestedAt > LOAD_TIMEOUT_MS ->
                        "The server didn't answer; try Refresh" to
                            VenusTheme.WARNING
                    else -> "Reading server.properties..." to VenusTheme.TEXT_MUTED
                }
            VenusDraw.textTruncated(g, font, message.orEmpty(), inner.x, y + 2, inner.width, color)
            return
        }

        val rows = rows(packet)
        val listBounds = Bounds(inner.x, y, inner.width, (barTop - VenusSpacing.SM - y).coerceAtLeast(ROW_HEIGHT))
        val list =
            this.list?.takeIf { it.bounds == listBounds }
                ?: VenusList(listBounds, rowHeight = ROW_HEIGHT).also { fresh ->
                    fresh.scrollOffset = this.list?.scrollOffset ?: 0
                    this.list = fresh
                    fieldKeys.fill(null)
                }
        val empty = if (query.isEmpty()) "Nothing on this tab in this server's server.properties." else "No setting matches \"$query\"."
        list.render(g, mouseX, mouseY, rows.size, scrollbarForList(list) { rows.size }, empty) { index, row, hovered ->
            renderRow(g, font, row, rows[index], index - list.scrollOffset, hovered, mouseX, mouseY)
        }
        hideRowFields()
        renderBar(g, font, Bounds(inner.x, barTop, inner.width, BAR_HEIGHT), mouseX, mouseY)
    }

    /** The rows for the tab and search, rebuilt only when one of them or the answer changes. */
    private fun rows(packet: ServerSettingsPacket): List<Row> {
        val built = rowsFor
        if (built != null && built.first === packet && built.second == tab && built.third == query) return rows
        rowsFor = Triple(packet, tab, query)
        val byKey = packet.properties.associateBy { it.key }
        val picked =
            if (tab == ServerSettingsTab.ALL) {
                packet.properties.map { Row(it, ServerProperties.spec(it.key), kindOf(it)) }
            } else {
                ServerProperties.SPECS.filter { it.tab == tab }.mapNotNull { spec -> byKey[spec.key]?.let { Row(it, spec, spec.kind) } }
            }
        val needle = query.lowercase()
        val matching =
            if (needle.isEmpty()) {
                picked
            } else {
                picked.filter {
                    needle in it.property.key.lowercase() ||
                        needle in
                        it.spec
                            ?.label
                            .orEmpty()
                            .lowercase()
                }
            }
        rows =
            matching.flatMap { row ->
                if (row.property.key == "motd" && !row.property.readOnly) {
                    listOf(row, Row(row.property, row.spec, row.kind, preview = true))
                } else {
                    listOf(row)
                }
            }
        return rows
    }

    private fun kindOf(property: ServerProperty): ServerPropertyKind =
        ServerProperties.spec(property.key)?.kind
            ?: if (property.secret) ServerPropertyKind.TEXT else ServerProperties.guessKind(property.value)

    private fun renderRow(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        row: Row,
        slot: Int,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        val key = row.property.key
        if (row.preview) {
            renderMotdPreview(g, font, rb)
            return
        }
        if (hovered) {
            VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
            hoveredHint = row.spec?.hint?.takeIf { it.isNotEmpty() } ?: key
        }
        val changed = key in draft
        val problem = problem(key)
        if (changed) {
            VenusDraw.roundRect(
                g,
                Bounds(rb.x + 5, rb.centerY - 2, 4, 4),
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
        val controlW = (rb.width * 0.48f).toInt().coerceIn(MIN_CONTROL_W, MAX_CONTROL_W)
        val control = Bounds(rb.right - 6 - controlW, rb.centerY - CONTROL_H / 2, controlW, CONTROL_H)
        val textX = rb.x + 14
        val label = row.spec?.label ?: key
        val labelColor = if (problem != null) VenusTheme.DANGER else VenusTheme.TEXT
        val labelRoom = control.x - 8 - textX
        val textY = rb.centerY - font.lineHeight / 2 + 1
        VenusDraw.textTruncated(g, font, label, textX, textY, labelRoom, labelColor)
        val keyX = textX + font.width(label) + 6
        if (row.spec != null && keyX + font.width(key) <= control.x - 8) {
            VenusDraw.text(g, font, key, keyX, textY, VenusTheme.TEXT_MUTED)
        }
        // Fields are widgets drawn over the page, so only rows fully inside the list get one.
        val list = list ?: return
        if (rb.y < list.bounds.y || rb.bottom > list.bounds.bottom) return
        when {
            row.property.readOnly -> VenusDraw.textRight(g, font, "too long, edit in Files", control.right, textY, VenusTheme.TEXT_MUTED)
            row.kind == ServerPropertyKind.BOOLEAN -> booleanControl(g, font, control, key, mouseX, mouseY)
            row.kind == ServerPropertyKind.CHOICE && row.spec != null -> choiceControl(g, font, control, key, row.spec, mouseX, mouseY)
            row.kind == ServerPropertyKind.RANGE && row.spec != null -> rangeControl(g, font, control, key, row.spec, mouseX, mouseY)
            row.kind == ServerPropertyKind.INTEGER -> numberControl(g, font, control, key, row.spec, slot, mouseX, mouseY)
            else -> textControl(g, control, key, row.property.secret, slot, mouseX, mouseY)
        }
    }

    private fun booleanControl(
        g: GuiGraphicsExtractor,
        font: Font,
        control: Bounds,
        key: String,
        mouseX: Int,
        mouseY: Int,
    ) {
        val labels = BOOLEAN_LABELS
        val bounds =
            Bounds(
                control.right - VenusControls.segmentedWidth(font, labels),
                control.y,
                VenusControls.segmentedWidth(font, labels),
                control.height,
            )
        val selected = if (value(key) == "true") 1 else 0
        VenusControls.segmented(g, font, bounds, labels, selected, thumb(key), hovers, mouseX, mouseY).forEachIndexed { i, b ->
            buttons += b to { edit(key, if (i == 1) "true" else "false") }
        }
    }

    private fun choiceControl(
        g: GuiGraphicsExtractor,
        font: Font,
        control: Bounds,
        key: String,
        spec: ServerPropertySpec,
        mouseX: Int,
        mouseY: Int,
    ) {
        val labels = spec.choices.map(::choiceLabel)
        val current = spec.choices.indexOf(value(key))
        val width = VenusControls.segmentedWidth(font, labels)
        if (width <= control.width) {
            val bounds = Bounds(control.right - width, control.y, width, control.height)
            VenusControls.segmented(g, font, bounds, labels, current.coerceAtLeast(0), thumb(key), hovers, mouseX, mouseY).forEachIndexed {
                i,
                b,
                ->
                buttons += b to { edit(key, spec.choices[i]) }
            }
        } else {
            // Too narrow for every choice: one button that steps through them.
            val label = if (current >= 0) labels[current] else value(key)
            button(g, font, control, "$label  >", "choice:$key", mouseX, mouseY) {
                edit(key, spec.choices[(current + 1).mod(spec.choices.size)])
            }
        }
    }

    private fun rangeControl(
        g: GuiGraphicsExtractor,
        font: Font,
        control: Bounds,
        key: String,
        spec: ServerPropertySpec,
        mouseX: Int,
        mouseY: Int,
    ) {
        val current = value(key).toLongOrNull()?.coerceIn(spec.min, spec.max) ?: spec.min
        val caption = "$current ${spec.unit}".trim()
        val captionW = font.width("${spec.max} ${spec.unit}".trim())
        val plus = Bounds(control.right - STEP_W, control.y, STEP_W, control.height)
        val minus = Bounds(plus.x - 2 - STEP_W, control.y, STEP_W, control.height)
        button(g, font, plus, "+", "plus:$key", mouseX, mouseY, VenusControls.Style.GHOST, current < spec.max) {
            edit(key, (current + 1).toString())
        }
        button(g, font, minus, "-", "minus:$key", mouseX, mouseY, VenusControls.Style.GHOST, current > spec.min) {
            edit(key, (current - 1).toString())
        }
        val textY = control.centerY - font.lineHeight / 2 + 1
        VenusDraw.textRight(g, font, caption, minus.x - 6, textY, VenusTheme.ACCENT)
        val track = Bounds(control.x, control.centerY - 2, (minus.x - 10 - captionW - control.x).coerceAtLeast(20), 4)
        val span = (spec.max - spec.min).coerceAtLeast(1)
        VenusDraw.progressBar(g, track, (current - spec.min).toFloat() / span)
        // Clicking anywhere on the track picks the value under the mouse.
        buttons += Bounds(track.x, control.y, track.width, control.height) to {
            val fraction = ((clickX - track.x).toFloat() / track.width).coerceIn(0f, 1f)
            edit(key, (spec.min + Math.round(fraction * span)).toString())
        }
    }

    private fun numberControl(
        g: GuiGraphicsExtractor,
        font: Font,
        control: Bounds,
        key: String,
        spec: ServerPropertySpec?,
        slot: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val unit = spec?.unit.orEmpty()
        val unitW = if (unit.isEmpty()) 0 else font.width(unit) + 6
        val fieldW = NUMBER_W.coerceAtMost(control.width - unitW)
        val field = Bounds(control.right - unitW - fieldW, control.y, fieldW, control.height)
        bindField(slot, key, field, g, mouseX, mouseY, "")
        if (unit.isNotEmpty()) {
            VenusDraw.text(
                g,
                font,
                unit,
                field.right + 6,
                control.centerY - font.lineHeight / 2 + 1,
                VenusTheme.TEXT_MUTED,
            )
        }
    }

    private fun textControl(
        g: GuiGraphicsExtractor,
        control: Bounds,
        key: String,
        secret: Boolean,
        slot: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val placeholder =
            when {
                !secret -> ""
                base?.properties?.firstOrNull { it.key == key }?.hasValue == true -> "Hidden. Type to replace it."
                else -> "Not set"
            }
        bindField(slot, key, control, g, mouseX, mouseY, placeholder)
    }

    /** Shows pooled field [slot] at [bounds] for [key], loading the key's value when the field showed another. */
    private fun bindField(
        slot: Int,
        key: String,
        bounds: Bounds,
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        placeholder: String,
    ) {
        if (slot !in 0 until FIELD_POOL) return
        val field = fields[slot]
        if (fieldKeys[slot] != key) {
            fieldKeys[slot] = key
            field.setFocused(false)
            field.setValue(shown(key))
        }
        field.placeholder = placeholder
        if (field.bounds != bounds) field.layout(bounds)
        field.setVisible(true)
        field.renderBackground(g, mouseX, mouseY)
        fieldUsed[slot] = true
    }

    private fun hideRowFields() {
        for (slot in 0 until FIELD_POOL) {
            if (!fieldUsed[slot]) fields[slot].setVisible(false)
        }
    }

    /** The MOTD as the server list shows it, colour codes and both lines. */
    private fun renderMotdPreview(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
    ) {
        val card = Bounds(rb.x + 14, rb.y + 1, rb.width - 20, rb.height - 2)
        VenusDraw.card(g, card, VenusDraw.withAlpha(VenusTheme.BACKGROUND, 0.7f), VenusTheme.BORDER)
        val lines = value("motd").split('\n')
        val top = card.y + (card.height - font.lineHeight * 2 - 1) / 2 + 1
        lines.take(2).forEachIndexed { i, line ->
            VenusDraw.text(g, font, line, card.x + 6, top + i * (font.lineHeight + 1), VenusTheme.TEXT_MUTED)
        }
        VenusDraw.textRight(
            g,
            font,
            "server list preview",
            card.right - 6,
            card.centerY - font.lineHeight / 2 + 1,
            VenusTheme.TEXT_DISABLED,
        )
    }

    /** Unsaved changes with Discard and Save, or what the page does while there are none. */
    private fun renderBar(
        g: GuiGraphicsExtractor,
        font: Font,
        bar: Bounds,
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
        val saveW = font.width("Save") + 24
        val save = Bounds(bar.right - 8 - saveW, bar.centerY - BUTTON_H / 2, saveW, BUTTON_H)
        val discardW = font.width("Discard") + 20
        val discard = Bounds(save.x - 4 - discardW, save.y, discardW, BUTTON_H)
        val firstProblem = draft.keys.firstNotNullOfOrNull(::problem)
        var textRight = bar.right - 8
        if (dirty) {
            val saving = pendingRequestId != null
            button(
                g,
                font,
                save,
                if (saving) "..." else "Save",
                "save",
                mouseX,
                mouseY,
                VenusControls.Style.PRIMARY,
                !saving && firstProblem == null,
            ) { saveDraft() }
            button(g, font, discard, "Discard", "discard", mouseX, mouseY, VenusControls.Style.GHOST, !saving) {
                draft.clear()
                fieldKeys.fill(null)
            }
            textRight = discard.x - 8
        }
        val textY = bar.centerY - font.lineHeight / 2 + 1
        var x = bar.x + 10
        if (dirty) {
            VenusDraw.roundRect(g, Bounds(x, bar.centerY - 3, 6, 6), if (firstProblem != null) VenusTheme.DANGER else VenusTheme.ACCENT, 3)
            x += 12
        }
        val (text, color) =
            when {
                firstProblem != null -> firstProblem to VenusTheme.DANGER
                hoveredHint != null -> hoveredHint.orEmpty() to VenusTheme.TEXT_MUTED
                dirty -> "${changesLabel()}: ${draft.keys.joinToString(", ")}. Applied on the next restart." to VenusTheme.TEXT
                else -> "Saved to server.properties. Most settings apply on the next restart." to VenusTheme.TEXT_MUTED
            }
        VenusDraw.textTruncated(g, font, text, x, textY, textRight - x, color)
    }

    private fun changesLabel(): String = if (draft.size == 1) "1 unsaved change" else "${draft.size} unsaved changes"

    // ---- Requests ----

    private fun saveDraft() {
        val packet = base ?: return
        if (pendingRequestId != null || draft.isEmpty()) return
        val changes = LinkedHashMap(draft)
        val risky = changes.keys.mapNotNull { ServerProperties.spec(it)?.takeIf(ServerPropertySpec::risky) }
        val send = { pendingRequestId = services.save(changes, packet.modifiedAt) }
        if (risky.isEmpty()) {
            send()
            return
        }
        val offline = changes["online-mode"] == "false"
        val message =
            if (offline) {
                "Online mode off lets anyone join with any name, even yours, unless the server is behind a proxy that checks accounts."
            } else {
                "${risky.joinToString(
                    ", ",
                ) { it.label }} decide how players reach the server. A wrong value can lock everyone out after the restart."
            }
        confirm("Save these settings?", message, send, if (offline) ModalKind.DANGER else ModalKind.WARN)
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = ServerSettingsState.result?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        if (result.success) {
            clearDraftOnReload = true
            toast(ToastKind.SUCCESS, "Server settings saved", result.message)
        } else {
            toast(ToastKind.DANGER, "Couldn't save", result.message)
        }
        request()
    }

    // ---- Helpers ----

    private fun thumb(key: String): SegmentThumb = thumbs.getOrPut(key) { SegmentThumb() }

    private fun emptyCard(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        VenusDraw.card(g, bounds, VenusTheme.SURFACE, VenusTheme.BORDER)
        VenusEmptyState(bounds)
            .apply {
                this.icon = icon
                this.message = message
                this.subtext = subtext
            }.render(g, font)
    }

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

    // ---- Input ----

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        buttons.lastOrNull { it.first.contains(x, y) }?.let {
            clickX = x
            it.second()
            return true
        }
        return false
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (configsOpen) return configs.mouseScrolled(mouseX.toInt(), mouseY.toInt(), scrollY)
        val list = this.list ?: return false
        if (!list.bounds.contains(mouseX.toInt(), mouseY.toInt())) return false
        list.scroll(-scrollY.toInt(), rows.size)
        return true
    }

    internal companion object {
        const val HEADER_HEIGHT = 22
        const val ROW_HEIGHT = 24
        const val CONTROL_H = 18
        const val BUTTON_H = 18
        const val BAR_HEIGHT = 30
        const val REFRESH_W = 60
        const val MIN_SEARCH_W = 90
        const val MIN_CONTROL_W = 110
        const val MAX_CONTROL_W = 260
        const val NUMBER_W = 70
        const val STEP_W = 16
        const val FIELD_POOL = 24
        const val LOAD_TIMEOUT_MS = 6_000L
        val BOOLEAN_LABELS = listOf("Off", "On")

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
    }
}
