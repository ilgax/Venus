package dev.ilgax.venus.backend

import dev.ilgax.venus.files.FileMoves
import dev.ilgax.venus.protocol.FILE_CONFLICT_KEEP_BOTH
import dev.ilgax.venus.protocol.FILE_CONFLICT_REPLACE
import dev.ilgax.venus.protocol.FILE_CONFLICT_SKIP
import dev.ilgax.venus.protocol.FILE_TASK_COPY
import dev.ilgax.venus.protocol.FILE_TASK_DELETE
import dev.ilgax.venus.protocol.FILE_TASK_MOVE
import dev.ilgax.venus.protocol.FILE_TASK_UNZIP
import dev.ilgax.venus.protocol.FILE_TASK_ZIP
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.protocol.FileTaskStartPacket
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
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
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** What an archive may hold before it is refused as a zip bomb. */
internal data class UnzipLimits(
    val entries: Int = 10_000,
    val bytes: Long = 4L * 1024 * 1024 * 1024,
    /** Unpacked size over archive size, checked once the unpacked size passes [ratioFloorBytes]. */
    val ratio: Long = 100,
    val ratioFloorBytes: Long = 16L * 1024 * 1024,
)

/** Thrown to leave the work when the player cancelled, left or lost the root. */
private class Cancelled : RuntimeException()

/**
 * One file operation. Every item is built under a temporary name next to where it goes and renamed into
 * place when complete, so a failed or cancelled one leaves nothing behind. Nothing is merged or replaced
 * unless the request says so for that name. A move deletes a source only after the copy is verified.
 */
internal class FileTask(
    private val platform: BackendPlatform,
    private val paths: FilePaths,
    private val packet: FileTaskStartPacket,
    private val cancelled: () -> Boolean,
    private val progress: (FileTaskPacket) -> Unit,
    private val limits: UnzipLimits = UnzipLimits(),
    /** Moves by copying even on one disk, so tests can run the other disk's path. */
    private val copyMoves: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private lateinit var root: BackendFileRoot
    private lateinit var destinationRoot: BackendFileRoot
    private var files = 0
    private var totalFiles = 0
    private var bytes = 0L
    private var totalBytes = 0L
    private var done = 0
    private var skipped = 0
    private var failed = 0
    private var links = 0
    private val errors = mutableListOf<String>()
    private var lastProgress = clock()
    private var unchecked = 0L

    /** An item to work on and where it goes; [target] is null when deleting. */
    private class Item(
        val source: Path,
        val target: Path?,
    )

    /**
     * Does the work and returns the last packet: `conflicts` (nothing changed), `done`, `cancelled` or
     * `failed`. [audit] gets the activity line just before anything is changed.
     */
    fun run(audit: (String) -> Unit): FileTaskPacket {
        try {
            checkCancelled()
            val items = plan()
            val conflicts = items.mapNotNull { item -> item.target?.takeIf { exists(it) && choice(it) == null } }
            if (conflicts.isNotEmpty()) {
                // Only as many as fit one packet; the rest come back once these are answered.
                var room = CONFLICT_BYTES
                val names = conflicts.map { it.fileName.toString() }.distinct()
                return result("conflicts", "").copy(
                    conflicts =
                        names.takeWhile {
                            room -= it.toByteArray(Charsets.UTF_8).size
                            room >= 0
                        },
                )
            }
            audit(summary())
            measure(items)
            progress(result("running", ""))
            when (packet.operation) {
                FILE_TASK_ZIP -> zip(items)
                else -> items.forEach { item -> attempt(item.source) { perform(item) } }
            }
            return result(if (done == 0 && failed > 0) "failed" else "done", outcome())
        } catch (_: Cancelled) {
            return result("cancelled", "Cancelled. " + outcome())
        }
    }

    // ---- Planning ----

    private fun plan(): List<Item> {
        val operation = packet.operation
        if (operation !in OPERATIONS) fail("invalid_request", "Unsupported file operation.")
        root = paths.configuredRoot(packet.rootId)
        destinationRoot = paths.configuredRoot(packet.destinationRootId.ifEmpty { packet.rootId })
        if (operation == FILE_TASK_MOVE || operation == FILE_TASK_DELETE) requireWritable(root)
        if (operation != FILE_TASK_DELETE) requireWritable(destinationRoot)

        val relative = packet.paths.map(::cleanRelative).distinct()
        if (relative.any { it.isEmpty() }) fail("invalid_path", "The root itself cannot be used here.")
        // An item inside another picked folder already goes with it.
        val wanted = relative.filter { path -> relative.none { it != path && path.startsWith("$it/") } }
        val moving = operation == FILE_TASK_MOVE || operation == FILE_TASK_DELETE
        val sources =
            wanted.mapNotNull { path ->
                var source: Path? = null
                attempt(path) { source = paths.resolve(root, path, allowSymlinkLeaf = moving) }
                source
            }
        if (sources.isEmpty()) fail("not_found", errors.firstOrNull() ?: "Nothing to work on.")

        return when (operation) {
            FILE_TASK_DELETE -> sources.map { Item(it, null) }
            FILE_TASK_COPY, FILE_TASK_MOVE -> {
                val folder = paths.resolve(destinationRoot, packet.destination)
                if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) fail("not_directory", "The destination is not a folder.")
                sources.map { source ->
                    if (isInside(folder, source)) fail("invalid_path", "A folder cannot be copied or moved into itself.")
                    Item(source, folder.resolve(source.fileName.toString()))
                }
            }
            FILE_TASK_ZIP -> {
                val target = newEntry()
                if (sources.any { isInside(target.parent, it) }) fail("invalid_path", "A folder cannot be zipped into itself.")
                sources.map { Item(it, target) }
            }
            else -> {
                val source = sources.singleOrNull() ?: fail("invalid_request", "Unzip one archive at a time.")
                if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) fail("not_file", "That is not a zip file.")
                listOf(Item(source, newEntry()))
            }
        }
    }

    /** The zip or folder the request wants made, in an existing folder and with a name every system takes. */
    private fun newEntry(): Path {
        if (cleanRelative(packet.destination).isEmpty()) fail("invalid_path", "Destination is required.")
        val target = paths.resolve(destinationRoot, packet.destination, leafMayNotExist = true, allowSymlinkLeaf = true)
        paths.ensureExistingDirectory(destinationRoot, target.parent)
        if (!isSafeFileName(target.fileName.toString())) fail("invalid_path", "That name is not allowed.")
        return target
    }

    private fun isInside(
        folder: Path,
        source: Path,
    ): Boolean =
        Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) &&
            generateSequence(folder) { it.parent }.any { runCatching { Files.isSameFile(it, source) }.getOrDefault(false) }

    private fun choice(target: Path): String? =
        (packet.resolutions[target.fileName.toString()] ?: packet.resolveAll)?.takeIf { it in CHOICES }

    /** Where the item goes after the player's choice, and whether it replaces; null to leave it out. */
    private fun settle(
        source: Path,
        target: Path,
        folder: Boolean,
    ): Pair<Path, Boolean>? {
        if (!exists(target)) return target to false
        return when (choice(target)) {
            FILE_CONFLICT_SKIP -> {
                skipped++
                null
            }
            FILE_CONFLICT_KEEP_BOTH -> freeName(target, folder) to false
            FILE_CONFLICT_REPLACE -> {
                if (generateSequence(source) { it.parent }.any { runCatching { Files.isSameFile(it, target) }.getOrDefault(false) }) {
                    fail("invalid_path", "It cannot replace itself or a folder it is in.")
                }
                target to true
            }
            else -> fail("already_exists", "Destination already exists.")
        }
    }

    /** Counts the files and bytes ahead, for the progress and the free-space check. */
    private fun measure(items: List<Item>) {
        if (packet.operation == FILE_TASK_UNZIP) return
        items.forEach { item ->
            walk(item.source) { _, attrs ->
                totalFiles++
                totalBytes += if (attrs.isRegularFile) attrs.size() else 0
            }
        }
        if (packet.operation == FILE_TASK_COPY) requireSpace(items.first().target!!.parent, totalBytes)
    }

    // ---- Items ----

    private fun attempt(
        item: Any,
        block: () -> Unit,
    ) {
        checkCancelled()
        try {
            block()
        } catch (e: Cancelled) {
            throw e
        } catch (e: FileFailure) {
            if (e.code in FATAL) throw e
            problem(item, e.message ?: "Failed.")
        } catch (e: IOException) {
            problem(item, describe(e))
        }
    }

    private fun problem(
        item: Any,
        reason: String,
    ) {
        failed++
        val name = if (item is Path) item.fileName.toString() else item.toString()
        if (errors.size < MAX_ERRORS) errors += "$name: $reason".take(MAX_ERROR_LENGTH)
    }

    private fun perform(item: Item) {
        when (packet.operation) {
            FILE_TASK_DELETE -> delete(item.source)
            FILE_TASK_UNZIP -> unzip(item.source, item.target!!)
            else -> {
                val folder = Files.isDirectory(item.source, LinkOption.NOFOLLOW_LINKS)
                val target = item.target!!
                if (packet.operation == FILE_TASK_MOVE && exists(target) && Files.isSameFile(item.source, target)) {
                    skipped++
                    return
                }
                val (to, replace) = settle(item.source, target, folder) ?: return
                if (packet.operation == FILE_TASK_MOVE) move(item.source, to, replace) else copy(item.source, to, replace)
            }
        }
    }

    private fun copy(
        source: Path,
        target: Path,
        replace: Boolean,
    ) {
        if (Files.isSymbolicLink(source)) fail("invalid_path", "Symbolic links cannot be followed.")
        staged(target) { staging ->
            copyTree(source, staging, verify = false)
            commit(staging, target, replace)
        }
        done++
    }

    private fun move(
        source: Path,
        target: Path,
        replace: Boolean,
    ) {
        if (!copyMoves && sameStore(source, target.parent)) {
            val count = countFiles(source)
            try {
                commit(source, target, replace)
                files += count.first
                bytes += count.second
                done++
                report()
                return
            } catch (_: AtomicMoveNotSupportedException) {
                // Two mounts of one store: copy instead.
            }
        }
        // Checked first, so a move never drops something a copy can't carry.
        var uncopyable = false
        walk(source) { _, attrs -> if (!attrs.isRegularFile) uncopyable = true }
        if (uncopyable) fail("invalid_path", "It holds links, which can't be moved to another disk.")
        requireSpace(target.parent, countFiles(source).second)
        var copied = emptyList<Path>()
        staged(target) { staging ->
            copied = copyTree(source, staging, verify = true)
            commit(staging, target, replace)
        }
        // Only what was copied is deleted, so a file that appeared meanwhile stays.
        try {
            copied.asReversed().forEach(Files::delete)
        } catch (e: IOException) {
            val reason = if (e is DirectoryNotEmptyException) "new files appeared in it" else describe(e)
            fail("io_error", "Copied, but the original could not be fully removed: $reason")
        }
        done++
    }

    private fun delete(source: Path) {
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            val size = Files.readAttributes(source, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).size()
            Files.delete(source)
            files++
            bytes += size
            done++
            report()
            return
        }
        var kept = 0
        var reason = ""
        Files.walkFileTree(
            source,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    dir: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (!attrs.isOther) return FileVisitResult.CONTINUE
                    // A Windows junction: remove the junction itself, never what it points at.
                    Files.delete(dir)
                    return FileVisitResult.SKIP_SUBTREE
                }

                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    checkCancelled()
                    try {
                        Files.delete(file)
                        files++
                        bytes += if (attrs.isRegularFile) attrs.size() else 0
                        report()
                    } catch (e: IOException) {
                        kept++
                        reason = describe(e)
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(
                    dir: Path,
                    exc: IOException?,
                ): FileVisitResult {
                    try {
                        Files.delete(dir)
                    } catch (e: IOException) {
                        if (kept == 0) {
                            kept++
                            reason = describe(e)
                        }
                    }
                    return FileVisitResult.CONTINUE
                }
            },
        )
        if (kept > 0) fail("io_error", "$kept could not be deleted: $reason")
        done++
    }

    // ---- Zip ----

    private fun zip(items: List<Item>) {
        val (target, replace) = settle(items.first().source, items.first().target!!, folder = false) ?: return
        if (replace && items.any { isInside(target, it.source) || Files.isSameFile(it.source, target) }) {
            fail("invalid_path", "The new zip cannot replace something that goes into it.")
        }
        staged(target) { staging ->
            var added = 0
            ZipOutputStream(Files.newOutputStream(staging, StandardOpenOption.CREATE_NEW)).use { zip ->
                items.forEach { item ->
                    attempt(item.source) {
                        if (Files.isSymbolicLink(item.source)) fail("invalid_path", "Symbolic links cannot be followed.")
                        val base = item.source.parent
                        walk(item.source, folders = true) { path, attrs ->
                            val name = base.relativize(path).joinToString("/")
                            when {
                                attrs.isDirectory -> {
                                    zip.putNextEntry(ZipEntry("$name/"))
                                    zip.closeEntry()
                                    added++
                                }
                                !attrs.isRegularFile -> links++
                                else -> attempt(path) { if (addToZip(zip, path, name, attrs, staging)) added++ }
                            }
                        }
                    }
                }
            }
            if (added == 0) fail("io_error", errors.firstOrNull() ?: "Nothing could be added.")
            commit(staging, target, replace)
            done = items.size
        }
    }

    private fun addToZip(
        zip: ZipOutputStream,
        file: Path,
        name: String,
        attrs: BasicFileAttributes,
        staging: Path,
    ): Boolean {
        // Opened before the entry is started, so a file in use is left out rather than half added.
        Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { input ->
            zip.putNextEntry(ZipEntry(name).apply { time = attrs.lastModifiedTime().toMillis() })
            try {
                pipe(input, zip, staging.parent)
            } catch (e: IOException) {
                // Part of the file is in the zip already, so the zip is no good.
                throw FileFailure("zip_broken", "${file.fileName}: ${describe(e)}")
            }
            zip.closeEntry()
        }
        files++
        report()
        return true
    }

    // ---- Unzip ----

    private fun unzip(
        source: Path,
        target: Path,
    ) {
        val (to, replace) = settle(source, target, folder = true) ?: return
        val archive =
            try {
                ZipFile(source.toFile())
            } catch (_: ZipException) {
                fail("invalid_archive", "That is not a readable zip file.")
            }
        archive.use { zip ->
            if (zip.size() > limits.entries) fail("invalid_archive", "It holds more than ${limits.entries} entries.")
            val entries = zip.entries().asSequence().toList()
            val names = HashSet<String>()
            var declared = 0L
            val packed = Files.size(source).coerceAtLeast(1)
            // Every name and size is checked before anything is written.
            val planned =
                entries.map { entry ->
                    val parts = entry.name.removeSuffix("/").split('/')
                    if (!parts.all(::isSafeFileName)) fail("invalid_archive", "Unsafe name in the archive: ${entry.name.take(80)}")
                    if (!names.add(parts.joinToString("/"))) fail("invalid_archive", "The archive names something twice.")
                    declared += entry.size.coerceAtLeast(0)
                    checkBomb(declared, packed)
                    entry to parts
                }
            totalFiles = entries.count { !it.isDirectory }
            totalBytes = declared
            requireSpace(to.parent, declared)
            staged(to) { staging ->
                Files.createDirectory(staging)
                planned.forEach { (entry, parts) ->
                    checkCancelled()
                    val out = parts.fold(staging) { folder, part -> folder.resolve(part) }
                    if (!out.normalize().startsWith(staging)) fail("invalid_archive", "A name escapes the folder.")
                    if (entry.isDirectory) {
                        Files.createDirectories(out)
                    } else {
                        Files.createDirectories(out.parent)
                        Files.newOutputStream(out, StandardOpenOption.CREATE_NEW).use { output ->
                            // The sizes in the archive can lie, so what comes out is counted too.
                            zip.getInputStream(entry).use { pipe(it, output, staging.parent) { checkBomb(bytes, packed) } }
                        }
                        files++
                        report()
                    }
                }
                commit(staging, to, replace)
            }
        }
        done++
    }

    private fun checkBomb(
        unpacked: Long,
        packed: Long,
    ) {
        if (unpacked > limits.bytes) fail("invalid_archive", "It unpacks to more than ${limits.bytes / (1024 * 1024)} MiB.")
        if (unpacked > limits.ratioFloorBytes && unpacked / packed > limits.ratio) {
            fail("invalid_archive", "It unpacks to over ${limits.ratio} times its size.")
        }
    }

    // ---- Files ----

    /** Runs [block] with a temporary path beside [target] and removes whatever is left there afterwards. */
    private fun staged(
        target: Path,
        block: (Path) -> Unit,
    ) {
        val staging = target.resolveSibling(".venus-${UUID.randomUUID()}.part")
        try {
            block(staging)
        } finally {
            runCatching { deleteTree(staging) }
        }
    }

    /** Renames [from] to [target]. A replaced folder or file is put back when the rename fails. */
    private fun commit(
        from: Path,
        target: Path,
        replace: Boolean,
    ) {
        checkCancelled()
        if (!replace || !exists(target)) {
            if (exists(target)) fail("already_exists", "Destination already exists.")
            try {
                if (Files.isRegularFile(from, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        FileMoves.commit(from, target, replace = false)
                    } catch (e: FileSystemException) {
                        // The new name can be linked while the old one is held open; take the link back.
                        if (e !is FileAlreadyExistsException && exists(from) && exists(target) && Files.isSameFile(from, target)) {
                            Files.delete(target)
                        }
                        throw e
                    }
                } else {
                    Files.move(from, target, StandardCopyOption.ATOMIC_MOVE)
                }
            } catch (_: FileAlreadyExistsException) {
                fail("already_exists", "Destination already exists.")
            }
            return
        }
        val aside = target.resolveSibling(".venus-replaced-${UUID.randomUUID()}.part")
        Files.move(target, aside, StandardCopyOption.ATOMIC_MOVE)
        try {
            Files.move(from, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            Files.move(aside, target, StandardCopyOption.ATOMIC_MOVE)
            throw e
        }
        runCatching { deleteTree(aside) }.onFailure { platform.logger.warning("Could not remove the replaced $aside", it) }
    }

    /** Copies [source] to [target] and returns the sources copied, folders before what is in them. */
    private fun copyTree(
        source: Path,
        target: Path,
        verify: Boolean,
    ): List<Path> {
        val copied = mutableListOf<Path>()
        walk(source, folders = true, failOnError = true) { path, attrs ->
            val to = if (path == source) target else target.resolve(source.relativize(path).toString())
            when {
                attrs.isDirectory -> Files.createDirectory(to)
                !attrs.isRegularFile -> {
                    links++
                    return@walk
                }
                else -> {
                    copyFile(path, to, attrs, verify)
                    files++
                    report()
                }
            }
            copied.add(path)
        }
        return copied
    }

    private fun copyFile(
        source: Path,
        target: Path,
        attrs: BasicFileAttributes,
        verify: Boolean,
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS).use { raw ->
            val input = if (verify) DigestInputStream(raw, digest) else raw
            Files.newOutputStream(target, StandardOpenOption.CREATE_NEW).use { pipe(input, it, target.parent) }
        }
        if (verify) {
            val now = Files.readAttributes(source, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (now.size() != attrs.size() ||
                now.lastModifiedTime() != attrs.lastModifiedTime() ||
                currentSha256(target) != digest.digest().toHex()
            ) {
                fail("conflict", "${source.fileName} changed while it was copied.")
            }
        }
        // Only for looks; some file systems refuse it.
        runCatching { Files.setLastModifiedTime(target, attrs.lastModifiedTime()) }
    }

    private fun pipe(
        input: InputStream,
        output: OutputStream,
        folder: Path,
        check: () -> Unit = {},
    ) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            checkCancelled()
            val read = input.read(buffer)
            if (read < 0) return
            output.write(buffer, 0, read)
            bytes += read
            unchecked += read
            // Other writers share the disk, so the reserve is watched while writing too.
            if (unchecked >= SPACE_CHECK_BYTES) {
                unchecked = 0
                requireSpace(folder, 0)
            }
            check()
            report()
        }
    }

    private fun requireSpace(
        folder: Path,
        needed: Long,
    ) {
        val usable = Files.getFileStore(folder).usableSpace
        if (needed > usable - platform.config.files.reservedFreeBytes) {
            fail("insufficient_space", "Not enough space: the server keeps a free-space reserve.")
        }
    }

    /** Visits everything at [start] without following links. Unreadable entries count as failures. */
    private fun walk(
        start: Path,
        folders: Boolean = false,
        failOnError: Boolean = false,
        visit: (Path, BasicFileAttributes) -> Unit,
    ) {
        Files.walkFileTree(
            start,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    dir: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    checkCancelled()
                    // A Windows junction reads as "other" and may lead anywhere, so it counts as a link.
                    if (attrs.isOther) {
                        links++
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    if (folders) visit(dir, attrs)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    checkCancelled()
                    if (!VENUS_TEMP_FILE.matches(file.fileName.toString())) visit(file, attrs)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(
                    file: Path,
                    exc: IOException,
                ): FileVisitResult {
                    if (failOnError) throw exc
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    private fun countFiles(source: Path): Pair<Int, Long> {
        var count = 0
        var size = 0L
        walk(source) { _, attrs ->
            count++
            if (attrs.isRegularFile) size += attrs.size()
        }
        return count to size
    }

    private fun sameStore(
        source: Path,
        folder: Path,
    ): Boolean =
        // A link's store would be its target's, so its folder stands in for it.
        runCatching { Files.getFileStore(if (Files.isSymbolicLink(source)) source.parent else source) == Files.getFileStore(folder) }
            .getOrDefault(true)

    private fun deleteTree(path: Path) {
        if (!exists(path)) return
        Files.walkFileTree(
            path,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    dir: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (!attrs.isOther) return FileVisitResult.CONTINUE
                    Files.delete(dir)
                    return FileVisitResult.SKIP_SUBTREE
                }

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
    }

    private fun exists(path: Path): Boolean = Files.exists(path, LinkOption.NOFOLLOW_LINKS)

    // ---- Progress ----

    private fun checkCancelled() {
        if (cancelled()) throw Cancelled()
        // A root that was removed or changed under the work stops it.
        if (::destinationRoot.isInitialized) {
            val roots = platform.config.fileRoots()
            if (root !in roots || destinationRoot !in roots) throw Cancelled()
        }
    }

    private fun report() {
        val now = clock()
        if (now - lastProgress < PROGRESS_INTERVAL_MS) return
        lastProgress = now
        progress(result("running", ""))
    }

    private fun result(
        state: String,
        message: String,
    ) = FileTaskPacket(
        "file_task",
        packet.requestId,
        state,
        files,
        totalFiles,
        bytes,
        totalBytes,
        message = message,
        errors = errors.toList(),
        failed = failed,
    )

    private fun outcome(): String {
        val verb =
            when (packet.operation) {
                FILE_TASK_COPY -> "Copied"
                FILE_TASK_MOVE -> "Moved"
                FILE_TASK_ZIP -> "Zipped"
                FILE_TASK_UNZIP -> "Unzipped"
                else -> "Deleted"
            }
        return buildList {
            add("$verb $done")
            if (skipped > 0) add("skipped $skipped")
            if (failed > 0) add("failed $failed")
            if (links > 0) add("left out $links link${if (links == 1) "" else "s"}")
        }.joinToString(", ") + "."
    }

    /** The activity line: names only. */
    private fun summary(): String {
        val what =
            packet.paths.take(SUMMARY_PATHS).joinToString(", ") +
                if (packet.paths.size > SUMMARY_PATHS) " (+${packet.paths.size - SUMMARY_PATHS} more)" else ""
        val where = (if (destinationRoot.id == root.id) "" else "${destinationRoot.id}:") + packet.destination.ifEmpty { "/" }
        return when (packet.operation) {
            FILE_TASK_COPY -> "copied $what to $where"
            FILE_TASK_MOVE -> "moved $what to $where"
            FILE_TASK_ZIP -> "zipped $what into $where"
            FILE_TASK_UNZIP -> "unzipped $what into $where"
            else -> "deleted $what"
        }
    }

    private fun describe(e: IOException): String =
        when {
            e is NoSuchFileException -> "it no longer exists."
            e is AccessDeniedException -> "access denied; it may be in use by another program."
            e is DirectoryNotEmptyException -> "the folder is not empty."
            e is FileAlreadyExistsException -> "it already exists."
            // Windows says why in its own words, "being used by another process" among them.
            e is FileSystemException -> e.reason?.let { "in use or not accessible ($it)" } ?: "in use or not accessible."
            else -> e.message ?: "could not be read or written."
        }

    private companion object {
        val OPERATIONS = setOf(FILE_TASK_COPY, FILE_TASK_MOVE, FILE_TASK_ZIP, FILE_TASK_UNZIP, FILE_TASK_DELETE)
        val CHOICES = setOf(FILE_CONFLICT_REPLACE, FILE_CONFLICT_KEEP_BOTH, FILE_CONFLICT_SKIP)
        const val BUFFER_BYTES = 65_536
        const val SPACE_CHECK_BYTES = 8L * 1024 * 1024
        const val PROGRESS_INTERVAL_MS = 400L
        const val MAX_ERRORS = 5
        const val MAX_ERROR_LENGTH = 200
        const val SUMMARY_PATHS = 3
        const val CONFLICT_BYTES = 8_000

        /** Failures that end the whole operation rather than one item. */
        val FATAL = setOf("insufficient_space", "zip_broken")
    }
}
