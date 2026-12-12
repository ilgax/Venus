package dev.ilgax.venus.client.ui.compose.editor

import kotlin.math.max
import kotlin.math.min

/** Metrics the view reports so the state can keep the caret visible and size a page. */
class EditorMetrics(
    /** Pixels one character advances. */
    val charWidth: Float,
    /** Pixels one line takes, with its spacing. */
    val lineHeight: Int,
    /** Width of the text area (without the gutter and scrollbar) in pixels. */
    val viewWidth: Int,
    /** Height of the text area in pixels. */
    val viewHeight: Int,
)

/**
 * The text and cursor of Venus's code editor, with no Minecraft in it: lines of text, a caret and
 * selection ([anchor] to [head]), editing, undo, the clipboard, mouse selection and scroll.
 *
 * Text is held as lines, always at least one. [load] takes text with any line endings and
 * remembers whether the file used CRLF, which [text] gives back. [maxChars] and [maxLines] cap the
 * text like the Minecraft editor's limits: an insert that would pass them is cut short.
 *
 * Typing, backspace and delete coalesce into one undo step while they continue where the last one
 * stopped within [GROUP_MS]; moving the caret, a newline, a paste or a different kind of edit ends the group.
 */
class CodeEditorState(
    private val maxChars: Int = Int.MAX_VALUE,
    private val maxLines: Int = Int.MAX_VALUE,
    var clipboard: EditorClipboard = EditorClipboard.None,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lines = ArrayList<String>().apply { add("") }

    /** Where selecting started; equals [head] when nothing is selected. */
    var anchor: Pos = Pos(0, 0)
        private set

    /** The caret, the moving end of the selection. */
    var head: Pos = Pos(0, 0)
        private set

    var language: SyntaxLanguage = SyntaxLanguage.PLAIN
        private set
    private var cache = LineTokenCache(SyntaxLanguage.PLAIN)

    /** Spaces a Tab key press moves by (the language's, or what the loaded text uses). */
    var indentWidth: Int = SyntaxLanguage.PLAIN.indent
        private set

    /** Whether the loaded text used CRLF line endings; [text] writes them back. */
    var crlf: Boolean = false
        private set

    /** Pixels scrolled right and down. */
    var scrollX: Int = 0
    var scrollY: Int = 0

    var metrics: EditorMetrics? = null
        private set

    private var characters = 0
    private var desiredCol = -1
    private var lastActivity = 0L
    private val undoStack = ArrayList<Edit>()
    private val redoStack = ArrayList<Edit>()
    private var savedTop: Edit? = null
    private var groupOpen = false
    private var longest = 0
    private var longestStale = true
    private var revealPending = false

    // Mouse selection in progress.
    private var clicks = 0
    private var lastClickAt = 0L
    private var lastClickPos: Pos? = null
    private var dragMode = 0
    private var dragFrom = Pos(0, 0)
    private var dragTo = Pos(0, 0)

    // ---- Reading ----

    val lineCount: Int get() = lines.size

    /** Characters in the text, counting one for each line break. */
    val charCount: Int get() = characters

    fun line(index: Int): String = lines[index]

    /** The whole text, with CRLF endings when the loaded text had them. */
    val text: String get() = lines.joinToString(if (crlf) "\r\n" else "\n")

    /** The text changed since [load] or [markClean] (and is not back at that state through undo). */
    val dirty: Boolean get() = undoStack.lastOrNull() !== savedTop

    val hasSelection: Boolean get() = anchor != head
    val selectionStart: Pos get() = minOf(anchor, head)
    val selectionEnd: Pos get() = maxOf(anchor, head)

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** The selected text, with `\n` between lines. */
    fun selectedText(): String = textBetween(selectionStart, selectionEnd)

    /** The length of the longest line, for sizing the horizontal scroll. */
    fun longestLine(): Int {
        if (longestStale) {
            longest = lines.maxOf { it.length }
            longestStale = false
        }
        return longest
    }

    /** The tokens of line [index], coloured by the current [language]. */
    fun tokens(index: Int): List<Token> = cache.tokens(index, lines)

    /** The caret blinks: shown for half a second after any activity, then hidden, and so on. */
    fun caretVisible(): Boolean = ((clock() - lastActivity) / BLINK_MS) % 2 == 0L

    // ---- Loading ----

    /** Replaces everything with [content] (line endings are normalised) and clears undo and the dirty flag. */
    fun load(
        content: String,
        language: SyntaxLanguage = SyntaxLanguage.PLAIN,
    ) {
        val crlfCount = Regex("\r\n").findAll(content).count()
        val lfCount = content.count { it == '\n' }
        crlf = crlfCount * 2 > lfCount
        val normal = normalise(content)
        lines.clear()
        lines.addAll(normal.split('\n'))
        characters = joinedLength(lines)
        this.language = language
        cache = LineTokenCache(language)
        indentWidth = detectIndent(language)
        anchor = Pos(0, 0)
        head = Pos(0, 0)
        scrollX = 0
        scrollY = 0
        desiredCol = -1
        undoStack.clear()
        redoStack.clear()
        savedTop = null
        groupOpen = false
        longestStale = true
        touch()
    }

    /** Declares the current text as the saved one: [dirty] turns false until the next change. */
    fun markClean() {
        savedTop = undoStack.lastOrNull()
        groupOpen = false
    }

    private fun detectIndent(language: SyntaxLanguage): Int {
        var smallest = Int.MAX_VALUE
        for (i in 0 until min(lines.size, INDENT_SCAN_LINES)) {
            val line = lines[i]
            val spaces = line.takeWhile { it == ' ' }.length
            if (spaces > 0 && spaces < line.length && spaces < smallest) smallest = spaces
        }
        return if (smallest in 2..8) smallest else language.indent
    }

    // ---- Viewport ----

    /** The view reports its size and the font's advance; clamps the scroll and applies a pending reveal. */
    fun setMetrics(metrics: EditorMetrics) {
        this.metrics = metrics
        if (revealPending) revealCaret()
        clampScroll()
    }

    /** Lines that fit in the view, at least one. */
    fun pageLines(): Int = max(1, (metrics?.let { it.viewHeight / it.lineHeight } ?: DEFAULT_PAGE_LINES) - 1)

    fun maxScrollY(): Int = metrics?.let { max(0, lines.size * it.lineHeight - it.viewHeight) } ?: 0

    fun maxScrollX(): Int = metrics?.let { max(0, ((longestLine() + 1) * it.charWidth).toInt() - it.viewWidth) } ?: 0

    private fun clampScroll() {
        scrollY = scrollY.coerceIn(0, maxScrollY())
        scrollX = scrollX.coerceIn(0, maxScrollX())
    }

    /** Scrolls by pixels, within the text. */
    fun scrollBy(
        dx: Int,
        dy: Int,
    ) {
        scrollX = (scrollX + dx).coerceIn(0, maxScrollX())
        scrollY = (scrollY + dy).coerceIn(0, maxScrollY())
    }

    /** Scrolls the least that brings the caret into view; waits for [setMetrics] when the size is not known yet. */
    fun revealCaret() {
        val m = metrics
        if (m == null) {
            revealPending = true
            return
        }
        revealPending = false
        val top = head.line * m.lineHeight
        if (top < scrollY) {
            scrollY = top
        } else if (top + m.lineHeight > scrollY + m.viewHeight) {
            scrollY = top + m.lineHeight - m.viewHeight
        }
        val left = (head.col * m.charWidth).toInt()
        val right = ((head.col + 1) * m.charWidth).toInt()
        if (left < scrollX) {
            scrollX = max(0, left - m.viewWidth / 4)
        } else if (right > scrollX + m.viewWidth) {
            scrollX = right - m.viewWidth + m.viewWidth / 4
        }
        clampScroll()
    }

    /** Restarts the caret blink, as any activity does. */
    fun touch() {
        lastActivity = clock()
    }

    // ---- Moving the caret ----

    private fun moveTo(
        pos: Pos,
        extend: Boolean,
        keepDesired: Boolean = false,
    ) {
        head = pos
        if (!extend) anchor = pos
        if (!keepDesired) desiredCol = -1
        groupOpen = false
        touch()
        revealCaret()
    }

    private fun clamp(pos: Pos): Pos {
        val line = pos.line.coerceIn(0, lines.size - 1)
        return Pos(line, pos.col.coerceIn(0, lines[line].length))
    }

    /** Puts the caret at [pos] (clamped); with [extend] the anchor stays. */
    fun setCaret(
        pos: Pos,
        extend: Boolean = false,
    ) = moveTo(clamp(pos), extend)

    fun moveLeft(
        extend: Boolean = false,
        word: Boolean = false,
    ) {
        if (!extend && hasSelection) return moveTo(selectionStart, false)
        moveTo(if (word) wordLeft(head) else charLeft(head), extend)
    }

    fun moveRight(
        extend: Boolean = false,
        word: Boolean = false,
    ) {
        if (!extend && hasSelection) return moveTo(selectionEnd, false)
        moveTo(if (word) wordRight(head) else charRight(head), extend)
    }

    fun moveUp(
        extend: Boolean = false,
        by: Int = 1,
    ) = moveVertical(-by, extend)

    fun moveDown(
        extend: Boolean = false,
        by: Int = 1,
    ) = moveVertical(by, extend)

    private fun moveVertical(
        delta: Int,
        extend: Boolean,
    ) {
        val wanted = if (desiredCol >= 0) desiredCol else head.col
        val line = head.line + delta
        val target =
            when {
                line < 0 -> Pos(0, 0)
                line >= lines.size -> Pos(lines.size - 1, lines.last().length)
                else -> Pos(line, min(wanted, lines[line].length))
            }
        moveTo(target, extend, keepDesired = true)
        desiredCol = wanted
    }

    fun pageUp(extend: Boolean = false) {
        val before = scrollY
        moveVertical(-pageLines(), extend)
        metrics?.let { scrollY = (before - pageLines() * it.lineHeight).coerceIn(0, maxScrollY()) }
        revealCaret()
    }

    fun pageDown(extend: Boolean = false) {
        val before = scrollY
        moveVertical(pageLines(), extend)
        metrics?.let { scrollY = (before + pageLines() * it.lineHeight).coerceIn(0, maxScrollY()) }
        revealCaret()
    }

    /** Home: to the first non-blank character, or to the line start when already there. */
    fun home(extend: Boolean = false) {
        val line = lines[head.line]
        val first = line.indexOfFirst { it != ' ' && it != '\t' }.let { if (it < 0) line.length else it }
        moveTo(Pos(head.line, if (head.col == first) 0 else first), extend)
    }

    fun end(extend: Boolean = false) = moveTo(Pos(head.line, lines[head.line].length), extend)

    fun documentStart(extend: Boolean = false) = moveTo(Pos(0, 0), extend)

    fun documentEnd(extend: Boolean = false) = moveTo(Pos(lines.size - 1, lines.last().length), extend)

    fun selectAll() {
        anchor = Pos(0, 0)
        moveTo(Pos(lines.size - 1, lines.last().length), true)
    }

    private fun charLeft(p: Pos): Pos =
        when {
            p.col > 0 -> Pos(p.line, p.col - 1)
            p.line > 0 -> Pos(p.line - 1, lines[p.line - 1].length)
            else -> p
        }

    private fun charRight(p: Pos): Pos =
        when {
            p.col < lines[p.line].length -> Pos(p.line, p.col + 1)
            p.line < lines.size - 1 -> Pos(p.line + 1, 0)
            else -> p
        }

    /** Start of the word before [p]: skips blanks, then one run of letters or of punctuation. */
    fun wordLeft(p: Pos): Pos {
        if (p.col == 0) return charLeft(p)
        val line = lines[p.line]
        var i = p.col
        while (i > 0 && CharClass.of(line[i - 1]) == CharClass.SPACE) i--
        if (i > 0) {
            val kind = CharClass.of(line[i - 1])
            while (i > 0 && CharClass.of(line[i - 1]) == kind) i--
        }
        return Pos(p.line, i)
    }

    /** End of the word after [p]: skips one run of letters or of punctuation, then blanks. */
    fun wordRight(p: Pos): Pos {
        val line = lines[p.line]
        if (p.col >= line.length) return charRight(p)
        var i = p.col
        val kind = CharClass.of(line[i])
        if (kind != CharClass.SPACE) while (i < line.length && CharClass.of(line[i]) == kind) i++
        while (i < line.length && CharClass.of(line[i]) == CharClass.SPACE) i++
        return Pos(p.line, i)
    }

    // ---- Editing ----

    /** Types one character: control characters are ignored. Returns whether the text changed. */
    fun typeChar(codepoint: Int): Boolean {
        if (codepoint < ' '.code || codepoint == DEL) return false
        return replaceSelection(String(Character.toChars(codepoint)), EditKind.TYPING)
    }

    /** Inserts [text] (a paste): line endings are normalised and the selection is replaced. */
    fun insert(text: String): Boolean = replaceSelection(normalise(text), EditKind.OTHER)

    /** Enter: a line break that keeps the indentation of the current line. */
    fun newline(): Boolean {
        val start = selectionStart
        val lead = lines[start.line].take(start.col).takeWhile { it == ' ' || it == '\t' }
        return replaceSelection("\n$lead", EditKind.NEWLINE)
    }

    /** Backspace: the selection, else the character before the caret (the word with [word]). */
    fun backspace(word: Boolean = false): Boolean {
        if (hasSelection) return replaceSelection("", EditKind.BACKSPACE)
        val from = if (word) wordLeft(head) else charLeft(head)
        if (from == head) return false
        return replace(from, head, "", EditKind.BACKSPACE)
    }

    /** Delete: the selection, else the character after the caret (the word with [word]). */
    fun delete(word: Boolean = false): Boolean {
        if (hasSelection) return replaceSelection("", EditKind.DELETE)
        val to = if (word) wordRight(head) else charRight(head)
        if (to == head) return false
        return replace(head, to, "", EditKind.DELETE)
    }

    /** Tab: indents the selected lines, or inserts spaces up to the next multiple of [indentWidth]. */
    fun tab(): Boolean {
        if (hasSelection && selectionStart.line != selectionEnd.line) return shiftLines(indent = true)
        val col = selectionStart.col
        return replaceSelection(" ".repeat(indentWidth - col % indentWidth), EditKind.OTHER)
    }

    /** Shift+Tab: takes one indent off the selected lines (or the caret's line). */
    fun backtab(): Boolean = shiftLines(indent = false)

    private fun shiftLines(indent: Boolean): Boolean {
        val s = selectionStart
        val e = selectionEnd
        // A selection ending at the very start of a line does not include that line.
        val last = if (hasSelection && e.col == 0 && e.line > s.line) e.line - 1 else e.line
        val unit = " ".repeat(indentWidth)
        val rebuilt = ArrayList<String>()
        val widths = ArrayList<Int>()
        for (i in s.line..last) {
            val line = lines[i]
            if (indent) {
                if (line.isEmpty()) {
                    rebuilt += line
                    widths += 0
                } else {
                    rebuilt += unit + line
                    widths += indentWidth
                }
            } else {
                val cut =
                    when {
                        line.startsWith("\t") -> 1
                        else -> min(indentWidth, line.takeWhile { it == ' ' }.length)
                    }
                rebuilt += line.substring(cut)
                widths += -cut
            }
        }
        val from = Pos(s.line, 0)
        val to = Pos(last, lines[last].length)
        if (rebuilt.joinToString("\n") == textBetween(from, to)) return false
        val aWidth = widths[anchor.line.coerceIn(s.line, last) - s.line]
        val hWidth = widths[head.line.coerceIn(s.line, last) - s.line]
        // A caret at the very start of a line stays there when indenting.
        val newAnchor = Pos(anchor.line, if (indent && anchor.col == 0) 0 else max(0, anchor.col + aWidth))
        val newHead = Pos(head.line, if (indent && head.col == 0) 0 else max(0, head.col + hWidth))
        val applied = replace(from, to, rebuilt.joinToString("\n"), EditKind.OTHER)
        if (applied) {
            anchor = clamp(newAnchor)
            head = clamp(newHead)
            undoStack.last().anchorAfter = anchor
            undoStack.last().headAfter = head
        }
        return applied
    }

    private fun replaceSelection(
        text: String,
        kind: EditKind,
    ): Boolean = replace(selectionStart, selectionEnd, text, kind)

    /**
     * Replaces `from` until `to` with [text], cutting [text] to fit the limits. Records the undo
     * step (growing the last one for runs of typing and deleting) and puts the caret after the new text.
     */
    private fun replace(
        from: Pos,
        to: Pos,
        text: String,
        kind: EditKind,
    ): Boolean {
        val removed = textBetween(from, to)
        val fitted = fit(text, removed)
        if (removed.isEmpty() && fitted.isEmpty()) return false
        val edit = Edit(from, removed, fitted, kind, anchor, head, anchor, head, clock())
        val after = apply(from, removed, fitted)
        edit.anchorAfter = after
        edit.headAfter = after
        anchor = after
        head = after
        record(edit)
        desiredCol = -1
        touch()
        revealCaret()
        return true
    }

    /** [text] cut so that replacing [removed] with it keeps the text within the limits. */
    private fun fit(
        text: String,
        removed: String,
    ): String {
        if (text.isEmpty()) return text
        val removedBreaks = removed.count { it == '\n' }
        var room = maxChars - (characters - removed.length)
        val lineRoom = maxLines - (lines.size - removedBreaks)
        if (room >= text.length && text.count { it == '\n' } <= lineRoom) return text
        var breaks = 0
        val out = StringBuilder()
        for (c in text) {
            if (room <= 0) break
            if (c == '\n') {
                if (breaks >= lineRoom) break
                breaks++
            }
            out.append(c)
            room--
        }
        return out.toString()
    }

    /** Raw replace of the text starting at [start]: [removed] goes out, [inserted] comes in. Returns the end of the new text. */
    private fun apply(
        start: Pos,
        removed: String,
        inserted: String,
    ): Pos {
        val end = advance(start, removed)
        val tail = lines[end.line].substring(end.col)
        val head = lines[start.line].substring(0, start.col)
        val parts = (head + inserted + tail).split('\n')
        val removedLines = end.line - start.line + 1
        for (k in 0 until removedLines) lines.removeAt(start.line)
        lines.addAll(start.line, parts)
        cache.replaced(start.line, removedLines, parts.size)
        characters += inserted.length - removed.length
        longestStale = true
        val last = parts.size - 1
        return if (last == 0) Pos(start.line, start.col + inserted.length) else Pos(start.line + last, parts[last].length - tail.length)
    }

    /** The position reached by walking [text] from [from]. */
    private fun advance(
        from: Pos,
        text: String,
    ): Pos {
        val breaks = text.count { it == '\n' }
        return if (breaks ==
            0
        ) {
            Pos(from.line, from.col + text.length)
        } else {
            Pos(from.line + breaks, text.length - text.lastIndexOf('\n') - 1)
        }
    }

    private fun textBetween(
        from: Pos,
        to: Pos,
    ): String {
        if (from == to) return ""
        if (from.line == to.line) return lines[from.line].substring(from.col, to.col)
        val sb = StringBuilder(lines[from.line].substring(from.col))
        for (i in from.line + 1 until to.line) sb.append('\n').append(lines[i])
        sb.append('\n').append(lines[to.line], 0, to.col)
        return sb.toString()
    }

    private fun normalise(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n')

    // ---- Undo ----

    private fun record(edit: Edit) {
        redoStack.clear()
        val last = undoStack.lastOrNull()
        if (groupOpen && last != null && merge(last, edit)) {
            last.timeMs = edit.timeMs
            return
        }
        undoStack.add(edit)
        if (undoStack.size > MAX_UNDO) undoStack.removeAt(0)
        // Only typing and deleting runs can grow; a selection-replacing edit starts a run its typing continues.
        groupOpen = edit.kind == EditKind.TYPING || edit.kind == EditKind.BACKSPACE || edit.kind == EditKind.DELETE
    }

    private fun merge(
        last: Edit,
        edit: Edit,
    ): Boolean {
        if (last.kind != edit.kind || edit.timeMs - last.timeMs > GROUP_MS || last === savedTop) return false
        val lastEnd = advance(last.start, last.inserted)
        return when (edit.kind) {
            EditKind.TYPING -> {
                if (edit.removed.isNotEmpty() || edit.start != lastEnd) return false
                last.inserted += edit.inserted
                last.anchorAfter = edit.anchorAfter
                last.headAfter = edit.headAfter
                true
            }
            EditKind.BACKSPACE -> {
                if (edit.inserted.isNotEmpty() ||
                    last.inserted.isNotEmpty() ||
                    advance(edit.start, edit.removed) != last.start
                ) {
                    return false
                }
                last.removed = edit.removed + last.removed
                last.start = edit.start
                last.anchorAfter = edit.anchorAfter
                last.headAfter = edit.headAfter
                true
            }
            EditKind.DELETE -> {
                if (edit.inserted.isNotEmpty() || last.inserted.isNotEmpty() || edit.start != last.start) return false
                last.removed += edit.removed
                true
            }
            else -> false
        }
    }

    fun undo(): Boolean {
        val edit = undoStack.removeLastOrNull() ?: return false
        apply(edit.start, edit.inserted, edit.removed)
        redoStack.add(edit)
        anchor = clamp(edit.anchorBefore)
        head = clamp(edit.headBefore)
        afterHistory()
        return true
    }

    fun redo(): Boolean {
        val edit = redoStack.removeLastOrNull() ?: return false
        apply(edit.start, edit.removed, edit.inserted)
        undoStack.add(edit)
        anchor = clamp(edit.anchorAfter)
        head = clamp(edit.headAfter)
        afterHistory()
        return true
    }

    private fun afterHistory() {
        groupOpen = false
        desiredCol = -1
        touch()
        revealCaret()
    }

    // ---- Clipboard ----

    /** Copies the selection; false when nothing is selected. */
    fun copy(): Boolean {
        if (!hasSelection) return false
        clipboard.write(selectedText())
        return true
    }

    fun cut(): Boolean {
        if (!copy()) return false
        return replaceSelection("", EditKind.OTHER)
    }

    fun paste(): Boolean {
        val text = clipboard.read()
        return text.isNotEmpty() && insert(text)
    }

    // ---- Mouse ----

    /**
     * A press at [pos]: places the caret, or with [extend] (Shift) moves the head. A second press in
     * the same place within [CLICK_MS] selects the word, a third the line.
     */
    fun mouseDown(
        pos: Pos,
        extend: Boolean,
    ) {
        val p = clamp(pos)
        val now = clock()
        clicks = if (lastClickPos == p && now - lastClickAt <= CLICK_MS) clicks % 3 + 1 else 1
        lastClickAt = now
        lastClickPos = p
        dragMode = if (extend) 0 else clicks
        when {
            extend -> moveTo(p, true)
            clicks == 1 -> {
                moveTo(p, false)
                dragFrom = p
                dragTo = p
            }
            clicks == 2 -> {
                val (s, e) = wordAt(p)
                dragFrom = s
                dragTo = e
                anchor = s
                moveTo(e, true)
            }
            else -> {
                dragFrom = Pos(p.line, 0)
                dragTo = lineEndIncludingBreak(p.line)
                anchor = dragFrom
                moveTo(dragTo, true)
            }
        }
    }

    /** The pointer moved to [pos] with the button held: extends the selection by character, word or line. */
    fun mouseDrag(pos: Pos) {
        val p = clamp(pos)
        when (dragMode) {
            2 -> {
                val (s, e) = wordAt(p)
                if (p < dragFrom) extendTo(dragTo, s) else extendTo(dragFrom, e)
            }
            3 -> if (p.line < dragFrom.line) extendTo(dragTo, Pos(p.line, 0)) else extendTo(dragFrom, lineEndIncludingBreak(p.line))
            else -> moveTo(p, true)
        }
    }

    private fun extendTo(
        from: Pos,
        to: Pos,
    ) {
        anchor = from
        moveTo(to, true)
    }

    private fun lineEndIncludingBreak(line: Int): Pos = if (line < lines.size - 1) Pos(line + 1, 0) else Pos(line, lines[line].length)

    /** The start and end of the word (or run of blanks or punctuation) at [p]. */
    fun wordAt(p: Pos): Pair<Pos, Pos> {
        val line = lines[p.line]
        if (line.isEmpty()) return p to p
        val at = if (p.col >= line.length) line.length - 1 else p.col
        val kind = CharClass.of(line[at])
        var s = at
        var e = at + 1
        while (s > 0 && CharClass.of(line[s - 1]) == kind) s--
        while (e < line.length && CharClass.of(line[e]) == kind) e++
        return Pos(p.line, s) to Pos(p.line, e)
    }

    /** Selects the whole line [line], keeping the caret at its end. */
    fun selectLine(line: Int) {
        val l = line.coerceIn(0, lines.size - 1)
        anchor = Pos(l, 0)
        moveTo(lineEndIncludingBreak(l), true)
    }

    /** The character position under pixel offset [x] and [y] inside the text area (scroll included in [scrollX]/[scrollY]). */
    fun posAt(
        x: Int,
        y: Int,
    ): Pos {
        val m = metrics ?: return head
        val line = ((y + scrollY) / m.lineHeight).coerceIn(0, lines.size - 1)
        val col = Math.round((x + scrollX) / m.charWidth).coerceIn(0, lines[line].length)
        return Pos(line, col)
    }

    companion object {
        /** Typing within this long of the last keystroke joins its undo step. */
        const val GROUP_MS = 1000L

        /** Presses this close together count as a double or triple click. */
        const val CLICK_MS = 400L

        /** Half a blink: how long the caret is on, then off. */
        const val BLINK_MS = 530L

        private const val MAX_UNDO = 1000
        private const val INDENT_SCAN_LINES = 200
        private const val DEFAULT_PAGE_LINES = 20
        private const val DEL = 127
    }
}
