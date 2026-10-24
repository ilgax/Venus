package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.CONFIG_FORMAT_JSON
import dev.ilgax.venus.protocol.CONFIG_FORMAT_PROPERTIES
import dev.ilgax.venus.protocol.CONFIG_FORMAT_TOML
import dev.ilgax.venus.protocol.CONFIG_FORMAT_YAML
import dev.ilgax.venus.protocol.CONFIG_KIND_BOOLEAN
import dev.ilgax.venus.protocol.CONFIG_KIND_DECIMAL
import dev.ilgax.venus.protocol.CONFIG_KIND_INTEGER
import dev.ilgax.venus.protocol.CONFIG_KIND_LIST
import dev.ilgax.venus.protocol.CONFIG_KIND_OTHER
import dev.ilgax.venus.protocol.CONFIG_KIND_SECTION
import dev.ilgax.venus.protocol.CONFIG_KIND_TEXT
import dev.ilgax.venus.protocol.ConfigChange
import java.io.StringReader
import java.util.Properties

/*
 * Readers for the config formats the Plugins / Mods tab edits. Each turns a file's text into nodes (keys
 * and sections with the comment written above them) that remember where their value sits in the text, so a
 * save splices new values in and leaves every other character as it was.
 */

/** A key or section read from a config file. */
internal class ConfigNode(
    val path: List<String>,
    val kind: String,
    val value: String = "",
    val items: List<String> = emptyList(),
    val comment: String = "",
    /** Characters [start, end) of the text that hold the value; replaced by [render] on save. */
    val start: Int = -1,
    val end: Int = -1,
    /** The text to put in place of [start, end) for a change, or null when it can't be changed in place. */
    val render: ((ConfigChange) -> String)? = null,
) {
    val editable: Boolean get() = render != null
}

internal class ConfigParseException(
    message: String,
) : Exception(message)

internal object ConfigFormats {
    fun parse(
        format: String,
        text: String,
    ): List<ConfigNode> =
        when (format) {
            CONFIG_FORMAT_YAML -> YamlReader(text).read()
            CONFIG_FORMAT_JSON -> JsonReader(text).read()
            CONFIG_FORMAT_PROPERTIES -> PropertiesReader(text).read()
            CONFIG_FORMAT_TOML -> TomlReader(text).read()
            else -> throw ConfigParseException("Venus can't read $format files.")
        }

    /** [text] with each change spliced in at its node, last first so earlier offsets stay right. */
    fun apply(
        text: String,
        edits: List<Pair<ConfigNode, ConfigChange>>,
    ): String {
        val out = StringBuilder(text)
        for ((node, change) in edits.sortedByDescending { it.first.start }) {
            val render = node.render ?: continue
            out.replace(node.start, node.end, render(change))
        }
        return out.toString()
    }

    // ---- Shared helpers ----

    private val INTEGER = Regex("[-+]?[0-9][0-9_]*")
    private val DECIMAL = Regex("[-+]?([0-9]*\\.[0-9]+|[0-9]+\\.[0-9]*)([eE][-+]?[0-9]+)?|[-+]?[0-9]+[eE][-+]?[0-9]+")

    /** What a bare value looks like it holds. */
    fun guessKind(value: String): String =
        when {
            value.equals("true", ignoreCase = true) || value.equals("false", ignoreCase = true) -> CONFIG_KIND_BOOLEAN
            INTEGER.matches(value) -> CONFIG_KIND_INTEGER
            DECIMAL.matches(value) -> CONFIG_KIND_DECIMAL
            else -> CONFIG_KIND_TEXT
        }

    private val COMMENTED_KEY = Regex("^[a-z0-9_.-]+\\s*[:=](\\s|$).*")

    /**
     * Turns comment lines (marks already removed) into one hint: rulers and commented-out keys are dropped,
     * the rest joined with spaces.
     */
    fun hint(lines: List<String>): String =
        lines
            .map { it.trim() }
            .filter { line -> line.any(Char::isLetterOrDigit) && !COMMENTED_KEY.matches(line) }
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun joinHint(
        above: String,
        trailing: String,
    ): String = listOf(above, hint(listOf(trailing))).filter { it.isNotEmpty() }.joinToString(" ")

    /** Line start offsets, so a (line, column) can become an offset into the text. */
    fun lineStarts(lines: List<String>): IntArray {
        val starts = IntArray(lines.size + 1)
        for (i in lines.indices) starts[i + 1] = starts[i] + lines[i].length
        return starts
    }

    fun content(line: String): String = line.trimEnd('\r', '\n')

    fun indentOf(line: String): Int = line.length - line.trimStart(' ').length

    /** A double-quoted string as YAML, TOML and JSON all read it. */
    fun doubleQuote(value: String): String =
        buildString {
            append('"')
            for (c in value) {
                when {
                    c == '"' -> append("\\\"")
                    c == '\\' -> append("\\\\")
                    c == '\t' -> append("\\t")
                    c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    else -> append(c)
                }
            }
            append('"')
        }
}

// ---- YAML ----

/**
 * Block-style YAML as config files use it: nested maps, scalars (plain, 'single' or "double" quoted), lists
 * of scalars (block or [flow]). Block scalars (| and >), anchors, tags and lists of maps are shown but left
 * to Files.
 */
private class YamlReader(
    private val text: String,
) {
    private val lines = BackendServerSettingsHandler.splitLines(text)
    private val starts = ConfigFormats.lineStarts(lines)
    private val nodes = mutableListOf<ConfigNode>()

    private class Level(
        val indent: Int,
        val path: List<String>,
    )

    fun read(): List<ConfigNode> {
        val stack = ArrayDeque<Level>()
        val pending = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val line = ConfigFormats.content(lines[i])
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> {
                    pending.clear()
                    i++
                    continue
                }
                trimmed.startsWith("#") -> {
                    pending += trimmed.trimStart('#')
                    i++
                    continue
                }
                trimmed == "---" || trimmed == "..." || trimmed.startsWith("%") -> {
                    pending.clear()
                    i++
                    continue
                }
            }
            val indent = ConfigFormats.indentOf(line)
            if (line.getOrNull(indent) == '\t') throw ConfigParseException("Line ${i + 1} is indented with a tab.")
            while (stack.isNotEmpty() && stack.last().indent >= indent) stack.removeLast()
            val parent = stack.lastOrNull()?.path.orEmpty()
            val key = parseKey(line, indent)
            if (key == null) {
                // A list at the top or a continued value: nothing to attach to.
                pending.clear()
                i++
                continue
            }
            val (name, afterColon) = key
            val path = parent + name
            val (rest, trailing) = splitComment(line, afterColon)
            val comment = ConfigFormats.joinHint(ConfigFormats.hint(pending), trailing)
            pending.clear()
            val valueStart = afterColon + (line.length - afterColon - line.substring(afterColon).trimStart().length)
            i =
                when {
                    rest.isEmpty() -> readNested(i, indent, path, comment, stack, afterColon)
                    rest.startsWith("|") || rest.startsWith(">") -> {
                        nodes += ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
                        skipDeeper(i + 1, indent)
                    }
                    rest.startsWith("&") || rest.startsWith("*") || rest.startsWith("!") -> {
                        val deeper = skipDeeper(i + 1, indent)
                        nodes += ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
                        deeper
                    }
                    rest.startsWith("[") -> {
                        nodes += flowList(path, comment, i, valueStart, rest)
                        i + 1
                    }
                    rest.startsWith("{") -> {
                        nodes += ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
                        skipDeeper(i + 1, indent)
                    }
                    else -> {
                        val next = skipDeeper(i + 1, indent)
                        // A plain value carried on over more lines is left to Files.
                        val continued =
                            (i + 1 until next).any {
                                ConfigFormats.content(lines[it]).trim().let { t ->
                                    t.isNotEmpty() &&
                                        !t.startsWith("#")
                                }
                            }
                        nodes +=
                            if (continued) {
                                ConfigNode(
                                    path,
                                    CONFIG_KIND_OTHER,
                                    comment = comment,
                                )
                            } else {
                                scalar(path, comment, i, valueStart, rest)
                            }
                        next
                    }
                }
        }
        return nodes
    }

    /** A key and an empty value: a section, a block list, or an empty value. Returns the next line to read. */
    private fun readNested(
        i: Int,
        indent: Int,
        path: List<String>,
        comment: String,
        stack: ArrayDeque<Level>,
        afterColon: Int,
    ): Int {
        val next = nextContent(i + 1)
        val nextLine = next?.let { ConfigFormats.content(lines[it]) }
        val nextIndent = nextLine?.let(ConfigFormats::indentOf) ?: -1
        val isItem = nextLine != null && nextLine.trimStart().let { it.startsWith("- ") || it == "-" }
        return when {
            nextLine != null && isItem && nextIndent >= indent -> blockList(path, comment, next, nextIndent)
            nextLine != null && nextIndent > indent -> {
                nodes += ConfigNode(path, CONFIG_KIND_SECTION, comment = comment)
                stack.addLast(Level(indent, path))
                i + 1
            }
            else -> {
                // key: with nothing after it is null; a value can be written in.
                val at = starts[i] + afterColon
                nodes +=
                    ConfigNode(path, CONFIG_KIND_TEXT, "", comment = comment, start = at, end = at) { change ->
                        " " + plain(change.value, CONFIG_KIND_TEXT)
                    }
                i + 1
            }
        }
    }

    /** "- a" lines at [itemIndent] from line [first]. Lists of maps or nested lists are left to Files. */
    private fun blockList(
        path: List<String>,
        comment: String,
        first: Int,
        itemIndent: Int,
    ): Int {
        val items = mutableListOf<String>()
        var simple = true
        var i = first
        var last = first
        while (i < lines.size) {
            val line = ConfigFormats.content(lines[i])
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                i++
                continue
            }
            val indent = ConfigFormats.indentOf(line)
            if (indent < itemIndent) break
            if (indent == itemIndent && !(trimmed.startsWith("- ") || trimmed == "-")) break
            if (indent > itemIndent) {
                simple = false
            } else {
                val (item, _) = splitComment(line, indent + 1)
                val value = item.trim()
                if (value.startsWith("[") ||
                    value.startsWith("{") ||
                    value.startsWith("|") ||
                    value.startsWith(">") ||
                    value.startsWith("&") ||
                    value.startsWith("*") ||
                    value.startsWith("!") ||
                    value.startsWith("- ") ||
                    parseKey(" ".repeat(indent + 2) + value, indent + 2) != null
                ) {
                    simple = false
                } else {
                    items += unquote(value) ?: value
                }
            }
            last = i
            i++
        }
        if (!simple) {
            nodes += ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
            return i
        }
        val start = starts[first]
        val end = starts[last] + ConfigFormats.content(lines[last]).length
        nodes +=
            ConfigNode(path, CONFIG_KIND_LIST, items = items, comment = comment, start = start, end = end) { change ->
                val pad = " ".repeat(itemIndent)
                val newItems = change.items.orEmpty()
                if (newItems.isEmpty()) {
                    // An empty block list can't be written; [] is the same list.
                    "$pad[]"
                } else {
                    newItems.joinToString(lineBreak(first)) { "$pad- ${plain(it, CONFIG_KIND_TEXT)}" }
                }
            }
        return i
    }

    private fun flowList(
        path: List<String>,
        comment: String,
        i: Int,
        valueStart: Int,
        rest: String,
    ): ConfigNode {
        if (!rest.endsWith("]")) return ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
        val inside = rest.substring(1, rest.length - 1)
        if ('[' in inside || '{' in inside) return ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
        val items = splitFlow(inside) ?: return ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
        val start = starts[i] + valueStart
        return ConfigNode(path, CONFIG_KIND_LIST, items = items, comment = comment, start = start, end = start + rest.length) { change ->
            change.items.orEmpty().joinToString(", ", "[", "]") { flowItem(it) }
        }
    }

    private fun scalar(
        path: List<String>,
        comment: String,
        i: Int,
        valueStart: Int,
        rest: String,
    ): ConfigNode {
        val start = starts[i] + valueStart
        val end = start + rest.length
        return when (rest[0]) {
            '"', '\'' -> {
                val value = unquote(rest) ?: return ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
                val single = rest[0] == '\''
                ConfigNode(path, CONFIG_KIND_TEXT, value, comment = comment, start = start, end = end) { change ->
                    if (single) "'" + change.value.replace("'", "''") + "'" else ConfigFormats.doubleQuote(change.value)
                }
            }
            else -> {
                val kind = if (rest == "~" || rest.equals("null", ignoreCase = true)) CONFIG_KIND_TEXT else ConfigFormats.guessKind(rest)
                val value = if (rest == "~" || rest.equals("null", ignoreCase = true)) "" else rest
                ConfigNode(path, kind, value, comment = comment, start = start, end = end) { change -> plain(change.value, kind) }
            }
        }
    }

    /** The key of a "key: value" line and the column after its colon, or null when the line isn't one. */
    private fun parseKey(
        line: String,
        indent: Int,
    ): Pair<String, Int>? {
        if (indent >= line.length) return null
        val first = line[indent]
        if (first == '-' && (indent + 1 >= line.length || line[indent + 1] == ' ')) return null
        if (first == '"' || first == '\'') {
            var j = indent + 1
            val key = StringBuilder()
            while (j < line.length) {
                val c = line[j]
                if (first == '\'' && c == '\'' && j + 1 < line.length && line[j + 1] == '\'') {
                    key.append('\'')
                    j += 2
                    continue
                }
                if (first == '"' && c == '\\' && j + 1 < line.length) {
                    key.append(line[j + 1])
                    j += 2
                    continue
                }
                if (c == first) break
                key.append(c)
                j++
            }
            if (j >= line.length) return null
            j++
            while (j < line.length && line[j] == ' ') j++
            if (j >= line.length || line[j] != ':') return null
            return key.toString() to j + 1
        }
        var j = indent
        while (j < line.length) {
            if (line[j] == ':' && (j + 1 == line.length || line[j + 1] == ' ')) {
                val key = line.substring(indent, j).trim()
                return if (key.isEmpty() || key.startsWith("#")) null else key to j + 1
            }
            if (line[j] == ' ' && j + 1 < line.length && line[j + 1] == '#') return null
            j++
        }
        return null
    }

    /** The value after column [from] without its trailing comment, and the comment's text. */
    private fun splitComment(
        line: String,
        from: Int,
    ): Pair<String, String> {
        val part = line.substring(from.coerceAtMost(line.length))
        var quote: Char? = null
        var j = 0
        val lead = part.length - part.trimStart().length
        while (j < part.length) {
            val c = part[j]
            if (quote == null && (c == '"' || c == '\'') && j == lead) {
                quote = c
            } else if (quote != null && c == quote) {
                if (quote == '\'' && j + 1 < part.length && part[j + 1] == '\'') {
                    j++
                } else if (quote != '"' || part[j - 1] != '\\') {
                    quote = null
                }
            } else if (quote == null && c == '#' && (j == 0 || part[j - 1] == ' ')) {
                return part.substring(0, j).trim() to part.substring(j + 1)
            }
            j++
        }
        return part.trim() to ""
    }

    /** A quoted scalar's value, or null when [quoted] isn't exactly one quoted string. */
    private fun unquote(quoted: String): String? {
        if (quoted.length < 2) return null
        val q = quoted[0]
        if ((q != '"' && q != '\'') || quoted.last() != q) return null
        val inner = quoted.substring(1, quoted.length - 1)
        if (q == '\'') {
            if (inner.replace("''", "").contains('\'')) return null
            return inner.replace("''", "'")
        }
        val out = StringBuilder()
        var j = 0
        while (j < inner.length) {
            val c = inner[j]
            if (c == '"') return null
            if (c != '\\') {
                out.append(c)
                j++
                continue
            }
            if (j + 1 >= inner.length) return null
            when (val e = inner[j + 1]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                '0' -> out.append('\u0000')
                '"', '\\', '/', ' ' -> out.append(e)
                'u' -> {
                    if (j + 6 > inner.length) return null
                    out.append(inner.substring(j + 2, j + 6).toIntOrNull(16)?.toChar() ?: return null)
                    j += 4
                }
                'x' -> {
                    if (j + 4 > inner.length) return null
                    out.append(inner.substring(j + 2, j + 4).toIntOrNull(16)?.toChar() ?: return null)
                    j += 2
                }
                else -> return null
            }
            j += 2
        }
        return out.toString()
    }

    private fun splitFlow(inside: String): List<String>? {
        if (inside.isBlank()) return emptyList()
        val items = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        for (c in inside) {
            when {
                quote != null -> {
                    current.append(c)
                    if (c == quote) quote = null
                }
                c == '"' || c == '\'' -> {
                    quote = c
                    current.append(c)
                }
                c == ',' -> {
                    items += current.toString().trim()
                    current.clear()
                }
                else -> current.append(c)
            }
        }
        if (quote != null) return null
        if (current.isNotBlank()) items += current.toString().trim()
        return items.map { item -> unquote(item) ?: item }
    }

    private fun flowItem(item: String): String =
        if (item.isEmpty() ||
            item.any { it in ",[]{}#:'\"" } ||
            item != item.trim()
        ) {
            ConfigFormats.doubleQuote(item)
        } else {
            plain(item, CONFIG_KIND_TEXT)
        }

    private fun nextContent(from: Int): Int? {
        var i = from
        while (i < lines.size) {
            val trimmed = ConfigFormats.content(lines[i]).trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) return i
            i++
        }
        return null
    }

    /** The first line from [from] that isn't deeper than [indent] (blank and comment lines don't count). */
    private fun skipDeeper(
        from: Int,
        indent: Int,
    ): Int {
        var i = from
        while (i < lines.size) {
            val line = ConfigFormats.content(lines[i])
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#") && ConfigFormats.indentOf(line) <= indent) return i
            i++
        }
        return i
    }

    private fun lineBreak(at: Int): String =
        lines.getOrNull(at)?.let { line ->
            when {
                line.endsWith("\r\n") -> "\r\n"
                line.endsWith("\r") -> "\r"
                else -> "\n"
            }
        } ?: "\n"

    companion object {
        private val RESERVED = setOf("true", "false", "yes", "no", "on", "off", "null", "~", "y", "n")

        /** A value written the way it was typed, quoted only when YAML would read it as something else. */
        fun plain(
            value: String,
            kind: String,
        ): String {
            if (kind != CONFIG_KIND_TEXT) return value.trim()
            val needsQuotes =
                value.isEmpty() ||
                    value != value.trim() ||
                    value[0] in "-?:,[]{}#&*!|>'\"%@`" ||
                    ": " in value ||
                    " #" in value ||
                    value.endsWith(":") ||
                    value.lowercase() in RESERVED ||
                    ConfigFormats.guessKind(value) != CONFIG_KIND_TEXT
            return if (needsQuotes) ConfigFormats.doubleQuote(value) else value
        }
    }
}

// ---- JSON (comments allowed, as many mods write it) ----

private class JsonReader(
    private val text: String,
) {
    private var pos = 0
    private val nodes = mutableListOf<ConfigNode>()
    private val pendingComments = mutableListOf<String>()

    fun read(): List<ConfigNode> {
        skipSpace()
        if (pos >= text.length) return nodes
        if (text[pos] != '{') throw ConfigParseException("The file isn't a JSON object.")
        readObject(emptyList())
        skipSpace()
        if (pos < text.length) throw fail("Unexpected text after the end")
        return nodes
    }

    private fun readObject(path: List<String>) {
        pos++
        while (true) {
            skipSpace()
            if (pos >= text.length) throw fail("The file ends inside an object")
            if (text[pos] == '}') {
                pos++
                return
            }
            if (text[pos] == ',') {
                pos++
                continue
            }
            val comment = ConfigFormats.hint(pendingComments)
            pendingComments.clear()
            val key = readString()
            skipSpace()
            if (pos >= text.length || text[pos] != ':') throw fail("Expected : after a key")
            pos++
            skipSpace()
            readValue(path + key, comment)
        }
    }

    private fun readValue(
        path: List<String>,
        comment: String,
    ) {
        if (pos >= text.length) throw fail("The file ends before a value")
        val start = pos
        when (text[pos]) {
            '{' -> {
                nodes += ConfigNode(path, CONFIG_KIND_SECTION, comment = comment)
                readObject(path)
            }
            '[' -> readArray(path, comment, start)
            '"' -> {
                val value = readString()
                nodes +=
                    ConfigNode(path, CONFIG_KIND_TEXT, value, comment = comment, start = start, end = pos) { change ->
                        ConfigFormats.doubleQuote(change.value)
                    }
            }
            else -> {
                val word = readWord()
                when {
                    word == "true" || word == "false" ->
                        nodes +=
                            ConfigNode(path, CONFIG_KIND_BOOLEAN, word, comment = comment, start = start, end = pos) { it.value.trim() }
                    word == "null" -> nodes += ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
                    word.toDoubleOrNull() != null -> {
                        val kind = if (word.toLongOrNull() != null) CONFIG_KIND_INTEGER else CONFIG_KIND_DECIMAL
                        nodes += ConfigNode(path, kind, word, comment = comment, start = start, end = pos) { it.value.trim() }
                    }
                    else -> throw fail("Unexpected value $word")
                }
            }
        }
    }

    private fun readArray(
        path: List<String>,
        comment: String,
        start: Int,
    ) {
        pos++
        val items = mutableListOf<String>()
        var strings = 0
        var numbers = 0
        var simple = true
        while (true) {
            skipSpace()
            pendingComments.clear()
            if (pos >= text.length) throw fail("The file ends inside a list")
            when (text[pos]) {
                ']' -> {
                    pos++
                    break
                }
                ',' -> pos++
                '"' -> {
                    items += readString()
                    strings++
                }
                '{' -> {
                    simple = false
                    skipNested()
                }
                '[' -> {
                    simple = false
                    skipNested()
                }
                else -> {
                    val word = readWord()
                    if (word.toDoubleOrNull() != null) {
                        items += word
                        numbers++
                    } else {
                        simple = false
                    }
                }
            }
        }
        val end = pos
        if (!simple || (strings > 0 && numbers > 0)) {
            nodes += ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
            return
        }
        val quoted = numbers == 0
        nodes +=
            ConfigNode(path, CONFIG_KIND_LIST, items = items, comment = comment, start = start, end = end) { change ->
                change.items.orEmpty().joinToString(", ", "[", "]") {
                    if (quoted ||
                        it.toDoubleOrNull() == null
                    ) {
                        ConfigFormats.doubleQuote(it)
                    } else {
                        it
                    }
                }
            }
    }

    /** Skips an object or list without reading it into nodes. */
    private fun skipNested() {
        var depth = 0
        while (pos < text.length) {
            when (text[pos]) {
                '{', '[' -> {
                    depth++
                    pos++
                }
                '}', ']' -> {
                    depth--
                    pos++
                    if (depth == 0) return
                }
                '"' -> readString()
                '/' -> skipSpace()
                else -> pos++
            }
        }
        throw fail("The file ends inside a list")
    }

    private fun readString(): String {
        if (pos >= text.length || text[pos] != '"') throw fail("Expected a string")
        pos++
        val out = StringBuilder()
        while (pos < text.length) {
            val c = text[pos]
            when {
                c == '"' -> {
                    pos++
                    return out.toString()
                }
                c == '\\' -> {
                    if (pos + 1 >= text.length) break
                    when (val e = text[pos + 1]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        'u' -> {
                            if (pos + 6 > text.length) break
                            out.append(text.substring(pos + 2, pos + 6).toIntOrNull(16)?.toChar() ?: throw fail("Bad \\u escape"))
                            pos += 4
                        }
                        else -> out.append(e)
                    }
                    pos += 2
                }
                else -> {
                    out.append(c)
                    pos++
                }
            }
        }
        throw fail("A string isn't closed")
    }

    private fun readWord(): String {
        val start = pos
        while (pos < text.length && (text[pos].isLetterOrDigit() || text[pos] in "+-._")) pos++
        if (pos == start) throw fail("Unexpected '${text[pos]}'")
        return text.substring(start, pos)
    }

    /** Skips whitespace and comments; comments are kept for the next key. */
    private fun skipSpace() {
        while (pos < text.length) {
            val c = text[pos]
            when {
                c.isWhitespace() -> {
                    if (c == '\n' && pos + 1 < text.length && isBlankLineAhead()) pendingComments.clear()
                    pos++
                }
                c == '/' && pos + 1 < text.length && text[pos + 1] == '/' -> {
                    val end = text.indexOf('\n', pos).let { if (it < 0) text.length else it }
                    pendingComments += text.substring(pos + 2, end)
                    pos = end
                }
                c == '/' && pos + 1 < text.length && text[pos + 1] == '*' -> {
                    val end = text.indexOf("*/", pos + 2)
                    if (end < 0) throw fail("A comment isn't closed")
                    pendingComments +=
                        text
                            .substring(pos + 2, end)
                            .lines()
                            .map { it.trim().trimStart('*') }
                    pos = end + 2
                }
                else -> return
            }
        }
    }

    private fun isBlankLineAhead(): Boolean {
        var j = pos + 1
        while (j < text.length && (text[j] == ' ' || text[j] == '\t' || text[j] == '\r')) j++
        return j < text.length && text[j] == '\n'
    }

    private fun fail(message: String): ConfigParseException {
        val line = text.substring(0, pos.coerceAtMost(text.length)).count { it == '\n' } + 1
        return ConfigParseException("$message on line $line.")
    }
}

// ---- .properties ----

private class PropertiesReader(
    private val text: String,
) {
    fun read(): List<ConfigNode> {
        val lines = BackendServerSettingsHandler.splitLines(text)
        val starts = ConfigFormats.lineStarts(lines)
        val nodes = mutableListOf<ConfigNode>()
        val pending = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val trimmed = ConfigFormats.content(lines[i]).trimStart(' ', '\t', '\u000c')
            if (trimmed.isEmpty()) {
                pending.clear()
                i++
                continue
            }
            if (trimmed[0] == '#' || trimmed[0] == '!') {
                pending += trimmed.trimStart('#', '!')
                i++
                continue
            }
            val first = i
            while (ConfigFormats.content(lines[i]).takeLastWhile { it == '\\' }.length % 2 == 1 && i + 1 < lines.size) i++
            val logical = (first..i).joinToString("\n") { ConfigFormats.content(lines[it]) }
            val properties = Properties().apply { load(StringReader(logical)) }
            val key = properties.stringPropertyNames().singleOrNull()
            if (key != null) {
                val value = properties.getProperty(key)
                val kind = ConfigFormats.guessKind(value)
                val start = starts[first]
                val end = starts[i] + ConfigFormats.content(lines[i]).length
                nodes +=
                    ConfigNode(listOf(key), kind, value, comment = ConfigFormats.hint(pending), start = start, end = end) { change ->
                        val written = if (kind == CONFIG_KIND_TEXT) change.value else change.value.trim()
                        "${BackendServerSettingsHandler.escape(
                            key,
                            isKey = true,
                        )}=${BackendServerSettingsHandler.escape(written, isKey = false)}"
                    }
            }
            pending.clear()
            i++
        }
        return nodes
    }
}

// ---- TOML ----

/**
 * TOML tables and key = value lines with strings, numbers, booleans and one-line lists. Arrays of tables,
 * multi-line strings and lists, inline tables and dates are shown but left to Files.
 */
private class TomlReader(
    private val text: String,
) {
    private val lines = BackendServerSettingsHandler.splitLines(text)
    private val starts = ConfigFormats.lineStarts(lines)

    fun read(): List<ConfigNode> {
        val nodes = mutableListOf<ConfigNode>()
        val pending = mutableListOf<String>()
        var table = emptyList<String>()
        var readOnlyTable = false
        val arrayTables = mutableSetOf<List<String>>()
        var i = 0
        while (i < lines.size) {
            val line = ConfigFormats.content(lines[i])
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> {
                    pending.clear()
                    i++
                    continue
                }
                trimmed.startsWith("#") -> {
                    pending += trimmed.trimStart('#')
                    i++
                    continue
                }
                trimmed.startsWith("[[") -> {
                    val (header, trailing) = splitComment(trimmed, 0)
                    val path = splitKey(header.removePrefix("[[").removeSuffix("]]").trim())
                    if (arrayTables.add(path)) {
                        nodes +=
                            ConfigNode(path, CONFIG_KIND_OTHER, comment = ConfigFormats.joinHint(ConfigFormats.hint(pending), trailing))
                    }
                    table = path
                    readOnlyTable = true
                    pending.clear()
                    i++
                    continue
                }
                trimmed.startsWith("[") -> {
                    val (header, trailing) = splitComment(trimmed, 0)
                    table = splitKey(header.removePrefix("[").removeSuffix("]").trim())
                    readOnlyTable = arrayTables.any { table.size >= it.size && table.subList(0, it.size) == it }
                    if (!readOnlyTable) {
                        nodes +=
                            ConfigNode(table, CONFIG_KIND_SECTION, comment = ConfigFormats.joinHint(ConfigFormats.hint(pending), trailing))
                    }
                    pending.clear()
                    i++
                    continue
                }
            }
            val equals = keyEnd(line) ?: throw ConfigParseException("Line ${i + 1} isn't key = value.")
            val path = table + splitKey(line.substring(0, equals).trim())
            val afterEquals = equals + 1
            val valueColumn = afterEquals + (line.length - afterEquals - line.substring(afterEquals).trimStart().length)
            val (rest, trailing) = splitComment(line, valueColumn)
            val comment = ConfigFormats.joinHint(ConfigFormats.hint(pending), trailing)
            pending.clear()
            val start = starts[i] + valueColumn
            val end = start + rest.length
            if (readOnlyTable) {
                i = skipMultiline(i, rest)
                continue
            }
            val node =
                when {
                    rest.startsWith("\"\"\"") || rest.startsWith("'''") -> null
                    rest.startsWith("\"") || rest.startsWith("'") -> {
                        val value = unquote(rest)
                        val literal = rest.startsWith("'")
                        value?.let {
                            ConfigNode(path, CONFIG_KIND_TEXT, it, comment = comment, start = start, end = end) { change ->
                                if (literal && '\'' !in change.value) "'${change.value}'" else ConfigFormats.doubleQuote(change.value)
                            }
                        }
                    }
                    rest == "true" || rest == "false" ->
                        ConfigNode(
                            path,
                            CONFIG_KIND_BOOLEAN,
                            rest,
                            comment = comment,
                            start = start,
                            end = end,
                        ) {
                            it.value.trim()
                        }
                    rest.startsWith("[") -> list(path, comment, start, rest)
                    rest.startsWith("{") -> null
                    else -> {
                        val kind = ConfigFormats.guessKind(rest)
                        if (kind == CONFIG_KIND_INTEGER || kind == CONFIG_KIND_DECIMAL) {
                            ConfigNode(path, kind, rest.replace("_", ""), comment = comment, start = start, end = end) { it.value.trim() }
                        } else {
                            null
                        }
                    }
                }
            nodes += node ?: ConfigNode(path, CONFIG_KIND_OTHER, comment = comment)
            i = skipMultiline(i, rest)
        }
        return nodes
    }

    private fun list(
        path: List<String>,
        comment: String,
        start: Int,
        rest: String,
    ): ConfigNode? {
        if (!rest.endsWith("]")) return null
        val inside = rest.substring(1, rest.length - 1).trim().removeSuffix(",")
        if ('[' in inside || '{' in inside) return null
        val raw = splitItems(inside) ?: return null
        val strings = raw.count { it.startsWith("\"") || it.startsWith("'") }
        if (strings != 0 && strings != raw.size) return null
        val items = raw.map { if (strings > 0) unquote(it) ?: return null else it }
        if (strings == 0 && items.any { it.replace("_", "").toDoubleOrNull() == null && it != "true" && it != "false" }) return null
        val quoted = strings > 0 || items.isEmpty()
        return ConfigNode(path, CONFIG_KIND_LIST, items = items, comment = comment, start = start, end = start + rest.length) { change ->
            change.items.orEmpty().joinToString(", ", "[", "]") { item ->
                if (quoted ||
                    (item.toDoubleOrNull() == null && item != "true" && item != "false")
                ) {
                    ConfigFormats.doubleQuote(item)
                } else {
                    item
                }
            }
        }
    }

    /** Where the key of a key = value line ends: the = outside quotes, or null. */
    private fun keyEnd(line: String): Int? {
        var quote: Char? = null
        for (j in line.indices) {
            val c = line[j]
            if (quote != null) {
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '=') {
                return j
            } else if (c == '#') {
                return null
            }
        }
        return null
    }

    private fun splitKey(key: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        for (c in key) {
            when {
                quote != null -> if (c == quote) quote = null else current.append(c)
                c == '"' || c == '\'' -> quote = c
                c == '.' -> {
                    parts += current.toString().trim()
                    current.clear()
                }
                else -> current.append(c)
            }
        }
        parts += current.toString().trim()
        return parts
    }

    private fun splitComment(
        line: String,
        from: Int,
    ): Pair<String, String> {
        val part = line.substring(from.coerceAtMost(line.length))
        var quote: Char? = null
        var j = 0
        while (j < part.length) {
            val c = part[j]
            if (quote != null) {
                if (c == '\\' && quote == '"') {
                    j += 2
                    continue
                }
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '#') {
                return part.substring(0, j).trim() to part.substring(j + 1)
            }
            j++
        }
        return part.trim() to ""
    }

    private fun unquote(value: String): String? {
        if (value.length < 2 || value.last() != value[0]) return null
        val inner = value.substring(1, value.length - 1)
        if (value[0] == '\'') return if ('\'' in inner) null else inner
        val out = StringBuilder()
        var j = 0
        while (j < inner.length) {
            val c = inner[j]
            if (c == '"') return null
            if (c != '\\') {
                out.append(c)
                j++
                continue
            }
            if (j + 1 >= inner.length) return null
            when (val e = inner[j + 1]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                'b' -> out.append('\b')
                'f' -> out.append('\u000c')
                '"', '\\' -> out.append(e)
                'u' -> {
                    if (j + 6 > inner.length) return null
                    out.append(inner.substring(j + 2, j + 6).toIntOrNull(16)?.toChar() ?: return null)
                    j += 4
                }
                else -> return null
            }
            j += 2
        }
        return out.toString()
    }

    private fun splitItems(inside: String): List<String>? {
        if (inside.isBlank()) return emptyList()
        val items = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        for (c in inside) {
            when {
                quote != null -> {
                    current.append(c)
                    if (c == quote) quote = null
                }
                c == '"' || c == '\'' -> {
                    quote = c
                    current.append(c)
                }
                c == ',' -> {
                    items += current.toString().trim()
                    current.clear()
                }
                else -> current.append(c)
            }
        }
        if (quote != null) return null
        if (current.isNotBlank()) items += current.toString().trim()
        return items
    }

    /** The next line after a value that may carry on: multi-line strings and lists. */
    private fun skipMultiline(
        i: Int,
        rest: String,
    ): Int {
        val opener = listOf("\"\"\"", "'''").firstOrNull { rest.startsWith(it) }
        if (opener != null) {
            if (rest.length >= 6 && rest.endsWith(opener)) return i + 1
            var j = i + 1
            while (j < lines.size && !lines[j].contains(opener)) j++
            return j + 1
        }
        if (rest.startsWith("[") && !rest.endsWith("]")) {
            var depth = rest.count { it == '[' } - rest.count { it == ']' }
            var j = i + 1
            while (j < lines.size && depth > 0) {
                val (part, _) = splitComment(ConfigFormats.content(lines[j]), 0)
                depth += part.count { it == '[' } - part.count { it == ']' }
                j++
            }
            return j
        }
        return i + 1
    }
}
