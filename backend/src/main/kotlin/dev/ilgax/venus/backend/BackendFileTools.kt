package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ACTIVITY_FILES
import dev.ilgax.venus.protocol.FileSearchPacket
import dev.ilgax.venus.protocol.FileTaskCancelPacket
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.protocol.FileTaskStartPacket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Long file work: copy, move, zip, unzip, bulk delete and search. Each player has one operation and one
 * search at most. Both run off the server thread on queues of their own, so listings are not held up.
 */
internal class BackendFileTools(
    private val platform: BackendPlatform,
    private val sessionManager: SessionManager,
    private val paths: FilePaths,
    private val replies: FileReplies,
    private val activityLog: BackendActivityLog?,
    taskExecutor: ExecutorService = daemonPool("venus-file-task"),
    searchExecutor: ExecutorService = daemonPool("venus-file-search"),
) {
    private val taskQueue = FileWorkQueue(taskExecutor, platform.logger)
    private val searchQueue = FileWorkQueue(searchExecutor, platform.logger)
    private val tasks = ConcurrentHashMap<UUID, Job>()
    private val searches = ConcurrentHashMap<UUID, Job>()

    fun start(
        player: BackendPlayer,
        packet: FileTaskStartPacket,
    ) {
        val job = Job(packet.requestId)
        if (tasks.putIfAbsent(player.uuid, job) != null) {
            replies.sendFailure(player, packet.requestId, FileFailure("busy", "Another file operation is still running."))
            return
        }
        taskQueue.execute(player.uuid) { run(player, packet, job) }
    }

    fun search(
        player: BackendPlayer,
        packet: FileSearchPacket,
    ) {
        val job = Job(packet.requestId)
        // A new search takes the place of the last one.
        searches.put(player.uuid, job)?.cancelled = true
        searchQueue.execute(player.uuid) {
            try {
                FileSearch(platform, paths, replies, player, packet, { stopped(player, job) }).run()
            } catch (e: FileFailure) {
                replies.sendFailure(player, packet.requestId, e)
            } catch (e: Exception) {
                platform.logger.warning("File search failed for ${player.name}", e)
                replies.sendFailure(player, packet.requestId, FileFailure("io_error", "Search failed."))
            } finally {
                searches.remove(player.uuid, job)
            }
        }
    }

    fun cancel(
        player: BackendPlayer,
        packet: FileTaskCancelPacket,
    ) {
        listOfNotNull(tasks[player.uuid], searches[player.uuid])
            .filter { it.requestId == packet.requestId }
            .forEach { it.cancelled = true }
    }

    fun cancelForPlayer(uuid: UUID) {
        taskQueue.discard(uuid)
        searchQueue.discard(uuid)
        tasks.remove(uuid)?.cancelled = true
        searches.remove(uuid)?.cancelled = true
    }

    fun cancelAll() {
        (tasks.values + searches.values).forEach { it.cancelled = true }
    }

    fun shutdown() {
        cancelAll()
        taskQueue.shutdown()
        searchQueue.shutdown()
    }

    private fun stopped(
        player: BackendPlayer,
        job: Job,
    ): Boolean = job.cancelled || !sessionManager.isActive(player.uuid)

    private fun run(
        player: BackendPlayer,
        packet: FileTaskStartPacket,
        job: Job,
    ) {
        try {
            val task = FileTask(platform, paths, packet, { stopped(player, job) }, { send(player, it) })
            val result = task.run { summary -> activityLog?.record(player, ACTIVITY_FILES, summary) }
            // Freed before the answer goes out, so the next request is not refused as busy.
            tasks.remove(player.uuid, job)
            send(player, result)
        } catch (e: FileFailure) {
            tasks.remove(player.uuid, job)
            replies.sendFailure(player, packet.requestId, e)
        } catch (e: Exception) {
            platform.logger.warning("File operation failed for ${player.name}", e)
            tasks.remove(player.uuid, job)
            replies.sendFailure(player, packet.requestId, FileFailure("io_error", "File operation failed."))
        } finally {
            tasks.remove(player.uuid, job)
        }
    }

    private fun send(
        player: BackendPlayer,
        packet: FileTaskPacket,
    ) = replies.sendData(player, packet, FileTaskPacket.serializer())

    private class Job(
        val requestId: String,
    ) {
        @Volatile
        var cancelled = false
    }
}

private fun daemonPool(name: String): ExecutorService =
    Executors.newFixedThreadPool(2) { runnable -> Thread(runnable, name).apply { isDaemon = true } }
