package dev.ilgax.venus.backend

import dev.ilgax.venus.files.FileMoves
import dev.ilgax.venus.protocol.FileActionPacket
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Creates, moves and deletes files inside writable roots. */
internal class FileActions(
    private val logger: BackendLogger,
    private val paths: FilePaths,
    private val replies: FileReplies,
) {
    fun handle(
        player: BackendPlayer,
        packet: FileActionPacket,
    ) {
        try {
            val root = paths.configuredRoot(packet.rootId)
            requireWritable(root)
            when (packet.action) {
                "create_file" -> create(root, packet.path, directory = false)
                "create_directory" -> create(root, packet.path, directory = true)
                "move" ->
                    move(
                        root,
                        packet.path,
                        packet.destination ?: fail("invalid_request", "Destination is required."),
                        packet.overwrite,
                    )
                "delete" -> delete(root, packet.path)
                else -> fail("invalid_request", "Unsupported file action.")
            }
            replies.sendSuccess(player, packet.requestId, done(packet))
        } catch (e: FileFailure) {
            replies.sendFailure(player, packet.requestId, e)
        } catch (e: Exception) {
            logger.warning("File action failed for ${player.name}", e)
            replies.sendFailure(player, packet.requestId, FileFailure("io_error", "File action failed."))
        }
    }

    /** What was done to which file, for the panel's toast. */
    private fun done(packet: FileActionPacket): String {
        val name = cleanRelative(packet.path).substringAfterLast('/')
        return when (packet.action) {
            "create_file" -> "Created $name."
            "create_directory" -> "Created the folder $name."
            "move" -> "Moved $name to ${cleanRelative(packet.destination.orEmpty())}."
            else -> "Deleted $name."
        }
    }

    private fun create(
        root: BackendFileRoot,
        path: String,
        directory: Boolean,
    ) {
        val target = paths.resolve(root, path, leafMayNotExist = true)
        if (cleanRelative(path).isEmpty()) fail("invalid_path", "The root cannot be replaced.")
        paths.ensureExistingDirectory(root, target.parent)
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) fail("already_exists", "Destination already exists.")
        if (directory) Files.createDirectory(target) else Files.createFile(target)
    }

    private fun move(
        root: BackendFileRoot,
        sourcePath: String,
        destinationPath: String,
        overwrite: Boolean,
    ) {
        val source = paths.resolve(root, sourcePath, allowSymlinkLeaf = true)
        val destination = paths.resolve(root, destinationPath, leafMayNotExist = true)
        if (cleanRelative(sourcePath).isEmpty() ||
            cleanRelative(destinationPath).isEmpty()
        ) {
            fail("invalid_path", "The root cannot be moved.")
        }
        paths.ensureExistingDirectory(root, destination.parent)
        if (destination != source && destination.startsWith(source)) fail("invalid_path", "A folder cannot be moved into itself.")
        try {
            FileMoves.move(source, destination, overwrite)
        } catch (_: FileAlreadyExistsException) {
            fail("already_exists", "Destination already exists.")
        } catch (_: DirectoryNotEmptyException) {
            fail("already_exists", "Destination is a folder that is not empty.")
        }
    }

    private fun delete(
        root: BackendFileRoot,
        path: String,
    ) {
        if (cleanRelative(path).isEmpty()) fail("invalid_path", "The configured root cannot be deleted.")
        val target = paths.resolve(root, path, allowSymlinkLeaf = true)
        if (Files.isSymbolicLink(target) || !Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            Files.delete(target)
            return
        }
        Files.walkFileTree(
            target,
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
                    exc: java.io.IOException?,
                ): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }
}
