package dev.ilgax.venus.client.ui.compose.editor

import dev.ilgax.venus.client.ui.compose.editor.TokenKind.BOOLEAN
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.COMMENT
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.KEY
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.LEVEL_DEBUG
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.LEVEL_ERROR
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.LEVEL_INFO
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.LEVEL_WARN
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.NULL
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.NUMBER
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.PUNCTUATION
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.SECTION
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.STRING
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.TEXT
import dev.ilgax.venus.client.ui.compose.editor.TokenKind.TIMESTAMP
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SyntaxTest {
    /** The line cut into `text to kind` pairs, for readable expectations. */
    private fun spans(
        language: SyntaxLanguage,
        line: String,
        state: Int = 0,
    ): List<Pair<String, TokenKind>> = language.tokenize(line, state).tokens.map { line.substring(it.start, it.end) to it.kind }

    private fun assertCovers(
        language: SyntaxLanguage,
        line: String,
        state: Int = 0,
    ) {
        val tokens = language.tokenize(line, state).tokens
        assertEquals(line, tokens.joinToString("") { line.substring(it.start, it.end) }, "tokens must cover '$line'")
    }

    private fun assertAllCover(
        language: SyntaxLanguage,
        vararg lines: String,
    ) = lines.forEach { assertCovers(language, it) }

    @Test
    fun `the language follows the file extension`() {
        assertEquals(SyntaxLanguage.YAML, SyntaxLanguage.forFileName("config/paper-global.yml"))
        assertEquals(SyntaxLanguage.YAML, SyntaxLanguage.forFileName("BUKKIT.YAML"))
        assertEquals(SyntaxLanguage.JSON, SyntaxLanguage.forFileName("usercache.json"))
        assertEquals(SyntaxLanguage.JSON, SyntaxLanguage.forFileName("pack.mcmeta"))
        assertEquals(SyntaxLanguage.PROPERTIES, SyntaxLanguage.forFileName("server.properties"))
        assertEquals(SyntaxLanguage.PROPERTIES, SyntaxLanguage.forFileName("a.cfg"))
        assertEquals(SyntaxLanguage.PROPERTIES, SyntaxLanguage.forFileName("b.conf"))
        assertEquals(SyntaxLanguage.TOML, SyntaxLanguage.forFileName("Cargo.toml"))
        assertEquals(SyntaxLanguage.LOG, SyntaxLanguage.forFileName("logs\\latest.log"))
        assertEquals(SyntaxLanguage.PLAIN, SyntaxLanguage.forFileName("readme.txt"))
        assertEquals(SyntaxLanguage.PLAIN, SyntaxLanguage.forFileName("Makefile"))
        assertEquals(SyntaxLanguage.PLAIN, SyntaxLanguage.forFileName(".yml.bak"))
    }

    @Test
    fun `plain text is one token and an empty line has none`() {
        assertEquals(listOf("anything: 1" to TEXT), spans(SyntaxLanguage.PLAIN, "anything: 1"))
        assertEquals(emptyList(), spans(SyntaxLanguage.PLAIN, ""))
        assertEquals(emptyList(), spans(SyntaxLanguage.YAML, ""))
    }

    // ---- YAML ----

    @Test
    fun `yaml key value pairs`() {
        assertEquals(
            listOf("  " to TEXT, "max-players" to KEY, ":" to PUNCTUATION, " " to TEXT, "20" to NUMBER),
            spans(SyntaxLanguage.YAML, "  max-players: 20"),
        )
        assertEquals(BOOLEAN, spans(SyntaxLanguage.YAML, "a: true").last().second)
        assertEquals(NULL, spans(SyntaxLanguage.YAML, "a: ~").last().second)
        assertEquals(NULL, spans(SyntaxLanguage.YAML, "a: null").last().second)
        assertEquals("Hello world" to STRING, spans(SyntaxLanguage.YAML, "motd: Hello world").last())
        assertEquals("\"a: b\"" to STRING, spans(SyntaxLanguage.YAML, "k: \"a: b\"").last())
        assertEquals(STRING, spans(SyntaxLanguage.YAML, "k: 'it''s'").last().second)
    }

    @Test
    fun `yaml comments sections and list items`() {
        assertEquals(listOf("# comment" to COMMENT), spans(SyntaxLanguage.YAML, "# comment"))
        assertEquals(listOf("  " to TEXT, "# indented" to COMMENT), spans(SyntaxLanguage.YAML, "  # indented"))
        val trailing = spans(SyntaxLanguage.YAML, "port: 25565 # default")
        assertEquals("# default" to COMMENT, trailing.last())
        assertEquals("25565" to NUMBER, trailing.first { it.second == NUMBER })
        // A hash inside a word is not a comment.
        assertEquals("a#b" to STRING, spans(SyntaxLanguage.YAML, "k: a#b").last())
        assertEquals(listOf("---" to PUNCTUATION), spans(SyntaxLanguage.YAML, "---"))
        val list = spans(SyntaxLanguage.YAML, "  - name: spawn")
        assertEquals("-" to PUNCTUATION, list[1])
        assertEquals("name" to KEY, list[3])
        assertEquals(listOf("  " to TEXT, "-" to PUNCTUATION, " " to TEXT, "item" to STRING), spans(SyntaxLanguage.YAML, "  - item"))
        assertEquals(listOf("world" to KEY, ":" to PUNCTUATION), spans(SyntaxLanguage.YAML, "world:"))
    }

    @Test
    fun `yaml flow collections quoted keys and block markers`() {
        val flow = spans(SyntaxLanguage.YAML, "k: [1, two, \"three\"]")
        assertEquals(
            listOf("k", ":", " ", "[", "1", ",", " ", "two", ",", " ", "\"three\"", "]"),
            flow.map { it.first },
        )
        assertEquals(NUMBER, flow[4].second)
        assertEquals(STRING, flow[7].second)
        val map = spans(SyntaxLanguage.YAML, "{a: 1}")
        assertEquals(KEY, map[1].second)
        assertEquals(NUMBER, map[4].second)
        assertEquals(KEY, spans(SyntaxLanguage.YAML, "\"quoted key\": 1").first().second)
        assertEquals("|" to PUNCTUATION, spans(SyntaxLanguage.YAML, "text: |").last())
        assertEquals("a:b" to STRING, spans(SyntaxLanguage.YAML, "k: a:b").last())
        assertEquals("http://x.y/z" to STRING, spans(SyntaxLanguage.YAML, "url: http://x.y/z").last())
    }

    @Test
    fun `yaml covers odd lines`() {
        assertAllCover(
            SyntaxLanguage.YAML,
            "",
            "   ",
            ":",
            "- ",
            "-",
            "k:",
            "k: \"unterminated",
            "k: 'x",
            "[",
            "}}",
            "a: # only comment",
            "- - - x",
            "\ttab: 1",
            "key:    value   ",
        )
        assertEquals("\"unterminated" to STRING, spans(SyntaxLanguage.YAML, "k: \"unterminated").last())
    }

    // ---- JSON ----

    @Test
    fun `json keys strings numbers literals and punctuation`() {
        assertEquals(
            listOf("{" to PUNCTUATION, "\"a\"" to KEY, ":" to PUNCTUATION, " " to TEXT, "\"b\"" to STRING, "}" to PUNCTUATION),
            spans(SyntaxLanguage.JSON, "{\"a\": \"b\"}"),
        )
        val values =
            spans(
                SyntaxLanguage.JSON,
                "[1, -2.5e3, true, false, null]",
            ).filter { it.second != PUNCTUATION && it.first.isNotBlank() }
        assertEquals(
            listOf("1" to NUMBER, "-2.5e3" to NUMBER, "true" to BOOLEAN, "false" to BOOLEAN, "null" to NULL),
            values,
        )
    }

    @Test
    fun `json escapes unterminated strings and comments`() {
        assertEquals(listOf("\"a\\\"b\"" to STRING), spans(SyntaxLanguage.JSON, "\"a\\\"b\""))
        assertEquals(listOf("\"abc" to STRING), spans(SyntaxLanguage.JSON, "\"abc"))
        assertEquals("// note" to COMMENT, spans(SyntaxLanguage.JSON, "  1, // note").last())
        assertEquals(KEY, spans(SyntaxLanguage.JSON, "\"k\" : 1").first().second)
        assertAllCover(
            SyntaxLanguage.JSON,
            "",
            "  ",
            "}",
            "\"",
            "\\",
            "tru",
            "{\"a\":[{}]},",
        )
    }

    // ---- Properties ----

    @Test
    fun `properties lines`() {
        assertEquals(
            listOf("max-players" to KEY, "=" to PUNCTUATION, "20" to NUMBER),
            spans(SyntaxLanguage.PROPERTIES, "max-players=20"),
        )
        assertEquals(BOOLEAN, spans(SyntaxLanguage.PROPERTIES, "pvp=true").last().second)
        assertEquals("A Minecraft Server" to STRING, spans(SyntaxLanguage.PROPERTIES, "motd=A Minecraft Server").last())
        assertEquals(listOf("#Minecraft server properties" to COMMENT), spans(SyntaxLanguage.PROPERTIES, "#Minecraft server properties"))
        assertEquals(listOf("!x" to COMMENT), spans(SyntaxLanguage.PROPERTIES, "!x"))
        assertEquals(listOf("; ini" to COMMENT), spans(SyntaxLanguage.PROPERTIES, "; ini"))
        assertEquals(listOf("[section]" to SECTION), spans(SyntaxLanguage.PROPERTIES, "[section]"))
        // Empty values, spaces around the separator, a colon separator and a bare key.
        assertEquals(listOf("level-seed" to KEY, "=" to PUNCTUATION), spans(SyntaxLanguage.PROPERTIES, "level-seed="))
        assertEquals(
            listOf("a" to KEY, " " to TEXT, "=" to PUNCTUATION, " " to TEXT, "b" to STRING),
            spans(SyntaxLanguage.PROPERTIES, "a = b"),
        )
        assertEquals(PUNCTUATION, spans(SyntaxLanguage.PROPERTIES, "a:b")[1].second)
        assertEquals(listOf("lonely" to KEY), spans(SyntaxLanguage.PROPERTIES, "lonely"))
        // An escaped separator stays in the key; a # inside a value is not a comment.
        assertEquals("a\\=b" to KEY, spans(SyntaxLanguage.PROPERTIES, "a\\=b=c").first())
        assertEquals("x # y" to STRING, spans(SyntaxLanguage.PROPERTIES, "k=x # y").last())
        assertAllCover(
            SyntaxLanguage.PROPERTIES,
            "",
            "   ",
            "=",
            "[",
            "\\",
            "k=v\\",
        )
    }

    // ---- TOML ----

    @Test
    fun `toml tables keys and values`() {
        assertEquals(listOf("[server]" to SECTION), spans(SyntaxLanguage.TOML, "[server]"))
        assertEquals(listOf("[[products]]" to SECTION), spans(SyntaxLanguage.TOML, "[[products]]"))
        assertEquals(listOf("[a.b]" to SECTION, " " to TEXT, "# c" to COMMENT), spans(SyntaxLanguage.TOML, "[a.b] # c"))
        val line = spans(SyntaxLanguage.TOML, "port = 25565")
        assertEquals(listOf("port" to KEY, " " to TEXT, "=" to PUNCTUATION, " " to TEXT, "25565" to NUMBER), line)
        assertEquals(STRING, spans(SyntaxLanguage.TOML, "name = \"Venus\"").last().second)
        assertEquals(STRING, spans(SyntaxLanguage.TOML, "path = 'C:\\x'").last().second)
        assertEquals(BOOLEAN, spans(SyntaxLanguage.TOML, "on = false").last().second)
        assertEquals(NUMBER, spans(SyntaxLanguage.TOML, "when = 1979-05-27T07:32:00Z").last().second)
        assertEquals(NUMBER, spans(SyntaxLanguage.TOML, "n = 1_000").last().second)
        assertEquals(NUMBER, spans(SyntaxLanguage.TOML, "h = 0xDEAD").last().second)
        assertEquals(KEY, spans(SyntaxLanguage.TOML, "\"quoted key\" = 1").first().second)
        assertEquals("# note" to COMMENT, spans(SyntaxLanguage.TOML, "x = 1 # note").last())
        assertEquals("a.b.c" to KEY, spans(SyntaxLanguage.TOML, "a.b.c = 1").first())
    }

    @Test
    fun `toml arrays and inline tables`() {
        val array = spans(SyntaxLanguage.TOML, "ports = [80, 443]")
        assertEquals(listOf("ports", " ", "=", " ", "[", "80", ",", " ", "443", "]"), array.map { it.first })
        assertEquals(NUMBER, array[5].second)
        val inline = spans(SyntaxLanguage.TOML, "p = { x = 1, y = \"s\" }")
        assertEquals(listOf("x" to KEY, "y" to KEY), inline.filter { it.second == KEY }.drop(1))
        assertEquals(STRING, inline.first { it.first == "\"s\"" }.second)
    }

    @Test
    fun `toml multi line strings carry state to the next lines`() {
        val open = SyntaxLanguage.TOML.tokenize("text = \"\"\"first", 0)
        assertEquals(1, open.endState)
        assertEquals(STRING, open.tokens.last().kind)
        val middle = SyntaxLanguage.TOML.tokenize("# not a comment [x]", 1)
        assertEquals(1, middle.endState)
        assertEquals(listOf(STRING), middle.tokens.map { it.kind })
        val close = SyntaxLanguage.TOML.tokenize("last\"\"\" # after", 1)
        assertEquals(0, close.endState)
        assertEquals(listOf(STRING, TEXT, COMMENT), close.tokens.map { it.kind })
        assertEquals(2, SyntaxLanguage.TOML.tokenize("s = '''x", 0).endState)
        // A multi-line string that opens and closes on one line is not carried.
        assertEquals(0, SyntaxLanguage.TOML.tokenize("s = \"\"\"x\"\"\"", 0).endState)
        // An escaped quote does not end a basic multi-line string.
        assertEquals(1, SyntaxLanguage.TOML.tokenize("a\\\"\"b", 1).endState)
        for (line in listOf("", "=", "[", "\"", "'''", "\"\"\"", "a = \"unterminated")) {
            assertCovers(SyntaxLanguage.TOML, line)
            assertCovers(SyntaxLanguage.TOML, line, state = 1)
        }
    }

    // ---- Logs ----

    @Test
    fun `log lines take the level colour for the message`() {
        val info = spans(SyntaxLanguage.LOG, "[12:00:00] [Server thread/INFO]: Done (3.2s)!")
        assertEquals("[12:00:00]" to TIMESTAMP, info.first())
        assertEquals(" [Server thread/INFO]: " to COMMENT, info.first { it.second == COMMENT })
        assertEquals("Done (3.2s)!" to LEVEL_INFO, info.last())
        assertEquals(LEVEL_WARN, spans(SyntaxLanguage.LOG, "[12:00:01] [Server thread/WARN]: Can't keep up!").last().second)
        assertEquals(LEVEL_ERROR, spans(SyntaxLanguage.LOG, "[12:00:02] [main/ERROR]: boom").last().second)
        assertEquals(LEVEL_DEBUG, spans(SyntaxLanguage.LOG, "[12:00:02] [main/DEBUG]: detail").last().second)
        assertEquals(LEVEL_WARN, spans(SyntaxLanguage.LOG, "[WARN] short form").last().second)
    }

    @Test
    fun `paper style lines are recognised`() {
        val line = spans(SyntaxLanguage.LOG, "[12:00:00 WARN]: Something odd")
        assertEquals("[12:00:00" to TIMESTAMP, line.first())
        assertEquals("WARN" to LEVEL_WARN, line[2])
        assertEquals("Something odd" to LEVEL_WARN, line.last())
        assertEquals("Hi" to LEVEL_INFO, spans(SyntaxLanguage.LOG, "[12:00:00 INFO]: Hi").last())
    }

    @Test
    fun `stack traces keep the colour of the error above them`() {
        val head = SyntaxLanguage.LOG.tokenize("[12:00:00] [Server thread/ERROR]: Crash", 0)
        assertTrue(head.endState != 0)
        val at = SyntaxLanguage.LOG.tokenize("\tat net.minecraft.Foo.bar(Foo.java:1)", head.endState)
        assertEquals(listOf(LEVEL_ERROR), at.tokens.map { it.kind })
        assertEquals(head.endState, at.endState)
        val caused = SyntaxLanguage.LOG.tokenize("Caused by: java.lang.Oops", head.endState)
        assertEquals(LEVEL_ERROR, caused.tokens.single().kind)
        // A plain line ends it, as does an info line (no carry).
        val plain = SyntaxLanguage.LOG.tokenize("Some other text", head.endState)
        assertEquals(0, plain.endState)
        assertEquals(TEXT, plain.tokens.single().kind)
        assertEquals(0, SyntaxLanguage.LOG.tokenize("[12:00:00] [x/INFO]: ok", 0).endState)
        assertEquals(
            TEXT,
            SyntaxLanguage.LOG
                .tokenize("\tat nothing", 0)
                .tokens
                .single()
                .kind,
        )
        assertAllCover(
            SyntaxLanguage.LOG,
            "",
            "[",
            "[12:00:00]",
            "[12:00:00] ",
            "[12:00:00 INFO]:",
            "]]",
        )
    }

    // ---- Cache ----

    @Test
    fun `the cache tokenizes a line once until it changes`() {
        val lines = arrayListOf("a: 1", "b: 2", "c: 3")
        val cache = LineTokenCache(SyntaxLanguage.YAML)
        for (i in lines.indices) cache.tokens(i, lines)
        assertEquals(3, cache.tokenizedLines)
        for (i in lines.indices) cache.tokens(i, lines)
        assertEquals(3, cache.tokenizedLines)
        lines[1] = "b: changed"
        cache.tokens(1, lines)
        assertEquals(4, cache.tokenizedLines)
        // Inserting a line moves the entries below it, which stay cached.
        lines.add(1, "new: 1")
        cache.replaced(1, 0, 1)
        for (i in lines.indices) cache.tokens(i, lines)
        assertEquals(5, cache.tokenizedLines)
        lines.removeAt(0)
        cache.replaced(0, 1, 0)
        for (i in lines.indices) cache.tokens(i, lines)
        assertEquals(5, cache.tokenizedLines)
    }

    @Test
    fun `a stateful cache re-tokenizes later lines when a multi line string opens`() {
        val lines = arrayListOf("a = 1", "# comment", "b = 2")
        val cache = LineTokenCache(SyntaxLanguage.TOML)
        assertEquals(COMMENT, cache.tokens(1, lines).single().kind)
        lines[0] = "a = \"\"\"open"
        cache.replaced(0, 1, 1)
        assertEquals(listOf(STRING), cache.tokens(1, lines).map { it.kind })
        assertEquals(STRING, cache.tokens(2, lines).last().kind)
        lines[0] = "a = 1"
        cache.replaced(0, 1, 1)
        assertEquals(COMMENT, cache.tokens(1, lines).single().kind)
    }
}
