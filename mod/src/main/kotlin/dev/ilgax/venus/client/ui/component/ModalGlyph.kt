package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.render.VenusDraw
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The mark at a dialog's top left. Its shape alone says how serious the dialog is, so it reads without
 * colour: an "i" for information, a question mark for a choice, a triangle for a warning and an octagon,
 * like a stop sign, for anything dangerous or permanent. Drawn from pixels, so it stays centred and sharp
 * whatever the font.
 */
enum class ModalGlyph {
    INFO,
    QUESTION,
    WARNING,
    STOP,
    ;

    /** Whether the shape is filled with the dialog's colour, its mark cut out; otherwise it sits on a tinted disc. */
    val filled: Boolean get() = this == WARNING || this == STOP

    companion object {
        fun of(kind: ModalKind): ModalGlyph =
            when (kind) {
                ModalKind.INFO -> INFO
                ModalKind.CONFIRM -> QUESTION
                ModalKind.WARN -> WARNING
                ModalKind.DANGER, ModalKind.IRREVERSIBLE -> STOP
            }

        /** Half the glyph's size: it fits a 14 by 14 square round its centre. */
        const val HALF = 7

        /**
         * Draws [glyph] centred on [cx], [cy]: an outline mark in [color], or a shape filled with [color]
         * whose mark takes [cutout], the colour behind it.
         */
        fun draw(
            g: GuiGraphicsExtractor,
            glyph: ModalGlyph,
            cx: Int,
            cy: Int,
            color: Int,
            cutout: Int,
        ) {
            fun px(
                x: Int,
                y: Int,
                w: Int,
                h: Int,
                c: Int,
            ) = VenusDraw.rect(g, cx + x, cy + y, w, h, c)
            when (glyph) {
                INFO -> {
                    px(-1, -4, 2, 2, color)
                    px(-1, -1, 2, 5, color)
                }
                QUESTION -> {
                    px(-1, -4, 3, 1, color)
                    px(-2, -3, 1, 1, color)
                    px(2, -3, 1, 2, color)
                    px(0, -1, 2, 1, color)
                    px(0, 0, 1, 1, color)
                    px(0, 2, 1, 1, color)
                }
                WARNING -> {
                    // Rows two pixels wider every second row, apex up.
                    for (row in 0 until HALF * 2) {
                        val half = row / 2
                        px(-1 - half, -HALF + row, 2 + half * 2, 1, color)
                    }
                    px(-1, -2, 2, 4, cutout)
                    px(-1, 3, 2, 2, cutout)
                }
                STOP -> {
                    // An octagon: corners cut four pixels deep.
                    for (row in 0 until HALF * 2) {
                        val inset = maxOf(0, 4 - row, row - (HALF * 2 - 5))
                        px(-HALF + inset, -HALF + row, HALF * 2 - inset * 2, 1, color)
                    }
                    px(-4, -1, 8, 2, cutout)
                }
            }
        }
    }
}
