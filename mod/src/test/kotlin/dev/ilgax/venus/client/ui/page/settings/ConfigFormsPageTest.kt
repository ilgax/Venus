package dev.ilgax.venus.client.ui.page.settings

import dev.ilgax.venus.client.ui.compose.isOn
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.CONFIG_KIND_TEXT
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ConfigFile
import dev.ilgax.venus.protocol.ConfigValue
import dev.ilgax.venus.state.ConfigFilesView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigFormsPageTest {
    private val h = SettingsHarness()

    private val files =
        listOf(
            configFile("plugins/Essentials/config.yml", "Essentials"),
            configFile("plugins/Essentials/kits.yml", "Essentials", tooBig = true),
            configFile("plugins/Vault/config.yml", "Vault"),
        )

    @AfterTest
    fun tearDown() = h.dispose()

    /** Opens the tab with [files] listed. */
    private fun openTab(files: List<ConfigFile> = this.files) {
        h.ready()
        h.tab("Plugins")
        h.answerFiles(files)
    }

    /** Opens plugins/Vault/config.yml (the second "config.yml") with [values] read. */
    private fun openFile(
        values: List<ConfigValue> = sampleConfigValues(),
        index: Int = 0,
    ) {
        openTab()
        h.click(h.fileEntries("config.yml")[index])
        h.answerContent(values)
    }

    private fun SettingsHarness.fileEntries(name: String) = all().filterIsInstance<CanvasNode>().filter { it.layoutKey == name }.toList()

    // ---- The tab and the list ----

    @Test
    fun `the tab asks for the files once and lists them grouped by owner`() {
        h.ready()
        assertEquals(0, h.fileRequests)
        h.tab("Plugins")
        assertTrue(h.state.configsOpen)
        assertEquals(SettingsView.CONFIGS, h.state.view)
        assertEquals(1, h.fileRequests)
        assertTrue(h.hasText("Looking for config files..."))
        h.answerFiles(files)
        assertTrue(h.drawsText("config.yml"))
        assertTrue(h.drawsText("kits.yml  (too big)"))
        assertEquals(2, h.fileEntries("config.yml").size)
        // Back to server.properties and again: not asked twice.
        h.tab("General")
        h.tab("Plugins")
        assertEquals(1, h.fileRequests)
        // The hint card shows beside the list until a file is picked.
        assertTrue(h.hasText("Pick a config file to edit it here."))
    }

    @Test
    fun `a Fabric server calls the tab Mods`() {
        h.ready()
        h.tab("Plugins")
        h.answerFiles(files, kind = "mod")
        assertEquals("Mods", h.state.tabLabels.last())
        assertFalse(h.state.tabLabels.contains("Plugins"))
    }

    @Test
    fun `the list says when it is empty, filtered to nothing or failed`() {
        openTab(emptyList())
        assertTrue(h.hasText("No config files found."))
        h.type(SettingsFields.SEARCH, "zzz")
        assertTrue(h.hasText("No file matches \"zzz\"."))

        val failing = SettingsHarness()
        failing.ready()
        failing.tab("Plugins")
        failing.configSession.files = ConfigFilesView("files-1", error = "Config files aren't available")
        failing.frame()
        assertTrue(failing.hasText("Config files aren't available"))
        failing.dispose()
    }

    @Test
    fun `the search narrows the file list by path or owner`() {
        openTab()
        h.type(SettingsFields.SEARCH, "vault")
        assertEquals(1, h.fileEntries("config.yml").size)
        assertFalse(h.drawsText("kits.yml  (too big)"))
        assertEquals(listOf("vault"), listOf(h.state.query))
    }

    @Test
    fun `a file too big for a form only toasts`() {
        openTab()
        h.click(h.fileEntries("kits.yml  (too big)").single())
        assertEquals(
            listOf(ToastCall(ToastKind.WARN, "Too big for a form", "Open plugins/Essentials/kits.yml in Files to edit it.")),
            h.toasts,
        )
        assertNull(h.state.configs.openPath)
        assertTrue(h.reads.isEmpty())
    }

    // ---- The form ----

    @Test
    fun `picking a file reads it and the form draws each kind of key`() {
        openFile()
        assertEquals("plugins/Essentials/config.yml", h.state.configs.openPath)
        assertEquals(listOf("plugins/Essentials/config.yml" to 0), h.reads)
        assertTrue(h.hasText("plugins/Essentials/config.yml"))
        // A heading, a toggle, a number, text, a list and something only Files can edit.
        assertTrue(h.hasRow("General") && h.hasRow("Debug") && h.hasRow("Max homes") && h.hasRow("Prefix") && h.hasRow("Worlds"))
        assertFalse(h.rowSwitch("Debug")!!.isOn)
        assertEquals("3", h.rowField("Max homes")!!.value)
        assertEquals("[Home]", h.rowField("Prefix")!!.value)
        assertEquals("world, nether", h.rowField("Worlds")!!.value)
        assertEquals(SettingsFields.list(0), h.rowField("Worlds")!!.key)
        assertEquals(SettingsFields.config(0), h.rowField("Max homes")!!.key)
        assertTrue(h.texts().contains("edit in Files"))
        // The comment is drawn under the key.
        assertTrue(h.drawsText("Print extra logs"))
        assertEquals("Changes apply after a restart or the plugin's reload command.", h.state.configs.barLine.text)
        assertFalse(h.hasButton("Save"))
    }

    @Test
    fun `a wide page shows list and form together, a narrow one the form with a back button`() {
        openFile()
        assertEquals(2, h.fileEntries("config.yml").size)
        assertFalse(h.hasButton("< Files"))

        val narrow = SettingsHarness(width = 400)
        narrow.ready()
        narrow.tab("Plugins")
        narrow.answerFiles(files)
        narrow.click(narrow.fileEntries("config.yml")[0])
        narrow.answerContent(sampleConfigValues())
        assertTrue(narrow.hasButton("< Files"))
        assertTrue(narrow.fileEntries("config.yml").isEmpty())
        narrow.click("< Files")
        assertNull(narrow.state.configs.openPath)
        assertEquals(2, narrow.fileEntries("config.yml").size)
        narrow.dispose()
    }

    @Test
    fun `reading a file shows progress and says so while nothing has arrived`() {
        openTab()
        h.click(h.fileEntries("config.yml")[0])
        assertTrue(h.hasText("Reading plugins/Essentials/config.yml..."))
        h.answerContent(sampleConfigValues().take(3), total = 6, next = 3)
        assertEquals("Reading 3 of 6...", h.state.configs.barLine.text)
        // The next page is asked for as soon as the last arrives.
        assertEquals(listOf("plugins/Essentials/config.yml" to 0, "plugins/Essentials/config.yml" to 3), h.reads)
        assertFalse(h.state.configs.canSave)
        h.answerContent(sampleConfigValues().drop(3), offset = 3, total = 6)
        assertTrue(h.hasRow("Worlds"))
        assertEquals(2, h.reads.size)
    }

    @Test
    fun `a file that cannot be read or has nothing in it says so`() {
        openTab()
        h.click(h.fileEntries("config.yml")[0])
        h.answerContent(emptyList(), problem = "Not valid YAML")
        assertTrue(h.hasText("Not valid YAML"))

        val empty = SettingsHarness()
        empty.ready()
        empty.tab("Plugins")
        empty.answerFiles(files)
        empty.click(empty.fileEntries("config.yml")[0])
        empty.answerContent(emptyList())
        assertTrue(empty.hasText("This file has no settings."))
        empty.type(SettingsFields.SEARCH, "x")
        assertTrue(empty.hasText("No setting matches \"x\"."))
        empty.dispose()
    }

    @Test
    fun `typing, toggling and list edits fill the draft and the dot and the buttons follow`() {
        openFile()
        h.typeInRow("Max homes", "5")
        h.click(h.rowSwitch("Debug")!!)
        h.typeInRow("Worlds", "world, end")
        val draft = h.state.configs.draft
        assertEquals(
            listOf(
                ConfigChange(listOf("general", "max-homes"), "5"),
                ConfigChange(listOf("general", "debug"), "true"),
                ConfigChange(listOf("general", "worlds"), items = listOf("world", "end")),
            ),
            draft.values.toList(),
        )
        assertTrue(h.hasButton("Save") && h.hasButton("Discard"))
        assertEquals("3 unsaved changes. Applies after a restart or the plugin's reload command.", h.state.configs.barLine.text)
        // Back to the original drops a change.
        h.typeInRow("Max homes", "3")
        assertEquals(2, h.state.configs.draft.size)
    }

    @Test
    fun `a wrong value shows the problem and blocks Save`() {
        openFile()
        h.typeInRow("Max homes", "lots")
        assertEquals("Max homes must be a whole number.", h.state.configs.firstProblem)
        assertTrue(h.hasText("Max homes must be a whole number."))
        assertTrue(h.rowField("Max homes")!!.error)
        assertEquals("1 setting needs fixing: Max homes", h.state.configs.barLine.text)
        assertFalse(h.enabled("Save"))
        h.click("Save")
        assertTrue(h.configSaves.isEmpty())
        h.typeInRow("Max homes", "4")
        assertTrue(h.enabled("Save"))
    }

    @Test
    fun `an echo from rebinding a box is not an edit`() {
        openFile()
        val box = h.rowField("Worlds")!!
        box.onValueChange!!.invoke(box.value)
        h.frame()
        assertFalse(h.state.configs.hasDraft)
    }

    @Test
    fun `save sends the changes with the file's path and modified time`() {
        openFile()
        h.typeInRow("Prefix", "[Hm]")
        h.click("Save")
        assertEquals(
            listOf(ConfigSaveCall("plugins/Essentials/config.yml", 3, listOf(ConfigChange(listOf("general", "prefix"), "[Hm]")))),
            h.configSaves,
        )
        assertEquals("config-save-1", h.state.configs.pendingSave)
        assertTrue(h.hasButton("..."))
        assertFalse(h.enabled("..."))
        assertFalse(h.enabled("Discard"))
    }

    @Test
    fun `a saved file toasts, clears the draft and is read again`() {
        openFile()
        h.typeInRow("Prefix", "[Hm]")
        h.click("Save")
        h.answerConfigSave(true, "Saved 1 value")
        assertEquals(listOf(ToastCall(ToastKind.SUCCESS, "Config saved", "Saved 1 value")), h.toasts)
        assertFalse(h.state.configs.hasDraft)
        assertEquals("plugins/Essentials/config.yml" to 0, h.reads.last())
        assertNull(h.state.configs.pendingSave)
    }

    @Test
    fun `a failed save toasts and keeps the draft`() {
        openFile()
        h.typeInRow("Prefix", "[Hm]")
        h.click("Save")
        h.answerConfigSave(false, "File changed")
        assertEquals(listOf(ToastCall(ToastKind.DANGER, "Couldn't save", "File changed")), h.toasts)
        assertTrue(h.state.configs.hasDraft)
        assertTrue(h.enabled("Save"))
    }

    @Test
    fun `discard drops the changes and the boxes show the file again`() {
        openFile()
        h.typeInRow("Prefix", "[Hm]")
        h.click("Discard")
        assertFalse(h.state.configs.hasDraft)
        assertEquals("[Home]", h.rowField("Prefix")!!.value)
    }

    @Test
    fun `the form search finds keys by label, path or comment and ends at nothing`() {
        openFile()
        h.type(SettingsFields.SEARCH, "logs")
        assertTrue(h.hasRow("Debug"))
        assertFalse(h.hasRow("Max homes"))
        // A search over the form leaves the file list as it is.
        assertEquals(2, h.fileEntries("config.yml").size)
        h.type(SettingsFields.SEARCH, "zzz")
        assertTrue(h.hasText("No setting matches \"zzz\"."))
    }

    // ---- Dropping changes ----

    @Test
    fun `opening another file with changes asks first`() {
        h.confirmHook = { }
        openFile()
        h.typeInRow("Prefix", "[Hm]")
        h.click(h.fileEntries("config.yml")[1])
        val confirm = h.confirms.single()
        assertEquals("Open another file?", confirm.title)
        assertEquals("1 unsaved change in plugins/Essentials/config.yml not saved yet.", confirm.message)
        assertEquals(ModalKind.WARN, confirm.kind)
        assertEquals("plugins/Essentials/config.yml", h.state.configs.openPath)
        confirm.action()
        assertEquals("plugins/Vault/config.yml", h.state.configs.openPath)
        assertFalse(h.state.configs.hasDraft)
        assertEquals("plugins/Vault/config.yml" to 0, h.reads.last())
    }

    @Test
    fun `Refresh on the tab reloads the list and the open file, asking when there are changes`() {
        h.confirmHook = { }
        openFile()
        h.click("Refresh")
        assertTrue(h.confirms.isEmpty())
        assertEquals(2, h.fileRequests)
        assertEquals(2, h.reads.size)
        // The file is read from the top again.
        h.answerContent(sampleConfigValues())
        h.typeInRow("Prefix", "[Hm]")
        h.click("Refresh")
        val confirm = h.confirms.single()
        assertEquals("Refresh and drop your changes?", confirm.title)
        assertEquals("Your changes to this file aren't saved yet.", confirm.message)
        assertTrue(h.state.configs.hasDraft)
        confirm.action()
        assertFalse(h.state.configs.hasDraft)
        assertEquals(3, h.fileRequests)
    }

    @Test
    fun `leaving a narrow form with changes asks first`() {
        val narrow = SettingsHarness(width = 400)
        narrow.confirmHook = { }
        narrow.ready()
        narrow.tab("Plugins")
        narrow.answerFiles(files)
        narrow.click(narrow.fileEntries("config.yml")[0])
        narrow.answerContent(sampleConfigValues())
        narrow.typeInRow("Prefix", "[Hm]")
        narrow.click("< Files")
        val confirm = narrow.confirms.single()
        assertEquals("Close this file?", confirm.title)
        assertEquals("1 unsaved change not saved yet.", confirm.message)
        assertEquals("plugins/Essentials/config.yml", narrow.state.configs.openPath)
        confirm.action()
        assertNull(narrow.state.configs.openPath)
        narrow.dispose()
    }

    @Test
    fun `server properties changes stay while the Plugins tab is open`() {
        h.ready()
        h.typeInRow("Max players", "30")
        h.tab("Plugins")
        h.answerFiles(files)
        h.tab("General")
        assertEquals(mapOf("max-players" to "30"), h.state.draft)
        assertEquals("30", h.rowField("Max players")!!.value)
    }

    @Test
    fun `a long form composes only the rows in view`() {
        val many = (0 until 100).map { configValue("section.key$it", CONFIG_KIND_TEXT, "v$it") }
        openFile(many)
        assertEquals(100, h.state.configs.formRows.size)
        assertTrue(h.composedRows() in 4..14, "composed ${h.composedRows()}")
        h.typeInRow("Key0", "changed")
        h.state.configs.formList
            .scrollTo(30 * 50)
        h.frame()
        assertEquals("v50", h.rowField("Key50")!!.value)
        h.typeInRow("Key50", "x")
        assertEquals(2, h.state.configs.draft.size)
    }
}
