package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.module.BackupServices
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.BACKUP_ITEM_CONFIG
import dev.ilgax.venus.protocol.BACKUP_ITEM_WORLD
import dev.ilgax.venus.protocol.BACKUP_STATE_ZIPPING
import dev.ilgax.venus.protocol.BackupEntry
import dev.ilgax.venus.protocol.BackupItem
import dev.ilgax.venus.protocol.BackupRunPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.protocol.backupSettingsProblem
import dev.ilgax.venus.state.BackupState
import dev.ilgax.venus.state.EventState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Backups page: picks what goes in a backup, makes one now, shows the one being zipped, and lists
 * the backups in the server's backups folder with Keep and Delete. Scheduling is an Events rule; the
 * page can add a nightly one. The server zips and prunes; this page only sends requests and shows [BackupState].
 */
class BackupsPage(
    private val services: BackupServices,
    private val saveRule: (EventRule) -> String = { "" },
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    private val toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
) : VenusPageContract {
    private var contentBounds = Bounds(0, 0, 0, 0)
    private val hovers = HoverSet()
    private var list: VenusList? = null

    /** Clickable areas drawn this frame. */
    private val buttons = mutableListOf<Pair<Bounds, () -> Unit>>()

    /** The settings as the server last sent them, and the panel's edits on top. */
    private var loaded: BackupSettings? = null
    private var selection: MutableSet<String> = linkedSetOf()
    private var includeJars = false

    private val keepField = numberField(DEFAULT_KEEP_PLACEHOLDER)
    private val capField = numberField("no cap")

    private var requested = false
    private var requestedAt = 0L
    private var pendingRequestId: String? = null
    private var pendingKey: String? = null
    private var ruleRequestId: String? = null

    fun widgets(): List<AbstractWidget> = listOf(keepField.editBox, capField.editBox)

    private fun numberField(placeholder: String): VenusTextField =
        VenusTextField(UiRuntime.font(), width = 50, placeholder = placeholder).also {
            it.editBox.setMaxLength(7)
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

    private fun supported(): Boolean = SessionState.serverProtocol.supports(VenusProtocol.BACKUPS)

    private fun requestIfNeeded() {
        if (!SessionState.sessionActive || !supported()) {
            requested = false
            return
        }
        val active = BackupState.status.packet?.active
        val every = if (active != null) ACTIVE_REFRESH_MS else IDLE_REFRESH_MS
        if (!requested || System.currentTimeMillis() - requestedAt > every) requestStatus()
    }

    private fun requestStatus() {
        requested = true
        requestedAt = System.currentTimeMillis()
        services.requestStatus()
    }

    /** The settings the panel would save, or null while the numbers don't parse. */
    private fun draft(): BackupSettings? {
        val base = loaded ?: return null
        val keep = keepField.value.ifBlank { base.keep.toString() }.toIntOrNull() ?: return null
        val cap = capField.value.ifBlank { "0" }.toLongOrNull() ?: return null
        return base.copy(selection = selection.toList(), includeJars = includeJars, keep = keep, maxTotalMb = cap)
    }

    private fun dirty(): Boolean {
        val base = loaded ?: return false
        val draft = draft() ?: return true
        return draft.copy(selection = draft.selection.sorted()) != base.copy(selection = base.selection.sorted())
    }

    /** Takes the server's settings when the panel has no edits of its own. */
    private fun syncSettings(settings: BackupSettings) {
        if (settings == loaded) return
        if (loaded != null && dirty()) return
        loaded = settings
        selection = settings.selection.toCollection(linkedSetOf())
        includeJars = settings.includeJars
        keepField.setValue(settings.keep.toString())
        capField.setValue(if (settings.maxTotalMb > 0) settings.maxTotalMb.toString() else "")
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        buttons.clear()
        val inner = inner()
        if (!SessionState.sessionActive) {
            requested = false
            hideFields()
            emptyCard(g, font, inner, "access", "Authenticate to manage backups", "Your session is not active yet")
            return
        }
        if (!supported()) {
            hideFields()
            emptyCard(g, font, inner, "backups", "This server's Venus doesn't have Backups", "Update Venus on the server to back up here")
            return
        }
        requestIfNeeded()
        resolveResult()
        resolveRule()
        val view = BackupState.status
        val packet = view.packet
        packet?.let { syncSettings(it.settings) }
        val active = packet?.active
        var y = inner.y

        // Back up now and Refresh on the right, totals on the left.
        val startW = font.width("Back up now") + 22
        val start = Bounds(inner.right - startW, y, startW, BUTTON_H)
        val refresh = Bounds(start.x - 4 - REFRESH_W, y, REFRESH_W, BUTTON_H)
        actionButton(
            g,
            font,
            start,
            "Back up now",
            "start",
            mouseX,
            mouseY,
            VenusControls.Style.PRIMARY,
            packet != null && active == null,
        ) {
            if (dirty()) {
                toast(ToastKind.WARN, "Unsaved picks", "Save what goes in first, or the backup uses the saved picks.")
            }
            send("start") { services.action("start", "") }
        }
        button(g, font, refresh, "Refresh", "refresh", mouseX, mouseY, VenusControls.Style.GHOST) { requestStatus() }
        val (caption, captionColor) =
            when {
                view.error != null -> view.error to VenusTheme.DANGER
                packet == null && System.currentTimeMillis() - requestedAt > LOAD_TIMEOUT_MS ->
                    "The server didn't answer; try Refresh" to VenusTheme.WARNING
                packet == null -> "Asking the server..." to VenusTheme.TEXT_DISABLED
                else -> summary(packet.total, packet.totalBytes, packet.freeBytes) to VenusTheme.TEXT_MUTED
            }
        VenusDraw.textTruncated(g, font, caption, inner.x, y + 5, refresh.x - 8 - inner.x, captionColor)
        y += BUTTON_H + VenusSpacing.MD

        if (packet == null) {
            hideFields()
            return
        }

        // What goes in: one chip per thing at the top of the server folder.
        VenusDraw.text(g, font, "What goes in", inner.x, y, VenusTheme.TEXT_MUTED)
        y += font.lineHeight + 4
        var chipX = inner.x
        val missing = selection.filter { picked -> packet.items.none { it.path == picked } }
        val chips = packet.items.map { it.path to itemColor(it) } + missing.map { it to VenusTheme.WARNING }
        for ((path, color) in chips) {
            val label = path + if (path in missing) " (gone)" else ""
            val w = VenusDraw.chipWidth(font, label)
            if (chipX > inner.x && chipX + w > inner.right) {
                chipX = inner.x
                y += CHIP_H + 4
                if (y + CHIP_H > inner.y + inner.height / 2) break
            }
            val on = path in selection
            VenusDraw.chip(g, font, label, chipX, y, if (on) color else VenusTheme.TEXT_DISABLED, CHIP_H)
            buttons += Bounds(chipX, y, w, CHIP_H) to { if (!selection.remove(path)) selection += path }
            chipX += w + 4
        }
        if (chips.isEmpty()) VenusDraw.text(g, font, "Nothing in the server folder to back up", inner.x, y + 3, VenusTheme.TEXT_DISABLED)
        y += CHIP_H + VenusSpacing.SM

        // Jars, how many to keep, size cap, Save; nightly rule on the right.
        var x = inner.x
        val jarsLabel = "Include jars"
        val jarsW = VenusDraw.chipWidth(font, jarsLabel)
        VenusDraw.chip(g, font, jarsLabel, x, y + 2, if (includeJars) VenusTheme.ACCENT else VenusTheme.TEXT_DISABLED, CHIP_H)
        buttons += Bounds(x, y + 2, jarsW, CHIP_H) to { includeJars = !includeJars }
        x += jarsW + VenusSpacing.MD
        x = labelled(g, font, "Keep", keepField, x, y, KEEP_W, mouseX, mouseY)
        x = labelled(g, font, "Cap MB", capField, x + VenusSpacing.SM, y, CAP_W, mouseX, mouseY)
        val draft = draft()
        val problem = draft?.let(::backupSettingsProblem) ?: "Enter whole numbers."
        val saveW = font.width("Save") + 22
        val save = Bounds(x + VenusSpacing.SM, y, saveW, BUTTON_H)
        actionButton(g, font, save, "Save", "save", mouseX, mouseY, VenusControls.Style.SECONDARY, dirty()) {
            if (draft == null || backupSettingsProblem(draft) != null) {
                toast(ToastKind.DANGER, "Can't save", problem)
            } else {
                send("save") { services.saveSettings(draft) }
            }
        }
        val nightlyW = font.width("Add nightly backup") + 22
        val nightly = Bounds(inner.right - nightlyW, y, nightlyW, BUTTON_H)
        if (nightly.x > save.right + VenusSpacing.SM && SessionState.serverProtocol.supports(VenusProtocol.EVENTS)) {
            val label = if (ruleRequestId != null) "..." else "Add nightly backup"
            button(g, font, nightly, label, "nightly", mouseX, mouseY, VenusControls.Style.GHOST, ruleRequestId == null) {
                confirm(
                    "Back up every night?",
                    "Adds an Events rule that backs up at 04:00 on the server's clock. Change or remove it on the Events page.",
                    { ruleRequestId = saveRule(nightlyRule()) },
                    ModalKind.INFO,
                )
            }
        }
        y += BUTTON_H + 4
        val hint =
            when {
                dirty() && draft != null && backupSettingsProblem(draft) != null -> problem to VenusTheme.WARNING
                dirty() -> "Unsaved changes" to VenusTheme.WARNING
                else -> "Jars are left out unless included. Download backups from Files, under Backups." to VenusTheme.TEXT_DISABLED
            }
        VenusDraw.textTruncated(g, font, hint.first, inner.x, y + 1, inner.width, hint.second)
        y += LINE_HEIGHT + VenusSpacing.SM

        // The backup being made, or why the last one failed.
        if (active != null) {
            val card = Bounds(inner.x, y, inner.width, ACTIVE_HEIGHT)
            renderActive(g, font, card, active)
            y = card.bottom + VenusSpacing.SM
        } else {
            packet.lastFailure?.let {
                VenusDraw.textTruncated(g, font, "Last backup failed: $it", inner.x, y + 1, inner.width, VenusTheme.DANGER)
                y += LINE_HEIGHT + VenusSpacing.SM
            }
        }

        val listBounds = Bounds(inner.x, y, inner.width, (inner.bottom - y).coerceAtLeast(ROW_HEIGHT))
        val list =
            this.list?.takeIf { it.bounds == listBounds }
                ?: VenusList(listBounds, rowHeight = ROW_HEIGHT).also { fresh ->
                    fresh.scrollOffset = this.list?.scrollOffset ?: 0
                    this.list = fresh
                }
        val backups = packet.backups
        list.render(g, mouseX, mouseY, backups.size, scrollbarForList(list) { backups.size }, "No backups yet. Make one above.") {
            index,
            row,
            hovered,
            ->
            renderBackup(g, font, row.inset(0, 1), backups[index], hovered, mouseX, mouseY)
        }
    }

    /** A small number field with its label in front; returns the right edge. */
    private fun labelled(
        g: GuiGraphicsExtractor,
        font: Font,
        label: String,
        field: VenusTextField,
        x: Int,
        y: Int,
        width: Int,
        mouseX: Int,
        mouseY: Int,
    ): Int {
        VenusDraw.text(g, font, label, x, y + 5, VenusTheme.TEXT_MUTED)
        val fieldX = x + font.width(label) + 4
        val bounds = Bounds(fieldX, y, width, BUTTON_H)
        if (field.bounds != bounds) field.layout(bounds)
        field.setVisible(true)
        field.renderBackground(g, mouseX, mouseY)
        return bounds.right
    }

    private fun renderActive(
        g: GuiGraphicsExtractor,
        font: Font,
        card: Bounds,
        run: BackupRunPacket,
    ) {
        VenusDraw.card(g, card, VenusTheme.SURFACE, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.45f))
        val textX = card.x + 10
        val width = card.width - 20
        val headline =
            if (run.state == BACKUP_STATE_ZIPPING) {
                "Zipping ${run.name}: ${run.filesDone} of ${run.filesTotal} files"
            } else {
                run.message.ifBlank { "Saving the worlds before zipping..." }
            }
        VenusDraw.textTruncated(g, font, headline, textX, card.y + 7, width, VenusTheme.TEXT)
        val progress = if (run.bytesTotal > 0) run.bytesDone.toFloat() / run.bytesTotal else 0f
        VenusDraw.progressBar(g, Bounds(textX, card.y + 7 + font.lineHeight + 4, width, 4), progress)
        val details =
            "by ${run.startedBy} at ${EventsPage.formatWhen(run.startedAt)}" +
                if (run.bytesTotal > 0) "  ·  ${formatBytes(run.bytesDone)} of ${formatBytes(run.bytesTotal)}" else ""
        VenusDraw.textTruncated(g, font, details, textX, card.bottom - font.lineHeight - 5, width, VenusTheme.TEXT_DISABLED)
    }

    private fun renderBackup(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        backup: BackupEntry,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        VenusDraw.roundRect(g, Bounds(rb.x + 8, rb.centerY - 3, 6, 6), if (backup.kept) VenusTheme.ACCENT else VenusTheme.SUCCESS, 3)
        var right = rb.right - 6
        val list = this.list
        if (list != null && list.bounds.contains(rb.centerX, rb.centerY)) {
            val delete = Bounds(right - DELETE_W, rb.centerY - BUTTON_H / 2, DELETE_W, BUTTON_H)
            val keep = Bounds(delete.x - 4 - KEEP_BUTTON_W, delete.y, KEEP_BUTTON_W, BUTTON_H)
            val keepAction = if (backup.kept) "unkeep" else "keep"
            actionButton(
                g,
                font,
                keep,
                if (backup.kept) "Unkeep" else "Keep",
                "$keepAction:${backup.name}",
                mouseX,
                mouseY,
                VenusControls.Style.GHOST,
            ) { send("$keepAction:${backup.name}") { services.action(keepAction, backup.name) } }
            actionButton(g, font, delete, "Delete", "delete:${backup.name}", mouseX, mouseY, VenusControls.Style.DANGER) {
                confirm(
                    "Delete ${backup.name}?",
                    "The zip is removed from the server's backups folder. This can't be undone.",
                    { send("delete:${backup.name}") { services.action("delete", backup.name) } },
                    ModalKind.DANGER,
                )
            }
            right = keep.x - 8
        }
        val textX = rb.x + 22
        val top = rb.y + 5
        val size = formatBytes(backup.sizeBytes)
        VenusDraw.textRight(g, font, size, right, top, VenusTheme.TEXT_MUTED)
        val title = EventsPage.formatWhen(backup.createdAt) + if (backup.kept) "  ·  kept" else ""
        VenusDraw.textTruncated(g, font, title, textX, top, right - 8 - font.width(size) - textX, VenusTheme.TEXT)
        val details =
            listOfNotNull(
                backup.name,
                "by ${backup.startedBy}".takeIf { backup.startedBy.isNotBlank() },
                "${backup.files} files",
                "${backup.skipped} unreadable, left out".takeIf { backup.skipped > 0 },
            ).joinToString("  ·  ")
        VenusDraw.textTruncated(
            g,
            font,
            details,
            textX,
            top + font.lineHeight + 3,
            right - textX,
            if (backup.skipped > 0) VenusTheme.WARNING else VenusTheme.TEXT_DISABLED,
        )
    }

    // ---- Requests ----

    private fun send(
        key: String,
        request: () -> String,
    ) {
        if (pendingRequestId != null) return
        pendingKey = key
        pendingRequestId = request()
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = BackupState.result?.takeIf { it.requestId == requestId } ?: return
        val key = pendingKey
        pendingRequestId = null
        pendingKey = null
        if (result.success) {
            // A saved change becomes the new baseline, so the next status replaces the draft.
            if (key == "save") loaded = null
            toast(ToastKind.SUCCESS, "Backups", result.message)
        } else {
            toast(ToastKind.DANGER, "Couldn't do that", result.message)
        }
        requestStatus()
    }

    private fun resolveRule() {
        val requestId = ruleRequestId ?: return
        val result = EventState.result?.takeIf { it.requestId == requestId } ?: return
        ruleRequestId = null
        if (result.success) {
            toast(ToastKind.SUCCESS, "Nightly backup added", "It runs at 04:00 on the server's clock; edit it on the Events page.")
        } else {
            toast(ToastKind.DANGER, "Couldn't add the rule", result.message)
        }
    }

    // ---- Drawing helpers ----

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

    /** A button for a server request: disabled while another one runs, "..." while its own does. */
    private fun actionButton(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) {
        val running = pendingKey == key
        button(g, font, bounds, if (running) "..." else label, key, mouseX, mouseY, style, enabled && pendingRequestId == null, onClick)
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
        val list = this.list ?: return false
        if (!list.bounds.contains(mouseX.toInt(), mouseY.toInt())) return false
        list.scroll(
            -scrollY.toInt(),
            BackupState.status.packet
                ?.backups
                ?.size ?: 0,
        )
        return true
    }

    internal companion object {
        const val LINE_HEIGHT = 12
        const val ROW_HEIGHT = 32
        const val BUTTON_H = 18
        const val CHIP_H = 14
        const val ACTIVE_HEIGHT = 40
        const val REFRESH_W = 60
        const val DELETE_W = 50
        const val KEEP_BUTTON_W = 52
        const val KEEP_W = 40
        const val CAP_W = 56
        const val LOAD_TIMEOUT_MS = 6_000L
        const val ACTIVE_REFRESH_MS = 2_000L
        const val IDLE_REFRESH_MS = 15_000L
        const val DEFAULT_KEEP_PLACEHOLDER = "10"
        const val NIGHTLY_TIME = "04:00"

        fun itemColor(item: BackupItem): Int =
            when (item.kind) {
                BACKUP_ITEM_WORLD -> VenusTheme.SUCCESS
                BACKUP_ITEM_CONFIG -> VenusTheme.ACCENT
                else -> VenusTheme.TEXT
            }

        fun nightlyRule(): EventRule =
            EventRule(
                "",
                "Nightly backup",
                true,
                EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = NIGHTLY_TIME),
                listOf(EventAction(EVENT_ACTION_BACKUP)),
            )

        /** "3 backups · 1.2 GB · 40.0 GB free" */
        fun summary(
            count: Int,
            totalBytes: Long,
            freeBytes: Long?,
        ): String =
            listOfNotNull(
                if (count == 1) "1 backup" else "$count backups",
                formatBytes(totalBytes).takeIf { count > 0 },
                freeBytes?.let { "${formatBytes(it)} free" },
            ).joinToString("  ·  ")

        fun formatBytes(bytes: Long): String =
            when {
                bytes >= 1L shl 30 -> String.format("%.1f GB", bytes / (1L shl 30).toDouble())
                bytes >= 1L shl 20 -> String.format("%.1f MB", bytes / (1L shl 20).toDouble())
                bytes >= 1024 -> "${bytes / 1024} KB"
                else -> "$bytes B"
            }
    }
}
