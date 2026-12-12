package dev.ilgax.venus.client.ui.compose.editor

import dev.ilgax.venus.client.ui.component.ConsoleLineParser

/** What a stretch of a line is, for colouring; see `SyntaxColors` for the colours. */
enum class TokenKind {
    TEXT,
    KEY,
    STRING,
    NUMBER,
    BOOLEAN,
    NULL,
    COMMENT,
    PUNCTUATION,
    SECTION,
    TIMESTAMP,
    LEVEL_INFO,
    LEVEL_WARN,
    LEVEL_ERROR,
    LEVEL_DEBUG,
}

/** The characters `start` until `end` of a line, of one [kind]. */
data class Token(
    val start: Int,
    val end: Int,
    val kind: TokenKind,
)

/** One tokenized line and the state the next line starts in (see [SyntaxLanguage.tokenize]). */
class LineTokens(
    val tokens: List<Token>,
    val endState: Int = 0,
)

/**
 * The languages the editor colours. [tokenize] is a small hand-written scanner over one line; a
 * language with [stateful] lines (a multi-line string, a stack trace) passes a number to the next
 * line through [LineTokens.endState]. The tokens always cover the whole line with no gaps (plain
 * stretches are [TokenKind.TEXT]).
 */
enum class SyntaxLanguage(
    val label: String,
    val indent: Int,
    val stateful: Boolean = false,
) {
    PLAIN("Plain text", 4),
    YAML("YAML", 2),
    JSON("JSON", 2),
    PROPERTIES("Properties", 4),
    TOML("TOML", 4, stateful = true),
    LOG("Log", 4, stateful = true),
    ;

    /** Tokenizes [line], which starts in [state] (0 at the first line and after plain lines). */
    fun tokenize(
        line: String,
        state: Int = 0,
    ): LineTokens =
        when (this) {
            PLAIN -> LineTokens(if (line.isEmpty()) emptyList() else listOf(Token(0, line.length, TokenKind.TEXT)))
            YAML -> LineTokens(YamlTokenizer.tokenize(line))
            JSON -> LineTokens(JsonTokenizer.tokenize(line))
            PROPERTIES -> LineTokens(PropertiesTokenizer.tokenize(line))
            TOML -> TomlTokenizer.tokenize(line, state)
            LOG -> LogTokenizer.tokenize(line, state)
        }

    companion object {
        /** The language for a file called [name] (a path works too), chosen by its extension. */
        fun forFileName(name: String): SyntaxLanguage {
            val file = name.substringAfterLast('/').substringAfterLast('\\').lowercase()
            val ext = file.substringAfterLast('.', "")
            return when (ext) {
                "yml", "yaml" -> YAML
                "json", "json5", "jsonc", "mcmeta" -> JSON
                "properties", "cfg", "conf", "ini" -> PROPERTIES
                "toml" -> TOML
                "log" -> LOG
                else -> PLAIN
            }
        }
    }
}

/** Collects tokens in order and fills the gaps between them with [TokenKind.TEXT]; adjacent tokens of one kind merge. */
internal class TokenBuilder(
    private val length: Int,
) {
    private val out = ArrayList<Token>()
    private var pos = 0

    /** Marks `from` until `to` as [kind]; anything before [from] not yet covered becomes plain text. */
    fun add(
        from: Int,
        to: Int,
        kind: TokenKind,
    ) {
        val end = to.coerceAtMost(length)
        val start = from.coerceAtLeast(pos)
        if (start >= end) return
        if (start > pos) push(pos, start, TokenKind.TEXT)
        push(start, end, kind)
        pos = end
    }

    private fun push(
        from: Int,
        to: Int,
        kind: TokenKind,
    ) {
        val last = out.lastOrNull()
        if (last != null &&
            last.kind == kind &&
            last.end == from
        ) {
            out[out.lastIndex] = Token(last.start, to, kind)
        } else {
            out += Token(from, to, kind)
        }
    }

    fun build(): List<Token> {
        if (pos < length) push(pos, length, TokenKind.TEXT)
        return out
    }
}

/** Pieces the tokenizers share. */
internal object Scan {
    private val NUMBER =
        Regex("""[-+]?(?:0[xX][0-9a-fA-F_]+|0[oO][0-7_]+|0[bB][01_]+|(?:\d[\d_]*)(?:\.\d[\d_]*)?(?:[eE][-+]?\d+)?|\.\d+|inf|nan)""")
    private val DATE =
        Regex("""\d{4}-\d{2}-\d{2}(?:[Tt ]\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:[Zz]|[-+]\d{2}:\d{2})?)?|\d{2}:\d{2}:\d{2}(?:\.\d+)?""")

    fun isNumber(word: String): Boolean = word.isNotEmpty() && (NUMBER.matches(word) || DATE.matches(word))

    fun isBoolean(word: String): Boolean = word.equals("true", true) || word.equals("false", true)

    /** What a bare word is when it is not a key: number, boolean, null, or [fallback]. */
    fun classify(
        word: String,
        fallback: TokenKind,
        nullWords: Set<String> = setOf("null"),
    ): TokenKind =
        when {
            isNumber(word) -> TokenKind.NUMBER
            isBoolean(word) -> TokenKind.BOOLEAN
            word in nullWords -> TokenKind.NULL
            else -> fallback
        }

    /**
     * End (exclusive) of the string that opens with [quote] at [start]: just past the closing quote,
     * skipping `\` escapes when [escapes] is on, or the end of the line when it is not closed.
     */
    fun stringEnd(
        line: String,
        start: Int,
        quote: Char,
        escapes: Boolean = true,
    ): Int {
        var i = start + 1
        while (i < line.length) {
            val c = line[i]
            if (escapes && c == '\\') {
                i += 2
                continue
            }
            if (c == quote) return i + 1
            i++
        }
        return line.length
    }

    fun skipSpaces(
        line: String,
        from: Int,
    ): Int {
        var i = from
        while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
        return i
    }
}

/** YAML: comments, keys, list dashes, quoted and plain scalars, flow collections. Block scalars are not followed. */
internal object YamlTokenizer {
    private val NULLS = setOf("null", "~", "Null", "NULL")

    fun tokenize(line: String): List<Token> {
        val b = TokenBuilder(line.length)
        var i = Scan.skipSpaces(line, 0)
        if (i >= line.length) return b.build()
        if (line[i] == '#') {
            b.add(i, line.length, TokenKind.COMMENT)
            return b.build()
        }
        if (i == 0 && (line.startsWith("---") || line.startsWith("...")) && (line.length == 3 || line[3] == ' ')) {
            b.add(0, 3, TokenKind.PUNCTUATION)
            i = 3
            return finishValue(line, b, Scan.skipSpaces(line, i), flow = 0)
        }
        // Any number of "- " list markers before the key or value.
        while (i < line.length && line[i] == '-' && (i + 1 == line.length || line[i + 1] == ' ')) {
            b.add(i, i + 1, TokenKind.PUNCTUATION)
            i = Scan.skipSpaces(line, i + 1)
        }
        if (i >= line.length) return b.build()
        val keyEnd = keyEnd(line, i)
        if (keyEnd > 0) {
            b.add(i, keyEnd, TokenKind.KEY)
            val colon = Scan.skipSpaces(line, keyEnd)
            b.add(colon, colon + 1, TokenKind.PUNCTUATION)
            i = Scan.skipSpaces(line, colon + 1)
        }
        return finishValue(line, b, i, flow = 0)
    }

    /** End of the key that starts at [from] when the line has `key:` there, or -1. */
    private fun keyEnd(
        line: String,
        from: Int,
    ): Int {
        val first = line[from]
        if (first == '"' || first == '\'') {
            val end = Scan.stringEnd(line, from, first, escapes = first == '"')
            val colon = Scan.skipSpaces(line, end)
            return if (end <= line.length &&
                colon < line.length &&
                line[colon] == ':' &&
                (colon + 1 == line.length || line[colon + 1] == ' ')
            ) {
                end
            } else {
                -1
            }
        }
        if (first == '[' ||
            first == '{' ||
            first == '#' ||
            first == '|' ||
            first == '>' ||
            first == '&' ||
            first == '*' ||
            first == '!'
        ) {
            return -1
        }
        var i = from
        while (i < line.length) {
            val c = line[i]
            if (c == ':' && (i + 1 == line.length || line[i + 1] == ' ')) {
                var end = i
                while (end > from && line[end - 1] == ' ') end--
                return end
            }
            if (c == '#' && i > from && line[i - 1] == ' ') return -1
            i++
        }
        return -1
    }

    private fun finishValue(
        line: String,
        b: TokenBuilder,
        start: Int,
        flow: Int,
    ): List<Token> {
        var i = start
        var depth = flow
        while (i < line.length) {
            val c = line[i]
            when {
                c == ' ' || c == '\t' -> i++
                c == '#' && (i == 0 || line[i - 1] == ' ' || line[i - 1] == '\t') -> {
                    b.add(i, line.length, TokenKind.COMMENT)
                    return b.build()
                }
                c == '"' || c == '\'' -> {
                    val end = Scan.stringEnd(line, i, c, escapes = c == '"')
                    val colon = Scan.skipSpaces(line, end)
                    val isKey = depth > 0 && colon < line.length && line[colon] == ':'
                    b.add(i, end, if (isKey) TokenKind.KEY else TokenKind.STRING)
                    i = end
                }
                c == '[' || c == '{' -> {
                    depth++
                    b.add(i, i + 1, TokenKind.PUNCTUATION)
                    i++
                }
                (c == ']' || c == '}') && depth > 0 -> {
                    depth--
                    b.add(i, i + 1, TokenKind.PUNCTUATION)
                    i++
                }
                (c == ',' || c == ':') && depth > 0 -> {
                    b.add(i, i + 1, TokenKind.PUNCTUATION)
                    i++
                }
                (c == '|' || c == '>') && depth == 0 && line.substring(i).trim().length <= 3 -> {
                    b.add(i, line.length, TokenKind.PUNCTUATION)
                    return b.build()
                }
                else -> i = plain(line, b, i, depth)
            }
        }
        return b.build()
    }

    /** A plain scalar from [from]; ends at a comment, or in a flow collection at a separator. Returns where it ended. */
    private fun plain(
        line: String,
        b: TokenBuilder,
        from: Int,
        depth: Int,
    ): Int {
        var end = from
        while (end < line.length) {
            val c = line[end]
            if (c == '#' && end > from && line[end - 1] == ' ') break
            if (depth > 0 && (c == ',' || c == ']' || c == '}' || (c == ':' && (end + 1 == line.length || line[end + 1] == ' ')))) break
            end++
        }
        var trimmed = end
        while (trimmed > from && line[trimmed - 1] == ' ') trimmed--
        if (trimmed == from) return end.coerceAtLeast(from + 1)
        val word = line.substring(from, trimmed)
        val kind =
            if (depth > 0 && line.getOrNull(Scan.skipSpaces(line, trimmed)) == ':') {
                TokenKind.KEY
            } else {
                Scan.classify(word, TokenKind.STRING, NULLS)
            }
        b.add(from, trimmed, kind)
        return end
    }
}

/** JSON (with `//` comments tolerated): keys, strings, numbers, true/false/null, punctuation. */
internal object JsonTokenizer {
    fun tokenize(line: String): List<Token> {
        val b = TokenBuilder(line.length)
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == ' ' || c == '\t' -> i++
                c == '"' -> {
                    val end = Scan.stringEnd(line, i, '"')
                    val next = Scan.skipSpaces(line, end)
                    b.add(i, end, if (next < line.length && line[next] == ':') TokenKind.KEY else TokenKind.STRING)
                    i = end
                }
                c == '/' && line.startsWith("//", i) -> {
                    b.add(i, line.length, TokenKind.COMMENT)
                    return b.build()
                }
                c == '{' || c == '}' || c == '[' || c == ']' || c == ',' || c == ':' -> {
                    b.add(i, i + 1, TokenKind.PUNCTUATION)
                    i++
                }
                else -> {
                    var end = i
                    while (end < line.length && line[end] !in " \t{}[],:\"") end++
                    if (end == i) end = i + 1
                    b.add(i, end, Scan.classify(line.substring(i, end), TokenKind.TEXT))
                    i = end
                }
            }
        }
        return b.build()
    }
}

/** `.properties`, `.cfg`, `.conf` and `.ini`: comments (`#`, `!`, `;`), `[sections]`, `key=value`. */
internal object PropertiesTokenizer {
    fun tokenize(line: String): List<Token> {
        val b = TokenBuilder(line.length)
        val start = Scan.skipSpaces(line, 0)
        if (start >= line.length) return b.build()
        val first = line[start]
        if (first == '#' || first == '!' || first == ';') {
            b.add(start, line.length, TokenKind.COMMENT)
            return b.build()
        }
        if (first == '[' && line.trimEnd().endsWith("]")) {
            b.add(start, line.trimEnd().length, TokenKind.SECTION)
            return b.build()
        }
        var i = start
        while (i < line.length) {
            val c = line[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '=' || c == ':' || c == ' ' || c == '\t') break
            i++
        }
        i = i.coerceAtMost(line.length)
        b.add(start, i, TokenKind.KEY)
        var valueStart = Scan.skipSpaces(line, i)
        if (valueStart < line.length && (line[valueStart] == '=' || line[valueStart] == ':')) {
            b.add(valueStart, valueStart + 1, TokenKind.PUNCTUATION)
            valueStart = Scan.skipSpaces(line, valueStart + 1)
        }
        if (valueStart < line.length) {
            val value = line.substring(valueStart).trimEnd()
            b.add(valueStart, valueStart + value.length, Scan.classify(value, TokenKind.STRING, setOf("null")))
        }
        return b.build()
    }
}

/**
 * TOML: comments, `[tables]`, `key = value` (also inside inline tables), basic and literal strings
 * and their triple-quoted multi-line forms, numbers, dates, booleans. State 1 is inside `"""`,
 * state 2 inside `'''`.
 */
internal object TomlTokenizer {
    private val TABLE = Regex("""^\s*(\[\[?[^\[\]=]*]]?)\s*(#.*)?$""")

    fun tokenize(
        line: String,
        state: Int,
    ): LineTokens {
        val b = TokenBuilder(line.length)
        val current = state
        var i = 0
        if (current != 0) {
            val end = closing(line, 0, if (current == 1) "\"\"\"" else "'''")
            if (end < 0) {
                b.add(0, line.length, TokenKind.STRING)
                return LineTokens(b.build(), current)
            }
            b.add(0, end, TokenKind.STRING)
            i = end
        } else {
            val table = TABLE.matchEntire(line)
            if (table != null) {
                val name = table.groups[1]!!.range
                b.add(name.first, name.last + 1, TokenKind.SECTION)
                table.groups[2]?.let { b.add(it.range.first, it.range.last + 1, TokenKind.COMMENT) }
                return LineTokens(b.build())
            }
        }
        while (i < line.length) {
            val c = line[i]
            when {
                c == ' ' || c == '\t' -> i++
                c == '#' -> {
                    b.add(i, line.length, TokenKind.COMMENT)
                    return LineTokens(b.build())
                }
                c == '"' || c == '\'' -> {
                    val triple = "$c$c$c"
                    if (line.startsWith(triple, i)) {
                        val end = closing(line, i + 3, triple)
                        if (end < 0) {
                            b.add(i, line.length, TokenKind.STRING)
                            return LineTokens(b.build(), if (c == '"') 1 else 2)
                        }
                        b.add(i, end, TokenKind.STRING)
                        i = end
                    } else {
                        val end = Scan.stringEnd(line, i, c, escapes = c == '"')
                        b.add(i, end, if (isKeyAt(line, end)) TokenKind.KEY else TokenKind.STRING)
                        i = end
                    }
                }
                c == '=' || c == '[' || c == ']' || c == '{' || c == '}' || c == ',' -> {
                    b.add(i, i + 1, TokenKind.PUNCTUATION)
                    i++
                }
                else -> {
                    var end = i
                    while (end < line.length && line[end] !in " \t=[]{},#\"'") end++
                    if (end == i) end = i + 1
                    val word = line.substring(i, end)
                    val kind = if (isKeyAt(line, end)) TokenKind.KEY else Scan.classify(word, TokenKind.TEXT)
                    b.add(i, end, kind)
                    i = end
                }
            }
        }
        return LineTokens(b.build())
    }

    /** Whether the next non-blank character at or after [from] is the `=` of a key. */
    private fun isKeyAt(
        line: String,
        from: Int,
    ): Boolean {
        val next = Scan.skipSpaces(line, from)
        return next < line.length && line[next] == '=' && line.getOrNull(next + 1) != '='
    }

    /** The index just after [quote] (a triple quote) searching from [from], or -1. A `\` escapes in basic strings. */
    private fun closing(
        line: String,
        from: Int,
        quote: String,
    ): Int {
        var i = from
        while (i < line.length) {
            if (quote[0] == '"' && line[i] == '\\') {
                i += 2
                continue
            }
            if (line.startsWith(quote, i)) {
                var end = i + 3
                // Up to two extra quotes belong to the string ("""a"""" ).
                while (end < line.length && line[end] == quote[0] && end < i + 5) end++
                return end
            }
            i++
        }
        return -1
    }
}

/**
 * Server logs: `[12:00:00] [Server thread/INFO]: message` and Paper's `[12:00:00 INFO]: message`.
 * The timestamp and tag are dim and the message takes its level's colour. Lines with no level that
 * look like a continuation (indented, `at ...`, `Caused by`) keep the colour of a warning or error
 * above them, so stack traces stay red.
 */
internal object LogTokenizer {
    private val PAPER = Regex("""^\[(\d{2}:\d{2}:\d{2}) (INFO|WARN|WARNING|ERROR|SEVERE|DEBUG|TRACE)]:?\s*""")
    private val STAMP = Regex("""^\[\d{2}:\d{2}:\d{2}]""")
    private val TAG = Regex("""^\s*\[[^\]]*]:?\s*""")

    fun tokenize(
        line: String,
        state: Int,
    ): LineTokens {
        val b = TokenBuilder(line.length)
        PAPER.find(line)?.let { m ->
            val kind = levelKind(m.groupValues[2])
            b.add(0, 1 + m.groupValues[1].length, TokenKind.TIMESTAMP)
            b.add(m.groups[2]!!.range.first, m.groups[2]!!.range.last + 1, kind)
            b.add(m.groups[2]!!.range.last + 1, m.value.length, TokenKind.COMMENT)
            b.add(m.value.length, line.length, kind)
            return LineTokens(b.build(), carry(kind))
        }
        val parsed = ConsoleLineParser.parse(line)
        if (parsed.level.isNotEmpty()) {
            val kind = levelKind(parsed.level)
            var i = 0
            STAMP.find(line)?.let {
                b.add(0, it.value.length, TokenKind.TIMESTAMP)
                i = it.value.length
            }
            val tag = TAG.find(line.substring(i))
            val tagEnd = if (tag != null) i + tag.value.length else i
            b.add(i, tagEnd, TokenKind.COMMENT)
            b.add(tagEnd, line.length, kind)
            return LineTokens(b.build(), carry(kind))
        }
        val trimmed = line.trimStart()
        val continuation =
            line.startsWith(" ") ||
                line.startsWith("\t") ||
                trimmed.startsWith("at ") ||
                trimmed.startsWith("Caused by") ||
                trimmed.startsWith("...")
        if (state != 0 && continuation) {
            b.add(0, line.length, TokenKind.entries[state])
            return LineTokens(b.build(), state)
        }
        b.add(0, line.length, TokenKind.TEXT)
        return LineTokens(b.build(), 0)
    }

    private fun carry(kind: TokenKind): Int = if (kind == TokenKind.LEVEL_WARN || kind == TokenKind.LEVEL_ERROR) kind.ordinal else 0

    private fun levelKind(level: String): TokenKind =
        when (level.uppercase()) {
            "WARN", "WARNING" -> TokenKind.LEVEL_WARN
            "ERROR", "SEVERE" -> TokenKind.LEVEL_ERROR
            "DEBUG", "TRACE" -> TokenKind.LEVEL_DEBUG
            else -> TokenKind.LEVEL_INFO
        }
}

/**
 * Tokens per line, kept until a line changes. [tokens] gives a line's tokens, reusing the last
 * result when the text (and, for stateful languages, the state it starts in) is unchanged.
 * Call [replaced] when lines are inserted or removed so cached entries move with their lines.
 */
class LineTokenCache(
    val language: SyntaxLanguage,
) {
    private class Entry(
        val text: String,
        val startState: Int,
        val result: LineTokens,
    )

    private val entries = ArrayList<Entry?>()

    // For stateful languages: lines before this index have entries whose start states are known to be right.
    private var settled = 0

    /** How many lines were tokenized (not served from the cache) so far; for tests. */
    var tokenizedLines = 0
        private set

    /** Lines `from` until `from + removed` were replaced by [added] new lines. */
    fun replaced(
        from: Int,
        removed: Int,
        added: Int,
    ) {
        val end = (from + removed).coerceAtMost(entries.size)
        if (from < entries.size) entries.subList(from.coerceAtLeast(0), end).clear()
        for (k in 0 until added) if (from <= entries.size) entries.add(from, null)
        settled = minOf(settled, from)
    }

    /** The tokens of line [index], whose text is [text]; [lines] gives other lines for the start state. */
    fun tokens(
        index: Int,
        lines: List<String>,
    ): List<Token> {
        if (!language.stateful) return entry(index, lines[index], 0).result.tokens
        while (settled < index) {
            entry(settled, lines[settled], startState(settled))
            settled++
        }
        return entry(index, lines[index], startState(index)).result.tokens
    }

    private fun startState(index: Int): Int = if (index == 0) 0 else entries.getOrNull(index - 1)?.result?.endState ?: 0

    private fun entry(
        index: Int,
        text: String,
        state: Int,
    ): Entry {
        while (entries.size <= index) entries.add(null)
        val cached = entries[index]
        if (cached != null && cached.startState == state && cached.text == text) return cached
        tokenizedLines++
        val fresh = Entry(text, state, language.tokenize(text, state))
        entries[index] = fresh
        // A changed end state changes the next line's start state; make the walk redo it.
        if (language.stateful && cached?.result?.endState != fresh.result.endState) settled = minOf(settled, index + 1)
        return fresh
    }
}
