package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.page.auth.AuthHarness
import dev.ilgax.venus.client.ui.page.auth.authRequest
import dev.ilgax.venus.client.ui.page.backups.BackupActionCall
import dev.ilgax.venus.client.ui.page.backups.BackupsHarness
import dev.ilgax.venus.client.ui.page.backups.backupEntry
import dev.ilgax.venus.client.ui.page.backups.backupStatus
import dev.ilgax.venus.client.ui.page.console.ConsoleHarness
import dev.ilgax.venus.client.ui.page.files.FilesHarness
import dev.ilgax.venus.client.ui.page.files.fileEntry
import dev.ilgax.venus.client.ui.page.players.PlayersHarness
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How many clicks the panel's most common jobs take, from the page already open. Each task is done the way
 * a person would, counting every click; a change that adds a step to any of them fails here, so a longer
 * path has to be a decision (raise the budget) and never an accident.
 */
class TopTaskClicksTest {
    private var clicks = 0

    private fun tap(handled: Boolean) {
        clicks++
        assertTrue(handled, "click $clicks did nothing")
    }

    private fun assertClicks(
        budget: Int,
        task: String,
    ) = assertTrue(clicks <= budget, "$task took $clicks clicks; the budget is $budget")

    @Test
    fun `running a console command takes no clicks`() {
        val h = ConsoleHarness()
        try {
            h.type("say hi")
            assertTrue(h.press(Keys.ENTER))
            assertEquals(listOf("say hi"), h.sent)
            assertClicks(0, "Running a command")
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `kicking a player takes two clicks`() {
        val h = PlayersHarness()
        try {
            h.session.playerDetail = h.detail()
            tap(h.click(h.rows().first()))
            tap(h.click(h.button("Kick")))
            assertEquals("kick", h.actions.single().second)
            assertClicks(2, "Kicking a player")
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `backing up now takes one click`() {
        val h = BackupsHarness(backupStatus(listOf(backupEntry("a.zip"))))
        try {
            tap(h.click("Back up now"))
            assertEquals(listOf(BackupActionCall("start", "")), h.actions)
            assertClicks(1, "Backing up now")
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `opening a file takes two clicks`() {
        val h = FilesHarness()
        try {
            h.ready(listOf(fileEntry("notes.txt")))
            tap(h.click(h.rows().first()))
            tap(h.click("Open"))
            assertEquals("r1" to "notes.txt", h.opens.single())
            assertClicks(2, "Opening a file")
        } finally {
            h.dispose()
        }
    }

    @Test
    fun `approving an access request takes two clicks`() {
        val h = AuthHarness()
        try {
            h.session.pending = listOf(authRequest("1", "Steve"))
            h.frame()
            val row: VNode = h.row("Steve")
            tap(h.click(row))
            tap(h.click("Approve"))
            assertEquals(listOf("1"), h.approved)
            assertClicks(2, "Approving an access request")
        } finally {
            h.dispose()
        }
    }
}
