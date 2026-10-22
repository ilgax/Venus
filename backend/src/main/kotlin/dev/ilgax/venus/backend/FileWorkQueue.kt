package dev.ilgax.venus.backend

import java.util.UUID
import java.util.concurrent.ExecutorService

/**
 * Runs each player's file work on a shared I/O pool, one request at a time per player, so one player's slow
 * delete or listing only delays their own requests.
 */
internal class FileWorkQueue(
    private val executor: ExecutorService,
    private val logger: BackendLogger,
) {
    private val lock = Any()
    private val sessionWork = HashMap<UUID, SessionWork>()

    /** Queues [action] after the player's earlier requests. */
    fun execute(
        uuid: UUID,
        action: () -> Unit,
    ) {
        val startDrain =
            synchronized(lock) {
                val work = sessionWork.getOrPut(uuid) { SessionWork() }
                val generation = work.generation
                work.queue.addLast {
                    val mayStart = synchronized(lock) { sessionWork[uuid]?.generation == generation }
                    if (mayStart) action()
                }
                !work.draining.also { work.draining = true }
            }
        if (startDrain) executor.execute { drain(uuid) }
    }

    /** Drops the player's work that hasn't started yet, such as work queued before their session ended. */
    fun discard(uuid: UUID) {
        synchronized(lock) { sessionWork[uuid]?.let { it.generation += 1 } }
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    private fun drain(uuid: UUID) {
        while (true) {
            val next =
                synchronized(lock) {
                    val work = sessionWork[uuid] ?: return
                    work.queue.removeFirstOrNull() ?: run {
                        sessionWork.remove(uuid)
                        return
                    }
                }
            runCatching(next).onFailure { logger.warning("File work failed", it) }
        }
    }

    /** A player's queued file work; [generation] lets work queued before a session ended be dropped. */
    private class SessionWork {
        var generation = 0L
        var draining = false
        val queue = ArrayDeque<() -> Unit>()
    }
}
