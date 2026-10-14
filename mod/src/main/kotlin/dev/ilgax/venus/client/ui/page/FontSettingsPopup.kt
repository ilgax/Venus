package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.VenusPopup
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.font.ConsoleFace
import dev.ilgax.venus.client.ui.render.font.FontDownloads
import dev.ilgax.venus.client.ui.render.font.FontFile
import dev.ilgax.venus.client.ui.render.font.UiFace
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Font settings, opened from the gear beside the Font picker: the interface typeface on the left,
 * the console's on the right. Faces that don't ship with Venus download the first time they're
 * picked; their row shows the progress meanwhile.
 */
class FontSettingsPopup : VenusPopup("Fonts") {
    private class Row(
        val face: FontFile,
        var bounds: Bounds = Bounds(0, 0, 0, 0),
    )

    private val hovers = HoverSet()
    private val uiRows = UiFace.entries.map { Row(it) }
    private val consoleRows = ConsoleFace.entries.map { Row(it) }
    private var columns: Pair<Bounds, Bounds> = Bounds(0, 0, 0, 0) to Bounds(0, 0, 0, 0)

    override fun size(
        maxWidth: Int,
        maxHeight: Int,
    ): Pair<Int, Int> {
        val rows = maxOf(uiRows.size, consoleRows.size)
        val height = HEADER_HEIGHT + 6 + CAPTION_HEIGHT + rows * ROW_HEIGHT + NOTE_HEIGHT + PAD
        return minOf(WIDTH, maxWidth) to minOf(height, maxHeight)
    }

    override fun layout(bounds: Bounds) {
        super.layout(bounds)
        val body = body()
        val half = (body.width - COLUMN_GAP) / 2
        val left = Bounds(body.x, body.y, half, body.height)
        val right = Bounds(body.x + half + COLUMN_GAP, body.y, body.width - half - COLUMN_GAP, body.height)
        columns = left to right
        place(uiRows, left)
        place(consoleRows, right)
    }

    private fun place(
        rows: List<Row>,
        column: Bounds,
    ) {
        rows.forEachIndexed { i, row ->
            row.bounds = Bounds(column.x - 4, column.y + CAPTION_HEIGHT + i * ROW_HEIGHT, column.width + 8, ROW_HEIGHT - 2)
        }
    }

    override fun renderBody(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val (left, right) = columns
        VenusDraw.eyebrow(g, font, "Interface", left.x, left.y + 2, VenusTheme.TEXT_MUTED)
        VenusDraw.eyebrow(g, font, "Console", right.x, right.y + 2, VenusTheme.TEXT_MUTED)
        uiRows.forEach { renderRow(g, font, it, VenusEffects.uiFont == it.face, mouseX, mouseY) }
        consoleRows.forEach { renderRow(g, font, it, VenusEffects.consoleFont == it.face, mouseX, mouseY) }
        val body = body()
        val noteY = body.y + CAPTION_HEIGHT + maxOf(uiRows.size, consoleRows.size) * ROW_HEIGHT + 6
        VenusDraw.textTruncated(g, font, NOTE, body.x, noteY, body.width, VenusTheme.TEXT_DISABLED, false)
    }

    private fun renderRow(
        g: GuiGraphicsExtractor,
        font: Font,
        row: Row,
        selected: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        val bounds = row.bounds
        val face = row.face
        val hover = hovers.value(face.toString() + face.javaClass.simpleName, bounds.contains(mouseX, mouseY))
        val fill = if (selected) VenusDraw.withAlpha(VenusTheme.ACCENT, 0.12f) else VenusDraw.withAlpha(VenusTheme.HOVER, 0.7f * hover)
        val border = if (selected) VenusDraw.withAlpha(VenusTheme.ACCENT, 0.45f) else 0
        VenusDraw.card(g, bounds, fill, border, VenusTheme.RADIUS)

        val status = status(face, selected)
        val statusWidth = font.width(status)
        val textY = bounds.centerY - font.lineHeight / 2 + 1
        VenusDraw.text(g, font, status, bounds.right - 10 - statusWidth, textY, statusColor(face), false)

        val color = if (selected) VenusTheme.ACCENT else VenusTheme.TEXT
        VenusDraw.textTruncated(
            g,
            font,
            face.label,
            bounds.x + 10,
            textY,
            bounds.right - 10 - statusWidth - 8 - (bounds.x + 10),
            color,
            false,
        )
    }

    private fun status(
        face: FontFile,
        selected: Boolean,
    ): String =
        when (val state = FontDownloads.state(face)) {
            is FontDownloads.State.Downloading -> "${(state.progress * 100).toInt()}%"
            is FontDownloads.State.Failed -> "Retry"
            FontDownloads.State.Missing -> ""
            FontDownloads.State.Ready -> if (selected) "In use" else ""
        }

    private fun statusColor(face: FontFile): Int =
        when (FontDownloads.state(face)) {
            is FontDownloads.State.Failed -> VenusTheme.DANGER
            is FontDownloads.State.Downloading, FontDownloads.State.Missing -> VenusTheme.ACCENT
            FontDownloads.State.Ready -> VenusTheme.TEXT_MUTED
        }

    /** Picking a face uses it at once, downloading it first when needed. */
    override fun mouseClicked(
        mouseX: Int,
        mouseY: Int,
    ): Boolean {
        val row = (uiRows + consoleRows).firstOrNull { it.bounds.contains(mouseX, mouseY) } ?: return false
        when (val face = row.face) {
            is UiFace -> {
                VenusEffects.setUiFont(face)
                // Picking an interface face means using Venus fonts.
                VenusEffects.setFonts(true)
            }
            is ConsoleFace -> VenusEffects.setConsoleFont(face)
        }
        FontDownloads.download(row.face)
        return true
    }

    internal fun uiRowsForTest(): List<Bounds> = uiRows.map { it.bounds }

    internal fun consoleRowsForTest(): List<Bounds> = consoleRows.map { it.bounds }

    private companion object {
        const val WIDTH = 420
        const val ROW_HEIGHT = 24
        const val CAPTION_HEIGHT = 16
        const val NOTE_HEIGHT = 22
        const val COLUMN_GAP = 18
        const val NOTE = "Fonts other than Mona Sans and Neon download when first picked."
    }
}
