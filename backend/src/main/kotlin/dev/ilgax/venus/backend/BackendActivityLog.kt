package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.Handshake
import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.protocol.LogSanitizer
import dev.ilgax.venus.protocol.MAX_ACTIVITY_ACTOR_LENGTH
import dev.ilgax.venus.protocol.MAX_ACTIVITY_SUMMARY_LENGTH
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Who did what through Venus. Entries are JSON lines in `activity.log` in Venus's data folder; the file
 * moves to `activity.log.1` past [ROTATE_BYTES] and one old file is kept. The newest [MEMORY_ENTRIES] are
 * also held in memory so the common reads never touch the disk.
 *
 * Everything runs on one worker thread, so appends keep their order, reads see every earlier append and
 * the game thread never waits for the disk. The files are only touched once something is recorded or asked for.
 */
class BackendActivityLog(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessions: SessionManager? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: Executor =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Venus activity").apply { isDaemon = true } },
) {
    private val memory = ArrayDeque<ActivityEntry>()
    private var loaded = false
    private var nextId = 1L

    /** What a [query] found: newest first, and whether older entries may follow [entries]. */
    data class Page(
        val entries: List<ActivityEntry>,
        val hasMore: Boolean,
    )

    /** Records what [player] did, with the key they signed in with. */
    fun record(
        player: BackendPlayer,
        category: String,
        summary: String,
    ) {
        val key = sessions?.publicKey(player.uuid)?.let { shortFingerprint(Handshake.fingerprint(it)) }
        record(player.name, player.uuid.toString(), key, category, summary)
    }

    /** Records something done by [actor] who may not be a player, e.g. "console". */
    fun record(
        actor: String,
        actorUuid: String?,
        key: String?,
        category: String,
        summary: String,
    ) {
        val time = clock()
        val cleanActor = clean(actor).take(MAX_ACTIVITY_ACTOR_LENGTH)
        val cleanSummary = clean(summary).take(MAX_ACTIVITY_SUMMARY_LENGTH)
        submit {
            ensureLoaded()
            val entry = ActivityEntry(nextId++, time, cleanActor, actorUuid, key, category, cleanSummary)
            memory.addLast(entry)
            while (memory.size > MEMORY_ENTRIES) memory.removeFirst()
            append(entry)
        }
    }

    /**
     * Finds entries older than [beforeId] (all when null) whose actor or summary contains [query] and whose
     * category is in [categories] (any when empty), newest first, at most [limit] of them. [done] runs on the worker.
     */
    fun query(
        beforeId: Long?,
        query: String?,
        categories: Set<String>,
        limit: Int,
        done: (Page) -> Unit,
    ) {
        submit {
            ensureLoaded()
            val needle = query?.trim()?.takeIf { it.isNotEmpty() }
            val found = ArrayList<ActivityEntry>()
            var hasMore = false
            var oldestSeen = Long.MAX_VALUE

            fun take(entry: ActivityEntry): Boolean {
                oldestSeen = minOf(oldestSeen, entry.id)
                if (beforeId != null && entry.id >= beforeId) return true
                if (categories.isNotEmpty() && entry.category !in categories) return true
                if (needle != null &&
                    !entry.actor.contains(needle, ignoreCase = true) &&
                    !entry.summary.contains(needle, ignoreCase = true)
                ) {
                    return true
                }
                if (found.size >= limit) {
                    hasMore = true
                    return false
                }
                found += entry
                return true
            }
            val inMemory = memory.asReversed().all(::take)
            // The memory holds the newest entries; older ones are only in the files.
            val firstInMemory = memory.firstOrNull()?.id ?: nextId
            if (inMemory && firstInMemory > 1L) {
                for (file in listOf(logFile(), oldLogFile())) {
                    val older = readFile(file).filter { it.id < firstInMemory }.asReversed()
                    if (!older.all(::take)) break
                }
            }
            done(Page(found, hasMore))
        }
    }

    /** Waits briefly for the writes still queued, then stops the worker. */
    fun shutdown() {
        val service = worker as? ExecutorService ?: return
        service.shutdown()
        runCatching { service.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS) }
    }

    private fun submit(task: () -> Unit) {
        try {
            worker.execute {
                try {
                    task()
                } catch (e: Exception) {
                    platform.logger.warning("Venus activity log failed", e)
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Shutting down: nothing is left to record to.
        }
    }

    private fun logFile(): Path = platform.dataDirectory.resolve(FILE_NAME)

    private fun oldLogFile(): Path = platform.dataDirectory.resolve("$FILE_NAME.1")

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val current = readFile(logFile())
        val tail = if (current.size >= MEMORY_ENTRIES) current else readFile(oldLogFile()) + current
        memory.addAll(tail.takeLast(MEMORY_ENTRIES))
        nextId = (memory.lastOrNull()?.id ?: 0L) + 1
    }

    private fun append(entry: ActivityEntry) {
        val file = logFile()
        Files.createDirectories(file.parent)
        if (Files.exists(file) && Files.size(file) >= ROTATE_BYTES) {
            Files.move(file, oldLogFile(), StandardCopyOption.REPLACE_EXISTING)
        }
        val line = json.encodeToString(ActivityEntry.serializer(), entry) + "\n"
        Files.write(file, line.toByteArray(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    /** The entries in [file] in order; lines that can't be read (a torn write, a hand edit) are skipped. */
    private fun readFile(file: Path): List<ActivityEntry> {
        if (!Files.isRegularFile(file)) return emptyList()
        return try {
            Files.readAllLines(file, StandardCharsets.UTF_8).mapNotNull { line ->
                if (line.isBlank()) {
                    null
                } else {
                    runCatching { json.decodeFromString(ActivityEntry.serializer(), line) }.getOrNull()
                }
            }
        } catch (e: java.io.IOException) {
            platform.logger.warning("Venus could not read ${file.fileName}: ${e.message}")
            emptyList()
        }
    }

    private fun clean(text: String): String = LogSanitizer.sanitizeLine(text).replace('\n', ' ').trim()

    companion object {
        const val FILE_NAME = "activity.log"
        const val ROTATE_BYTES = 2L * 1024 * 1024
        const val MEMORY_ENTRIES = 1000
        private const val SHUTDOWN_WAIT_SECONDS = 3L

        /** `SHA256:abcdefghijkl` out of a full fingerprint, enough to tell keys apart. */
        fun shortFingerprint(fingerprint: String): String = fingerprint.take("SHA256:".length + 8)
    }
}
