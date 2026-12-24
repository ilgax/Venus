package dev.ilgax.venus.auth

import dev.ilgax.venus.backend.BackendLogger
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/** What Venus knows about an approved key beyond the key itself. Times are epoch milliseconds; null is unknown. */
@Serializable
data class KeyInfo(
    val approvedAt: Long? = null,
    val approvedBy: String? = null,
    val lastUsed: Long? = null,
)

/**
 * When each approved key was approved, by whom, and when it last signed in, by fingerprint. Kept in its own
 * file beside authorized_keys.txt, so that file stays readable by older versions. Reading the file and every
 * write happen on one worker thread.
 */
class KeyInfoStore(
    private val file: Path,
    private val logger: BackendLogger,
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: Executor =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Venus keys").apply { isDaemon = true } },
) {
    @Serializable
    private data class InfoFile(
        val version: Int = 1,
        val keys: Map<String, KeyInfo> = emptyMap(),
    )

    private val infos = ConcurrentHashMap<String, KeyInfo>()

    init {
        submit { load() }
    }

    fun get(fingerprint: String): KeyInfo? = infos[fingerprint]

    fun approved(
        fingerprint: String,
        by: String,
    ) {
        val now = clock()
        change { infos[fingerprint] = KeyInfo(approvedAt = now, approvedBy = by) }
    }

    /** A session signed in with the key. */
    fun used(fingerprint: String) {
        val now = clock()
        change { infos[fingerprint] = (infos[fingerprint] ?: KeyInfo()).copy(lastUsed = now) }
    }

    fun forget(fingerprint: String) {
        change { infos.remove(fingerprint) }
    }

    /** Waits briefly for the writes still queued, then stops the worker. */
    fun shutdown() {
        val service = worker as? ExecutorService ?: return
        service.shutdown()
        runCatching { service.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS) }
    }

    private fun change(apply: () -> Unit) {
        submit {
            apply()
            save()
        }
    }

    private fun submit(task: () -> Unit) {
        try {
            worker.execute(task)
        } catch (_: RejectedExecutionException) {
            // Shutting down.
        }
    }

    private fun load() {
        if (!Files.isRegularFile(file)) return
        try {
            infos.putAll(JSON.decodeFromString(InfoFile.serializer(), Files.readString(file)).keys)
        } catch (e: Exception) {
            logger.warning("Venus could not read ${file.fileName}: ${e.message}")
        }
    }

    private fun save() {
        try {
            Files.createDirectories(file.parent)
            val temporary = file.resolveSibling("${file.fileName}.tmp")
            Files.writeString(temporary, JSON.encodeToString(InfoFile.serializer(), InfoFile(keys = infos.toSortedMap())) + "\n")
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            logger.warning("Venus could not save ${file.fileName}: ${e.message}")
        }
    }

    companion object {
        const val FILE_NAME = "authorized_keys_info.json"
        private const val SHUTDOWN_WAIT_SECONDS = 3L
        private val JSON =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            }
    }
}
