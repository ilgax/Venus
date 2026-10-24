package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.CONFIG_FORMAT_JSON
import dev.ilgax.venus.protocol.CONFIG_FORMAT_PROPERTIES
import dev.ilgax.venus.protocol.CONFIG_FORMAT_TOML
import dev.ilgax.venus.protocol.CONFIG_FORMAT_YAML
import dev.ilgax.venus.protocol.CONFIG_KIND_BOOLEAN
import dev.ilgax.venus.protocol.CONFIG_KIND_DECIMAL
import dev.ilgax.venus.protocol.CONFIG_KIND_INTEGER
import dev.ilgax.venus.protocol.CONFIG_KIND_OTHER
import dev.ilgax.venus.protocol.CONFIG_KIND_SECTION
import dev.ilgax.venus.protocol.CONFIG_KIND_TEXT
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.configKeyLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigFormatsTest {
    private fun nodes(
        format: String,
        text: String,
    ) = ConfigFormats.parse(format, text).associateBy { it.path.joinToString(".") }

    private fun edit(
        format: String,
        text: String,
        vararg changes: ConfigChange,
    ): String {
        val byPath = ConfigFormats.parse(format, text).associateBy { it.path }
        return ConfigFormats.apply(text, changes.map { byPath.getValue(it.path) to it })
    }

    private val yaml =
        """
        |# My Plugin config
        |# Made by someone
        |
        |# How often to save, in minutes.
        |save-interval: 5 # keep it low
        |settings:
        |  # Shown to players.
        |  prefix: '&6[My] '
        |  # max-players: 5
        |  welcome: "Hi \"there\""
        |  ratio: 0.75
        |  enabled: true
        |  empty:
        |  worlds:
        |    - world
        |    - world_nether
        |  flow: [a, "b c"]
        |  rewards:
        |    - name: diamond
        |      amount: 2
        |  motd: |
        |    line one
        |    line two
        |  'quoted key': plain text here
        |after: done
        """.trimMargin()

    @Test
    fun `yaml keys, sections, lists and the comments above them`() {
        val nodes = nodes(CONFIG_FORMAT_YAML, yaml)
        val save = nodes.getValue("save-interval")
        assertEquals(CONFIG_KIND_INTEGER, save.kind)
        assertEquals("5", save.value)
        // The file's header ends in a blank line, so only the comment right above sticks, plus the one after it.
        assertEquals("How often to save, in minutes. keep it low", save.comment)
        assertEquals(CONFIG_KIND_SECTION, nodes.getValue("settings").kind)
        assertEquals("&6[My] ", nodes.getValue("settings.prefix").value)
        assertEquals("Shown to players.", nodes.getValue("settings.prefix").comment)
        // A commented-out key isn't a hint.
        assertEquals("", nodes.getValue("settings.welcome").comment)
        assertEquals("Hi \"there\"", nodes.getValue("settings.welcome").value)
        assertEquals(CONFIG_KIND_DECIMAL, nodes.getValue("settings.ratio").kind)
        assertEquals(CONFIG_KIND_BOOLEAN, nodes.getValue("settings.enabled").kind)
        assertEquals(CONFIG_KIND_TEXT, nodes.getValue("settings.empty").kind)
        assertEquals(listOf("world", "world_nether"), nodes.getValue("settings.worlds").items)
        assertEquals(listOf("a", "b c"), nodes.getValue("settings.flow").items)
        assertEquals(CONFIG_KIND_OTHER, nodes.getValue("settings.rewards").kind)
        assertFalse(nodes.getValue("settings.rewards").editable)
        assertEquals(CONFIG_KIND_OTHER, nodes.getValue("settings.motd").kind)
        assertEquals("plain text here", nodes.getValue("settings.quoted key").value)
        assertEquals("done", nodes.getValue("after").value)
        assertFalse("settings.rewards.name" in nodes || "settings.amount" in nodes || "amount" in nodes)
    }

    @Test
    fun `yaml edits touch only their values`() {
        val updated =
            edit(
                CONFIG_FORMAT_YAML,
                yaml,
                ConfigChange(listOf("save-interval"), "10"),
                ConfigChange(listOf("settings", "prefix"), "it's"),
                ConfigChange(listOf("settings", "welcome"), "a: b"),
                ConfigChange(listOf("settings", "empty"), "yes"),
                ConfigChange(listOf("settings", "worlds"), items = listOf("lobby", "true")),
                ConfigChange(listOf("settings", "flow"), items = listOf("x", "y, z")),
                ConfigChange(listOf("settings", "quoted key"), "# not a comment"),
            )
        val expected =
            yaml
                .replace("save-interval: 5 # keep it low", "save-interval: 10 # keep it low")
                .replace("prefix: '&6[My] '", "prefix: 'it''s'")
                .replace("welcome: \"Hi \\\"there\\\"\"", "welcome: \"a: b\"")
                .replace("  empty:\n", "  empty: \"yes\"\n")
                .replace("    - world\n    - world_nether", "    - lobby\n    - \"true\"")
                .replace("flow: [a, \"b c\"]", "flow: [x, \"y, z\"]")
                .replace("'quoted key': plain text here", "'quoted key': \"# not a comment\"")
        assertEquals(expected, updated)
        val reread = nodes(CONFIG_FORMAT_YAML, updated)
        assertEquals("it's", reread.getValue("settings.prefix").value)
        assertEquals(listOf("lobby", "true"), reread.getValue("settings.worlds").items)
        assertEquals("# not a comment", reread.getValue("settings.quoted key").value)
    }

    @Test
    fun `json with comments, nested objects and lists`() {
        val text =
            """
            |{
            |  // Render distance in chunks
            |  "distance": 12,
            |  "scale": 1.5,
            |  "fancy": false,
            |  "name": "My \"mod\"",
            |  "nested": { "inner": "x", "deep": { "on": true } },
            |  "tags": ["a", "b"],
            |  "numbers": [1, 2, 3],
            |  "objects": [{"a": 1}],
            |  "nothing": null
            |}
            """.trimMargin()
        val nodes = nodes(CONFIG_FORMAT_JSON, text)
        assertEquals("Render distance in chunks", nodes.getValue("distance").comment)
        assertEquals(CONFIG_KIND_INTEGER, nodes.getValue("distance").kind)
        assertEquals(CONFIG_KIND_DECIMAL, nodes.getValue("scale").kind)
        assertEquals("My \"mod\"", nodes.getValue("name").value)
        assertEquals(CONFIG_KIND_SECTION, nodes.getValue("nested").kind)
        assertEquals(CONFIG_KIND_BOOLEAN, nodes.getValue("nested.deep.on").kind)
        assertEquals(listOf("1", "2", "3"), nodes.getValue("numbers").items)
        assertEquals(CONFIG_KIND_OTHER, nodes.getValue("objects").kind)
        assertEquals(CONFIG_KIND_OTHER, nodes.getValue("nothing").kind)
        val updated =
            edit(
                CONFIG_FORMAT_JSON,
                text,
                ConfigChange(listOf("distance"), "8"),
                ConfigChange(listOf("nested", "inner"), "new \\ value"),
                ConfigChange(listOf("tags"), items = listOf("c")),
                ConfigChange(listOf("numbers"), items = listOf("4", "5")),
            )
        assertEquals(
            text
                .replace("\"distance\": 12", "\"distance\": 8")
                .replace("\"inner\": \"x\"", "\"inner\": \"new \\\\ value\"")
                .replace("[\"a\", \"b\"]", "[\"c\"]")
                .replace("[1, 2, 3]", "[4, 5]"),
            updated,
        )
    }

    @Test
    fun `properties keep their comments and escapes`() {
        val text = "# Seconds between saves\r\ninterval=30\r\nurl=http\\://example.com\r\n"
        val nodes = nodes(CONFIG_FORMAT_PROPERTIES, text)
        assertEquals("Seconds between saves", nodes.getValue("interval").comment)
        assertEquals("http://example.com", nodes.getValue("url").value)
        val updated = edit(CONFIG_FORMAT_PROPERTIES, text, ConfigChange(listOf("url"), "https://venus.dev"))
        assertEquals("# Seconds between saves\r\ninterval=30\r\nurl=https\\://venus.dev\r\n", updated)
    }

    @Test
    fun `toml tables, values, lists and what's left to Files`() {
        val text =
            """
            |# Top comment
            |
            |title = "Example" # the name
            |
            |# Client options
            |[client]
            |# How bright
            |brightness = 0.5
            |enabled = true
            |count = 1_000
            |mods = ["a", 'b']
            |multi = [
            |  1,
            |  2,
            |]
            |text = '''
            |long
            |'''
            |"dotted.key" = 'lit'
            |
            |[[servers]]
            |name = "one"
            |
            |[after]
            |x = 1
            """.trimMargin()
        val nodes = nodes(CONFIG_FORMAT_TOML, text)
        assertEquals("the name", nodes.getValue("title").comment)
        assertEquals("Client options", nodes.getValue("client").comment)
        assertEquals(CONFIG_KIND_SECTION, nodes.getValue("client").kind)
        assertEquals("How bright", nodes.getValue("client.brightness").comment)
        assertEquals(CONFIG_KIND_DECIMAL, nodes.getValue("client.brightness").kind)
        assertEquals("1000", nodes.getValue("client.count").value)
        assertEquals(listOf("a", "b"), nodes.getValue("client.mods").items)
        assertEquals(CONFIG_KIND_OTHER, nodes.getValue("client.multi").kind)
        assertEquals(CONFIG_KIND_OTHER, nodes.getValue("client.text").kind)
        assertEquals("lit", nodes.getValue("client.dotted.key").value)
        assertEquals(CONFIG_KIND_OTHER, nodes.getValue("servers").kind)
        assertFalse("servers.name" in nodes)
        assertEquals("1", nodes.getValue("after.x").value)
        val updated =
            edit(
                CONFIG_FORMAT_TOML,
                text,
                ConfigChange(listOf("title"), "New \"one\""),
                ConfigChange(listOf("client", "enabled"), "false"),
                ConfigChange(listOf("client", "mods"), items = listOf("c")),
                ConfigChange(listOf("client", "dotted.key"), "it's"),
            )
        assertTrue("title = \"New \\\"one\\\"\" # the name" in updated)
        assertTrue("enabled = false\n" in updated)
        assertTrue("mods = [\"c\"]" in updated)
        assertTrue("\"dotted.key\" = \"it's\"" in updated)
        assertEquals(text.lines().size, updated.lines().size)
    }

    @Test
    fun `keys read as labels`() {
        assertEquals("Max entity cramming", configKeyLabel("max-entity-cramming"))
        assertEquals("Max entity cramming", configKeyLabel("maxEntityCramming"))
        assertEquals("Use TPS limit", configKeyLabel("use_TPS_limit"))
    }
}
