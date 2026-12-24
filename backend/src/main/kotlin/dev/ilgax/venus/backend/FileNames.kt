package dev.ilgax.venus.backend

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/** Names Windows refuses whatever follows the first dot. */
private val RESERVED_NAMES =
    setOf("con", "prn", "aux", "nul") + (1..9).flatMap { listOf("com$it", "lpt$it") }

private const val FORBIDDEN_NAME_CHARS = "<>:\"/\\|?*"
private const val MAX_NAME_LENGTH = 255

/** Upload temp files and the staging of file operations; the Files page never shows them. */
internal val VENUS_TEMP_FILE = Regex("""\.venus-.+\.part""")

/** Whether [name] is safe as one file or folder name on every system a server may run on. */
internal fun isSafeFileName(name: String): Boolean =
    name.isNotEmpty() &&
        name.length <= MAX_NAME_LENGTH &&
        name != "." &&
        name != ".." &&
        name.none { it.code < 32 || it in FORBIDDEN_NAME_CHARS } &&
        !name.endsWith('.') &&
        !name.endsWith(' ') &&
        name.substringBefore('.').trim().lowercase() !in RESERVED_NAMES &&
        !VENUS_TEMP_FILE.matches(name)

/** [target], or when it is taken the first free "name (2).ext", "name (3).ext" and so on beside it. */
internal fun freeName(
    target: Path,
    folder: Boolean,
): Path {
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return target
    val name = target.fileName.toString()
    val dot = if (folder) -1 else name.lastIndexOf('.')
    val stem = if (dot > 0) name.substring(0, dot) else name
    val extension = if (dot > 0) name.substring(dot) else ""
    return generateSequence(2) { it + 1 }
        .map { target.resolveSibling("$stem ($it)$extension") }
        .first { !Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
}
