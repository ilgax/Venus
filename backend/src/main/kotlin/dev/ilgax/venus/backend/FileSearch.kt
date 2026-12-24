package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FILE_SEARCH_CONTENTS
import dev.ilgax.venus.protocol.FILE_SEARCH_NAMES
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_CANCELLED
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_FILES
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_RESULTS
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_TIME
import dev.ilgax.venus.protocol.FileSearchHit
import dev.ilgax.venus.protocol.FileSearchPacket
import dev.ilgax.venus.protocol.FileSearchResultPacket
import dev.ilgax.venus.protocol.MAX_EDITABLE_FILE_BYTES
import dev.ilgax.venus.protocol.MAX_FILE_PATH_LENGTH
import dev.ilgax.venus.protocol.MAX_FILE_SEARCH_HITS
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

internal data class SearchLimits(
    val hits: Int = MAX_FILE_SEARCH_HITS,
    val hitsPerFile: Int = 20,
    val files: Int = 20_000,
    val millis: Long = 20_000,
)

/**
 * One search below a folder, by name or by text, ignoring case. It never follows links, never shows the
 * temp files the Files page hides, and stays out of the folder holding Venus's keys.
 */
internal class FileSearch(
    private val platform: BackendPlatform,
    private val paths: FilePaths,
    private val replies: FileReplies,
    private val player: BackendPlayer,
    private val packet: FileSearchPacket,
    private val cancelled: () -> Boolean,
    private val limits: SearchLimits = SearchLimits(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val batch = mutableListOf<FileSearchHit>()
    private var batchChars = 0
    private var found = 0
    private var scanned = 0
    private var binary = 0
    private var large = 0
    private var unreadable = 0
    private var stopped = ""
    private var started = 0L
    private var lastSent = 0L

    fun run() {
        if (packet.mode != FILE_SEARCH_NAMES && packet.mode != FILE_SEARCH_CONTENTS) fail("invalid_request", "Unsupported search.")
        val root = paths.configuredRoot(packet.rootId)
        val start = paths.resolve(root, packet.path)
        if (!Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) fail("not_directory", "Path is not a directory.")
        val base = paths.resolveRoot(root)
        val keys =
            platform.dataDirectory
                .resolve("keys")
                .toAbsolutePath()
                .normalize()
        started = clock()
        lastSent = started
        if (!start.startsWith(keys)) {
            Files.walkFileTree(
                start,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(
                        dir: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        if (dir == start) return next()
                        // A Windows junction reads as "other" and may lead out of the root.
                        if (attrs.isOther || dir == keys || VENUS_TEMP_FILE.matches(dir.fileName.toString())) {
                            return FileVisitResult.SKIP_SUBTREE
                        }
                        if (packet.mode == FILE_SEARCH_NAMES) matchName(base, dir, "directory")
                        return next()
                    }

                    override fun visitFile(
                        file: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        if (!attrs.isRegularFile || VENUS_TEMP_FILE.matches(file.fileName.toString())) return next()
                        if (scanned >= limits.files) {
                            stopped = FILE_SEARCH_STOPPED_FILES
                            return FileVisitResult.TERMINATE
                        }
                        scanned++
                        if (packet.mode == FILE_SEARCH_NAMES) matchName(base, file, "file") else matchText(base, file, attrs.size())
                        return next()
                    }

                    override fun visitFileFailed(
                        file: Path,
                        exc: IOException,
                    ): FileVisitResult {
                        unreadable++
                        return next()
                    }

                    override fun postVisitDirectory(
                        dir: Path,
                        exc: IOException?,
                    ): FileVisitResult {
                        if (exc != null) unreadable++
                        return next()
                    }
                },
            )
        }
        send(done = true)
    }

    /** Stops the walk at a limit or a cancel, and sends what waits when it has waited a while. */
    private fun next(): FileVisitResult {
        if (stopped.isEmpty()) {
            stopped =
                when {
                    cancelled() -> FILE_SEARCH_STOPPED_CANCELLED
                    clock() - started > limits.millis -> FILE_SEARCH_STOPPED_TIME
                    else -> ""
                }
        }
        if (stopped.isNotEmpty()) return FileVisitResult.TERMINATE
        if (batch.isNotEmpty() && clock() - lastSent >= SEND_INTERVAL_MS) send(done = false)
        return FileVisitResult.CONTINUE
    }

    private fun matchName(
        base: Path,
        path: Path,
        kind: String,
    ) {
        if (path.fileName.toString().contains(packet.query, ignoreCase = true)) add(base, path, kind, 0, "")
    }

    private fun matchText(
        base: Path,
        file: Path,
        size: Long,
    ) {
        if (size > MAX_EDITABLE_FILE_BYTES) {
            large++
            return
        }
        val text =
            try {
                val bytes =
                    Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(MAX_EDITABLE_FILE_BYTES.toInt()) }
                if (bytes.any { it == 0.toByte() }) {
                    binary++
                    return
                }
                // A fresh decoder reports bad input instead of replacing it.
                Charsets.UTF_8
                    .newDecoder()
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                binary++
                return
            } catch (_: IOException) {
                unreadable++
                return
            }
        var inFile = 0
        text.lineSequence().forEachIndexed { index, line ->
            if (inFile >= limits.hitsPerFile || stopped.isNotEmpty()) return
            val at = line.indexOf(packet.query, ignoreCase = true)
            if (at >= 0) {
                inFile++
                add(base, file, "file", index + 1, snippet(line, at))
            }
        }
    }

    private fun snippet(
        line: String,
        at: Int,
    ): String {
        val from = (at - SNIPPET_LEAD).coerceAtLeast(0)
        val cut = line.substring(from, minOf(line.length, from + SNIPPET_LENGTH))
        return cut.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
    }

    private fun add(
        base: Path,
        path: Path,
        kind: String,
        line: Int,
        snippet: String,
    ) {
        if (stopped.isNotEmpty()) return
        val relative = base.relativize(path).joinToString("/")
        if (relative.length > MAX_FILE_PATH_LENGTH) return
        batch += FileSearchHit(relative, kind, line, snippet)
        batchChars += relative.length + snippet.length
        found++
        if (batchChars >= BATCH_CHARS) send(done = false)
        if (found >= limits.hits) stopped = FILE_SEARCH_STOPPED_RESULTS
    }

    private fun send(done: Boolean) {
        replies.sendData(
            player,
            FileSearchResultPacket(
                "file_search_result",
                packet.requestId,
                batch.toList(),
                done,
                stopped,
                scanned,
                binary,
                large,
                unreadable,
            ),
            FileSearchResultPacket.serializer(),
        )
        batch.clear()
        batchChars = 0
        lastSent = clock()
    }

    private companion object {
        const val SEND_INTERVAL_MS = 300L
        const val BATCH_CHARS = 2_000
        const val SNIPPET_LEAD = 30
        const val SNIPPET_LENGTH = 120
    }
}
