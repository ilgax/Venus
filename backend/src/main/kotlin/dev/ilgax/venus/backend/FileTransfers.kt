package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.files.FileMoves
import dev.ilgax.venus.protocol.FILE_CHUNK_BYTES
import dev.ilgax.venus.protocol.FILE_WINDOW_CHUNKS
import dev.ilgax.venus.protocol.FileAckPacket
import dev.ilgax.venus.protocol.FileCancelPacket
import dev.ilgax.venus.protocol.FileChunkPacket
import dev.ilgax.venus.protocol.FileDownloadStartPacket
import dev.ilgax.venus.protocol.FileFinishPacket
import dev.ilgax.venus.protocol.FileTransferReadyPacket
import dev.ilgax.venus.protocol.FileTransferResultPacket
import dev.ilgax.venus.protocol.FileUploadStartPacket
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Uploads and downloads: starting them, the chunk and ack traffic on the transfer channel, and cancelling them. */
internal class FileTransfers(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessionManager: SessionManager,
    private val paths: FilePaths,
    private val replies: FileReplies,
) {
    private val errors = BackendRequestErrors(platform, json)
    private val transfers = ConcurrentHashMap<String, ServerTransfer>()
    private val lock = Any()
    private var reservedUploadBytes = 0L
    private val timeoutTask =
        platform.scheduler.runRepeating(20, 20) {
            val now = System.currentTimeMillis()
            transfers.values
                .filter { now - it.lastActivity > platform.config.files.idleTimeoutSeconds * 1000L }
                .forEach { cancelTransfer(it, "timeout", notify = true) }
        }

    fun startUpload(
        player: BackendPlayer,
        packet: FileUploadStartPacket,
    ) {
        try {
            val root = paths.configuredRoot(packet.rootId)
            requireWritable(root)
            val target = paths.resolve(root, packet.path, leafMayNotExist = true)
            val parent = target.parent ?: fail("invalid_path", "Destination has no parent.")
            paths.ensureExistingDirectory(root, parent)
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) &&
                !packet.overwrite
            ) {
                fail("already_exists", "Destination already exists.")
            }
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                fail("not_file", "Destination is not a regular file.")
            }
            val expectedSha256 = packet.expectedSha256
            if (expectedSha256 != null && currentSha256(target) != expectedSha256.lowercase()) {
                fail("conflict", "The file changed since it was opened.")
            }
            val transferId = UUID.randomUUID().toString()
            val temp = parent.resolve(".venus-$transferId.part")
            reserveUpload(player, packet.sizeBytes, parent)
            var transfer: UploadTransfer? = null
            try {
                transfer =
                    UploadTransfer(
                        transferId,
                        packet.requestId,
                        player,
                        root,
                        target,
                        temp,
                        packet.sizeBytes,
                        packet.overwrite,
                        packet.expectedSha256,
                        BufferedOutputStream(Files.newOutputStream(temp)),
                    )
                registerTransfer(transfer)
                sendReady(transfer, "upload", packet.sizeBytes)
            } catch (e: Exception) {
                runCatching { transfer?.close() }
                releaseUpload(packet.sizeBytes)
                Files.deleteIfExists(temp)
                throw e
            }
        } catch (e: FileFailure) {
            replies.sendFailure(player, packet.requestId, e)
        } catch (e: Exception) {
            platform.logger.warning("Upload start failed for ${player.name}", e)
            replies.sendFailure(player, packet.requestId, FileFailure("io_error", "Could not start upload."))
        }
    }

    fun startDownload(
        player: BackendPlayer,
        packet: FileDownloadStartPacket,
    ) {
        try {
            val root = paths.configuredRoot(packet.rootId)
            val source = paths.resolve(root, packet.path)
            if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) fail("not_file", "Path is not a regular file.")
            val attrs = Files.readAttributes(source, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            val transfer =
                DownloadTransfer(
                    UUID.randomUUID().toString(),
                    packet.requestId,
                    player,
                    root,
                    source,
                    attrs.size(),
                    attrs.lastModifiedTime().toMillis(),
                    BufferedInputStream(Files.newInputStream(source)),
                )
            try {
                registerTransfer(transfer)
                sendReady(transfer, "download", attrs.size())
            } catch (e: Exception) {
                runCatching { transfer.close() }
                throw e
            }
        } catch (e: FileFailure) {
            replies.sendFailure(player, packet.requestId, e)
        } catch (e: Exception) {
            platform.logger.warning("Download start failed for ${player.name}", e)
            replies.sendFailure(player, packet.requestId, FileFailure("io_error", "Could not start download."))
        }
    }

    /** Handles one packet from the transfer channel. */
    fun handle(
        player: BackendPlayer,
        data: String,
    ) {
        if (!sessionManager.isActive(player.uuid)) return
        val type =
            runCatching {
                json
                    .parseToJsonElement(data)
                    .jsonObject["type"]
                    ?.jsonPrimitive
                    ?.content
            }.getOrNull() ?: return
        when (type) {
            "file_chunk" -> decode(FileChunkPacket.serializer(), data, player)?.let { handleUploadChunk(player, it) }
            "file_ack" -> decode(FileAckPacket.serializer(), data, player)?.let { handleDownloadAck(player, it) }
            "file_finish" -> decode(FileFinishPacket.serializer(), data, player)?.let { handleUploadFinish(player, it) }
            "file_transfer_result" -> decode(FileTransferResultPacket.serializer(), data, player)?.let { handleDownloadResult(player, it) }
            "file_cancel" ->
                decode(FileCancelPacket.serializer(), data, player)?.let { packet ->
                    ownedTransfer(player, packet.transferId)?.let { cancelTransfer(it, "cancelled", notify = false) }
                }
        }
    }

    /** Whether [path] is the temp file of an upload in progress. */
    fun isUploadTemp(path: Path): Boolean = transfers.values.any { it is UploadTransfer && it.temp == path }

    fun cancelForPlayer(uuid: UUID) {
        transfers.values.filter { it.player.uuid == uuid }.forEach { cancelTransfer(it, "cancelled", notify = false) }
    }

    fun cancelAll() {
        transfers.values.forEach { cancelTransfer(it, "cancelled", notify = true) }
    }

    /** Stops transfers whose root was removed, moved to another folder, or (for uploads) made read-only. */
    fun cancelOutside(roots: List<BackendFileRoot>) {
        transfers.values
            .filter { transfer ->
                val root = roots.firstOrNull { it.id == transfer.root.id && it.path == transfer.root.path }
                root == null || (transfer is UploadTransfer && root.mode != BackendFileRootMode.READ_WRITE)
            }.forEach { cancelTransfer(it, "root_not_found", notify = true, message = "The file root was changed or removed.") }
    }

    fun shutdown() {
        timeoutTask.cancel()
        cancelAll()
    }

    private fun handleUploadChunk(
        player: BackendPlayer,
        packet: FileChunkPacket,
    ) {
        val transfer = ownedTransfer(player, packet.transferId) as? UploadTransfer ?: return
        transfer.executor.execute {
            try {
                requireActive(transfer)
                val bytes = Base64.getDecoder().decode(packet.data)
                if (bytes.isEmpty() ||
                    bytes.size > FILE_CHUNK_BYTES ||
                    packet.offset != transfer.offset ||
                    transfer.offset + bytes.size > transfer.size
                ) {
                    fail("invalid_request", "Unexpected upload chunk.")
                }
                transfer.output.write(bytes)
                transfer.digest.update(bytes)
                transfer.offset += bytes.size
                transfer.touch()
                replies.sendTransfer(player, FileAckPacket("file_ack", transfer.id, transfer.offset), FileAckPacket.serializer())
            } catch (e: Exception) {
                cancelTransfer(transfer, if (e is FileFailure) e.code else "io_error", notify = true)
            }
        }
    }

    private fun handleUploadFinish(
        player: BackendPlayer,
        packet: FileFinishPacket,
    ) {
        val transfer = ownedTransfer(player, packet.transferId) as? UploadTransfer ?: return
        transfer.executor.execute {
            try {
                requireActive(transfer)
                if (packet.sizeBytes != transfer.size ||
                    transfer.offset != transfer.size
                ) {
                    fail("integrity_failed", "Upload size did not match.")
                }
                val actualHash = transfer.digest.digest().toHex()
                if (!actualHash.equals(packet.sha256, ignoreCase = true)) fail("integrity_failed", "Upload checksum did not match.")
                transfer.output.flush()
                transfer.output.close()
                val currentRoot = paths.configuredRoot(transfer.root.id)
                requireWritable(currentRoot)
                paths.resolve(currentRoot, paths.relative(currentRoot, transfer.target), leafMayNotExist = true)
                if (Files.exists(transfer.target, LinkOption.NOFOLLOW_LINKS) &&
                    !transfer.overwrite
                ) {
                    fail("already_exists", "Destination already exists.")
                }
                if (transfer.expectedSha256 != null && currentSha256(transfer.target) != transfer.expectedSha256.lowercase()) {
                    fail("conflict", "The file changed since it was opened.")
                }
                requireActive(transfer)
                try {
                    FileMoves.commit(transfer.temp, transfer.target, transfer.overwrite)
                } catch (_: FileAlreadyExistsException) {
                    fail("already_exists", "Destination already exists.")
                }
                completeTransfer(transfer)
                replies.sendTransfer(
                    player,
                    FileTransferResultPacket("file_transfer_result", transfer.id, true, "ok", "Upload completed.", actualHash),
                    FileTransferResultPacket.serializer(),
                )
            } catch (e: Exception) {
                val failure = if (e is FileFailure) e else FileFailure("io_error", "Upload could not be committed.")
                cancelTransfer(transfer, failure.code, notify = true, message = failure.message ?: "Upload failed.")
            }
        }
    }

    private fun handleDownloadAck(
        player: BackendPlayer,
        packet: FileAckPacket,
    ) {
        val transfer = ownedTransfer(player, packet.transferId) as? DownloadTransfer ?: return
        transfer.executor.execute {
            try {
                // Acks are cumulative and may trail the chunks in flight, but never go back or past what was sent.
                if (packet.nextOffset < transfer.acked ||
                    packet.nextOffset > transfer.offset ||
                    transfer.awaitingResult
                ) {
                    fail("invalid_request", "Unexpected download acknowledgement.")
                }
                transfer.acked = packet.nextOffset
                transfer.touch()
                fillDownloadWindow(player, transfer)
            } catch (e: Exception) {
                val failure = if (e is FileFailure) e else FileFailure("io_error", "Download failed.")
                cancelTransfer(transfer, failure.code, notify = true, message = failure.message ?: "Download failed.")
            }
        }
    }

    /** Keeps up to [FILE_WINDOW_CHUNKS] chunks unacknowledged, then finishes once the client has acked every byte. */
    private fun fillDownloadWindow(
        player: BackendPlayer,
        transfer: DownloadTransfer,
    ) {
        while (!transfer.endOfFile && transfer.offset - transfer.acked < FILE_WINDOW_CHUNKS.toLong() * FILE_CHUNK_BYTES) {
            val buffer = ByteArray(FILE_CHUNK_BYTES)
            val read = transfer.input.read(buffer)
            if (read < 0) {
                transfer.endOfFile = true
                break
            }
            val bytes = buffer.copyOf(read)
            transfer.digest.update(bytes)
            val offset = transfer.offset
            transfer.offset += read
            replies.sendTransfer(
                player,
                FileChunkPacket("file_chunk", transfer.id, offset, Base64.getEncoder().encodeToString(bytes)),
                FileChunkPacket.serializer(),
            )
        }
        if (!transfer.endOfFile || transfer.acked != transfer.offset) return
        val attrs = Files.readAttributes(transfer.source, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (attrs.size() != transfer.size || attrs.lastModifiedTime().toMillis() != transfer.modifiedAt) {
            fail("conflict", "Source changed during download.")
        }
        transfer.input.close()
        transfer.awaitingResult = true
        replies.sendTransfer(
            player,
            FileFinishPacket("file_finish", transfer.id, transfer.size, transfer.digest.digest().toHex()),
            FileFinishPacket.serializer(),
        )
    }

    private fun handleDownloadResult(
        player: BackendPlayer,
        packet: FileTransferResultPacket,
    ) {
        val transfer = ownedTransfer(player, packet.transferId) as? DownloadTransfer ?: return
        if (packet.success && !transfer.awaitingResult) {
            cancelTransfer(transfer, "invalid_request", notify = true, message = "Unexpected download result.")
            return
        }
        if (packet.success) completeTransfer(transfer) else cancelTransfer(transfer, packet.code, notify = false)
    }

    private fun registerTransfer(transfer: ServerTransfer) {
        synchronized(lock) {
            if (transfers.size >= platform.config.files.maxConcurrentTransfers) fail("busy", "The server transfer limit is reached.")
            if (transfers.values.any { it.player.uuid == transfer.player.uuid && it::class == transfer::class }) {
                fail("busy", "A transfer in this direction is already active.")
            }
            transfers[transfer.id] = transfer
        }
    }

    private fun reserveUpload(
        player: BackendPlayer,
        size: Long,
        destinationDirectory: Path,
    ) {
        synchronized(lock) {
            if (transfers.size >= platform.config.files.maxConcurrentTransfers ||
                transfers.values.any { it.player.uuid == player.uuid && it is UploadTransfer }
            ) {
                fail("busy", "An upload slot is not available.")
            }
            val usable = Files.getFileStore(destinationDirectory).usableSpace
            if (size > usable - platform.config.files.reservedFreeBytes - reservedUploadBytes) {
                fail("insufficient_space", "Upload would exceed the server free-space reserve.")
            }
            reservedUploadBytes += size
        }
    }

    private fun releaseUpload(size: Long) {
        synchronized(lock) { reservedUploadBytes = (reservedUploadBytes - size).coerceAtLeast(0) }
    }

    private fun completeTransfer(transfer: ServerTransfer) {
        if (!transfer.closed.compareAndSet(false, true)) return
        transfers.remove(transfer.id)
        runCatching { transfer.close() }
        if (transfer is UploadTransfer) releaseUpload(transfer.size)
        transfer.executor.shutdown()
    }

    private fun requireActive(transfer: ServerTransfer) {
        if (transfer.closed.get() || !sessionManager.isActive(transfer.player.uuid)) {
            fail("cancelled", "Transfer session is no longer active.")
        }
    }

    private fun cancelTransfer(
        transfer: ServerTransfer,
        code: String,
        notify: Boolean,
        message: String = if (code == "timeout") "Transfer timed out." else "Transfer cancelled.",
    ) {
        if (!transfer.closed.compareAndSet(false, true)) return
        transfers.remove(transfer.id)
        runCatching { transfer.close() }
        if (transfer is UploadTransfer) {
            releaseUpload(transfer.size)
            runCatching { Files.deleteIfExists(transfer.temp) }
        }
        transfer.executor.shutdownNow()
        if (notify) {
            replies.sendTransfer(
                transfer.player,
                FileTransferResultPacket("file_transfer_result", transfer.id, false, code, message),
                FileTransferResultPacket.serializer(),
            )
        }
    }

    private fun ownedTransfer(
        player: BackendPlayer,
        id: String,
    ): ServerTransfer? = transfers[id]?.takeIf { it.player.uuid == player.uuid }

    private fun sendReady(
        transfer: ServerTransfer,
        direction: String,
        size: Long,
    ) = replies.sendData(
        transfer.player,
        FileTransferReadyPacket("file_transfer_ready", transfer.requestId, transfer.id, direction, size),
        FileTransferReadyPacket.serializer(),
    )

    private fun <T> decode(
        serializer: KSerializer<T>,
        data: String,
        player: BackendPlayer,
    ): T? =
        try {
            json.decodeFromString(serializer, data)
        } catch (e: Exception) {
            platform.logger.warning("Invalid file packet from ${player.name}: ${e.message}")
            errors.send(player, data, "invalid_request", "The server could not read this request.")
            null
        }

    private sealed class ServerTransfer(
        val id: String,
        val requestId: String,
        val player: BackendPlayer,
        val root: BackendFileRoot,
    ) {
        val executor: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "venus-transfer-$id").apply { isDaemon = true }
            }
        val closed = AtomicBoolean(false)

        @Volatile
        var lastActivity: Long = System.currentTimeMillis()

        fun touch() {
            lastActivity = System.currentTimeMillis()
        }

        abstract fun close()
    }

    private class UploadTransfer(
        id: String,
        requestId: String,
        player: BackendPlayer,
        root: BackendFileRoot,
        val target: Path,
        val temp: Path,
        val size: Long,
        val overwrite: Boolean,
        val expectedSha256: String?,
        val output: BufferedOutputStream,
    ) : ServerTransfer(id, requestId, player, root) {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var offset: Long = 0

        override fun close() = output.close()
    }

    private class DownloadTransfer(
        id: String,
        requestId: String,
        player: BackendPlayer,
        root: BackendFileRoot,
        val source: Path,
        val size: Long,
        val modifiedAt: Long,
        val input: BufferedInputStream,
    ) : ServerTransfer(id, requestId, player, root) {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var offset: Long = 0
        var acked: Long = 0
        var endOfFile = false

        @Volatile
        var awaitingResult: Boolean = false

        override fun close() = input.close()
    }
}
