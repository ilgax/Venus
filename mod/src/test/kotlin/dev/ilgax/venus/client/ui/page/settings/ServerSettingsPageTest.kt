package dev.ilgax.venus.client.ui.page.settings

import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.isOn
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.ServerSettingsTab
import dev.ilgax.venus.state.ServerSettingsView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerSettingsPageTest {
    private val h = SettingsHarness()

    @AfterTest
    fun tearDown() = h.dispose()

    // ---- States ----

    @Test
    fun `without a session the page asks to authenticate and asks the server nothing`() {
        val idle = SettingsHarness(active = false)
        idle.enter()
        assertEquals(SettingsView.INACTIVE, idle.state.view)
        assertEquals(0, idle.settingsRequests)
        assertTrue(idle.fields().isEmpty())
        idle.dispose()
    }

    @Test
    fun `a server without server settings says so`() {
        val old = SettingsHarness(supported = false)
        old.enter()
        assertEquals(SettingsView.UNSUPPORTED, old.state.view)
        assertEquals(0, old.settingsRequests)
        assertTrue(old.fields().isEmpty())
        old.dispose()
    }

    @Test
    fun `entering asks for server properties once per entry and shows the loading line`() {
        h.enter()
        assertEquals(1, h.settingsRequests)
        h.frame()
        assertEquals(1, h.settingsRequests)
        assertEquals(SettingsView.LOADING, h.state.view)
        assertFalse(h.hasText("Reading server.properties..."), "the form loads behind a skeleton")
        // The search box is there while it loads; the rows are not.
        assertNotNull(h.field(SettingsFields.SEARCH))
        assertEquals(0, h.composedRows())
        h.enter()
        assertEquals(2, h.settingsRequests)
    }

    @Test
    fun `losing the session asks again when it returns`() {
        h.ready()
        h.session.active = false
        h.frame()
        assertEquals(SettingsView.FORM, h.state.view)
        h.session.active = true
        h.frame()
        assertEquals(2, h.settingsRequests)
    }

    @Test
    fun `silence suggests Refresh and an error or a problem is shown as is`() {
        h.enter()
        h.advance(6_001)
        assertEquals(SettingsView.WARNING, h.state.view)
        assertTrue(h.hasText("The server didn't answer; try Refresh"))

        val failing = SettingsHarness()
        failing.enter()
        failing.session.status = ServerSettingsView("settings-1", error = "Request failed")
        failing.frame()
        assertEquals(SettingsView.ERROR, failing.state.view)
        assertTrue(failing.hasText("Request failed"))
        failing.dispose()

        val broken = SettingsHarness()
        broken.enter()
        broken.answer(emptyList(), problem = "server.properties doesn't exist yet")
        assertEquals(SettingsView.WARNING, broken.state.view)
        assertTrue(broken.hasText("server.properties doesn't exist yet"))
        broken.dispose()
    }

    // ---- The form ----

    @Test
    fun `the form draws each kind of key with its control`() {
        h.ready()
        for (label in listOf("Message of the day", "Max players", "Default game mode", "Difficulty", "PvP", "Spawn protection")) {
            assertTrue(h.hasRow(label), label)
        }
        // A switch, choices as segments, numbers and text in native boxes.
        assertTrue(h.rowSwitch("PvP")!!.isOn)
        assertEquals(listOf("Peaceful", "Easy", "Normal", "Hard"), h.rowSegments("Difficulty")!!.layoutKey)
        // Four longer names don't fit beside the label: a dropdown lists them.
        assertNull(h.rowSegments("Default game mode"))
        assertNotNull(h.all().dropdown("Survival"))
        assertEquals(SettingsFields.value(0), h.rowField("Message of the day")!!.key)
        assertEquals(SettingsFields.value(1), h.rowField("Max players")!!.key)
        assertNull(h.rowField("PvP"))
        // The MOTD box shows ampersands and the line break as \n; the preview under it keeps both lines.
        assertEquals("&6My Server\\nsecond line", h.rowField("Message of the day")!!.value)
        assertEquals("16", h.rowField("Spawn protection")!!.value)
        assertTrue(h.drawsText("blocks") || h.texts().contains("blocks"))
        assertTrue(h.drawn().any { it.startsWith("text '§6My Server' ") })
        assertTrue(h.drawn().any { it.startsWith("text 'second line' ") })
        assertTrue(h.drawsText("server list preview"))
        // Keys show after their label.
        assertTrue(h.drawsText("max-players"))
        // Nothing is changed, so the bar just says so and has no Save.
        assertEquals("Saved to server.properties. Most settings apply on the next restart.", h.state.barLine.text)
        assertFalse(h.hasButton("Save"))
    }

    @Test
    fun `a range key shows a track, the value and minus and plus`() {
        h.ready()
        h.tab("World")
        assertTrue(h.hasRow("View distance"))
        assertTrue(h.texts().contains("10 chunks"))
        assertTrue(h.enabled("-") && h.enabled("+"))
        h.click(h.rowButton("View distance", "+"))
        assertEquals("11", h.state.value("view-distance"))
        assertTrue(h.texts().contains("11 chunks"))
        h.click(h.rowButton("View distance", "-"))
        // Back at the file's value: no longer a change.
        assertFalse(h.state.dirty)
        // A click on the track picks the value under the pointer.
        h.drawn()
        val track =
            h
                .below(h.row("View distance"))
                .filterIsInstance<CanvasNode>()
                .first { it.onPointer != null }
        h.host.input.mouseClicked(track.bounds.right - 1.0, track.bounds.centerY.toDouble(), 0)
        h.frame()
        assertEquals("32", h.state.value("view-distance"))
        assertTrue(h.texts().contains("32 chunks"))
        assertFalse(h.enabled("+"))
        h.host.input.mouseClicked(track.bounds.x + 0.0, track.bounds.centerY.toDouble(), 0)
        h.frame()
        assertEquals("3", h.state.value("view-distance"))
        assertFalse(h.enabled("-"))
    }

    @Test
    fun `a secret and a key too long to send have their own controls`() {
        h.ready(sampleProperties() + listOf(prop("resource-pack-prompt", "", readOnly = true)))
        h.tab("Network")
        assertTrue(h.hasRow("RCON password"))
        // A secret without a value is "Not set"; the box is from the pool of that placeholder.
        assertEquals(SettingsFields.unset(0), h.rowField("RCON password")!!.key)
        assertEquals("", h.rowField("RCON password")!!.value)
        h.tab("Players")
        assertTrue(h.hasRow("Resource pack prompt"))
        assertNull(h.rowField("Resource pack prompt"))
        assertTrue(h.texts().contains("too long, edit in Files"))
    }

    @Test
    fun `a secret that has a value shows the hidden box and a typed value is sent`() {
        h.ready(listOf(prop("rcon.password", "", secret = true, hasValue = true)))
        h.tab("Network")
        assertEquals(SettingsFields.hidden(0), h.rowField("RCON password")!!.key)
        h.typeInRow("RCON password", "hunter2")
        assertEquals(mapOf("rcon.password" to "hunter2"), h.state.draft)
        h.click("Save")
        assertEquals(mapOf("rcon.password" to "hunter2"), h.saves.single().first)
    }

    @Test
    fun `typing marks a key changed and a dot, the bar and the buttons follow`() {
        h.ready()
        h.typeInRow("Max players", "30")
        assertEquals(mapOf("max-players" to "30"), h.state.draft)
        assertTrue(h.state.isChanged("max-players"))
        assertEquals("30", h.rowField("Max players")!!.value)
        assertTrue(h.hasButton("Save") && h.hasButton("Discard"))
        assertTrue(h.enabled("Save"))
        assertEquals("1 unsaved change: max-players. Applied on the next restart.", h.state.barLine.text)
        assertTrue(h.hasText("1 unsaved change: max-players. Applied on the next restart."))
        // Typing the original back is no change.
        h.typeInRow("Max players", "20")
        assertFalse(h.state.dirty)
        assertFalse(h.hasButton("Save"))
    }

    @Test
    fun `colour codes typed as ampersands are saved as section signs`() {
        h.ready()
        h.typeInRow("Message of the day", "&aHello\\n&7World")
        assertEquals("§aHello\n§7World", h.state.draft["motd"])
        h.click("Save")
        assertEquals("§aHello\n§7World", h.saves.single().first["motd"])
        // The preview follows what was typed.
        assertTrue(h.drawn().any { it.startsWith("text '§aHello' ") })
        assertTrue(h.drawn().any { it.startsWith("text '§7World' ") })
    }

    @Test
    fun `a box echoing a value back does not count as typing`() {
        h.ready()
        val box = h.rowField("Message of the day")!!
        // The original has a section sign, which the box shows as &; echoing that must not change anything.
        box.onValueChange!!.invoke(box.value)
        h.frame()
        assertFalse(h.state.dirty)
        // A plain value that contains a literal ampersand code survives the same way.
        h.answer(sampleProperties().map { if (it.key == "level-name") it.copy(value = "a&6b") else it })
        h.tab("World")
        val level = h.rowField("World folder")!!
        level.onValueChange!!.invoke(level.value)
        h.frame()
        assertFalse(h.state.dirty)
    }

    @Test
    fun `wrong values say why under the field, count on the bar and block Save`() {
        h.ready()
        h.typeInRow("Max players", "many")
        assertEquals("Max players must be a whole number.", h.state.firstProblem)
        assertEquals("1 setting needs fixing: Max players", h.state.barLine.text)
        assertEquals(BarTone.DANGER, h.state.barLine.tone)
        assertTrue(h.hasText("Max players must be a whole number."))
        assertTrue(h.rowField("Max players")!!.error)
        assertFalse(h.enabled("Save"))
        // The line is under the row it belongs to, and the boxes below keep their names.
        val rows = h.state.rows
        assertEquals("Max players must be a whole number.", rows[rows.indexOfFirst { it.key == "max-players" } + 1].error)
        val below = h.rowField("Spawn protection")!!.key
        h.typeInRow("Spawn protection", "x")
        assertEquals("2 settings need fixing: Max players, Spawn protection", h.state.barLine.text)
        h.typeInRow("Spawn protection", "16")
        assertEquals(below, h.rowField("Spawn protection")!!.key)
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        h.typeInRow("Max players", "-5")
        assertTrue(h.state.firstProblem!!.startsWith("Max players must be"))
        h.typeInRow("Max players", "25")
        assertNull(h.state.firstProblem)
        assertFalse(h.rowField("Max players")!!.error)
        assertEquals(below, h.rowField("Spawn protection")!!.key)
        assertTrue(h.state.rows.none { it.error != null })
        assertTrue(h.enabled("Save"))
    }

    @Test
    fun `toggles and choices edit the draft and flipping back drops the change`() {
        h.ready()
        h.click(h.rowSwitch("PvP")!!)
        assertEquals(mapOf("pvp" to "false"), h.state.draft)
        assertEquals("false", h.state.value("pvp"))
        h.click(h.rowSwitch("PvP")!!)
        assertFalse(h.state.dirty)
        h.pick(h.rowSegments("Difficulty")!!, 3)
        assertEquals(mapOf("difficulty" to "hard"), h.state.draft)
    }

    @Test
    fun `a choice that does not fit is picked from a menu`() {
        val narrow = SettingsHarness(width = 300)
        narrow.ready()
        assertNull(narrow.rowSegments("Difficulty"))
        narrow.choose("Easy", 3)
        assertEquals("hard", narrow.state.value("difficulty"))
        narrow.choose("Hard", 0)
        assertEquals("peaceful", narrow.state.value("difficulty"))
        assertNotNull(narrow.all().dropdown("Peaceful"))
        narrow.dispose()
    }

    @Test
    fun `the hovered row's hint replaces the bar text`() {
        h.ready()
        h.state.hover("pvp", "Lets players hurt each other.", true)
        h.frame()
        assertEquals("Lets players hurt each other.", h.state.barLine.text)
        h.state.hover("pvp", "Lets players hurt each other.", false)
        assertEquals("Saved to server.properties. Most settings apply on the next restart.", h.state.barLine.text)
    }

    // ---- Tabs and search ----

    @Test
    fun `tabs list their own keys and All keys lists the file`() {
        h.ready()
        assertEquals(ServerSettingsTab.GENERAL, h.state.tab)
        assertFalse(h.hasRow("World folder"))
        h.tab("World")
        assertEquals(ServerSettingsTab.WORLD, h.state.tab)
        assertTrue(h.hasRow("World folder"))
        assertFalse(h.hasRow("Max players"))
        h.tab("All keys")
        assertTrue(h.hasRow("Max players") && h.hasRow("World folder"))
    }

    @Test
    fun `an empty tab says so`() {
        h.ready(listOf(prop("level-name", "world")))
        assertTrue(h.hasText("Nothing on this tab in this server's server.properties."))
    }

    @Test
    fun `the search filters by key or label and says when nothing matches`() {
        h.ready()
        h.tab("All keys")
        h.type(SettingsFields.SEARCH, "  port ")
        assertEquals("port", h.state.query)
        assertEquals(listOf("server-port"), h.state.rows.map { it.key })
        assertTrue(h.hasRow("Port") && !h.hasRow("Max players"))
        h.type(SettingsFields.SEARCH, "zzz")
        assertTrue(h.hasText("No setting matches \"zzz\"."))
        assertEquals(0, h.composedRows())
        h.type(SettingsFields.SEARCH, "")
        assertTrue(h.hasRow("Max players"))
    }

    @Test
    fun `the search box drops below the tabs when the page is narrow`() {
        val searchY = { x: SettingsHarness -> x.field(SettingsFields.SEARCH)!!.bounds }
        h.ready()
        val wide = searchY(h)
        assertEquals(h.button("Refresh").bounds.y, wide.y)
        val narrow = SettingsHarness(width = 300)
        narrow.ready()
        val below = searchY(narrow)
        assertTrue(below.y > narrow.button("Refresh").bounds.y)
        assertEquals(300 - 2 * 14, below.width)
        narrow.dispose()
    }

    // ---- Saving ----

    @Test
    fun `save sends only the changed keys with the file's modified time`() {
        h.ready(modifiedAt = 42)
        h.typeInRow("Max players", "30")
        h.click(h.rowSwitch("PvP")!!)
        h.click("Save")
        assertEquals(listOf(mapOf("max-players" to "30", "pvp" to "false") to 42L), h.saves)
        assertEquals("save-1", h.state.pendingRequestId)
        // Saving shows "..." and blocks Save, Discard and Refresh.
        assertTrue(h.hasButton("..."))
        assertFalse(h.enabled("..."))
        assertFalse(h.enabled("Discard"))
        assertFalse(h.enabled("Refresh"))
        h.click("...")
        assertEquals(1, h.saves.size)
    }

    @Test
    fun `a successful save toasts, asks again and the new answer drops the draft`() {
        h.ready()
        h.typeInRow("Max players", "30")
        h.click("Save")
        h.answerSave(true, "Saved 1 key")
        assertEquals(listOf(ToastCall(ToastKind.SUCCESS, "Server settings saved", "Saved 1 key")), h.toasts)
        assertNull(h.state.pendingRequestId)
        assertEquals(2, h.settingsRequests)
        // The draft stays until the new file arrives.
        assertTrue(h.state.dirty)
        h.answer(sampleProperties().map { if (it.key == "max-players") it.copy(value = "30") else it }, modifiedAt = 8)
        assertFalse(h.state.dirty)
        assertEquals("30", h.rowField("Max players")!!.value)
    }

    @Test
    fun `a failed save toasts and keeps the draft`() {
        h.ready()
        h.typeInRow("Max players", "30")
        h.click("Save")
        h.answerSave(false, "File changed")
        assertEquals(listOf(ToastCall(ToastKind.DANGER, "Couldn't save", "File changed")), h.toasts)
        assertTrue(h.state.dirty)
        assertNull(h.state.pendingRequestId)
        // Like the classic page, it reads the file again after either answer.
        assertEquals(2, h.settingsRequests)
        assertTrue(h.enabled("Save"))
    }

    @Test
    fun `risky keys confirm before saving and the confirm can be declined`() {
        h.confirmHook = { }
        h.ready()
        h.tab("Network")
        h.typeInRow("Port", "25566")
        h.click("Save")
        val confirm = h.confirms.single()
        assertEquals("Save these settings?", confirm.title)
        assertEquals(ModalKind.WARN, confirm.kind)
        assertTrue(h.saves.isEmpty())
        confirm.action()
        assertEquals(mapOf("server-port" to "25566"), h.saves.single().first)
    }

    @Test
    fun `turning online mode off asks with the strongest warning`() {
        h.confirmHook = { }
        h.ready()
        h.tab("Players")
        h.click(h.rowSwitch("Online mode")!!)
        h.click("Save")
        val confirm = h.confirms.single()
        assertEquals(ModalKind.DANGER, confirm.kind)
        assertTrue(confirm.message.startsWith("Online mode off lets anyone join"))
        assertTrue(h.saves.isEmpty())
    }

    @Test
    fun `unrisky saves do not ask`() {
        h.ready()
        h.typeInRow("Max players", "30")
        h.click("Save")
        assertTrue(h.confirms.isEmpty())
        assertEquals(1, h.saves.size)
    }

    // ---- Discard and Refresh ----

    @Test
    fun `discard drops every change and the boxes show the file again`() {
        h.ready()
        h.typeInRow("Max players", "30")
        h.click(h.rowSwitch("PvP")!!)
        h.click("Discard")
        assertFalse(h.state.dirty)
        assertEquals("20", h.rowField("Max players")!!.value)
        assertTrue(
            h.state
                .snapshot()
                .draft
                .isEmpty(),
        )
    }

    @Test
    fun `refresh asks again, and asks before dropping changes`() {
        h.confirmHook = { }
        h.ready()
        h.click("Refresh")
        assertEquals(2, h.settingsRequests)
        assertTrue(h.confirms.isEmpty())
        h.typeInRow("Max players", "30")
        h.click("Refresh")
        val confirm = h.confirms.single()
        assertEquals("Refresh and drop your changes?", confirm.title)
        assertEquals("1 unsaved change not saved yet.", confirm.message)
        assertEquals(ModalKind.WARN, confirm.kind)
        assertEquals(2, h.settingsRequests)
        confirm.action()
        assertEquals(3, h.settingsRequests)
        // The next answer is a new file, which drops the draft.
        h.answer(sampleProperties(), modifiedAt = 9)
        assertFalse(h.state.dirty)
    }

    @Test
    fun `a refreshed answer for the same edit session keeps the draft`() {
        h.ready()
        h.typeInRow("Max players", "30")
        h.answer(sampleProperties(), modifiedAt = 7)
        assertEquals(mapOf("max-players" to "30"), h.state.draft)
        assertEquals("30", h.rowField("Max players")!!.value)
    }

    // ---- Long forms ----

    @Test
    fun `a long form composes only the rows in view and keeps one box per row`() {
        val many = (0 until 120).map { prop("custom-$it", it.toString()) }
        h.ready(many)
        h.tab("All keys")
        assertEquals(120, h.state.rows.size)
        val composed = h.composedRows()
        assertTrue(composed in 5..20, "composed $composed")
        val keys = h.fields().map { it.key }.filter { it.startsWith("value") }
        assertEquals(keys.size, keys.toSet().size)
        // Typing in one row changes that key even after scrolling.
        h.typeInRow("custom-0", "999")
        assertEquals(mapOf("custom-0" to "999"), h.state.draft)
        h.state.list.scrollTo(24 * 60)
        h.frame()
        assertFalse(h.hasRow("custom-0"))
        assertTrue(h.hasRow("custom-60"))
        assertEquals("60", h.rowField("custom-60")!!.value)
        h.typeInRow("custom-60", "61")
        assertEquals(mapOf("custom-0" to "999", "custom-60" to "61"), h.state.draft)
        h.state.list.scrollTo(0)
        h.frame()
        assertEquals("999", h.rowField("custom-0")!!.value)
    }

    @Test
    fun `switching tab scrolls to the top`() {
        val many = (0 until 120).map { prop("custom-$it", it.toString()) }
        h.ready(many)
        h.tab("All keys")
        h.state.list.scrollTo(500)
        h.tab("General")
        assertEquals(0, h.state.list.position)
    }

    @Test
    fun `the Plugins tab shows only when the server has config files`() {
        h.enter()
        assertTrue(h.state.tabLabels.contains("Plugins"))
        val plain = SettingsHarness(configs = false)
        plain.enter()
        assertFalse(plain.state.tabLabels.contains("Plugins"))
        assertEquals(5, plain.state.tabLabels.size)
        plain.dispose()
    }
}
