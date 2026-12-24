package dev.ilgax.venus.backend

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** A restore that waits for the next server start. */
@Serializable
internal data class PendingRestore(
    /** Names its working folder under [RestoreStore.WORK_FOLDER]. */
    val id: String,
    val backup: String,
    /** Relative to the folder the server runs in where possible, so a copied server restores into the copy. */
    val serverDirectory: String,
    /** Relative to [serverDirectory] where possible. */
    val backupsDirectory: String,
    /** Of the zip that was confirmed, so no other file is restored in its place. */
    val sha256: String,
    val reserveBytes: Long,
    val requestedBy: String,
    val requestedByUuid: String,
    val requestedAt: Long,
    val safetyBackup: String,
    /** How far the one attempt got, for a start that follows a crash. */
    val phase: String = PHASE_SCHEDULED,
)

/** How the last restore ended. */
@Serializable
internal data class RestoreOutcome(
    val backup: String,
    val success: Boolean,
    val message: String,
    val requestedBy: String,
    val requestedByUuid: String,
    val requestedAt: Long,
    val finishedAt: Long,
    val safetyBackup: String = "",
    /** Whether the Activity log has it. */
    val logged: Boolean = false,
)

@Serializable
internal data class RestoreFile(
    val version: Int = RestoreStore.VERSION,
    val pending: PendingRestore? = null,
    val outcome: RestoreOutcome? = null,
)

internal const val PHASE_SCHEDULED = "scheduled"

/** Unpacking into the working folder; nothing of the server's has been touched. */
internal const val PHASE_EXTRACTING = "extracting"

/** Moving files into place; the plan says what to put back. */
internal const val PHASE_SWAPPING = "swapping"

/** Everything is in place. */
internal const val PHASE_SWAPPED = "swapped"

/** restore.json in Venus's data folder, written whole and atomically. */
internal class RestoreStore(
    dataDirectory: Path,
) {
    val file: Path = dataDirectory.resolve(FILE_NAME)

    /** What the file holds; empty without one. Throws when it can't be read or comes from a newer Venus. */
    fun read(): RestoreFile {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return RestoreFile()
        val stored = JSON.decodeFromString(RestoreFile.serializer(), Files.readString(file))
        if (stored.version != VERSION) throw IOException("$FILE_NAME has version ${stored.version}; this Venus reads $VERSION")
        return stored
    }

    fun write(value: RestoreFile) {
        writeDurably(file, JSON.encodeToString(RestoreFile.serializer(), value) + "\n")
    }

    companion object {
        const val FILE_NAME = "restore.json"
        const val VERSION = 1

        /** In the server folder, so moving files in and out of it never copies them. */
        const val WORK_FOLDER = ".venus-restore"

        private val JSON =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        fun writeDurably(
            target: Path,
            text: String,
        ) {
            Files.createDirectories(target.parent)
            val temporary = target.resolveSibling("${target.fileName}.tmp")
            FileChannel
                .open(temporary, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
                .use { channel ->
                    val bytes = ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8))
                    while (bytes.hasRemaining()) channel.write(bytes)
                    channel.force(true)
                }
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            }
            syncDirectory(target.parent)
        }

        /** Makes renames in [directory] last through a power cut, where the system allows it. */
        fun syncDirectory(directory: Path) {
            runCatching { FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) } }
        }
    }
}
