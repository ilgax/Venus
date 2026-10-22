package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FileEntryPacket
import dev.ilgax.venus.protocol.FileListGetPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.MAX_EDITABLE_FILE_BYTES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import kotlinx.serialization.builtins.serializer
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Lists a folder one packet-sized page at a time. [isUploadTemp] tells which temp files an upload still owns. */
internal class FileListing(
    private val logger: BackendLogger,
    private val paths: FilePaths,
    private val replies: FileReplies,
    private val isUploadTemp: (Path) -> Boolean,
) {
    fun list(
        player: BackendPlayer,
        packet: FileListGetPacket,
    ) {
        try {
            val root = paths.configuredRoot(packet.rootId)
            val directory = paths.resolve(root, packet.path)
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) fail("not_directory", "Path is not a directory.")
            val entries =
                Files.newDirectoryStream(directory).use { stream ->
                    stream
                        .filterNot { isLeftoverPart(root, it) }
                        .map { entry -> listEntry(root, entry) }
                        .sortedWith(ENTRY_ORDER)
                }
            // Clients that send a cursor page by the last name they saw, so files added or removed between pages
            // don't shift entries. Offsets are still answered for older clients.
            val after = packet.after?.let(::parseCursor)
            val start =
                if (after != null) {
                    entries.indexOfFirst { ENTRY_ORDER.compare(it, after) > 0 }.let { if (it < 0) entries.size else it }
                } else {
                    packet.offset.coerceAtMost(entries.size)
                }
            val path = cleanRelative(packet.path)
            // Sized from each entry's own encoding instead of re-encoding the whole page per entry.
            val baseBytes =
                replies.encodedSize(
                    FileListPacket("file_list", packet.requestId, root.id, path, emptyList(), Int.MAX_VALUE),
                    FileListPacket.serializer(),
                )
            val page = mutableListOf<FileEntryPacket>()
            var bytes = baseBytes
            var cursor = start
            while (cursor < entries.size && page.size < packet.limit) {
                // Only files on this page are sniffed for text, so big folders don't read every file.
                val entry =
                    entries[cursor].let {
                        if (it.editable &&
                            !looksLikeText(directory.resolve(it.name))
                        ) {
                            it.copy(editable = false)
                        } else {
                            it
                        }
                    }
                val entryBytes = replies.encodedSize(entry, FileEntryPacket.serializer()) + 1
                val cursorBytes = replies.encodedSize(cursorOf(entry), String.serializer()) + CURSOR_FIELD_BYTES
                if (page.isNotEmpty() && bytes + entryBytes + cursorBytes > MAX_PACKET_SIZE) break
                page += entry
                bytes += entryBytes
                cursor += 1
            }
            val more = cursor < entries.size
            replies.sendData(
                player,
                FileListPacket(
                    "file_list",
                    packet.requestId,
                    root.id,
                    path,
                    page,
                    if (more) cursor else null,
                    if (more) page.lastOrNull()?.let(::cursorOf) else null,
                ),
                FileListPacket.serializer(),
            )
        } catch (e: FileFailure) {
            replies.sendFailure(player, packet.requestId, e)
        } catch (e: Exception) {
            logger.warning("File list failed for ${player.name}", e)
            replies.sendFailure(player, packet.requestId, FileFailure("io_error", "Could not list directory."))
        }
    }

    /** [toEntry], or a bare "other" entry when its details can't be read, so one bad entry doesn't fail the listing. */
    private fun listEntry(
        root: BackendFileRoot,
        entry: Path,
    ): FileEntryPacket =
        try {
            toEntry(root, entry)
        } catch (e: Exception) {
            FileEntryPacket(entry.fileName.toString(), paths.relative(root, entry), "other", 0, 0, editable = false)
        }

    /**
     * Whether [entry] is a Venus temp file (an upload in progress, or one a crash left behind). These are hidden,
     * and ones idle for an hour that no transfer owns are deleted from writable roots as their folder is listed.
     */
    private fun isLeftoverPart(
        root: BackendFileRoot,
        entry: Path,
    ): Boolean {
        if (!PART_FILE.matches(entry.fileName.toString())) return false
        val abandoned =
            root.mode == BackendFileRootMode.READ_WRITE &&
                !isUploadTemp(entry) &&
                runCatching {
                    System.currentTimeMillis() - Files.getLastModifiedTime(entry, LinkOption.NOFOLLOW_LINKS).toMillis() > PART_MAX_AGE_MS
                }.getOrDefault(false)
        if (abandoned && Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) runCatching { Files.deleteIfExists(entry) }
        return true
    }

    /** True unless the first bytes of [path] contain a NUL or invalid UTF-8, so binary files aren't offered to the editor. */
    private fun looksLikeText(path: Path): Boolean =
        runCatching {
            val head = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(TEXT_SNIFF_BYTES) }
            if (head.any { it == 0.toByte() }) return@runCatching false
            val decoder =
                Charsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
            // endOfInput = false, so a character cut off at the end of the sample isn't counted as invalid.
            !decoder.decode(ByteBuffer.wrap(head), CharBuffer.allocate(head.size), false).isError
        }.getOrDefault(false)

    private fun cursorOf(entry: FileEntryPacket): String = (if (entry.kind == "directory") "d:" else "f:") + entry.name

    private fun parseCursor(cursor: String): FileEntryPacket? {
        val kind =
            when (cursor.take(2)) {
                "d:" -> "directory"
                "f:" -> "file"
                else -> return null
            }
        return FileEntryPacket(cursor.drop(2), "", kind, 0, 0, editable = false)
    }

    private fun toEntry(
        root: BackendFileRoot,
        entry: Path,
    ): FileEntryPacket {
        val attrs = Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        val kind =
            when {
                attrs.isSymbolicLink -> "symlink"
                attrs.isDirectory -> "directory"
                attrs.isRegularFile -> "file"
                else -> "other"
            }
        return FileEntryPacket(
            name = entry.fileName.toString(),
            path = paths.relative(root, entry),
            kind = kind,
            sizeBytes = if (attrs.isRegularFile) attrs.size() else 0,
            modifiedAt = attrs.lastModifiedTime().toMillis(),
            editable = attrs.isRegularFile && attrs.size() <= MAX_EDITABLE_FILE_BYTES,
        )
    }
}

/** Upload temp files, cross-disk move staging and client download temp files. */
private val PART_FILE = Regex("""\.venus-.+\.part""")
private const val PART_MAX_AGE_MS = 60 * 60 * 1000L
private const val TEXT_SNIFF_BYTES = 8192

private val ENTRY_ORDER = compareBy<FileEntryPacket>({ it.kind != "directory" }, { it.name.lowercase() }, { it.name })

/** Room for `,"next_after":` around the cursor string. */
private const val CURSOR_FIELD_BYTES = 16
