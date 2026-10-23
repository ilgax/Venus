package dev.ilgax.venus.state

import dev.ilgax.venus.client.ui.page.BackupsPage
import dev.ilgax.venus.client.ui.page.EventsPage
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.BackupStatusPacket
import dev.ilgax.venus.protocol.eventRuleProblem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BackupStateTest {
    @AfterTest
    fun reset() = BackupState.reset()

    private fun status(requestId: String) =
        BackupStatusPacket("backup_status", requestId, BackupSettings(listOf("world")), emptyList(), emptyList())

    @Test
    fun `only the latest status answer counts and errors land where they belong`() {
        BackupState.beginStatus("s1")
        BackupState.beginStatus("s2")
        BackupState.updateStatus(status("s1"))
        assertNull(BackupState.status.packet)
        BackupState.updateStatus(status("s2"))
        assertEquals(
            listOf("world"),
            BackupState.status.packet
                ?.settings
                ?.selection,
        )

        BackupState.updateError("s2", "nope")
        assertEquals("nope", BackupState.status.error)
        assertEquals(
            listOf("world"),
            BackupState.status.packet
                ?.settings
                ?.selection,
        )
        assertNull(BackupState.result)
        BackupState.updateError("start-1", "busy")
        assertEquals("busy", BackupState.result?.message)
    }

    @Test
    fun `the page's words and its nightly rule`() {
        assertEquals("0 backups  ·  12.0 GB free", BackupsPage.summary(0, 0, 12L shl 30))
        assertEquals("1 backup  ·  1.5 MB", BackupsPage.summary(1, 3L shl 19, null))
        assertNull(eventRuleProblem(BackupsPage.nightlyRule(), emptySet()))
        assertEquals("backup", EventsPage.actionsSummary(BackupsPage.nightlyRule().actions))
    }
}
