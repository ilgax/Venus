package dev.ilgax.venus.backend

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** What Venus remembers about one player. Times are epoch milliseconds; 0 means unknown. */
@Serializable
data class PlayerHistoryRecord(
    val name: String,
    /** Earlier names, newest first. */
    @SerialName("past_names") val pastNames: List<String> = emptyList(),
    @SerialName("first_seen") val firstSeen: Long = 0,
    @SerialName("last_seen") val lastSeen: Long = 0,
    @SerialName("playtime_ms") val playtimeMs: Long = 0,
    /** When the current visit began; 0 while the player is offline. */
    @SerialName("joined_at") val joinedAt: Long = 0,
) {
    /** Playtime including the visit in progress. */
    fun playtimeAt(now: Long): Long = playtimeMs + if (joinedAt > 0) (now - joinedAt).coerceAtLeast(0) else 0
}

/**
 * The players this server has seen, kept in Venus's own players.json so it works the same on Paper and
 * Fabric. Joins and leaves are reported by the platform; the file is saved off the main thread a few
 * seconds after a change and once more on shutdown. A file that can't be read is set aside and the
 * history starts empty.
 */
class PlayerHistoryStore(
    private val file: Path,
    private val logger: BackendLogger,
    private val clock: () -> Long = System::currentTimeMillis,
    private val saveDelayMs: Long = SAVE_DELAY_MS,
) {
    @Serializable
    private data class HistoryFile(
        val version: Int = 1,
        val players: Map<String, PlayerHistoryRecord> = emptyMap(),
    )

    private val records = LinkedHashMap<UUID, PlayerHistoryRecord>()
    private val dirty = AtomicBoolean(false)
    private val saveQueued = AtomicBoolean(false)
    private var executor: ScheduledExecutorService? = null

    init {
        load()
    }

    @Synchronized
    fun onJoin(
        uuid: UUID,
        name: String,
    ) {
        val now = clock()
        val old = records[uuid]
        records[uuid] =
            (old?.renamed(name) ?: PlayerHistoryRecord(name = name)).let {
                it.copy(firstSeen = if (it.firstSeen > 0) it.firstSeen else now, lastSeen = now, joinedAt = now)
            }
        changed()
    }

    @Synchronized
    fun onLeave(
        uuid: UUID,
        name: String,
    ) {
        val now = clock()
        val old = records[uuid]?.renamed(name) ?: PlayerHistoryRecord(name = name, firstSeen = now)
        records[uuid] = closeVisit(old, now)
        changed()
    }

    /** Notes that [uuid] exists and is called [name], without counting it as a visit (for players added by name). */
    @Synchronized
    fun remember(
        uuid: UUID,
        name: String,
    ) {
        val old = records[uuid]
        if (old != null && old.name == name) return
        records[uuid] = old?.renamed(name) ?: PlayerHistoryRecord(name = name)
        changed()
    }

    @Synchronized
    fun get(uuid: UUID): PlayerHistoryRecord? = records[uuid]

    fun nameOf(uuid: UUID): String? = get(uuid)?.name

    @Synchronized
    fun all(): List<Pair<UUID, PlayerHistoryRecord>> = records.entries.map { it.key to it.value }

    /** Ends every visit in progress (the server is stopping) and writes the file now. */
    fun shutdown() {
        synchronized(this) {
            val now = clock()
            records.replaceAll { _, record -> if (record.joinedAt > 0) closeVisit(record, now) else record }
            if (records.isNotEmpty()) dirty.set(true)
        }
        flush()
        synchronized(this) { executor?.shutdown() }
    }

    /** Writes the file now when something changed since the last write. */
    fun flush() {
        saveQueued.set(false)
        if (!dirty.getAndSet(false)) return
        val snapshot =
            synchronized(this) { HistoryFile(players = records.entries.associate { it.key.toString() to it.value }) }
        try {
            Files.createDirectories(file.parent)
            val temporary = file.resolveSibling("${file.fileName}.tmp")
            Files.writeString(temporary, JSON.encodeToString(HistoryFile.serializer(), snapshot) + "\n")
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            dirty.set(true)
            logger.warning("Venus could not save ${file.fileName}", e)
        }
    }

    private fun changed() {
        dirty.set(true)
        if (saveQueued.compareAndSet(false, true)) {
            try {
                val pool =
                    executor ?: Executors
                        .newSingleThreadScheduledExecutor { runnable ->
                            Thread(runnable, "venus-player-history").apply { isDaemon = true }
                        }.also { executor = it }
                pool.schedule({ flush() }, saveDelayMs, TimeUnit.MILLISECONDS)
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                saveQueued.set(false)
            }
        }
    }

    private fun closeVisit(
        record: PlayerHistoryRecord,
        now: Long,
    ): PlayerHistoryRecord =
        record.copy(
            lastSeen = now,
            playtimeMs = record.playtimeAt(now),
            joinedAt = 0,
            firstSeen =
                if (record.firstSeen > 0) {
                    record.firstSeen
                } else if (record.joinedAt > 0) {
                    record.joinedAt
                } else {
                    now
                },
        )

    private fun PlayerHistoryRecord.renamed(newName: String): PlayerHistoryRecord {
        if (newName == name) return this
        val earlier = (listOf(name) + pastNames).filter { it != newName }.distinct().take(MAX_PAST_NAMES)
        return copy(name = newName, pastNames = earlier)
    }

    private fun load() {
        if (!Files.isRegularFile(file)) return
        try {
            val decoded = JSON.decodeFromString(HistoryFile.serializer(), Files.readString(file))
            for ((key, record) in decoded.players) {
                val uuid = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
                if (record.name.isBlank()) continue
                // A visit that was still open when the server stopped uncleanly has no known end.
                records[uuid] = record.copy(joinedAt = 0)
            }
        } catch (e: Exception) {
            logger.warning("Venus could not read ${file.fileName}; starting with an empty player history", e)
            runCatching { Files.move(file, file.resolveSibling("${file.fileName}.corrupt"), StandardCopyOption.REPLACE_EXISTING) }
        }
    }

    companion object {
        const val FILE_NAME = "players.json"
        const val MAX_PAST_NAMES = 10
        const val SAVE_DELAY_MS = 5_000L

        private val JSON =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            }
    }
}
