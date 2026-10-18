package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.FileActionPacket
import dev.ilgax.venus.protocol.FileDownloadStartPacket
import dev.ilgax.venus.protocol.FileListGetPacket
import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.FileRootsGetPacket
import dev.ilgax.venus.protocol.FileUploadStartPacket
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Entry point for the Files page. Requests that touch the disk run on [ioExecutor], one at a time per player;
 * the work itself lives in [FileRoots], [FileListing], [FileActions] and [FileTransfers].
 */
class BackendFilesHandler(
    platform: BackendPlatform,
    json: Json,
    sessionManager: SessionManager,
    ioExecutor: ExecutorService =
        Executors.newFixedThreadPool(4) { runnable ->
            Thread(runnable, "venus-files").apply { isDaemon = true }
        },
) {
    private val work = FileWorkQueue(ioExecutor, platform.logger)
    private val paths = FilePaths(platform)
    private val replies = FileReplies(platform, json)
    private val transfers = FileTransfers(platform, json, sessionManager, paths, replies)
    private val roots = FileRoots(platform, paths, replies, transfers)
    private val listing = FileListing(platform.logger, paths, replies, transfers::isUploadTemp)
    private val actions = FileActions(platform.logger, paths, replies)

    fun handleRoots(
        player: BackendPlayer,
        packet: FileRootsGetPacket,
    ) = roots.list(player, packet)

    fun handleRootSave(
        player: BackendPlayer,
        packet: FileRootSavePacket,
    ) = work.execute(player.uuid) { roots.save(player, packet) }

    fun handleList(
        player: BackendPlayer,
        packet: FileListGetPacket,
    ) = work.execute(player.uuid) { listing.list(player, packet) }

    fun handleAction(
        player: BackendPlayer,
        packet: FileActionPacket,
    ) = work.execute(player.uuid) { actions.handle(player, packet) }

    fun handleUploadStart(
        player: BackendPlayer,
        packet: FileUploadStartPacket,
    ) = work.execute(player.uuid) { transfers.startUpload(player, packet) }

    fun handleDownloadStart(
        player: BackendPlayer,
        packet: FileDownloadStartPacket,
    ) = work.execute(player.uuid) { transfers.startDownload(player, packet) }

    fun handleTransfer(
        player: BackendPlayer,
        data: String,
    ) = transfers.handle(player, data)

    fun cleanupPlayer(uuid: UUID) {
        work.discard(uuid)
        transfers.cancelForPlayer(uuid)
    }

    fun reload() = transfers.cancelAll()

    fun shutdown() {
        transfers.shutdown()
        work.shutdown()
    }
}
