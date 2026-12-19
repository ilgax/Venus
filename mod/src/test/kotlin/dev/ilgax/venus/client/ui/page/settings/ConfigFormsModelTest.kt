package dev.ilgax.venus.client.ui.page.settings

import dev.ilgax.venus.protocol.CONFIG_KIND_BOOLEAN
import dev.ilgax.venus.protocol.CONFIG_KIND_LIST
import dev.ilgax.venus.protocol.CONFIG_KIND_SECTION
import dev.ilgax.venus.protocol.CONFIG_KIND_TEXT
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ConfigFilesPacket
import dev.ilgax.venus.state.ConfigContentView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigFormsModelTest {
    private val values = sampleConfigValues()

    @Test
    fun `keys, labels and the tab name`() {
        assertEquals("general\u0000max-homes", ConfigFormsModel.keyOf(values[2]))
        assertEquals("Max homes", ConfigFormsModel.label(values[2]))
        assertEquals("max-homes", ConfigFormsModel.rawKey(values[2]))
        assertEquals("name", ConfigFormsModel.rawKey(configValue("general.name", CONFIG_KIND_TEXT)))
        assertNull(ConfigFormsModel.rawKey(configValue("general.Name", CONFIG_KIND_TEXT)))
        assertEquals("Plugins", ConfigFormsModel.tabLabel(null))
        assertEquals("Plugins", ConfigFormsModel.tabLabel("plugin"))
        assertEquals("Mods", ConfigFormsModel.tabLabel("mod"))
    }

    @Test
    fun `each key kind gets a control and lists with commas are left to Files`() {
        assertEquals(
            listOf(
                ConfigControl.SECTION,
                ConfigControl.BOOLEAN,
                ConfigControl.NUMBER,
                ConfigControl.TEXT,
                ConfigControl.LIST,
                ConfigControl.READ_ONLY,
            ),
            values.map(ConfigFormsModel::controlOf),
        )
        val commas = configValue("a.b", CONFIG_KIND_LIST, items = listOf("x, y"))
        assertEquals(ConfigControl.READ_ONLY, ConfigFormsModel.controlOf(commas))
        assertEquals(ConfigControl.READ_ONLY, ConfigFormsModel.controlOf(configValue("a.c", CONFIG_KIND_TEXT, editable = false)))
    }

    @Test
    fun `editing a scalar changes the draft and editing it back drops the change`() {
        val debug = values[1]
        val draft = ConfigFormsModel.edited(emptyMap(), debug, "true")
        assertEquals(mapOf(ConfigFormsModel.keyOf(debug) to ConfigChange(debug.path, "true")), draft)
        assertEquals("true", ConfigFormsModel.shown(debug, draft.values.single()))
        assertEquals("false", ConfigFormsModel.shown(debug, null))
        assertTrue(ConfigFormsModel.edited(draft, debug, "false").isEmpty())
    }

    @Test
    fun `a list edits as comma separated items`() {
        val worlds = values[4]
        assertEquals("world, nether", ConfigFormsModel.shown(worlds, null))
        val draft = ConfigFormsModel.edited(emptyMap(), worlds, " world ,, end ")
        assertEquals(listOf("world", "end"), draft.values.single().items)
        assertEquals("world, end", ConfigFormsModel.shown(worlds, draft.values.single()))
        assertTrue(ConfigFormsModel.edited(draft, worlds, "world, nether").isEmpty())
    }

    @Test
    fun `problems come from the protocol and the first one wins`() {
        val homes = values[2]
        val change = ConfigChange(homes.path, "many")
        assertEquals("Max homes must be a whole number.", ConfigFormsModel.problem(homes, change))
        assertNull(ConfigFormsModel.problem(homes, null))
        assertNull(ConfigFormsModel.problem(homes, ConfigChange(homes.path, "4")))
        val draft =
            linkedMapOf(
                ConfigFormsModel.keyOf(values[1]) to ConfigChange(values[1].path, "true"),
                ConfigFormsModel.keyOf(homes) to change,
            )
        assertEquals("Max homes must be a whole number.", ConfigFormsModel.firstProblem(draft, values))
        assertNull(ConfigFormsModel.firstProblem(emptyMap(), values))
    }

    @Test
    fun `files group by owner and search by path or owner`() {
        val packet =
            ConfigFilesPacket(
                "config_files",
                "f",
                listOf(
                    configFile("plugins/Essentials/config.yml", "Essentials"),
                    configFile("plugins/Essentials/kits.yml", "Essentials", tooBig = true),
                    configFile("plugins/Vault/config.yml", "Vault"),
                    configFile("server.properties", "Server"),
                ),
            )
        val rows = ConfigFormsModel.fileRows(packet, "")
        assertEquals(7, rows.size)
        assertEquals("Essentials", assertIs<ConfigFileRow.Owner>(rows[0]).name)
        assertEquals("config.yml", assertIs<ConfigFileRow.Entry>(rows[1]).name)
        assertEquals("kits.yml  (too big)", assertIs<ConfigFileRow.Entry>(rows[2]).name)
        assertEquals("server.properties", assertIs<ConfigFileRow.Entry>(rows[6]).name)
        // A query matches the path or the owner, keeping the owner's heading.
        val vault = ConfigFormsModel.fileRows(packet, "VAULT")
        assertEquals(2, vault.size)
        assertEquals("kits.yml  (too big)", (ConfigFormsModel.fileRows(packet, "kits")[1] as ConfigFileRow.Entry).name)
        assertTrue(ConfigFormsModel.fileRows(packet, "nothing").isEmpty())
        assertTrue(ConfigFormsModel.fileRows(null, "").isEmpty())
    }

    @Test
    fun `the form search matches path, label and comment and drops headings`() {
        assertEquals(6, ConfigFormsModel.formRows(values, "").size)
        assertEquals(listOf("general.debug"), ConfigFormsModel.formRows(values, "logs").map { it.value.path.joinToString(".") })
        assertEquals(listOf("general.max-homes"), ConfigFormsModel.formRows(values, "max homes").map { it.value.path.joinToString(".") })
        val byPath = ConfigFormsModel.formRows(values, "GENERAL")
        assertTrue(byPath.none { it.value.kind == CONFIG_KIND_SECTION })
        assertEquals(5, byPath.size)
    }

    @Test
    fun `editable rows name boxes from the config pools and lists from their own`() {
        val rows = ConfigFormsModel.formRows(values, "")
        assertEquals(
            listOf(null, null, SettingsFields.config(0), SettingsFields.config(1), SettingsFields.list(0), null),
            rows.map { it.field },
        )
        assertEquals(CONFIG_KIND_BOOLEAN, rows[1].value.kind)
    }

    @Test
    fun `empty texts say why`() {
        val packet = ConfigFilesPacket("config_files", "f", emptyList())
        assertEquals("boom", ConfigFormsModel.emptyFilesText("boom", null, ""))
        assertEquals("Looking for config files...", ConfigFormsModel.emptyFilesText(null, null, ""))
        assertEquals("No file matches \"x\".", ConfigFormsModel.emptyFilesText(null, packet, "x"))
        assertEquals("No config files found.", ConfigFormsModel.emptyFilesText(null, packet, ""))

        assertEquals("Reading a.yml...", ConfigFormsModel.emptyFormText("a.yml", null, ""))
        assertEquals("Reading a.yml...", ConfigFormsModel.emptyFormText("a.yml", ConfigContentView("a.yml", waiting = true), ""))
        val done = ConfigContentView("a.yml", complete = true)
        assertEquals("Bad yaml", ConfigFormsModel.emptyFormText("a.yml", done.copy(problem = "Bad yaml"), ""))
        assertEquals("Timed out", ConfigFormsModel.emptyFormText("a.yml", done.copy(error = "Timed out"), ""))
        assertEquals("No setting matches \"q\".", ConfigFormsModel.emptyFormText("a.yml", done, "q"))
        assertEquals("This file has no settings.", ConfigFormsModel.emptyFormText("a.yml", done, ""))
    }

    @Test
    fun `the bar says the problem, hint, progress, draft or the idle note`() {
        val reading = ConfigContentView("a.yml", values = values.take(2), total = 6, complete = false)
        val done = ConfigContentView("a.yml", complete = true)
        assertEquals(BarLine("1 setting needs fixing: A", BarTone.DANGER), ConfigFormsModel.barLine(listOf("A"), "hint", done, 1, "plugin"))
        assertEquals(BarLine("hint", BarTone.MUTED), ConfigFormsModel.barLine(emptyList(), "hint", reading, 1, "plugin"))
        assertEquals(BarLine("Reading 2 of 6...", BarTone.MUTED), ConfigFormsModel.barLine(emptyList(), null, reading, 0, "plugin"))
        assertEquals(
            BarLine("2 unsaved changes. Applies after a restart or the mod's reload command.", BarTone.TEXT),
            ConfigFormsModel.barLine(emptyList(), null, done, 2, "mod"),
        )
        assertEquals(
            BarLine("Changes apply after a restart or the plugin's reload command.", BarTone.MUTED),
            ConfigFormsModel.barLine(emptyList(), null, done, 0, null),
        )
        assertEquals("Print extra logs", ConfigFormsModel.hint(values[1]))
        assertEquals("general.max-homes", ConfigFormsModel.hint(values[2]))
    }
}
