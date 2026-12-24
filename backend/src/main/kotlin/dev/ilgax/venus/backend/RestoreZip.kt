package dev.ilgax.venus.backend

import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Why a restore can't happen, worded for the panel. */
internal class RestoreFailure(
    message: String,
) : Exception(message)

/** A file in a backup that a restore puts back. */
internal data class RestoreEntry(
    val name: String,
    val path: List<String>,
    val size: Long,
    val time: Long,
)

/**
 * Reads a backup zip as something not to be trusted: every name has to stay inside the server folder,
 * links are refused, and every byte is checked against the size and checksum the zip lists.
 */
internal object RestoreZip {
    private const val MAX_ENTRIES = 2_000_000
    private const val BUFFER = 64 * 1024

    /**
     * The files [zip] would put back into [server]: its entries without jars, session locks, half-written
     * files, what the server downloads or logs, and anything inside [protected] (Venus's data and the backups).
     */
    fun read(
        zip: Path,
        server: Path,
        protected: List<Path>,
        windows: Boolean = java.io.File.separatorChar == '\\',
    ): List<RestoreEntry> {
        refuseLinks(zip)
        val hidden =
            protected
                .filter { it.startsWith(server) && it != server }
                .map { folder -> server.relativize(folder).map { it.toString().lowercase(Locale.ROOT) } }
        val seen = hashSetOf<String>()
        val found = mutableListOf<RestoreEntry>()
        ZipFile(zip.toFile()).use { open ->
            val entries = open.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val path = segments(entry, windows)
                if (!seen.add(path.joinToString("/"))) throw RestoreFailure("The zip lists ${entry.name} twice.")
                if (entry.isDirectory || excluded(path, hidden)) continue
                if (entry.size < 0) throw RestoreFailure("The zip doesn't say how big ${entry.name} is.")
                found += RestoreEntry(entry.name, path, entry.size, entry.time)
            }
        }
        if (found.isEmpty()) throw RestoreFailure("The backup has nothing that can be restored.")
        return found
    }

    private fun segments(
        entry: ZipEntry,
        windows: Boolean,
    ): List<String> {
        val name = if (entry.isDirectory) entry.name.removeSuffix("/") else entry.name
        val parts = name.split('/')
        val bad =
            parts.any { part ->
                part.isEmpty() ||
                    part == "." ||
                    part == ".." ||
                    part.any { it == '\\' || it.code < 0x20 } ||
                    // Windows reads "a:b" as a drive or a stream, and "a." as "a".
                    (windows && (':' in part || part.endsWith('.') || part.endsWith(' ')))
            }
        if (bad) throw RestoreFailure("The zip has an unsafe file name: ${entry.name.take(100)}")
        return parts
    }

    private fun excluded(
        path: List<String>,
        hidden: List<List<String>>,
    ): Boolean {
        val lower = path.map { it.lowercase(Locale.ROOT) }
        val top = lower.first()
        val file = lower.last()
        return top.startsWith(".") ||
            top in SKIPPED_TOP ||
            file.endsWith(".jar") ||
            file.endsWith(".part") ||
            file == "session.lock" ||
            (top == "plugins" && lower.getOrNull(1) in SKIPPED_IN_PLUGINS) ||
            hidden.any { lower.size >= it.size && lower.subList(0, it.size) == it }
    }

    private val SKIPPED_TOP = setOf("logs", "crash-reports", "cache", "libraries", "versions", "bundler", "debug", "backups")
    private val SKIPPED_IN_PLUGINS = setOf(".paper-remapped", "update")

    /** Unpacks [entries] under [into], or only checks them when it is null. Returns nothing unless all are intact. */
    fun unpack(
        zip: Path,
        entries: List<RestoreEntry>,
        into: Path?,
        output: ((Path) -> OutputStream)? = null,
    ) {
        val buffer = ByteArray(BUFFER)
        ZipFile(zip.toFile()).use { open ->
            entries.forEach { wanted ->
                val entry = open.getEntry(wanted.name) ?: throw RestoreFailure("The zip is damaged: ${wanted.name} is missing.")
                val target = into?.let { root -> wanted.path.fold(root) { folder, part -> folder.resolve(part) }.normalize() }
                if (target != null) {
                    if (!target.startsWith(into)) throw RestoreFailure("The zip has an unsafe file name: ${wanted.name}")
                    Files.createDirectories(target.parent)
                }
                var channel: FileChannel? = null
                val out =
                    when {
                        target == null -> OutputStream.nullOutputStream()
                        output != null -> output(target)
                        else -> {
                            channel = FileChannel.open(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
                            Channels.newOutputStream(channel)
                        }
                    }
                val crc = CRC32()
                var size = 0L
                out.use {
                    open.getInputStream(entry).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            size += read
                            if (size > wanted.size) break
                            crc.update(buffer, 0, read)
                            out.write(buffer, 0, read)
                        }
                    }
                    channel?.force(true)
                }
                if (size != wanted.size || crc.value != entry.crc) {
                    throw RestoreFailure("The zip is damaged: ${wanted.name} doesn't match its checksum.")
                }
                if (target != null && wanted.time >= 0) {
                    runCatching { Files.setLastModifiedTime(target, FileTime.fromMillis(wanted.time)) }
                }
            }
        }
    }

    fun sha256(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER)
        Files.newInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // ---- Links: java.util.zip doesn't say which entries are links, so read the central directory. ----

    private const val END_SIGNATURE = 0x06054b50
    private const val END_SIZE = 22
    private const val MAX_COMMENT = 0xFFFF
    private const val LOCATOR_SIGNATURE = 0x07064b50
    private const val LOCATOR_SIZE = 20
    private const val END64_SIGNATURE = 0x06064b50
    private const val END64_SIZE = 56
    private const val ENTRY_SIGNATURE = 0x02014b50
    private const val ENTRY_SIZE = 46
    private const val TYPE_MASK = 0xF000
    private const val TYPE_LINK = 0xA000

    private fun refuseLinks(zip: Path) {
        try {
            RandomAccessFile(zip.toFile(), "r").use { file ->
                val length = file.length()
                val tail = file.block((length - END_SIZE - MAX_COMMENT).coerceAtLeast(0), minOf(length, (END_SIZE + MAX_COMMENT).toLong()))
                var at = tail.limit() - END_SIZE
                while (at >= 0 && tail.getInt(at) != END_SIGNATURE) at--
                if (at < 0) throw RestoreFailure("The file isn't a zip, or it is cut off.")
                val end = length - tail.limit() + at
                var count = (tail.getShort(at + 10).toInt() and 0xFFFF).toLong()
                var size = tail.getInt(at + 12).toLong() and 0xFFFFFFFFL
                var directoryEnd = end
                if (end >= LOCATOR_SIZE && file.block(end - LOCATOR_SIZE, 4).getInt(0) == LOCATOR_SIGNATURE) {
                    // Zip64: the real count and size are in the record before the locator.
                    directoryEnd = end - LOCATOR_SIZE - END64_SIZE
                    val record = file.block(directoryEnd, END64_SIZE.toLong())
                    if (record.getInt(0) != END64_SIGNATURE) throw RestoreFailure("The zip's directory is damaged.")
                    count = record.getLong(32)
                    size = record.getLong(40)
                }
                if (count > MAX_ENTRIES) throw RestoreFailure("The zip has too many files.")
                var position = directoryEnd - size
                var seen = 0L
                while (position < directoryEnd) {
                    val header = file.block(position, ENTRY_SIZE.toLong())
                    if (header.getInt(0) != ENTRY_SIGNATURE || ++seen > MAX_ENTRIES) {
                        throw RestoreFailure("The zip's directory is damaged.")
                    }
                    if (((header.getInt(38) ushr 16) and TYPE_MASK) == TYPE_LINK) {
                        throw RestoreFailure("The zip holds a symbolic link, which Venus won't restore.")
                    }
                    position += ENTRY_SIZE +
                        (header.getShort(28).toInt() and 0xFFFF) +
                        (header.getShort(30).toInt() and 0xFFFF) +
                        (header.getShort(32).toInt() and 0xFFFF)
                }
            }
        } catch (e: IOException) {
            throw RestoreFailure("The zip can't be read: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            throw RestoreFailure("The zip's directory is damaged.")
        }
    }

    private fun RandomAccessFile.block(
        position: Long,
        length: Long,
    ): ByteBuffer {
        val bytes = ByteArray(length.toInt())
        seek(position)
        readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }
}
