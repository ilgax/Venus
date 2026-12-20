package dev.ilgax.venus.client.ui.page.files

import dev.ilgax.venus.protocol.FileEntryPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.state.FileTransferView
import java.nio.file.Files
import java.nio.file.Path

/** One step of the breadcrumb: what it says and the folder (relative to the root) it opens. */
data class Crumb(
    val label: String,
    val path: String,
)

/**
 * The Files page's decisions that need no screen: which list answers the request in flight, where
 * a typed destination points, how paths and sizes are written and how local paths resolve. Both
 * the classic and the Compose Files page use it, so they stay in step.
 */
object FilesModel {
    /** The question before unsaved edits to [path] are dropped; its button reads "Discard changes". */
    fun discardTitle(path: String): String = "Discard changes to ${path.substringAfterLast('/')}?"

    /** Most crumbs the breadcrumb shows before it folds the middle of a deep path into "...". */
    const val MAX_CRUMBS = 4

    /** Whether [packet] answers the folder list request [requestId] for [path] in [rootId]. */
    fun isCurrentFileList(
        packet: FileListPacket,
        rootId: String?,
        path: String,
        requestId: String?,
    ): Boolean = packet.rootId == rootId && packet.path == path && packet.requestId == requestId

    /** Whether the page should ask for the file roots now: once per live session. */
    fun shouldRequestFileRoots(
        sessionActive: Boolean,
        requestedRoots: Boolean,
    ): Boolean = sessionActive && !requestedRoots

    /** A folder path the way requests send it: forward slashes, no leading or trailing slash. */
    fun normalizePath(raw: String): String = raw.replace('\\', '/').trim('/')

    /** The folder holding [path], or an empty string for the top. */
    fun parentPath(path: String): String = path.substringBeforeLast('/', "")

    /** What the destination box holds after choosing [entryPath]: its folder with a trailing slash, or empty at the top. */
    fun destinationFolderOf(entryPath: String): String = parentPath(entryPath).let { if (it.isEmpty()) "" else "$it/" }

    /**
     * The server path the destination box points at for an item called [name]: the box itself, or [name]
     * inside it when it names a folder (ends with `/`, is empty for the current folder, or is a listed folder).
     */
    fun destinationFor(
        typedDestination: String,
        currentPath: String,
        entries: List<FileEntryPacket>,
        name: String,
    ): String {
        val typed = typedDestination.trim().replace('\\', '/')
        val folder =
            when {
                typed.isEmpty() -> currentPath
                typed.endsWith('/') -> typed.trimEnd('/')
                entries.any { it.path == typed && it.kind == "directory" } -> typed
                else -> return typed
            }
        return if (folder.isEmpty()) name else "$folder/$name"
    }

    /** The root's label and one crumb per folder of [path], each opening the folder up to it. */
    fun breadcrumbs(
        rootLabel: String,
        path: String,
    ): List<Crumb> {
        val crumbs = mutableListOf(Crumb(rootLabel, ""))
        var folder = ""
        for (part in path.split('/').filter { it.isNotEmpty() }) {
            folder = if (folder.isEmpty()) part else "$folder/$part"
            crumbs += Crumb(part, folder)
        }
        return crumbs
    }

    /**
     * [crumbs] cut to at most [max]: the root, a "..." that opens the deepest folder left out, and
     * the last folders. Short paths come back as they are.
     */
    fun collapseCrumbs(
        crumbs: List<Crumb>,
        max: Int = MAX_CRUMBS,
    ): List<Crumb> {
        if (crumbs.size <= max || max < 3) return crumbs
        val tail = crumbs.takeLast(max - 2)
        val hidden = crumbs[crumbs.size - tail.size - 1]
        return listOf(crumbs.first(), Crumb("...", hidden.path)) + tail
    }

    /** The icon name and kind of a listed entry: folders, links and plain files look different. */
    fun iconFor(kind: String): String =
        when (kind) {
            "directory" -> "folder"
            "symlink" -> "link"
            else -> "file"
        }

    /** The size a row shows: files only, folders and links have none. */
    fun sizeLabel(entry: FileEntryPacket): String = if (entry.kind == "file") formatBytes(entry.sizeBytes) else ""

    /** The one line that tells how a transfer is going. */
    fun transferSummary(transfer: FileTransferView): String =
        "${transfer.direction}: ${formatBytes(transfer.transferredBytes)} / ${formatBytes(transfer.totalBytes)} " +
            "${formatBytes(transfer.bytesPerSecond)}/s ${transfer.status}"

    /** Fraction done of [transfer] (0..1), or null when its size is not known. */
    fun transferProgress(transfer: FileTransferView): Float? =
        if (transfer.totalBytes > 0) (transfer.transferredBytes.toFloat() / transfer.totalBytes).coerceIn(0f, 1f) else null

    fun formatBytes(bytes: Long): String =
        when {
            bytes >= 1_073_741_824 -> String.format("%.1f GiB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576 -> String.format("%.1f MiB", bytes / 1_048_576.0)
            bytes >= 1024 -> String.format("%.1f KiB", bytes / 1024.0)
            else -> "$bytes B"
        }

    /** Why a file can't open in the editor: too big, or not text. */
    fun cannotOpenReason(
        name: String,
        sizeBytes: Long,
    ): String =
        if (sizeBytes > MAX_EDIT_BYTES) {
            "$name is ${formatBytes(sizeBytes)}, and the editor opens files up to 1 MiB. Download it to open it on this computer."
        } else {
            "$name isn't a text file, so the editor can't show it. Download it to open it on this computer."
        }

    /** The toast for files dropped from the desktop: how many go where. */
    fun dropSummary(
        count: Int,
        folder: String,
    ): String = (if (count == 1) "1 file" else "$count files") + " to " + folder.ifEmpty { "the top folder" }

    private const val MAX_EDIT_BYTES = 1L shl 20

    /** The file name of the local path [local], or null when it names nothing (blank, or not a path). */
    fun localFileName(local: String): String? = runCatching { Path.of(local).fileName?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** The absolute, normalised path [raw] means: as it is when absolute, else inside [gameDirectory]. Null when [raw] is blank or invalid. */
    fun resolveLocal(
        raw: String,
        gameDirectory: Path,
    ): Path? =
        runCatching {
            if (raw.isBlank()) return@runCatching null
            val path = Path.of(raw)
            (if (path.isAbsolute) path else gameDirectory.resolve(path)).toAbsolutePath().normalize()
        }.getOrNull()

    /** The line under the local box that shows where [raw] really is, or empty when it names nothing. */
    fun localPreview(
        raw: String,
        gameDirectory: Path,
    ): String = resolveLocal(raw, gameDirectory)?.toString().orEmpty()

    /** Whether the local path [raw] already exists. */
    fun localTargetExists(
        raw: String,
        gameDirectory: Path,
    ): Boolean = resolveLocal(raw, gameDirectory)?.let { runCatching { Files.exists(it) }.getOrDefault(false) } ?: false

    /** The label of the root-setup row's mode badge. */
    fun rootModeLabel(
        available: Boolean,
        writable: Boolean,
    ): String =
        when {
            !available -> "Folder missing"
            writable -> "Writable"
            else -> "Read-only"
        }
}
