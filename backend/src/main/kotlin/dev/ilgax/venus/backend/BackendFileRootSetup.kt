package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.MAX_FILE_ROOTS
import dev.ilgax.venus.protocol.MAX_FILE_ROOT_LABEL_LENGTH
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path

class FileRootSetupException(
    val code: String,
    message: String,
) : RuntimeException(message)

/**
 * Applies a client's root change to the configured roots. Clients can only point roots at
 * existing folders inside the server folder; anything outside it stays a config.yml-only setting.
 */
object BackendFileRootSetup {
    private val FORBIDDEN_CHARS = Regex("\\p{Cntrl}")

    fun apply(
        current: List<BackendFileRoot>,
        request: FileRootSavePacket,
        serverDirectory: Path,
    ): List<BackendFileRoot> =
        when (request.action) {
            "remove" -> {
                val id = request.id ?: fail("invalid_request", "Pick a root to remove.")
                if (current.none { it.id == id }) fail("root_not_found", "File root was not found.")
                current.filterNot { it.id == id }
            }
            "save" -> {
                val existing =
                    request.id?.let { id ->
                        current.firstOrNull { it.id == id }
                            ?: fail("root_not_found", "File root was not found.")
                    }
                if (existing == null &&
                    current.size >= MAX_FILE_ROOTS
                ) {
                    fail("invalid_root", "A server can have at most $MAX_FILE_ROOTS roots.")
                }
                val label = request.label.trim()
                if (label.isEmpty() || label.length > MAX_FILE_ROOT_LABEL_LENGTH || FORBIDDEN_CHARS.containsMatchIn(label)) {
                    fail("invalid_root", "Give the root a name of up to $MAX_FILE_ROOT_LABEL_LENGTH characters.")
                }
                val root =
                    BackendFileRoot(
                        id = existing?.id ?: uniqueId(label, current),
                        label = label,
                        // An unchanged path is kept as is, so a root set by hand (even outside the server folder,
                        // or whose folder is missing) can still be renamed or have its mode changed.
                        path =
                            if (existing != null && request.path.trim() == existing.path) {
                                existing.path
                            } else {
                                serverRelativePath(request.path, serverDirectory)
                            },
                        mode = if (request.writable) BackendFileRootMode.READ_WRITE else BackendFileRootMode.READ_ONLY,
                    )
                if (existing == null) current + root else current.map { if (it.id == root.id) root else it }
            }
            else -> fail("invalid_request", "Unsupported root action.")
        }

    /** [raw] as a path relative to [serverDirectory] ("." for the folder itself), after checking it is an existing folder inside it. */
    internal fun serverRelativePath(
        raw: String,
        serverDirectory: Path,
    ): String {
        // Backslashes are separators too, so Windows-style paths work on any server.
        val typed = raw.trim().replace('\\', '/').ifEmpty { "." }
        if (FORBIDDEN_CHARS.containsMatchIn(typed)) fail("invalid_path", "Folder paths cannot contain control characters.")
        val base = serverDirectory.toAbsolutePath().normalize()
        val resolved =
            try {
                base.resolve(typed).toAbsolutePath().normalize()
            } catch (e: InvalidPathException) {
                fail("invalid_path", "That is not a valid folder path.")
            }
        if (!resolved.startsWith(base)) fail("outside_server", OUTSIDE_MESSAGE)
        if (!Files.isDirectory(resolved, LinkOption.NOFOLLOW_LINKS)) fail("not_directory", "No folder exists at that path on the server.")
        // Symlinked folders along the way could lead outside the server folder.
        if (!resolved.toRealPath().startsWith(base.toRealPath())) fail("outside_server", OUTSIDE_MESSAGE)
        val relative = base.relativize(resolved).joinToString("/")
        return relative.ifEmpty { "." }
    }

    private fun uniqueId(
        label: String,
        current: List<BackendFileRoot>,
    ): String {
        val base =
            label
                .lowercase()
                .replace(Regex("[^a-z0-9_-]+"), "-")
                .trim('-')
                .take(48)
                .ifEmpty { "root" }
        val taken = current.map { it.id }.toSet()
        if (base !in taken) return base
        return generateSequence(2) { it + 1 }.map { "$base-$it" }.first { it !in taken }
    }

    private fun fail(
        code: String,
        message: String,
    ): Nothing = throw FileRootSetupException(code, message)

    private const val OUTSIDE_MESSAGE = "Pick a folder inside the server folder. Folders outside it can only be added in config.yml."
}
