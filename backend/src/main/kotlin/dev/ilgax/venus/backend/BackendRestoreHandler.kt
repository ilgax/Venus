package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.ACTIVITY_BACKUPS
import dev.ilgax.venus.protocol.BackupEntry
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupRestorePreviewPacket
import dev.ilgax.venus.protocol.BackupRestoreState
import dev.ilgax.venus.protocol.MAX_RESTORE_NAMES
import dev.ilgax.venus.protocol.RESTORE_DONE
import dev.ilgax.venus.protocol.RESTORE_FAILED
import dev.ilgax.venus.protocol.RESTORE_PENDING
import dev.ilgax.venus.protocol.RESTORE_PREPARING
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Executor

/**
 * The panel's side of restoring a backup: says what one would replace, makes the safety backup, writes down
 * the restore for [RestoreApplier] to carry out at the next start, and calls it off. It never touches the
 * server's files itself.
 */
class BackendRestoreHandler internal constructor(
    private val platform: BackendPlatform,
    private val json: Json,
    private val backups: BackendBackupsHandler,
    private val worker: Executor,
    private val clock: () -> Long,
    private val workingDirectory: Path = Path.of("").toAbsolutePath().normalize(),
) {
    private val lock = Any()
    private val store by lazy { RestoreStore(platform.dataDirectory) }
    private var cached: RestoreFile? = null

    private class Preparing(
        val name: String,
        val player: BackendPlayer,
        val requestedAt: Long,
    ) {
        var safety: String? = null
    }

    private var preparing: Preparing? = null
    private var previewing = false

    /** Call with [lock] held. Null when restore.json can't be read; it is then left alone. */
    private fun stored(): RestoreFile? {
        cached?.let { return it }
        return try {
            store.read().also { cached = it }
        } catch (e: Exception) {
            platform.logger.warning("Venus could not read ${RestoreStore.FILE_NAME}: ${e.message}")
            null
        }
    }

    /** Call with [lock] held. */
    private fun save(file: RestoreFile) {
        store.write(file)
        cached = file
    }

    /** The backups a waiting restore needs, which pruning and Delete leave alone. */
    fun pinned(): Set<String> =
        synchronized(lock) {
            val pending = stored()?.pending
            setOfNotNull(pending?.backup, pending?.safetyBackup, preparing?.name, preparing?.safety)
        }

    fun state(): BackupRestoreState? =
        synchronized(lock) {
            preparing?.let { return BackupRestoreState(it.name, RESTORE_PREPARING, it.player.name, it.requestedAt) }
            val file = stored() ?: return null
            file.pending?.let {
                return BackupRestoreState(it.backup, RESTORE_PENDING, it.requestedBy, it.requestedAt, safetyBackup = it.safetyBackup)
            }
            file.outcome?.let {
                BackupRestoreState(
                    it.backup,
                    if (it.success) RESTORE_DONE else RESTORE_FAILED,
                    it.requestedBy,
                    it.requestedAt,
                    it.finishedAt,
                    it.message,
                    it.safetyBackup,
                )
            }
        }

    /** Puts how the last restore ended into the Activity log, once. */
    fun logOutcome(activity: BackendActivityLog) {
        synchronized(lock) {
            val file = stored() ?: return
            val outcome = file.outcome?.takeIf { !it.logged } ?: return
            val text =
                if (outcome.success) {
                    "restored from ${outcome.backup} at server start"
                } else {
                    "restore of ${outcome.backup} failed: ${outcome.message}"
                }
            activity.record(outcome.requestedBy, outcome.requestedByUuid, null, ACTIVITY_BACKUPS, text)
            try {
                save(file.copy(outcome = outcome.copy(logged = true)))
            } catch (e: Exception) {
                platform.logger.warning("Venus could not save ${RestoreStore.FILE_NAME}: ${e.message}")
            }
        }
    }

    /** Reads the zip's list on the worker and answers on the server thread. */
    fun preview(
        player: BackendPlayer,
        packet: BackupRestorePreviewPacket,
    ) {
        val zip = backups.backupFile(packet.name)
        if (zip == null) {
            answer(player, refusal(packet, "That backup isn't in the backups folder."))
            return
        }
        synchronized(lock) {
            if (previewing) {
                answer(player, refusal(packet, "Another backup is being read; try again in a moment."))
                return
            }
            previewing = true
        }
        val server = platform.serverDirectory
        val protected = protectedFolders()
        val skipped = backups.entry(packet.name)?.skipped ?: 0
        worker.execute {
            val info =
                try {
                    val entries = RestoreZip.read(zip, server, protected)
                    val worlds = RestorePlanner.plan(entries, server, protected).worlds.map { it.joinToString("/") }
                    val folders = entries.filter { it.path.size > 1 }.map { it.path.first() }.toSet() - worlds.toSet()
                    val files = entries.filter { it.path.size == 1 }.map { it.path.first() }

                    fun names(found: Collection<String>) = found.sorted().take(MAX_RESTORE_NAMES)
                    BackupRestoreInfoPacket(
                        "backup_restore_info",
                        packet.requestId,
                        packet.name,
                        true,
                        worlds = names(worlds),
                        folders = names(folders),
                        files = names(files),
                        skipped = skipped,
                    )
                } catch (e: Exception) {
                    refusal(packet, reason(e))
                }
            synchronized(lock) { previewing = false }
            platform.scheduler.runLater(0) { answer(player, info) }
        }
    }

    private fun refusal(
        packet: BackupRestorePreviewPacket,
        message: String,
    ) = BackupRestoreInfoPacket("backup_restore_info", packet.requestId, packet.name, false, message)

    private fun answer(
        player: BackendPlayer,
        packet: BackupRestoreInfoPacket,
    ) = platform.sendData(player, json.encodeToString(BackupRestoreInfoPacket.serializer(), packet))

    /** Starts preparing a restore of [name]: checks the zip, then makes the safety backup. */
    fun restore(
        player: BackendPlayer,
        name: String,
    ): Pair<Boolean, String> {
        val zip = backups.backupFile(name) ?: return false to "That backup isn't in the backups folder."
        if (backups.running()) return false to "A backup is running; try again when it has finished."
        val request =
            synchronized(lock) {
                val file = stored() ?: return false to "Venus can't read ${RestoreStore.FILE_NAME}; see the server log."
                if (preparing != null || file.pending != null) return false to "A restore is already waiting. Cancel it first."
                try {
                    save(file.copy(outcome = null))
                } catch (e: Exception) {
                    return false to "Venus can't save ${RestoreStore.FILE_NAME}: ${reason(e)}"
                }
                Preparing(name, player, clock()).also { preparing = it }
            }
        platform.logger.info("${player.name} asked to restore the Venus backup $name")
        val server = platform.serverDirectory
        val protected = protectedFolders()
        worker.execute {
            try {
                val entries = RestoreZip.read(zip, server, protected)
                RestorePlanner.plan(entries, server, protected)
                // Every byte is checked now too, so a damaged zip is refused before anything is scheduled.
                RestoreZip.unpack(zip, entries, null)
                val sha256 = RestoreZip.sha256(zip)
                val size = entries.sumOf { it.size }
                val tops = entries.map { it.path.first() }.toSet()
                platform.scheduler.runLater(0) { safety(request, tops, sha256, size) }
            } catch (e: Exception) {
                fail(request, reason(e))
            }
        }
        return true to "Making a safety backup first; the restore is set once that's done."
    }

    /** On the server thread. */
    private fun safety(
        request: Preparing,
        tops: Set<String>,
        sha256: String,
        size: Long,
    ) {
        if (synchronized(lock) { preparing !== request }) return
        val server = platform.serverDirectory
        val present = tops.filter { Files.exists(server.resolve(it), LinkOption.NOFOLLOW_LINKS) }
        if (present.isEmpty()) {
            fail(request, "Nothing the backup holds is in the server folder, so there is nothing to make a safety backup of.")
            return
        }
        val refused =
            backups.startSafety("${request.player.name} (before restore)", present) { entry, failure ->
                schedule(request, entry, failure, sha256, size)
            }
        if (refused != null) fail(request, "The safety backup couldn't start: $refused")
    }

    private fun schedule(
        request: Preparing,
        safety: BackupEntry?,
        failure: String?,
        sha256: String,
        size: Long,
    ) {
        synchronized(lock) {
            if (preparing !== request) return
            if (safety == null) return fail(request, "The safety backup failed: $failure")
            if (safety.skipped > 0) {
                return fail(request, "The safety backup isn't complete: ${safety.skipped} file(s) couldn't be read.")
            }
            request.safety = safety.name
            try {
                val server = platform.serverDirectory
                val reserve = platform.config.files.reservedFreeBytes
                val free = Files.getFileStore(server).usableSpace
                if (free - size < reserve) {
                    return fail(
                        request,
                        "Not enough free space to unpack the backup: it needs ${BackendBackupsHandler.formatBytes(size)} and " +
                            "${BackendBackupsHandler.formatBytes(free)} is free.",
                    )
                }
                val pending =
                    PendingRestore(
                        id = UUID.randomUUID().toString(),
                        backup = request.name,
                        serverDirectory = relative(workingDirectory, server),
                        backupsDirectory = relative(server, backups.directory()),
                        sha256 = sha256,
                        reserveBytes = reserve,
                        requestedBy = request.player.name,
                        requestedByUuid = request.player.uuid.toString(),
                        requestedAt = request.requestedAt,
                        safetyBackup = safety.name,
                    )
                save(RestoreFile(pending = pending))
                preparing = null
                platform.logger.info("Venus will restore ${request.name} at the next server start")
            } catch (e: Exception) {
                fail(request, reason(e))
            }
        }
    }

    private fun fail(
        request: Preparing,
        why: String,
    ) {
        synchronized(lock) {
            if (preparing !== request) return
            preparing = null
            platform.logger.warning("Venus did not set up the restore of ${request.name}: $why")
            val outcome =
                RestoreOutcome(
                    request.name,
                    false,
                    "$why Nothing was scheduled.",
                    request.player.name,
                    request.player.uuid.toString(),
                    request.requestedAt,
                    clock(),
                    logged = true,
                )
            val file = RestoreFile(outcome = outcome)
            try {
                save(file)
            } catch (e: Exception) {
                cached = file
            }
        }
    }

    fun cancel(player: BackendPlayer): Pair<Boolean, String> =
        synchronized(lock) {
            if (preparing != null) {
                preparing = null
                platform.logger.info("${player.name} cancelled the restore")
                return true to "Restore cancelled."
            }
            val file = stored()
            if (file?.pending == null) return false to "No restore is waiting."
            if (file.pending.phase !in listOf(PHASE_SCHEDULED, PHASE_EXTRACTING)) {
                // Part-way through: the record is what puts the originals back at the next start.
                return false to "That restore has started; it is finished or undone at the next server start."
            }
            try {
                save(file.copy(pending = null))
            } catch (e: Exception) {
                return false to "Couldn't cancel it: ${reason(e)}"
            }
            platform.logger.info("${player.name} cancelled the restore of ${file.pending.backup}")
            true to "Restore cancelled. The server's files stay as they are."
        }

    fun dismiss(): Pair<Boolean, String> =
        synchronized(lock) {
            val file = stored() ?: return false to "Venus can't read ${RestoreStore.FILE_NAME}; see the server log."
            try {
                save(file.copy(outcome = null))
                true to "Dismissed."
            } catch (e: Exception) {
                false to "Couldn't dismiss it: ${reason(e)}"
            }
        }

    private fun protectedFolders(): List<Path> = listOf(platform.dataDirectory.toAbsolutePath().normalize(), backups.directory())

    private fun relative(
        from: Path,
        to: Path,
    ): String = if (from.root == to.root) from.relativize(to).toString() else to.toString()

    private fun reason(e: Exception): String = e.message ?: e.javaClass.simpleName
}
