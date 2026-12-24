package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.StatHistoryGetPacket
import dev.ilgax.venus.protocol.StatHistoryPacket
import dev.ilgax.venus.protocol.StatsPacket
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Records the server's stats once a second, whether or not anyone is watching, and answers
 * `stat_history_get`. The numbers are read on the server thread; everything else runs on one worker thread.
 */
class BackendStatHistoryHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val errors: BackendRequestErrors = BackendRequestErrors(platform, json),
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: Executor =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Venus stats").apply { isDaemon = true } },
) {
    private val store by lazy {
        BackendStatHistoryStore(platform.dataDirectory.resolve(BackendStatHistoryStore.FILE_NAME), platform.logger)
    }
    private val recentRequests = HashMap<UUID, ArrayDeque<Long>>()
    private var task: BackendTask? = null

    fun start() {
        task?.cancel()
        task = platform.scheduler.runRepeating(SAMPLE_TICKS, SAMPLE_TICKS, ::sample)
    }

    internal fun sample() {
        val stats =
            try {
                json.decodeFromString(StatsPacket.serializer(), platform.buildStatsJson(SAMPLED_STATS))
            } catch (e: Exception) {
                platform.logger.warning("Venus could not sample the server's stats", e)
                return
            }
        val sample = StatSample(stats.tps, stats.mspt, stats.ramUsed?.toDouble(), stats.onlinePlayers?.toDouble())
        val time = clock()
        submit { store.add(time, sample) }
    }

    fun handleGet(
        player: BackendPlayer,
        packet: StatHistoryGetPacket,
    ) {
        val now = clock()
        val recent = recentRequests.getOrPut(player.uuid) { ArrayDeque() }
        while (recent.isNotEmpty() && (now - recent.first() >= RATE_WINDOW_MS || recent.first() > now)) recent.removeFirst()
        if (recent.size >= RATE_LIMIT) {
            errors.send(player, packet.type, packet.requestId, "rate_limited", "Too many history requests. Try again shortly.")
            return
        }
        recent.addLast(now)
        submit {
            val answer = store.query(packet.requestId, now, packet.rangeSeconds, packet.points)
            val encoded = json.encodeToString(StatHistoryPacket.serializer(), answer)
            platform.scheduler.runLater(0) { platform.sendData(player, encoded) }
        }
    }

    fun cleanupPlayer(uuid: UUID) {
        recentRequests.remove(uuid)
    }

    /** Saves what isn't on disk yet, waiting briefly for the worker. */
    fun shutdown() {
        task?.cancel()
        task = null
        recentRequests.clear()
        submit { store.flush() }
        val service = worker as? ExecutorService ?: return
        service.shutdown()
        runCatching { service.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS) }
    }

    private fun submit(work: () -> Unit) {
        try {
            worker.execute {
                try {
                    work()
                } catch (e: Exception) {
                    platform.logger.warning("Venus stats history failed", e)
                }
            }
        } catch (_: RejectedExecutionException) {
            // Shutting down: nothing is left to record to.
        }
    }

    companion object {
        private const val SAMPLE_TICKS = 20L
        const val RATE_LIMIT = 8
        const val RATE_WINDOW_MS = 10_000L
        private const val SHUTDOWN_WAIT_SECONDS = 3L
        private val SAMPLED_STATS = listOf("tps", "mspt", "ram", "players")
    }
}
