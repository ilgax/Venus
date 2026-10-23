package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FILE_CHUNK_BYTES
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

/** Finds configured file roots and resolves client paths inside them, refusing anything that escapes a root. */
internal class FilePaths(
    private val platform: BackendPlatform,
) {
    fun configuredRoot(id: String): BackendFileRoot =
        platform.config
            .fileRoots()
            .firstOrNull { it.id == id } ?: fail("root_not_found", "File root was not found.")

    fun resolveRoot(root: BackendFileRoot): Path {
        val configured = Path.of(root.path)
        val resolved =
            platform.serverDirectory
                .resolve(configured)
                .toAbsolutePath()
                .normalize()
        if (!Files.isDirectory(resolved, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(resolved)) {
            fail("root_not_found", "File root is unavailable.")
        }
        return resolved
    }

    fun resolve(
        root: BackendFileRoot,
        path: String,
        leafMayNotExist: Boolean = false,
        allowSymlinkLeaf: Boolean = false,
    ): Path {
        val base = resolveRoot(root)
        val relative = Path.of(path.ifBlank { "." })
        if (relative.isAbsolute) fail("invalid_path", "Absolute server paths are not allowed.")
        val normalized = relative.normalize()
        if (normalized.startsWith("..")) fail("invalid_path", "Path escapes the configured root.")
        val target = base.resolve(normalized).normalize()
        if (!target.startsWith(base)) fail("invalid_path", "Path escapes the configured root.")
        var current = base
        val names = base.relativize(target).toList()
        names.forEachIndexed { index, name ->
            current = current.resolve(name)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(current)) {
                if (!(allowSymlinkLeaf && index == names.lastIndex)) fail("invalid_path", "Symbolic links cannot be followed.")
            }
        }
        if (!leafMayNotExist && !Files.exists(target, LinkOption.NOFOLLOW_LINKS)) fail("not_found", "Path was not found.")
        return target
    }

    fun ensureExistingDirectory(
        root: BackendFileRoot,
        directory: Path,
    ) {
        resolve(root, relative(root, directory))
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) fail("not_directory", "Parent is not a directory.")
    }

    fun relative(
        root: BackendFileRoot,
        path: Path,
    ): String = resolveRoot(root).relativize(path.toAbsolutePath().normalize()).joinToString("/")
}

internal fun requireWritable(root: BackendFileRoot) {
    if (root.mode != BackendFileRootMode.READ_WRITE) fail("read_only", "File root is read-only.")
}

/** [path] normalized to a forward-slash relative path; empty for the root itself. */
internal fun cleanRelative(path: String): String =
    Path
        .of(path.ifBlank { "." })
        .normalize()
        .joinToString("/")
        .takeUnless { it == "." }
        .orEmpty()

internal fun currentSha256(path: Path): String {
    if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) fail("conflict", "The original file no longer exists.")
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(path).use { input ->
        val buffer = ByteArray(FILE_CHUNK_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toHex()
}
