package dev.ilgax.venus.client.ui.gallery

import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw

/**
 * Every Venus control in every state on one long sheet: buttons, switches, text boxes, chips, progress,
 * rows, dialogs, toasts and the empty, loading and error states pages show. The dev-only gallery screen
 * draws it with the real renderer, and the screenshot tests draw it into an image, so a change to any
 * control's look shows up in both.
 */
object Gallery {
    const val PAD = 12
    const val MIN_WIDTH = 600

    private const val LABEL_W = 84
    private const val GAP = 8
    private const val CELL_W = 74
    private val BUTTON_H: Int get() = 20 + VenusDimensions.GROW
    private const val SWITCH_W = 26
    private val SWITCH_H: Int get() = 14 + VenusDimensions.GROW / 2
    private const val FIELD_W = 120
    private const val DIALOG_W = 220
    private const val DIALOG_H = 110
    private const val TOAST_W = 220
    private const val TOAST_H = 36
    private const val STATE_W = 180
    private const val STATE_H = 90
    private val ROW_H: Int get() = 22 + VenusDimensions.GROW
    private const val ROW_W = 220

    /** Draws the sheet from [x], [top], [width] wide; returns its height. */
    fun draw(
        c: NodeCanvas,
        x: Int,
        top: Int,
        width: Int,
    ): Int {
        val sheet = Sheet(c, x, top + PAD, width)
        sheet.buttons()
        sheet.switches()
        sheet.fields()
        sheet.chipsAndProgress()
        sheet.rows()
        sheet.dialogs()
        sheet.toasts()
        sheet.pageStates()
        return sheet.y - top + PAD
    }

    private class Sheet(
        val c: NodeCanvas,
        val x: Int,
        var y: Int,
        val width: Int,
    ) {
        private val left = x + PAD
        private val inner = width - PAD * 2

        fun cell(index: Int): Int = left + LABEL_W + index * (CELL_W + GAP)

        fun section(title: String) {
            y += GAP
            c.eyebrow(title, left, y, VenusTheme.TEXT_MUTED)
            y += c.lineHeight + 2
            c.separator(left, y, inner)
            y += GAP
        }

        fun columns(names: List<String>) {
            names.forEachIndexed { i, name -> c.text(name, cell(i), y, VenusTheme.TEXT_DISABLED, CELL_W) }
            y += c.lineHeight + 4
        }

        fun rowLabel(
            text: String,
            height: Int,
        ) = c.text(text, left, y + (height - c.lineHeight) / 2 + 1, VenusTheme.TEXT_MUTED, LABEL_W - 4)

        fun buttons() {
            section("Buttons")
            columns(listOf("Normal", "Hovered", "Disabled", "Busy", "Done", "Failed"))
            for (style in ButtonStyle.entries) {
                rowLabel(style.name, BUTTON_H)
                c.button(cell(0), y, CELL_W, BUTTON_H, "Save", 0f, style, true, null)
                c.button(cell(1), y, CELL_W, BUTTON_H, "Save", 1f, style, true, null)
                c.button(cell(2), y, CELL_W, BUTTON_H, "Save", 0f, style, false, null)
                c.busyButton(cell(3), y, CELL_W, BUTTON_H, style)
                c.resultButton(cell(4), y, CELL_W, BUTTON_H, "Save", true, 0f, style)
                c.resultButton(cell(5), y, CELL_W, BUTTON_H, "Save", false, 0f, style)
                y += BUTTON_H + GAP
            }
            rowLabel("With icon", BUTTON_H)
            c.button(cell(0), y, CELL_W, BUTTON_H, "Edit", 0f, ButtonStyle.Secondary, true, "edit")
            c.button(cell(1), y, CELL_W, BUTTON_H, "Edit", 1f, ButtonStyle.Secondary, true, "edit")
            c.button(cell(2), y, CELL_W, BUTTON_H, "Edit", 0f, ButtonStyle.Secondary, false, "edit")
            y += BUTTON_H + GAP
        }

        fun switches() {
            section("Switches")
            columns(listOf("Off", "Off, hovered", "On", "On, hovered", "Off, disabled", "On, disabled"))
            rowLabel("Switch", SWITCH_H)
            val states = listOf(0f to 0f, 0f to 1f, 1f to 0f, 1f to 1f)
            states.forEachIndexed { i, (on, hover) -> c.switch(cell(i), y, SWITCH_W, SWITCH_H, on, hover, true) }
            c.switch(cell(4), y, SWITCH_W, SWITCH_H, 0f, 0f, false)
            c.switch(cell(5), y, SWITCH_W, SWITCH_H, 1f, 0f, false)
            y += SWITCH_H + GAP
        }

        fun fields() {
            section("Text boxes")
            val states =
                listOf(
                    Field("Empty", "", VenusTheme.FIELD_BORDER),
                    Field("Filled", "world", VenusTheme.FIELD_BORDER),
                    Field("Focused", "world_ne", VenusTheme.ACCENT),
                    Field("Wrong", "-5", VenusTheme.DANGER, "Must be 0 or more"),
                    Field("Disabled", "", VenusTheme.BORDER, disabled = true),
                )
            for (field in states) {
                rowLabel(field.name, BUTTON_H)
                val fx = left + LABEL_W
                c.box(
                    fx,
                    y,
                    FIELD_W,
                    BUTTON_H,
                    VenusTheme.RADIUS,
                    VenusDraw.blendColor(VenusTheme.SURFACE, VenusTheme.RAISED, 0.35f),
                    border = field.border,
                )
                val textY = y + (BUTTON_H - c.lineHeight) / 2 + 1
                when {
                    field.value.isEmpty() -> c.text("Server name", fx + 6, textY, VenusTheme.TEXT_DISABLED, FIELD_W - 12)
                    else ->
                        c.text(
                            field.value,
                            fx + 6,
                            textY,
                            if (field.disabled) VenusTheme.TEXT_DISABLED else VenusTheme.TEXT,
                            FIELD_W - 12,
                        )
                }
                field.error?.let { c.text(it, fx + FIELD_W + GAP, textY, VenusTheme.DANGER, inner - LABEL_W - FIELD_W - GAP) }
                y += BUTTON_H + GAP
            }
        }

        fun chipsAndProgress() {
            section("Chips, progress and status")
            rowLabel("Chips", c.lineHeight + 5)
            var cx = left + LABEL_W
            val chips =
                listOf(
                    "Live" to VenusTheme.ACCENT,
                    "Done" to VenusTheme.SUCCESS,
                    "WARN" to VenusTheme.WARNING,
                    "ERROR" to VenusTheme.DANGER,
                    "Info" to VenusTheme.INFO,
                )
            for ((label, color) in chips) {
                c.chip(label, cx, y, color)
                cx += c.width(label) + 12 + GAP
            }
            y += c.lineHeight + 5 + GAP
            rowLabel("Progress", 4)
            listOf(0f to VenusTheme.ACCENT, 0.35f to VenusTheme.ACCENT, 0.7f to VenusTheme.WARNING, 1f to VenusTheme.SUCCESS)
                .forEachIndexed { i, (p, color) -> c.progress(cell(i), y, CELL_W, 4, p, color) }
            y += 4 + GAP * 2
            rowLabel("Dots", 8)
            c.pulseDot(cell(0), y + 1, VenusTheme.SUCCESS, true)
            c.text("Live", cell(0) + 10, y, VenusTheme.TEXT_MUTED, CELL_W - 10)
            c.pulseDot(cell(1), y + 1, VenusTheme.WARNING, false)
            c.text("Paused", cell(1) + 10, y, VenusTheme.TEXT_MUTED, CELL_W - 10)
            c.pulseDot(cell(2), y + 1, VenusTheme.TEXT_DISABLED, false)
            c.text("Off", cell(2) + 10, y, VenusTheme.TEXT_MUTED, CELL_W - 10)
            y += c.lineHeight + GAP
        }

        fun rows() {
            section("Rows")
            val players =
                listOf(
                    Player("Online", "Alice", online = true),
                    Player("Operator", "Bob", online = true, operator = true),
                    Player("Offline", "Carol", online = false),
                    Player("Hovered", "Dave", online = true, hovered = true),
                    Player("Selected", "Erin", online = true, selected = true),
                )
            for (p in players) {
                rowLabel(p.label, ROW_H)
                c.playerRow(left + LABEL_W, y, ROW_W, ROW_H, p.name, "uuid-${p.name}", p.online, p.operator, p.hovered, false, p.selected)
                y += ROW_H + 2
            }
            y += GAP
        }

        fun dialogs() {
            section("Dialogs")
            val kinds =
                listOf(
                    Dialog(ModalKind.INFO, "Download big.bin?", "It is too big to open here.", "Download"),
                    Dialog(ModalKind.CONFIRM, "Run Nightly now?", "The backup starts at once.", "Run"),
                    Dialog(ModalKind.WARN, "Restart the server?", "Players are kicked for a moment.", "Restart"),
                    Dialog(ModalKind.DANGER, "Delete world.zip?", "The backup is removed.", "Delete"),
                    Dialog(ModalKind.IRREVERSIBLE, "Delete the world?", "This can't be undone.", "Delete"),
                )
            grid(kinds, DIALOG_W, DIALOG_H) { d, dx, dy ->
                c.dialog(dx, dy, DIALOG_W, DIALOG_H, d.kind, d.title, d.message, d.confirm, "Cancel")
            }
        }

        fun toasts() {
            section("Toasts")
            val kinds =
                listOf(
                    Triple(ToastKind.INFO, "Files", "Upload queued."),
                    Triple(ToastKind.SUCCESS, "Backups", "Backup started."),
                    Triple(ToastKind.WARN, null, "The server is busy."),
                    Triple(ToastKind.DANGER, "Console", "Not allowed."),
                )
            grid(kinds, TOAST_W, TOAST_H) { (kind, title, message), tx, ty -> c.toast(tx, ty, TOAST_W, TOAST_H, kind, title, message) }
        }

        fun pageStates() {
            section("Page states")
            val sx = left
            c.box(sx, y, STATE_W, STATE_H, VenusTheme.RADIUS, VenusTheme.SURFACE, border = VenusTheme.BORDER)
            c.emptyState(sx, y, STATE_W, STATE_H, "folder", "Nothing here yet", "Upload a file to start")
            val lx = sx + STATE_W + GAP
            c.box(lx, y, STATE_W, STATE_H, VenusTheme.RADIUS, VenusTheme.SURFACE, border = VenusTheme.BORDER)
            c.spinner(lx + STATE_W / 2, y + STATE_H / 2 - 6, VenusTheme.ACCENT)
            val loading = "Loading"
            c.text(loading, lx + (STATE_W - c.width(loading)) / 2, y + STATE_H / 2 + 8, VenusTheme.TEXT_MUTED, STATE_W)
            val ex = lx + STATE_W + GAP
            if (ex + STATE_W <= x + width - PAD) {
                c.box(ex, y, STATE_W, STATE_H, VenusTheme.RADIUS, VenusTheme.SURFACE, border = VenusTheme.BORDER)
                c.emptyState(ex, y, STATE_W, STATE_H, "close", "Could not load", "The server did not answer")
            }
            y += STATE_H + GAP
            // Skeleton rows: the shape of a list before its data arrives.
            for (i in 0 until 3) {
                c.box(sx, y, ROW_W - i * 30, 8, 4, VenusTheme.RAISED)
                y += 8 + 6
            }
        }

        private fun <T> grid(
            items: List<T>,
            itemW: Int,
            itemH: Int,
            draw: (T, Int, Int) -> Unit,
        ) {
            val perRow = ((inner + GAP) / (itemW + GAP)).coerceAtLeast(1)
            items.chunked(perRow).forEach { row ->
                row.forEachIndexed { i, item -> draw(item, left + i * (itemW + GAP), y) }
                y += itemH + GAP
            }
        }
    }

    private data class Field(
        val name: String,
        val value: String,
        val border: Int,
        val error: String? = null,
        val disabled: Boolean = false,
    )

    private data class Player(
        val label: String,
        val name: String,
        val online: Boolean,
        val operator: Boolean = false,
        val hovered: Boolean = false,
        val selected: Boolean = false,
    )

    private data class Dialog(
        val kind: ModalKind,
        val title: String,
        val message: String,
        val confirm: String,
    )
}
