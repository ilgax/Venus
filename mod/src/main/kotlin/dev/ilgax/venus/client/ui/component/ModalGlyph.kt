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

    /** One rectangle of a glyph, relative to its centre; [cutout] ones take the colour behind the glyph. */
    data class Px(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val cutout: Boolean = false,
    )

    /** The rectangles that make the glyph, in drawing order. */
    val pixels: List<Px> by lazy { shape(this) }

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

        /** Draws [glyph] centred on [cx], [cy] in [color], its mark cut out in [cutout]. */
        fun draw(
            g: GuiGraphicsExtractor,
            glyph: ModalGlyph,
            cx: Int,
            cy: Int,
            color: Int,
            cutout: Int,
        ) {
            for (p in glyph.pixels) VenusDraw.rect(g, cx + p.x, cy + p.y, p.w, p.h, if (p.cutout) cutout else color)
        }

        private fun shape(glyph: ModalGlyph): List<Px> =
            buildList {
                when (glyph) {
                    INFO -> {
                        add(Px(-1, -4, 2, 2))
                        add(Px(-1, -1, 2, 5))
                    }
                    QUESTION -> {
                        add(Px(-1, -4, 3, 1))
                        add(Px(-2, -3, 1, 1))
                        add(Px(2, -3, 1, 2))
                        add(Px(0, -1, 2, 1))
                        add(Px(0, 0, 1, 1))
                        add(Px(0, 2, 1, 1))
                    }
                    WARNING -> {
                        // Rows two pixels wider every second row, apex up.
                        for (row in 0 until HALF * 2) {
                            val half = row / 2
                            add(Px(-1 - half, -HALF + row, 2 + half * 2, 1))
                        }
                        add(Px(-1, -2, 2, 4, cutout = true))
                        add(Px(-1, 3, 2, 2, cutout = true))
                    }
                    STOP -> {
                        // An octagon: corners cut four pixels deep.
                        for (row in 0 until HALF * 2) {
                            val inset = maxOf(0, 4 - row, row - (HALF * 2 - 5))
                            add(Px(-HALF + inset, -HALF + row, HALF * 2 - inset * 2, 1))
                        }
                        add(Px(-4, -1, 8, 2, cutout = true))
                    }
                }
            }
    }
}
