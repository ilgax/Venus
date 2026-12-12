package dev.ilgax.venus.client.ui.compose.editor

/** A place in the text: [line] and [col] both count from zero; [col] is a character index in the line. */
data class Pos(
    val line: Int,
    val col: Int,
) : Comparable<Pos> {
    override fun compareTo(other: Pos): Int = if (line != other.line) line.compareTo(other.line) else col.compareTo(other.col)
}

/** Where the editor reads and writes the system clipboard; tests use a fake. */
interface EditorClipboard {
    fun read(): String

    fun write(text: String)

    /** A clipboard that holds nothing and forgets what it is given. */
    object None : EditorClipboard {
        override fun read(): String = ""

        override fun write(text: String) {}
    }
}

/** What kind of change an [Edit] is, which decides whether the next one may join its undo group. */
internal enum class EditKind { TYPING, NEWLINE, BACKSPACE, DELETE, OTHER }

/**
 * One undoable change: the text at [start] that was [removed] and what replaced it ([inserted]),
 * with the selection before and after. Typing, backspace and delete grow the last edit in place
 * (see `CodeEditorState`), so one undo step reverts a whole run of keystrokes.
 */
internal class Edit(
    var start: Pos,
    var removed: String,
    var inserted: String,
    val kind: EditKind,
    val anchorBefore: Pos,
    val headBefore: Pos,
    var anchorAfter: Pos,
    var headAfter: Pos,
    var timeMs: Long,
)

/** Letters, digits and underscore make a word; whitespace and punctuation are runs of their own. */
internal object CharClass {
    const val SPACE = 0
    const val WORD = 1
    const val OTHER = 2

    fun of(c: Char): Int =
        when {
            c.isWhitespace() -> SPACE
            c.isLetterOrDigit() || c == '_' -> WORD
            else -> OTHER
        }
}

/** Counts the characters a text of [lines] has when joined with newlines. */
internal fun joinedLength(lines: List<String>): Int = lines.sumOf { it.length } + lines.size - 1
