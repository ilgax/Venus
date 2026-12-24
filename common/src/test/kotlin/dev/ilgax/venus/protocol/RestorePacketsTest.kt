package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestorePacketsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `restore packets survive encoding`() {
        val ask = BackupRestorePreviewPacket("backup_restore_preview", "r1", "a.zip")
        assertEquals(ask, json.decodeFromString(json.encodeToString(ask)))
        val info = BackupRestoreInfoPacket("backup_restore_info", "r1", "a.zip", true, worlds = listOf("world"), skipped = 2)
        assertEquals(info, json.decodeFromString(json.encodeToString(info)))
        val status =
            BackupStatusPacket(
                "backup_status",
                "r2",
                BackupSettings(),
                emptyList(),
                emptyList(),
                restore = BackupRestoreState("a.zip", RESTORE_PENDING, "Admin", 5, safetyBackup = "b.zip"),
            )
        assertEquals(status, json.decodeFromString(json.encodeToString(status)))
    }

    @Test
    fun `a status from an older server has no restore`() {
        val old = """{"type":"backup_status","request_id":"r","settings":{},"items":[],"backups":[]}"""

        assertNull(json.decodeFromString<BackupStatusPacket>(old).restore)
    }

    @Test
    fun `restore actions are known and long names are refused`() {
        listOf("restore", "restore_cancel", "restore_dismiss").forEach { assertTrue(it in BACKUP_ACTIONS) }
        assertFailsWith<IllegalArgumentException> {
            BackupRestorePreviewPacket("backup_restore_preview", "r1", "x".repeat(MAX_BACKUP_NAME_LENGTH + 1))
        }
        assertTrue(VenusProtocol.BACKUP_RESTORE in VenusProtocol.CAPABILITIES)
    }
}
