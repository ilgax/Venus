package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.BACKUP_ITEM_CONFIG
import dev.ilgax.venus.protocol.BACKUP_ITEM_FILE
import dev.ilgax.venus.protocol.BACKUP_ITEM_FOLDER
import dev.ilgax.venus.protocol.BACKUP_ITEM_WORLD
import dev.ilgax.venus.protocol.BACKUP_STATE_PREPARING
import dev.ilgax.venus.protocol.BACKUP_STATE_ZIPPING
import dev.ilgax.venus.protocol.BackupActionPacket
import dev.ilgax.venus.protocol.BackupEntry
import dev.ilgax.venus.protocol.BackupItem
import dev.ilgax.venus.protocol.BackupRestorePreviewPacket
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.BackupRunPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.BackupSettingsSavePacket
import dev.ilgax.venus.protocol.BackupStatusGetPacket
import dev.ilgax.venus.protocol.BackupStatusPacket
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_BACKUP_NAME_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.backupSettingsProblem
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.stream.Stream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.name

/**
 * The Backups page's engine. A backup pauses world saving (`save-off`, `save-all flush`), zips the picked
 * parts of the server folder on a worker thread while the server keeps running, then turns saving back on
 * and prunes old backups. Settings and backup notes live in backups.json; the zips are in the backups folder,
 * which Files shows read-only. One backup runs at a time.
 */
class BackendBackupsHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: Executor =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Venus backups").apply { isDaemon = true } },
) {
    private val lock = Any()
    private val notesFile: Path by lazy { platform.dataDirectory.resolve(FILE_NAME) }

    private var loaded = false

    /** Null until the panel saves some: the defaults follow what's in the server folder. */
    private var settings: BackupSettings? = null

    /** What Venus knows about each zip beyond the file itself, by file name. */
    private val notes = linkedMapOf<String, BackupEntry>()
    private var active: Active? = null
    private var lastFailure: String? = null

    @Volatile
    private var shuttingDown = false

    /** Told why, whenever a backup fails or a scheduled one can't start. Called from any thread. */
    var onFailure: (String) -> Unit = {}
    val restores = BackendRestoreHandler(platform, json, this, worker, clock)

    private class Active(
        var run: BackupRunPacket,
        val done: ((BackupEntry?, String?) -> Unit)?,
    )

    // ---- Panel requests ----

    fun handleStatusGet(
        player: BackendPlayer,
        packet: BackupStatusGetPacket,
    ) {
        val items = items()
        val (current, failure, effective) =
            synchronized(lock) {
                load()
                Triple(active?.run, lastFailure, effectiveSettings(items))
            }
        val all = backups()
        val folder = directory()
        val free =
            runCatching {
                Files
                    .getFileStore(
                        if (Files.isDirectory(folder)) folder else platform.serverDirectory,
                    ).usableSpace
            }.getOrNull()
        var shown = all
        while (true) {
            val status =
                BackupStatusPacket(
                    "backup_status",
                    packet.requestId,
                    effective,
                    items,
                    shown,
                    all.size,
                    current,
                    failure,
                    platform.config.backups.directory,
                    free,
                    all.sumOf { it.sizeBytes },
                    restores.state(),
                )
            val encoded = json.encodeToString(BackupStatusPacket.serializer(), status)
            if (encoded.toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE || shown.isEmpty()) {
                platform.sendData(player, encoded)
                return
            }
            shown = shown.take((shown.size * 3) / 4)
        }
    }

    fun handleSettingsSave(
        player: BackendPlayer,
        packet: BackupSettingsSavePacket,
    ) {
        val incoming = packet.settings.copy(selection = packet.settings.selection.distinct())
        val problem = backupSettingsProblem(incoming)
        if (problem != null) {
            result(player, packet.requestId, "settings", false, problem)
            return
        }
        synchronized(lock) {
            load()
            settings = incoming
            saveNotes()
        }
        platform.logger.info("${player.name} saved the Venus backup settings")
        result(player, packet.requestId, "settings", true, "Backup settings saved.")
    }

    fun handleAction(
        player: BackendPlayer,
        packet: BackupActionPacket,
    ) {
        val (success, message) =
            when (packet.action) {
                "start" -> start(player.name, null)?.let { false to it } ?: (true to "Backup started.")
                "delete" -> delete(player.name, packet.name)
                "restore" -> restores.restore(player, packet.name)
                "restore_cancel" -> restores.cancel(player)
                "restore_dismiss" -> restores.dismiss()
                else -> keep(packet.name, packet.action == "keep")
            }
        result(player, packet.requestId, packet.action, success, message)
    }

    fun handleRestorePreview(
        player: BackendPlayer,
        packet: BackupRestorePreviewPacket,
    ) = restores.preview(player, packet)

    /** Backs up [selection] with its jars before a restore. Call on the server thread; returns why it didn't start. */
    internal fun startSafety(
        startedBy: String,
        selection: List<String>,
        done: (BackupEntry?, String?) -> Unit,
    ): String? = start(startedBy, done, BackupSettings(selection = selection, includeJars = true))

    internal fun running(): Boolean = synchronized(lock) { active != null }

    internal fun entry(name: String): BackupEntry? =
        synchronized(lock) {
            load()
            notes[name]
        }

    /**
     * Starts a backup for an event rule, on the server thread. [done] gets the finished backup, or why it
     * failed, from any thread. Returns why it didn't start, or null.
     */
    fun startForEvent(
        startedBy: String,
        done: (BackupEntry?, String?) -> Unit,
    ): String? {
        val running = synchronized(lock) { active != null }
        return start(startedBy, done)?.also { if (!running) onFailure(it) }
    }

    fun shutdown() {
        shuttingDown = true
    }

    // ---- Making one ----

    /** Call on the server thread: it pauses saving before handing the zipping to the worker. */
    private fun start(
        startedBy: String,
        done: ((BackupEntry?, String?) -> Unit)?,
        override: BackupSettings? = null,
    ): String? {
        val folder = directory()
        if (folder == platform.serverDirectory || platform.serverDirectory.startsWith(folder)) {
            return "The backups folder can't be the server folder or above it. Change backups.directory in Venus's config.yml."
        }
        val items = items()
        val (run, picked) =
            synchronized(lock) {
                load()
                active?.let { return "A backup is already running, started by ${it.run.startedBy}." }
                val picked = override ?: effectiveSettings(items)
                val present = items.map { it.path }.toSet()
                if (override == null && picked.selection.none { it in present }) {
                    return "None of the picked things are in the server folder any more."
                }
                val run = BackupRunPacket(newName(folder), startedBy.take(MAX_STARTED_BY), clock(), BACKUP_STATE_PREPARING)
                active = Active(run, done)
                run to picked
            }
        platform.logger.info("$startedBy started a Venus backup (${run.name})")
        // Flushed and paused, so the region files don't change under the zip.
        platform.runServerCommand("save-off")
        platform.runServerCommand("save-all flush")
        try {
            worker.execute { zip(run, picked, folder) }
        } catch (e: Exception) {
            resumeSaving()
            finish(null, "The backup couldn't start: ${e.message ?: e.javaClass.simpleName}")
        }
        return null
    }

    private fun zip(
        run: BackupRunPacket,
        picked: BackupSettings,
        folder: Path,
    ) {
        val partial = folder.resolve("${run.name}.part")
        var entry: BackupEntry? = null
        var failure: String? = null
        try {
            val files = collect(picked, folder)
            val total = files.sumOf { it.second }
            update { it.copy(state = BACKUP_STATE_ZIPPING, bytesTotal = total, filesTotal = files.size) }
            Files.createDirectories(folder)
            val free = Files.getFileStore(folder).usableSpace
            val reserve = platform.config.files.reservedFreeBytes
            // The zip is at most about as big as what goes in.
            if (free - total < reserve) {
                throw BackupFailure(
                    "Not enough free space: the backup could take ${formatBytes(total)} and ${formatBytes(free)} is free, " +
                        "with ${formatBytes(reserve)} kept in reserve.",
                )
            }
            var done = 0L
            var count = 0
            var skipped = 0
            ZipOutputStream(Files.newOutputStream(partial).buffered()).use { out ->
                out.setLevel(Deflater.BEST_SPEED)
                files.forEach { (file, size) ->
                    if (shuttingDown) throw BackupFailure("The server stopped during the backup.")
                    val input: InputStream? =
                        try {
                            Files.newInputStream(file)
                        } catch (_: IOException) {
                            null
                        }
                    if (input == null) {
                        skipped++
                    } else {
                        input.use {
                            val name = platform.serverDirectory.relativize(file).joinToString("/") { part -> part.name }
                            out.putNextEntry(ZipEntry(name).apply { time = Files.getLastModifiedTime(file).toMillis() })
                            it.copyTo(out)
                            out.closeEntry()
                        }
                        count++
                    }
                    done += size
                    update { current -> current.copy(bytesDone = done, filesDone = count + skipped) }
                }
            }
            val target = folder.resolve(run.name)
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING)
            entry = BackupEntry(run.name, run.startedAt, Files.size(target), run.startedBy, files = count, skipped = skipped)
        } catch (e: BackupFailure) {
            failure = e.message
        } catch (e: Exception) {
            platform.logger.warning("Venus backup ${run.name} failed", e)
            failure = "The backup failed: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            runCatching { Files.deleteIfExists(partial) }
            resumeSaving()
        }
        finish(entry, failure)
    }

    /** Every regular file the settings pick, with its size, in a stable order. */
    private fun collect(
        picked: BackupSettings,
        folder: Path,
    ): List<Pair<Path, Long>> {
        val server = platform.serverDirectory
        val found = mutableListOf<Pair<Path, Long>>()
        picked.selection.sorted().forEach { name ->
            val top = server.resolve(name).normalize()
            if (top.parent != server || !Files.exists(top, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(top)) return@forEach
            if (top == folder) return@forEach
            val stream = if (Files.isDirectory(top, LinkOption.NOFOLLOW_LINKS)) Files.walk(top) else Stream.of(top)
            stream.use { paths ->
                paths
                    .filter { path ->
                        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
                            !path.startsWith(folder) &&
                            path.fileName.toString() != "session.lock" &&
                            !path.fileName.toString().endsWith(".part") &&
                            (picked.includeJars || !path.fileName.toString().endsWith(".jar", ignoreCase = true))
                    }.sorted()
                    .forEach { path -> found += path to (runCatching { Files.size(path) }.getOrDefault(0L)) }
            }
        }
        return found
    }

    private fun resumeSaving() {
        if (shuttingDown) return
        platform.scheduler.runLater(0) { platform.runServerCommand("save-on") }
    }

    private fun update(change: (BackupRunPacket) -> BackupRunPacket) {
        synchronized(lock) { active?.let { it.run = change(it.run) } }
    }

    private fun finish(
        entry: BackupEntry?,
        failure: String?,
    ) {
        val (run, done) =
            synchronized(lock) {
                val current = active ?: return
                active = null
                if (entry != null) {
                    notes[entry.name] = entry
                    lastFailure = null
                } else {
                    lastFailure = failure
                }
                current.run to current.done
            }
        val pruned = if (entry != null) prune(entry.name) else emptyList()
        synchronized(lock) { saveNotes() }
        if (entry != null) {
            val also = if (pruned.isEmpty()) "" else "; removed ${pruned.size} old backup(s)"
            platform.logger.info("Venus backup ${entry.name} done (${formatBytes(entry.sizeBytes)}, ${entry.files} files$also)")
        } else {
            platform.logger.warning("Venus backup ${run.name} failed: $failure")
            if (!shuttingDown) onFailure(failure ?: "The backup failed.")
        }
        done?.let { callback ->
            try {
                callback(entry, failure)
            } catch (e: Exception) {
                platform.logger.warning("Venus backup callback failed", e)
            }
        }
    }

    /** Removes the oldest unkept backups beyond the settings' count and size cap; never [newest]. Returns their names. */
    private fun prune(newest: String): List<String> {
        val picked = synchronized(lock) { effectiveSettings(null) }
        val all = backups()
        val pinned = restores.pinned()
        val removable = all.filter { !it.kept && it.name != newest && it.name !in pinned }
        val doomed = mutableListOf<BackupEntry>()
        val unkept = all.count { !it.kept && it.name !in pinned }
        if (unkept > picked.keep) doomed += removable.takeLast(unkept - picked.keep)
        if (picked.maxTotalMb > 0) {
            val cap = picked.maxTotalMb * 1024 * 1024
            var size = all.sumOf { it.sizeBytes } - doomed.sumOf { it.sizeBytes }
            removable.asReversed().forEach { candidate ->
                if (size > cap && candidate !in doomed) {
                    doomed += candidate
                    size -= candidate.sizeBytes
                }
            }
        }
        val folder = directory()
        return doomed.mapNotNull { old ->
            val deleted = runCatching { Files.deleteIfExists(folder.resolve(old.name)) }.getOrDefault(false)
            if (deleted) synchronized(lock) { notes.remove(old.name) }
            old.name.takeIf { deleted }
        }
    }

    // ---- Managing them ----

    private fun delete(
        by: String,
        name: String,
    ): Pair<Boolean, String> {
        val file = backupFile(name) ?: return false to "That backup isn't in the backups folder."
        synchronized(lock) {
            if (active?.run?.name == name) return false to "That backup is still being made."
        }
        if (name in restores.pinned()) return false to "A waiting restore needs that backup. Cancel the restore first."
        return try {
            Files.delete(file)
            synchronized(lock) {
                load()
                notes.remove(name)
                saveNotes()
            }
            platform.logger.info("$by deleted the Venus backup $name")
            true to "Deleted $name."
        } catch (e: IOException) {
            false to "Couldn't delete it: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun keep(
        name: String,
        kept: Boolean,
    ): Pair<Boolean, String> {
        val file = backupFile(name) ?: return false to "That backup isn't in the backups folder."
        synchronized(lock) {
            load()
            val known = notes[name] ?: describe(file)
            notes[name] = known.copy(kept = kept)
            saveNotes()
        }
        return true to if (kept) "$name is kept; it won't be removed to make room." else "$name can be removed to make room again."
    }

    /** The zip called [name] in the backups folder, or null when the name isn't one. */
    internal fun backupFile(name: String): Path? {
        if (name.isBlank() || name.length > MAX_BACKUP_NAME_LENGTH || '/' in name || '\\' in name || !name.endsWith(".zip")) return null
        val file = directory().resolve(name)
        return file.takeIf { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
    }

    /** The zips in the backups folder, newest first, with what Venus noted about them. */
    private fun backups(): List<BackupEntry> {
        val folder = directory()
        if (!Files.isDirectory(folder)) return emptyList()
        val zips =
            Files.list(folder).use { paths ->
                paths.filter { it.fileName.toString().endsWith(".zip") && Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.toList()
            }
        val known = synchronized(lock) { HashMap(notes) }
        return zips
            .map { file ->
                val size = runCatching { Files.size(file) }.getOrDefault(0L)
                known[file.fileName.toString()]?.copy(sizeBytes = size) ?: describe(file)
            }.sortedByDescending { it.createdAt }
    }

    private fun describe(file: Path): BackupEntry =
        BackupEntry(
            file.fileName.toString(),
            runCatching { Files.getLastModifiedTime(file).toMillis() }.getOrDefault(0L),
            runCatching { Files.size(file) }.getOrDefault(0L),
        )

    // ---- What can go in ----

    /** What's at the top of the server folder, minus what never belongs in a backup. */
    internal fun items(): List<BackupItem> {
        val server = platform.serverDirectory
        if (!Files.isDirectory(server)) return emptyList()
        val folder = directory()
        val entries = Files.list(server).use { it.toList() }
        return entries
            .filter { path ->
                val name = path.fileName.toString()
                !Files.isSymbolicLink(path) &&
                    path != folder &&
                    !name.startsWith(".") &&
                    name.lowercase() !in NEVER &&
                    !name.endsWith(".jar", ignoreCase = true) &&
                    !name.endsWith(".lock") &&
                    !name.endsWith(".log") &&
                    !name.endsWith(".log.gz")
            }.map { path ->
                val name = path.fileName.toString()
                val directory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                val kind =
                    when {
                        directory && Files.isRegularFile(path.resolve("level.dat")) -> BACKUP_ITEM_WORLD
                        directory && name.lowercase() in CONFIG_FOLDERS -> BACKUP_ITEM_CONFIG
                        !directory && name.substringAfterLast('.', "").lowercase() in CONFIG_EXTENSIONS -> BACKUP_ITEM_CONFIG
                        directory -> BACKUP_ITEM_FOLDER
                        else -> BACKUP_ITEM_FILE
                    }
                BackupItem(name, kind, directory)
            }.sortedWith(compareBy<BackupItem> { KIND_ORDER.indexOf(it.kind) }.thenBy { it.path.lowercase() })
    }

    /** Call with [lock] held. Without saved settings, worlds and configs go in. */
    private fun effectiveSettings(items: List<BackupItem>?): BackupSettings =
        settings ?: BackupSettings(
            selection = (items ?: items()).filter { it.kind == BACKUP_ITEM_WORLD || it.kind == BACKUP_ITEM_CONFIG }.map { it.path },
        )

    internal fun directory(): Path =
        platform.serverDirectory
            .resolve(
                platform.config.backups.directory
                    .trim(),
            ).toAbsolutePath()
            .normalize()

    private fun newName(folder: Path): String {
        val stamp = STAMP.format(Instant.ofEpochMilli(clock()))
        var name = "backup-$stamp.zip"
        var n = 2
        while (Files.exists(folder.resolve(name))) name = "backup-$stamp-${n++}.zip"
        return name
    }

    // ---- backups.json ----

    @Serializable
    private data class NotesFile(
        val version: Int = 1,
        val settings: BackupSettings? = null,
        val backups: List<BackupEntry> = emptyList(),
    )

    /** Call with [lock] held. */
    private fun load() {
        if (loaded) return
        loaded = true
        if (!Files.isRegularFile(notesFile)) return
        try {
            val stored = FILE_JSON.decodeFromString(NotesFile.serializer(), Files.readString(notesFile))
            settings = stored.settings?.takeIf { backupSettingsProblem(it) == null }
            stored.backups.forEach { notes[it.name] = it }
        } catch (e: Exception) {
            platform.logger.warning("Venus could not read ${notesFile.fileName}: ${e.message}")
        }
    }

    /** Call with [lock] held. Notes for zips that are gone are dropped. */
    private fun saveNotes() {
        try {
            val folder = directory()
            notes.keys.retainAll { Files.exists(folder.resolve(it)) || active?.run?.name == it }
            Files.createDirectories(notesFile.parent)
            val temporary = notesFile.resolveSibling("${notesFile.fileName}.tmp")
            Files.writeString(
                temporary,
                FILE_JSON.encodeToString(NotesFile.serializer(), NotesFile(1, settings, notes.values.toList())) + "\n",
            )
            try {
                Files.move(temporary, notesFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary, notesFile, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            platform.logger.warning("Venus could not save ${notesFile.fileName}: ${e.message}")
        }
    }

    private fun result(
        player: BackendPlayer,
        requestId: String,
        action: String,
        success: Boolean,
        message: String,
    ) = send(
        player,
        BackupResultPacket("backup_result", requestId, action, success, message.take(MAX_ACTION_MESSAGE_LENGTH)),
        BackupResultPacket.serializer(),
    )

    private fun <T> send(
        player: BackendPlayer,
        packet: T,
        serializer: KSerializer<T>,
    ) {
        platform.sendData(player, json.encodeToString(serializer, packet))
    }

    private class BackupFailure(
        message: String,
    ) : Exception(message)

    companion object {
        const val FILE_NAME = "backups.json"
        private const val MAX_STARTED_BY = 80
        private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneId.systemDefault())
        private val FILE_JSON =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            }

        /** Never offered: logs, caches and what the server downloads itself. */
        private val NEVER = setOf("logs", "crash-reports", "cache", "libraries", "versions", "bundler", "debug", "backups")
        private val CONFIG_FOLDERS = setOf("config", "plugins", "mods", "defaultconfigs")
        private val CONFIG_EXTENSIONS = setOf("properties", "json", "yml", "yaml", "toml", "txt", "conf", "cfg", "json5")
        private val KIND_ORDER = listOf(BACKUP_ITEM_WORLD, BACKUP_ITEM_CONFIG, BACKUP_ITEM_FOLDER, BACKUP_ITEM_FILE)

        internal fun formatBytes(bytes: Long): String =
            when {
                bytes >= 1L shl 30 -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / (1L shl 30).toDouble())
                bytes >= 1L shl 20 -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1L shl 20).toDouble())
                bytes >= 1L shl 10 -> "${bytes / 1024} KB"
                else -> "$bytes B"
            }
    }
}
