package dev.ilgax.venus.files

import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystemException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

/**
 * Moves that work across disks and never replace a file unless asked to.
 *
 * A plain atomic rename fails between disks (such as Docker volumes), and on Linux it silently replaces an
 * existing target, so checking for the target first leaves a gap. These helpers close both.
 */
object FileMoves {
    /**
     * Puts [temp], a finished file in the same folder as [target], at [target]. Without [replace] it throws
     * [FileAlreadyExistsException] rather than replace a file, even one that appears at the last moment.
     */
    fun commit(
        temp: Path,
        target: Path,
        replace: Boolean,
    ) {
        if (replace) {
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
            }
            return
        }
        if (linkInto(temp, target)) {
            Files.delete(temp)
            return
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw FileAlreadyExistsException(target.toString())
        Files.move(temp, target)
    }

    /**
     * Moves [source] (a file, folder or symlink) to [target]. On one disk this is a rename; across disks the
     * source is copied next to the target, renamed into place, and only then deleted.
     */
    fun move(
        source: Path,
        target: Path,
        replace: Boolean,
    ) {
        if (!replace && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw FileAlreadyExistsException(target.toString())
        val isFile = Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
        try {
            if (!replace && isFile) {
                // A hard link fails if the target exists, which a rename would not.
                if (linkInto(source, target)) {
                    Files.delete(source)
                    return
                }
            }
            if (replace) {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } else {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
            }
        } catch (_: AtomicMoveNotSupportedException) {
            moveAcrossDisks(source, target, replace)
        }
    }

    // Internal so tests can run the cross-disk path on one disk.
    internal fun moveAcrossDisks(
        source: Path,
        target: Path,
        replace: Boolean,
    ) {
        val parent = target.toAbsolutePath().parent ?: throw IOException("Destination has no parent.")
        val staging = parent.resolve(".venus-move-${UUID.randomUUID()}.part")
        try {
            copyTree(source, staging)
            if (Files.isDirectory(staging, LinkOption.NOFOLLOW_LINKS)) {
                if (!replace && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw FileAlreadyExistsException(target.toString())
                val options =
                    if (replace) {
                        arrayOf(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } else {
                        arrayOf(StandardCopyOption.ATOMIC_MOVE)
                    }
                Files.move(staging, target, *options)
            } else {
                commit(staging, target, replace)
            }
        } catch (e: Exception) {
            runCatching { deleteTree(staging) }
            throw e
        }
        deleteTree(source)
    }

    private fun linkInto(
        source: Path,
        target: Path,
    ): Boolean =
        try {
            Files.createLink(target, source)
            true
        } catch (e: FileAlreadyExistsException) {
            throw e
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: FileSystemException) {
            // Some file systems (FAT, some network and container mounts) refuse hard links.
            false
        }

    private fun copyTree(
        source: Path,
        target: Path,
    ) {
        Files.walkFileTree(
            source,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    dir: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    Files.copy(dir, target.resolve(source.relativize(dir).toString()), StandardCopyOption.COPY_ATTRIBUTES)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    val to = if (file == source) target else target.resolve(source.relativize(file).toString())
                    Files.copy(file, to, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.delete(path)
            return
        }
        Files.walkFileTree(
            path,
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
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }
}
