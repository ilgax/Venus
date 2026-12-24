package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.LOG_KIND_CRASH
import dev.ilgax.venus.protocol.LOG_KIND_DEBUG
import dev.ilgax.venus.protocol.LOG_KIND_LATEST
import dev.ilgax.venus.protocol.LOG_KIND_LOG
import dev.ilgax.venus.protocol.LogCancelPacket
import dev.ilgax.venus.protocol.LogFileEntry
import dev.ilgax.venus.protocol.LogFilesGetPacket
import dev.ilgax.venus.protocol.LogFilesPacket
import dev.ilgax.venus.protocol.LogLineLevels
import dev.ilgax.venus.protocol.LogPagePacket
import dev.ilgax.venus.protocol.LogReadPacket
import dev.ilgax.venus.protocol.LogSanitizer
import dev.ilgax.venus.protocol.MAX_LOG_FILES
import dev.ilgax.venus.protocol.MAX_LOG_FILE_ID_LENGTH
import dev.ilgax.venus.protocol.MAX_LOG_LINE_LENGTH
import dev.ilgax.venus.protocol.MAX_LOG_PAGE_LINES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * The Console page's Logs tab: lists the files in logs/ and crash-reports/ and reads pages of them, off the
 * server thread. A client only ever names a file by an id from the listing, which is matched against a fresh
 * listing; symbolic links are never followed. Files are read as a stream, unpacking .gz on the way, and reading
 * stops after [maxBytes] unpacked bytes or [maxMillis], so neither a huge file nor a zip bomb can hold it.
 */
class BackendServerLogsHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    ioExecutor: ExecutorService =
        Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "venus-logs").apply { isDaemon = true }
        },
    private val maxBytes: Long = MAX_BYTES,
    private val maxMillis: Long = MAX_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val work = FileWorkQueue(ioExecutor, platform.logger)

    /**
     * The read each player waits for, the page on screen and the whole report to copy each on their own; a newer
     * one or a cancel makes the older stop.
     */
    private val wanted = ConcurrentHashMap<Pair<UUID, Boolean>, String>()

    private fun slot(
        player: BackendPlayer,
        packet: LogReadPacket,
    ) = player.uuid to (packet.limit > MAX_LOG_PAGE_LINES)

    fun handleList(
        player: BackendPlayer,
        packet: LogFilesGetPacket,
    ) = work.execute(player.uuid) {
        val files = list().map { it.entry }
        sendParts(files, { json.encodeToString(LogFileEntry.serializer(), it) }) { part, done ->
            val answer = LogFilesPacket("server_logs", packet.requestId, part, done)
            platform.sendData(player, json.encodeToString(LogFilesPacket.serializer(), answer))
        }
    }

    fun handleRead(
        player: BackendPlayer,
        packet: LogReadPacket,
    ) {
        wanted[slot(player, packet)] = packet.requestId
        work.execute(player.uuid) { read(player, packet) }
    }

    fun handleCancel(
        player: BackendPlayer,
        packet: LogCancelPacket,
    ) {
        wanted.remove(player.uuid to false, packet.requestId)
        wanted.remove(player.uuid to true, packet.requestId)
    }

    fun cleanupPlayer(uuid: UUID) {
        wanted.keys.removeIf { it.first == uuid }
        work.discard(uuid)
    }

    fun shutdown() {
        wanted.clear()
        work.shutdown()
    }

    private fun read(
        player: BackendPlayer,
        packet: LogReadPacket,
    ) {
        fun stillWanted() = wanted[slot(player, packet)] == packet.requestId
        if (!stillWanted()) return
        val file = list().firstOrNull { it.entry.id == packet.file }
        if (file == null) {
            fail(player, packet, "not_found", "That log file is no longer there.")
            return
        }
        val page =
            try {
                scan(file, packet, ::stillWanted)
            } catch (e: Exception) {
                platform.logger.warning("Could not read ${file.entry.name}", e)
                fail(player, packet, "read_failed", "The server couldn't read ${file.entry.name}.")
                return
            } ?: return
        if (!wanted.remove(slot(player, packet), packet.requestId)) return
        sendParts(page.lines, { json.encodeToString(String.serializer(), it) }) { part, done ->
            val answer =
                LogPagePacket("server_log_page", packet.requestId, part, page.from, page.total, done, page.truncated, page.headline)
            platform.sendData(player, json.encodeToString(LogPagePacket.serializer(), answer))
        }
    }

    private class Page(
        val lines: List<String>,
        val from: Int,
        val total: Int,
        val truncated: Boolean,
        val headline: List<String>,
    )

    /** Reads the whole file, keeping only the wanted page of matching lines; null when the read was cancelled. */
    private fun scan(
        file: Found,
        packet: LogReadPacket,
        stillWanted: () -> Boolean,
    ): Page? {
        val deadline = clock() + maxMillis
        val query = packet.query.trim()
        val start = packet.from
        val end = packet.before
        val kept = ArrayDeque<String>()
        var keptChars = 0
        var full = false
        var first = start ?: 0
        var total = 0
        var severity = 0
        var read = 0
        var truncated = false
        val headline = ArrayList<String>()
        var wantsException = false

        fun accept(line: String) {
            val index = total++
            if (start != null) {
                if (index < start || full) return
                if (kept.size >= packet.limit || keptChars + line.length > MAX_PAGE_CHARS) {
                    full = true
                    return
                }
                kept.addLast(line)
                keptChars += line.length
            } else {
                if (end != null && index >= end) return
                kept.addLast(line)
                keptChars += line.length
                while (kept.size > packet.limit || (keptChars > MAX_PAGE_CHARS && kept.size > 1)) keptChars -= kept.removeFirst().length
                first = index + 1 - kept.size
            }
        }

        open(file).use { (reader, limited) ->
            val lines = LineReader(reader)
            while (true) {
                val raw = lines.next() ?: break
                if (read++ % CHECK_EVERY == 0) {
                    if (!stillWanted()) return null
                    if (clock() > deadline) {
                        truncated = true
                        break
                    }
                }
                val line = LogSanitizer.sanitizeLine(raw)
                if (file.entry.kind == LOG_KIND_CRASH && headline.size < 2) {
                    if (line.startsWith(DESCRIPTION)) {
                        headline += line.take(MAX_HEADLINE)
                        wantsException = true
                    } else if (wantsException && line.isNotBlank()) {
                        headline += line.take(MAX_HEADLINE)
                    }
                }
                val own = LogLineLevels.severity(line)
                if (own >= 0) severity = own
                if (severity >= packet.level && (query.isEmpty() || line.contains(query, ignoreCase = true))) accept(line)
            }
            truncated = truncated || limited.exhausted
        }
        return Page(kept.toList(), if (start != null) minOf(start, total) else first, total, truncated, headline)
    }

    private data class Source(
        val reader: Reader,
        val limited: LimitedInput,
    ) : AutoCloseable {
        override fun close() = reader.close()
    }

    private fun open(file: Found): Source {
        var input: InputStream = Files.newInputStream(file.path, LinkOption.NOFOLLOW_LINKS)
        try {
            if (file.entry.name.endsWith(".gz")) input = GZIPInputStream(input)
        } catch (e: Exception) {
            input.close()
            throw e
        }
        val limited = LimitedInput(input, maxBytes)
        // Bytes that aren't UTF-8 become replacement characters instead of failing the read.
        return Source(InputStreamReader(limited, Charsets.UTF_8), limited)
    }

    /** Ends the stream after [limit] bytes and remembers that it did. */
    private class LimitedInput(
        input: InputStream,
        private var limit: Long,
    ) : FilterInputStream(input) {
        var exhausted = false
            private set

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) <= 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (limit <= 0) {
                exhausted = `in`.read() >= 0
                return -1
            }
            val read = `in`.read(b, off, minOf(len.toLong(), limit).toInt())
            if (read > 0) limit -= read
            return read
        }
    }

    /** Lines of at most [MAX_LOG_LINE_LENGTH] characters; the rest of a longer one is skipped, never held. */
    private class LineReader(
        private val reader: Reader,
    ) {
        private val buffer = CharArray(8_192)
        private var size = 0
        private var at = 0
        private val line = StringBuilder()

        fun next(): String? {
            line.setLength(0)
            var any = false
            while (true) {
                if (at >= size) {
                    size = reader.read(buffer)
                    at = 0
                    if (size <= 0) {
                        size = 0
                        return if (any) line.toString() else null
                    }
                }
                val char = buffer[at++]
                any = true
                if (char == '\n') return line.toString()
                if (char != '\r' && line.length < MAX_LOG_LINE_LENGTH) line.append(char)
            }
        }
    }

    private class Found(
        val entry: LogFileEntry,
        val path: Path,
    )

    /** The files that may be read, newest first. */
    private fun list(): List<Found> {
        val server = platform.serverDirectory
        return (folder(server.resolve("logs"), crash = false) + folder(server.resolve("crash-reports"), crash = true))
            .sortedWith(compareByDescending<Found> { it.entry.modified }.thenByDescending { it.entry.name })
            .take(MAX_LOG_FILES)
    }

    private fun folder(
        directory: Path,
        crash: Boolean,
    ): List<Found> {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        return runCatching {
            Files.newDirectoryStream(directory).use { paths ->
                paths.mapNotNull { path ->
                    val name = path.fileName.toString()
                    val kind = kindOf(name, crash) ?: return@mapNotNull null
                    val id = (if (crash) "crash:" else "log:") + name
                    if (id.length > MAX_LOG_FILE_ID_LENGTH) return@mapNotNull null
                    val attributes =
                        runCatching { Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS) }.getOrNull()
                    if (attributes?.isRegularFile != true) return@mapNotNull null
                    Found(LogFileEntry(id, name, kind, attributes.size(), attributes.lastModifiedTime().toMillis()), path)
                }
            }
        }.getOrElse {
            platform.logger.warning("Could not list ${directory.fileName}", it)
            emptyList()
        }
    }

    private fun kindOf(
        name: String,
        crash: Boolean,
    ): String? =
        when {
            crash -> LOG_KIND_CRASH.takeIf { name.endsWith(".txt") }
            !name.endsWith(".log") && !name.endsWith(".log.gz") -> null
            name == "latest.log" -> LOG_KIND_LATEST
            name.startsWith("debug") -> LOG_KIND_DEBUG
            else -> LOG_KIND_LOG
        }

    /** Splits [items] so each part's packet fits; an empty list is still one part. */
    private fun <T> sendParts(
        items: List<T>,
        encode: (T) -> String,
        send: (List<T>, Boolean) -> Unit,
    ) {
        var from = 0
        do {
            var bytes = PACKET_OVERHEAD
            var to = from
            while (to < items.size) {
                val size = encode(items[to]).toByteArray().size + 1
                if (to > from && bytes + size > MAX_PACKET_SIZE) break
                bytes += size
                to++
            }
            send(items.subList(from, to), to >= items.size)
            from = to
        } while (from < items.size)
    }

    private fun fail(
        player: BackendPlayer,
        packet: LogReadPacket,
        reason: String,
        message: String,
    ) {
        wanted.remove(slot(player, packet), packet.requestId)
        BackendRequestErrors(platform, json).send(player, packet.type, packet.requestId, reason, message)
    }

    private companion object {
        const val MAX_BYTES = 256L * 1024 * 1024
        const val MAX_MILLIS = 30_000L
        const val MAX_PAGE_CHARS = 400_000
        const val MAX_HEADLINE = 400
        const val CHECK_EVERY = 500

        /** The rest of a page packet: its fields and two headline lines. */
        const val PACKET_OVERHEAD = 3_000
        const val DESCRIPTION = "Description:"
    }
}
