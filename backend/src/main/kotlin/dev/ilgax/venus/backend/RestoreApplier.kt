package dev.ilgax.venus.backend

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.FileSystemException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * Carries out a scheduled restore while the server starts, before it has read the worlds, server.properties,
 * the player lists or any config. Paper calls it from the plugin bootstrapper and Fabric from preLaunch.
 * Don't call it once the server is running.
 *
 * The backup is unpacked beside the server's files and checked first. Then each world folder is swapped
 * whole and every other file one by one, with what was there moved aside, so a failure or a crash at any
 * point can be undone. A restore gets one attempt.
 */
class RestoreApplier(
    dataDirectory: Path,
    private val log: BackendLogger,
    /** The folder the server process runs in. */
    private val workingDirectory: Path = Path.of("").toAbsolutePath().normalize(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val data = dataDirectory.toAbsolutePath().normalize()
    private val store = RestoreStore(data)

    // Replaced by tests to fill the disk or fail a move.
    internal var freeSpace: (Path) -> Long = { Files.getFileStore(it).usableSpace }
    internal var output: ((Path) -> OutputStream)? = null
    internal var move: (Path, Path) -> Unit = { from, to -> Files.move(from, to, StandardCopyOption.ATOMIC_MOVE) }

    /** Called as each step is reached, so tests can see what a crash there would leave. */
    internal var reached: (String) -> Unit = {}

    /** Runs what is waiting, if anything. Never throws: the server has to start either way. */
    fun run() {
        try {
            if (!Files.exists(store.file)) return
            FileChannel.open(data.resolve(LOCK_FILE), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
                if (channel.tryLock() == null) {
                    log.warning("Venus: another start is restoring; leaving the restore to it")
                    return
                }
                val pending = store.read().pending ?: return
                attempt(pending)
            }
        } catch (e: Throwable) {
            log.warning("Venus could not carry out the scheduled restore", e)
        }
    }

    private fun attempt(pending: PendingRestore) {
        val server = workingDirectory.resolve(pending.serverDirectory).normalize()
        if (!Files.isDirectory(server)) {
            finish(pending, false, "The server folder $server isn't there. Nothing was changed.")
            return
        }
        runningWorld(server)?.let {
            log.warning("Venus: $it is in use, so another server seems to be running. The restore stays scheduled.")
            return
        }
        val work = server.resolve(RestoreStore.WORK_FOLDER).resolve(pending.id)
        when (pending.phase) {
            PHASE_SCHEDULED -> apply(pending, server, work)
            PHASE_EXTRACTING -> {
                delete(work)
                finish(pending, false, "The server stopped while the backup was being unpacked. Nothing was changed.")
            }
            PHASE_SWAPPING -> undo(pending, server, work, "The server stopped in the middle of the restore.")
            PHASE_SWAPPED -> succeed(pending, server, work)
            else -> log.warning("Venus: the restore is in an unknown state (${pending.phase}); leaving it")
        }
    }

    private fun apply(
        pending: PendingRestore,
        server: Path,
        work: Path,
    ) {
        log.info("Venus is restoring ${pending.backup}, requested by ${pending.requestedBy}")
        store.write(store.read().copy(pending = pending.copy(phase = PHASE_EXTRACTING)))
        val plan: Plan
        try {
            reached(PHASE_EXTRACTING)
            plan = prepare(pending, server, work)
            RestoreStore.writeDurably(work.resolve(PLAN_FILE), JSON.encodeToString(Plan.serializer(), plan))
            store.write(store.read().copy(pending = pending.copy(phase = PHASE_SWAPPING)))
        } catch (e: Throwable) {
            if (e !is RestoreFailure) log.warning("Venus could not prepare the restore", e)
            delete(work)
            finish(pending, false, "${reason(e, server)} Nothing was changed.")
            return
        }
        try {
            reached(PHASE_SWAPPING)
            swap(plan, server, work)
            store.write(store.read().copy(pending = pending.copy(phase = PHASE_SWAPPED)))
        } catch (e: Throwable) {
            log.warning("Venus restore failed while moving files; putting the originals back", e)
            undo(pending, server, work, reason(e, server))
            return
        }
        reached(PHASE_SWAPPED)
        succeed(pending, server, work)
    }

    /** Everything up to the first change: checks the zip and the server folder, and unpacks into [work]. */
    private fun prepare(
        pending: PendingRestore,
        server: Path,
        work: Path,
    ): Plan {
        val backups = server.resolve(pending.backupsDirectory).normalize()
        val zip = backups.resolve(pending.backup).normalize()
        if (zip.parent != backups || !Files.isRegularFile(zip, LinkOption.NOFOLLOW_LINKS)) {
            throw RestoreFailure("The backup ${pending.backup} is gone.")
        }
        if (RestoreZip.sha256(zip) != pending.sha256) throw RestoreFailure("The backup file changed since the restore was confirmed.")
        val protected = listOf(data, backups)
        val entries = RestoreZip.read(zip, server, protected)
        val needed = entries.sumOf { it.size } + pending.reserveBytes
        val free = freeSpace(server)
        if (free < needed) {
            throw RestoreFailure(
                "Not enough free space: unpacking needs ${BackendBackupsHandler.formatBytes(needed)} and " +
                    "${BackendBackupsHandler.formatBytes(free)} is free.",
            )
        }
        val plan = RestorePlanner.plan(entries, server, protected)
        val staged = work.resolve(NEW)
        delete(work)
        Files.createDirectories(staged)
        RestoreZip.unpack(zip, entries, staged, output)
        plan.worlds.forEach { carryOver(server, staged, it) }
        return plan.plan
    }

    /** Jars aren't restored, so a world folder keeps the ones it has now. */
    private fun carryOver(
        server: Path,
        staged: Path,
        world: List<String>,
    ) {
        val current = world.fold(server) { path, part -> path.resolve(part) }
        if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) return
        val into = world.fold(staged) { path, part -> path.resolve(part) }
        Files.walk(current).use { paths ->
            paths
                .filter { it.fileName.toString().endsWith(".jar", ignoreCase = true) && Files.isRegularFile(it) }
                .forEach { path ->
                    val target = into.resolve(current.relativize(path))
                    Files.createDirectories(target.parent)
                    Files.copy(path, target, StandardCopyOption.COPY_ATTRIBUTES)
                }
        }
    }

    private fun swap(
        plan: Plan,
        server: Path,
        work: Path,
    ) {
        plan.units.forEachIndexed { index, unit ->
            val target = server.resolve(unit.path)
            if (unit.existed) {
                val old = work.resolve(OLD).resolve(unit.path)
                Files.createDirectories(old.parent)
                move(target, old)
                reached("moved-aside-$index")
            }
            Files.createDirectories(target.parent)
            move(work.resolve(NEW).resolve(unit.path), target)
            reached("placed-$index")
        }
        plan.units
            .map { server.resolve(it.path).parent }
            .toSet()
            .forEach(RestoreStore::syncDirectory)
    }

    /** Puts every original back. It can be run again after a crash part-way through it. */
    private fun undo(
        pending: PendingRestore,
        server: Path,
        work: Path,
        why: String,
    ) {
        var failures = 0
        val plan =
            try {
                JSON.decodeFromString(Plan.serializer(), Files.readString(work.resolve(PLAN_FILE)))
            } catch (e: Exception) {
                log.warning("Venus could not read the restore plan", e)
                null
            }
        plan?.units?.asReversed()?.forEach { unit ->
            try {
                val target = server.resolve(unit.path)
                val old = work.resolve(OLD).resolve(unit.path)
                val placed = attributes(work.resolve(NEW).resolve(unit.path)) == null
                val back = unit.existed && attributes(old) != null
                if (attributes(target) != null && (back || (!unit.existed && placed))) {
                    val discarded = work.resolve(DISCARDED).resolve(unit.path)
                    Files.createDirectories(discarded.parent)
                    delete(discarded)
                    move(target, discarded)
                }
                if (back) move(old, target)
            } catch (e: Exception) {
                failures++
                log.warning("Venus could not put ${unit.path} back", e)
            }
        }
        plan?.created?.asReversed()?.forEach { runCatching { Files.delete(server.resolve(it)) } }
        if (plan != null && failures == 0) {
            delete(work)
            finish(pending, false, "$why The original files were put back.")
        } else {
            // Never delete this folder: it may hold the only copy of something.
            runCatching { Files.writeString(work.resolve(KEEP), "Originals that could not be put back are in old/.\n") }
            val message =
                "$why Some original files could not be put back: they are in ${server.relativize(work.resolve(OLD))} " +
                    "in the server folder. Stop the server and move them back before playing."
            log.warning("Venus RESTORE FAILED AND NEEDS YOU: $message")
            finish(pending, false, message)
        }
    }

    private fun succeed(
        pending: PendingRestore,
        server: Path,
        work: Path,
    ) {
        val kept = server.relativize(work.resolve(OLD))
        finish(pending, true, "The files that were replaced are in $kept until the next restore.")
        delete(work.resolve(NEW))
        // The replaced files of earlier restores go now.
        runCatching {
            Files.list(work.parent).use { folders ->
                folders.filter { it != work && !Files.exists(it.resolve(KEEP)) }.forEach(::delete)
            }
        }
    }

    private fun finish(
        pending: PendingRestore,
        success: Boolean,
        message: String,
    ) {
        val outcome =
            RestoreOutcome(
                pending.backup,
                success,
                message,
                pending.requestedBy,
                pending.requestedByUuid,
                pending.requestedAt,
                clock(),
                pending.safetyBackup,
            )
        store.write(RestoreFile(pending = null, outcome = outcome))
        if (success) {
            log.info("Venus restored ${pending.backup}. $message")
        } else {
            log.warning("Venus did not restore ${pending.backup}: $message")
        }
    }

    /** A world another process holds, found by its session.lock, or null. */
    private fun runningWorld(server: Path): Path? =
        Files.list(server).use { it.toList() }.map { it.resolve("session.lock") }.firstOrNull { lock ->
            Files.isRegularFile(lock) &&
                try {
                    FileChannel.open(lock, StandardOpenOption.WRITE).use { channel ->
                        val held = channel.tryLock()
                        held?.release()
                        held == null
                    }
                } catch (_: Exception) {
                    true
                }
        }

    /** Removes [root] and what is in it, without following links. */
    private fun delete(root: Path) {
        try {
            if (attributes(root) == null) return
            Files.walkFileTree(
                root,
                object : SimpleFileVisitor<Path>() {
                    override fun visitFile(
                        file: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        Files.delete(file)
                        return FileVisitResult.CONTINUE
                    }

                    override fun postVisitDirectory(
                        dir: Path,
                        exc: IOException?,
                    ): FileVisitResult {
                        Files.delete(dir)
                        return FileVisitResult.CONTINUE
                    }
                },
            )
        } catch (e: IOException) {
            log.warning("Venus could not remove $root: ${e.message}")
        }
    }

    /** Why the restore failed, in words for the panel; the log gets the whole error. */
    private fun reason(
        e: Throwable,
        server: Path,
    ): String =
        when (e) {
            is RestoreFailure -> e.message.orEmpty()
            is FileSystemException -> "The restore failed: ${fileProblem(e, server)}"
            else -> "The restore failed: ${e.message ?: e.javaClass.simpleName}."
        }

    private fun fileProblem(
        e: FileSystemException,
        server: Path,
    ): String {
        val restores = server.resolve(RestoreStore.WORK_FOLDER)
        // A move names both ends; the one among the server's own files says which file it is about.
        val paths = listOfNotNull(e.file, e.otherFile).map { Path.of(it).toAbsolutePath().normalize() }
        val path = paths.firstOrNull { !it.startsWith(restores) } ?: paths.firstOrNull()
        val name =
            when {
                path == null -> "a file"
                // <work folder>/<restore id>/<new or old>/<the file's place in the server folder>
                path.startsWith(restores) && restores.relativize(path).nameCount > 2 ->
                    restores.relativize(path).let { it.subpath(2, it.nameCount) }.joinToString("/")
                path.startsWith(server) -> server.relativize(path).joinToString("/")
                else -> path.fileName?.toString() ?: "a file"
            }
        val detail = e.reason.orEmpty()
        return when {
            "space" in detail.lowercase() -> "the disk is full. Free some space and try again."
            e is NoSuchFileException -> "$name is missing. Try again."
            else -> "$name is in use by another program or is read-only. Close it and try again."
        }
    }

    private companion object {
        const val LOCK_FILE = "restore.lock"
        const val PLAN_FILE = "plan.json"
        const val NEW = "new"
        const val OLD = "old"
        const val DISCARDED = "discarded"
        const val KEEP = "KEEP"
        val JSON = Json { ignoreUnknownKeys = true }
    }
}

/** One thing the restore swaps: a world folder or a file. */
@Serializable
internal data class Swap(
    /** Relative to the server folder, with slashes. */
    val path: String,
    val existed: Boolean,
)

@Serializable
internal data class Plan(
    val units: List<Swap>,
    /** Folders the restore adds, deepest last. */
    val created: List<String>,
)

/** Works out what a restore would swap, and refuses what it couldn't do safely. It changes nothing. */
internal object RestorePlanner {
    private const val LEVEL = "level.dat"

    data class Planned(
        val plan: Plan,
        /** The folders replaced whole, as path segments. */
        val worlds: List<List<String>>,
    )

    fun plan(
        entries: List<RestoreEntry>,
        server: Path,
        protected: List<Path>,
    ): Planned {
        val worlds = worlds(entries, server)
        val units = linkedMapOf<String, Swap>()
        val created = linkedSetOf<String>()
        entries.forEach { entry ->
            val world = worlds.firstOrNull { within(entry.path, it) && entry.path.size > it.size }
            val path = world ?: entry.path
            val name = path.joinToString("/")
            if (name in units) return@forEach
            var target = server
            path.forEachIndexed { index, part ->
                target = target.resolve(part)
                val here = path.take(index + 1).joinToString("/")
                val attributes = attributes(target)
                val last = index == path.lastIndex
                if (attributes != null) {
                    if (attributes.isSymbolicLink || attributes.isOther) {
                        throw RestoreFailure("$here is a link; Venus won't restore through it.")
                    }
                    if (last && world == null && attributes.isDirectory) {
                        throw RestoreFailure("$here is a folder on the server but a file in the backup.")
                    }
                    if ((!last || world != null) && !attributes.isDirectory) {
                        throw RestoreFailure("$here is a file on the server but a folder in the backup.")
                    }
                    if (protected.any { Files.exists(it) && Files.isSameFile(it, target) }) {
                        throw RestoreFailure("$here would overwrite Venus's data or the backups.")
                    }
                } else if (!last) {
                    created += here
                }
            }
            if (protected.any { it.startsWith(target) }) {
                throw RestoreFailure("$name holds Venus's data or the backups, so it can't be replaced.")
            }
            if (world != null) refuseLinks(server, target)
            units[name] = Swap(name, attributes(target) != null)
        }
        return Planned(Plan(units.values.toList(), created.toList()), worlds)
    }

    private fun within(
        path: List<String>,
        folder: List<String>,
    ): Boolean = path.size >= folder.size && path.subList(0, folder.size) == folder

    /**
     * The folders to replace whole: those with a level.dat in the backup. A world on the server whose copy in
     * the backup has none would be mixed with newer chunks, so that is refused.
     */
    private fun worlds(
        entries: List<RestoreEntry>,
        server: Path,
    ): List<List<String>> {
        val worlds = mutableListOf<List<String>>()
        entries
            .filter { it.path.size > 1 && it.path.last() == LEVEL }
            .map { it.path.dropLast(1) }
            .sortedBy { it.size }
            .forEach { root -> if (worlds.none { within(root, it) }) worlds += root }
        val checked = hashSetOf<List<String>>()
        entries.forEach { entry ->
            for (depth in 1 until entry.path.size) {
                val folder = entry.path.subList(0, depth).toList()
                if (worlds.any { within(folder, it) }) break
                if (!checked.add(folder)) continue
                if (Files.isRegularFile(folder.fold(server) { path, part -> path.resolve(part) }.resolve(LEVEL))) {
                    throw RestoreFailure(
                        "The backup's copy of ${folder.joinToString("/")} has no level.dat, so it can't replace the world.",
                    )
                }
            }
        }
        return worlds
    }

    /** A link inside a world would be replaced by a plain folder, so the admin has to deal with it first. */
    private fun refuseLinks(
        server: Path,
        world: Path,
    ) {
        if (!Files.isDirectory(world, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(world).use { paths ->
            paths.forEach { path ->
                val attributes = attributes(path) ?: return@forEach
                if (attributes.isSymbolicLink || attributes.isOther) {
                    throw RestoreFailure("${server.relativize(path)} is a link; Venus won't replace a world that has one.")
                }
            }
        }
    }
}

/** What is at [path] itself, without following a link, or null when nothing is. */
private fun attributes(path: Path): BasicFileAttributes? =
    try {
        Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    } catch (_: NoSuchFileException) {
        null
    }
