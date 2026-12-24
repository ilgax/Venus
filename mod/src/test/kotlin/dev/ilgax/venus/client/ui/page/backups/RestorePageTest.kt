package dev.ilgax.venus.client.ui.page.backups

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.shell.ConfirmText
import dev.ilgax.venus.client.ui.shell.PageAttention
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupRestoreState
import dev.ilgax.venus.protocol.RESTORE_DONE
import dev.ilgax.venus.protocol.RESTORE_FAILED
import dev.ilgax.venus.protocol.RESTORE_PENDING
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestorePageTest {
    private val name = "backup-1.zip"

    private fun harness(
        restore: BackupRestoreState? = null,
        width: Int = 560,
    ) = BackupsHarness(backupStatus(listOf(backupEntry(name)), restore = restore), width = width)

    private fun info(
        success: Boolean = true,
        message: String = "",
    ) = BackupRestoreInfoPacket(
        "backup_restore_info",
        "request-1",
        name,
        success,
        message,
        worlds = listOf("world"),
        folders = listOf("a", "b", "c", "d", "e"),
        files = listOf("server.properties"),
    )

    @Test
    fun `restore asks what it replaces, then asks for the name, then sends`() {
        val harness = harness()
        harness.state.restore(backupEntry(name))
        assertEquals(listOf(name), harness.previews)
        assertTrue(harness.actions.isEmpty())

        harness.session.restorePreview = info()
        harness.frame()

        val (title, message, kind) = harness.confirms.single()
        assertEquals(name, ConfirmText.required(title))
        assertEquals(ModalKind.IRREVERSIBLE, kind)
        assertTrue("Worlds replaced completely: world." in message, message)
        assertTrue("a, b, c and 2 more" in message, message)
        assertTrue("safety backup" in message && "next server restart" in message, message)
        assertEquals(listOf(BackupActionCall("restore", name)), harness.actions)
    }

    @Test
    fun `a backup that can't be restored says why and asks nothing`() {
        val harness = harness()
        harness.state.restore(backupEntry(name))
        harness.session.restorePreview = info(false, "The zip is damaged.")
        harness.frame()

        assertTrue(harness.confirms.isEmpty())
        assertEquals(Triple(ToastKind.DANGER, "Can't restore that backup", "The zip is damaged."), harness.toasts.single())
    }

    @Test
    fun `a waiting restore shows its banner with cancel, on a narrow page too`() {
        val pending = BackupRestoreState(name, RESTORE_PENDING, "Admin", 1)
        for (width in listOf(300, 560)) {
            val harness = harness(pending, width)

            assertTrue(harness.hasText("Restores at the next server restart"))
            assertTrue(harness.hasButton("Cancel restore"))
            assertFalse(harness.enabled("Restore"))
            assertFalse(harness.enabled("Delete"))
            assertTrue(harness.button("Cancel restore").bounds.right <= width)
            harness.state.cancelRestore()
            assertEquals(BackupActionCall("restore_cancel", ""), harness.actions.single())
        }
    }

    @Test
    fun `a finished restore can be dismissed`() {
        val harness = harness(BackupRestoreState(name, RESTORE_FAILED, "Admin", 1, 2, "Not enough free space."))

        assertTrue(harness.hasText("Restore failed"))
        assertTrue(harness.texts().any { "Not enough free space." in it })
        assertTrue(harness.enabled("Restore"))
        harness.state.dismissRestore()
        assertEquals("restore_dismiss", harness.actions.single().action)
    }

    @Test
    fun `an older server can't restore`() {
        val harness = harness()
        harness.session.restoreSupported = false
        harness.frame()

        assertFalse(harness.enabled("Restore"))
    }

    @Test
    fun `the sidebar marks a waiting or failed restore`() {
        assertEquals("Restart to restore a backup", PageAttention.restoreNeed(BackupRestoreState(name, RESTORE_PENDING))?.reason)
        assertEquals(true, PageAttention.restoreNeed(BackupRestoreState(name, RESTORE_FAILED))?.danger)
        assertNull(PageAttention.restoreNeed(BackupRestoreState(name, RESTORE_DONE)))
    }

    @Test
    fun `a long reason wraps to three lines and loses nothing`() {
        val text = List(60) { "word$it" }.joinToString(" ")
        val lines = RestoreModel.lines(text, 120, FakeMeasurer)

        assertEquals(3, lines.size)
        assertEquals(text, lines.joinToString(" "))
    }
}
