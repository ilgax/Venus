package dev.ilgax.venus.client.ui.page.backups

import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupRestoreState
import dev.ilgax.venus.protocol.RESTORE_DONE
import dev.ilgax.venus.protocol.RESTORE_PENDING
import dev.ilgax.venus.protocol.RESTORE_PREPARING

/** The words and decisions of restoring a backup on the Backups page. */
object RestoreModel {
    const val UPDATE_SERVER = "Update Venus on the server to restore backups"
    const val ALREADY_WAITING = "A restore is already waiting"
    const val NEEDED = "A waiting restore needs this backup"
    private const val NAMES_SHOWN = 3
    private const val DETAIL_LINES = 3

    fun title(name: String): String = "Restore $name?"

    /** What the confirm dialog says: what gets replaced, from the zip's contents, and when. */
    fun confirmMessage(info: BackupRestoreInfoPacket): String =
        listOfNotNull(
            "From ${info.name}.",
            "Worlds replaced completely: ${names(info.worlds)}.".takeIf { info.worlds.isNotEmpty() },
            "Files overwritten in: ${names(info.folders)}.".takeIf { info.folders.isNotEmpty() },
            "Overwritten: ${names(info.files)}.".takeIf { info.files.isNotEmpty() },
            "${info.skipped} unreadable files are missing from this backup.".takeIf { info.skipped > 0 },
            "A safety backup is made first. The restore happens at the next server restart, before the worlds load, " +
                "so changes until then are overwritten. Jars, logs and Venus's data and keys aren't restored.",
        ).joinToString(" ")

    private fun names(all: List<String>): String =
        all.take(NAMES_SHOWN).joinToString(", ") + if (all.size > NAMES_SHOWN) " and ${all.size - NAMES_SHOWN} more" else ""

    /** Whether a restore is being prepared or waits for the restart, so no other can be asked for. */
    fun waiting(restore: BackupRestoreState?): Boolean = restore?.state == RESTORE_PREPARING || restore?.state == RESTORE_PENDING

    /** Whether the waiting restore holds on to the backup called [name]. */
    fun needs(
        restore: BackupRestoreState?,
        name: String,
    ): Boolean = waiting(restore) && (restore?.name == name || restore?.safetyBackup == name)

    fun headline(restore: BackupRestoreState): String =
        when (restore.state) {
            RESTORE_PREPARING -> "Preparing to restore: making a safety backup..."
            RESTORE_PENDING -> "Restores at the next server restart"
            RESTORE_DONE -> "Restored at ${RunTimes.formatWhen(restore.finishedAt)}"
            else -> "Restore failed"
        }

    fun detail(restore: BackupRestoreState): String =
        when (restore.state) {
            RESTORE_PREPARING, RESTORE_PENDING -> "${restore.name}, asked by ${restore.requestedBy}"
            RESTORE_DONE -> "From ${restore.name}, asked by ${restore.requestedBy}. ${restore.message}"
            else -> "${restore.name}: ${restore.message}"
        }

    fun color(restore: BackupRestoreState): Int =
        when (restore.state) {
            RESTORE_PREPARING, RESTORE_PENDING -> VenusTheme.WARNING
            RESTORE_DONE -> VenusTheme.SUCCESS
            else -> VenusTheme.DANGER
        }

    /** [text] on up to three lines no wider than [width]; the last one holds the rest and is cut by the draw. */
    fun lines(
        text: String,
        width: Int,
        measurer: TextMeasurer,
    ): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        for (word in text.split(' ')) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isEmpty() || lines.size == DETAIL_LINES - 1 || measurer.width(candidate) <= width) {
                current = candidate
            } else {
                lines += current
                current = word
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }
}
