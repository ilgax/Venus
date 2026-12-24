package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.LocalMenu
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.page.backups.BackupsContent
import dev.ilgax.venus.client.ui.page.backups.BackupsHarness
import dev.ilgax.venus.client.ui.page.backups.backupEntry
import dev.ilgax.venus.client.ui.page.backups.backupStatus
import dev.ilgax.venus.client.ui.page.events.EventsContent
import dev.ilgax.venus.client.ui.page.events.EventsHarness
import dev.ilgax.venus.client.ui.page.events.eventRule
import dev.ilgax.venus.client.ui.page.files.FilesContent
import dev.ilgax.venus.client.ui.page.files.FilesHarness
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every right-click menu action does what the row's own control does. */
class RowMenuTest {
    private val copied = mutableListOf<String>()

    /** Shows [content] with [menu] as the page's menu and copies going to [copied]. */
    private fun ComposeHost.show(
        menu: MenuState,
        content: @Composable () -> Unit,
    ) = setContent { CompositionLocalProvider(LocalMenu provides menu, LocalCopy provides { copied.add(it) }, content = content) }

    /** Right-clicks the row drawn at [row] and picks [label] from the menu that opens. */
    private fun ComposeHost.pick(
        menu: MenuState,
        row: Bounds,
        label: String,
    ) {
        assertTrue(input.contextClicked(row.centerX, row.centerY), "no menu there")
        assertTrue(label in menu.options, "no $label in ${menu.options}")
        menu.pick(menu.options.indexOf(label))
    }

    @Test
    fun `files menu actions reach the server and the clipboard`() {
        val h = FilesHarness()
        h.host.show(h.menu) { FilesContent(h.state) }
        h.ready()

        fun pick(
            row: Int,
            label: String,
        ) {
            h.host.pick(h.menu, h.rows()[row].bounds, label)
            h.frame()
        }
        pick(1, "Copy name")
        pick(1, "Copy path")
        assertEquals(listOf("notes.txt", "notes.txt"), copied)
        pick(1, "Download")
        assertEquals("notes.txt", h.downloads.single().path)
        pick(1, "Delete")
        h.confirmations.single().action()
        assertEquals("delete", h.actions.single().action)
        pick(0, "Open")
        assertEquals("world", h.listRequests.last().path)
        h.dispose()
    }

    @Test
    fun `backups menu actions reach the server and the clipboard`() {
        val h = BackupsHarness(backupStatus(listOf(backupEntry("a.zip"))))
        val menu = MenuState()
        h.host.show(menu) { BackupsContent(h.state, h.width, h.height, FakeMeasurer) }
        h.frame()

        fun pick(label: String) {
            h.host.pick(menu, h.rows().single().bounds, label)
            h.frame()
        }
        pick("Copy name")
        assertEquals(listOf("a.zip"), copied)
        pick("Keep")
        assertEquals("keep", h.actions.single().action)
        h.answer()
        pick("Delete")
        assertEquals("delete", h.actions.last().action)
        h.answer()
        pick("Restore")
        assertEquals(listOf("a.zip"), h.previews)
        h.dispose()
    }

    @Test
    fun `events menu actions reach the server and the clipboard`() {
        val h = EventsHarness()
        h.host.show(h.menu) { EventsContent(h.state, h.width, h.height, FakeMeasurer) }
        h.answerRules(listOf(eventRule("a", name = "Alpha")))

        fun pick(label: String) {
            val name = h.all().filterIsInstance<TextNode>().first { it.text == "Alpha" }
            h.host.pick(h.menu, name.bounds, label)
            h.frame()
        }
        pick("Copy name")
        assertEquals(listOf("Alpha"), copied)
        pick("Switch off")
        assertEquals("disable", h.actions.single().action)
        h.answer("disable")
        pick("Run now")
        assertEquals("run", h.actions.last().action)
        h.answer("run")
        pick("Edit")
        assertTrue(h.state.editing)
        h.dispose()
    }
}
