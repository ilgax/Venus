package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.compose.editor.CodeEditorState
import dev.ilgax.venus.client.ui.compose.editor.EditorKeys
import dev.ilgax.venus.client.ui.compose.editor.EditorMetrics
import dev.ilgax.venus.client.ui.compose.editor.Pos
import dev.ilgax.venus.client.ui.compose.editor.SyntaxColors
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusTheme
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The left mouse button, the only one that places the caret. */
private const val EDITOR_LEFT_BUTTON = 0

/**
 * Venus's code editor: [state]'s text drawn in the monospace code font with syntax colours, a line
 * number gutter, the current line, selection and caret. Only the visible lines are drawn. Keys,
 * typing, the mouse and the wheel go to [state] while the editor has focus (a click gives it
 * focus). Give it a size in `mod`; it draws its own focus outline just outside its bounds.
 */
@Composable
fun CodeEditor(
    state: CodeEditorState,
    mod: Mod = Mod,
) {
    val painter = remember(state) { CodeEditorPainter(state) }
    val draw = remember(painter) { { scope: DrawScope -> painter.draw(scope) } }
    val behaviour =
        mod
            .focusable()
            .ownFocusRing()
            .onKey { key, modifiers -> EditorKeys.handle(state, key, modifiers) }
            .onChar { codepoint -> state.typeChar(codepoint) || codepoint >= ' '.code }
            .onMouseDown { x, y, button, modifiers ->
                if (button == EDITOR_LEFT_BUTTON) state.mouseDown(painter.posAt(x, y), modifiers and Keys.MOD_SHIFT != 0)
            }.onDrag { x, y -> state.mouseDrag(painter.posAt(x, y)) }
            .onScroll { dy ->
                val had = state.maxScrollY() > 0
                state.scrollBy(0, (-dy * SCROLL_LINES * painter.lineHeight).roundToInt())
                had
            }
    Canvas(mod = behaviour, onDraw = draw)
}

private const val SCROLL_LINES = 3

/**
 * Draws a [CodeEditorState] and turns pixel positions into text positions, remembering where the
 * text area was put on the last draw. Public for tests and previews.
 */
class CodeEditorPainter(
    private val state: CodeEditorState,
) {
    private var textX = 0
    private var textY = 0

    /** Pixels one line takes in the last draw. */
    var lineHeight: Int = 1
        private set

    /** Width of the line number gutter in the last draw. */
    var gutterWidth: Int = 0
        private set

    /** Lines drawn in the last draw; tests check it stays near the number that fit. */
    var drawnLines: Int = 0
        private set

    /** The text position under the absolute pixel ([x], [y]). */
    fun posAt(
        x: Int,
        y: Int,
    ): Pos = state.posAt(x - textX, y - textY)

    fun draw(scope: DrawScope) {
        val canvas = scope.canvas
        val b = scope.bounds
        val advance = canvas.codeAdvance
        val lh = canvas.codeLineHeight + LINE_SPACING
        lineHeight = lh
        val digits = max(MIN_DIGITS, state.lineCount.toString().length)
        gutterWidth = ceil(digits * advance).toInt() + GUTTER_PAD * 2
        textX = b.x + gutterWidth + TEXT_PAD
        textY = b.y + V_PAD
        val viewWidth = b.right - textX - SCROLLBAR_ROOM
        val viewHeight = b.height - V_PAD * 2
        state.setMetrics(EditorMetrics(advance, lh, viewWidth, viewHeight))

        canvas.box(
            b.x,
            b.y,
            b.width,
            b.height,
            VenusTheme.RADIUS,
            Colors.withAlpha(VenusTheme.BACKGROUND, FRAME_ALPHA),
            border = VenusTheme.BORDER,
        )
        val outline = Colors.withAlpha(VenusTheme.ACCENT, if (scope.focused) FOCUS_ALPHA else IDLE_ALPHA)
        canvas.box(b.x - 2, b.y - 2, b.width + 4, b.height + 4, VenusTheme.RADIUS + 2, 0, 0, outline)

        canvas.pushClip(b.x + 1, b.y + 1, b.width - 2, b.height - 2)
        canvas.box(b.x + 1, b.y + 1, gutterWidth, b.height - 2, 0, Colors.withAlpha(VenusTheme.RAISED, GUTTER_ALPHA))
        canvas.box(b.x + 1 + gutterWidth, b.y + 1, 1, b.height - 2, 0, VenusTheme.BORDER)

        val first = state.scrollY / lh
        val last = min(state.lineCount - 1, (state.scrollY + viewHeight) / lh)
        drawnLines = 0
        for (i in first..last) {
            val y = textY + i * lh - state.scrollY
            if (i == state.head.line && !state.hasSelection) {
                canvas.box(textX - TEXT_PAD + 1, y, b.right - textX + TEXT_PAD - 1, lh, 0, Colors.withAlpha(VenusTheme.TEXT, LINE_ALPHA))
            }
            drawSelection(canvas, i, y, advance, lh)
        }
        canvas.pushClip(textX, b.y + 1, max(0, viewWidth), b.height - 2)
        for (i in first..last) {
            drawLine(canvas, i, textY + i * lh - state.scrollY, advance, viewWidth)
            drawnLines++
        }
        if (scope.focused && state.caretVisible()) {
            val y = textY + state.head.line * lh - state.scrollY
            val x = textX + (state.head.col * advance).roundToInt() - state.scrollX
            canvas.box(x, y, 1, lh, 0, VenusTheme.ACCENT)
        }
        canvas.popClip()
        for (i in first..last) {
            val y = textY + i * lh - state.scrollY
            val label = (i + 1).toString()
            val x = b.x + 1 + GUTTER_PAD + ceil((digits - label.length) * advance).toInt()
            canvas.codeText(label, x, y + LINE_SPACING / 2, if (i == state.head.line) VenusTheme.TEXT_MUTED else VenusTheme.TEXT_DISABLED)
        }
        canvas.popClip()
        val contentHeight = state.lineCount * lh + V_PAD * 2
        if (contentHeight > b.height) canvas.scrollbar(b.x, b.y, b.width, b.height, state.scrollY, contentHeight)
    }

    private fun drawSelection(
        canvas: NodeCanvas,
        index: Int,
        y: Int,
        advance: Float,
        lh: Int,
    ) {
        if (!state.hasSelection) return
        val s = state.selectionStart
        val e = state.selectionEnd
        if (index < s.line || index > e.line) return
        val from = if (index == s.line) s.col else 0
        val to = if (index == e.line) e.col else state.line(index).length
        // A selected line break shows as one extra blank column.
        val columns = to - from + if (index < e.line) 1 else 0
        if (columns <= 0) return
        val x = textX + (from * advance).roundToInt() - state.scrollX
        canvas.box(x, y, (columns * advance).roundToInt(), lh, 0, Colors.withAlpha(VenusTheme.ACCENT, SELECTION_ALPHA))
    }

    private fun drawLine(
        canvas: NodeCanvas,
        index: Int,
        y: Int,
        advance: Float,
        viewWidth: Int,
    ) {
        val line = state.line(index)
        if (line.isEmpty()) return
        val firstCol = max(0, (state.scrollX / advance).toInt() - 1)
        val lastCol = ceil((state.scrollX + viewWidth) / advance).toInt() + 1
        for (token in state.tokens(index)) {
            val from = max(token.start, firstCol)
            val to = min(token.end, lastCol)
            if (from >= to) continue
            val piece = line.substring(from, to).replace('\t', ' ')
            if (piece.isBlank()) continue
            canvas.codeText(
                piece,
                textX + (from * advance).roundToInt() - state.scrollX,
                y + LINE_SPACING / 2,
                SyntaxColors.color(token.kind),
            )
        }
    }

    private companion object {
        const val LINE_SPACING = Space.XXS
        const val MIN_DIGITS = 2
        const val GUTTER_PAD = Space.XS
        const val TEXT_PAD = Space.XS
        const val V_PAD = Space.XXS
        const val SCROLLBAR_ROOM = 8
        const val FRAME_ALPHA = 0.55f
        const val GUTTER_ALPHA = 0.5f
        const val LINE_ALPHA = 0.05f
        const val SELECTION_ALPHA = 0.3f
        const val FOCUS_ALPHA = 0.45f
        const val IDLE_ALPHA = 0.12f
    }
}
