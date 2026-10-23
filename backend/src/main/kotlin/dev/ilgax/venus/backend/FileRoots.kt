package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.FileRootsGetPacket
import dev.ilgax.venus.protocol.FileRootsPacket

/** Lists the configured file roots and saves root changes made from the panel. */
internal class FileRoots(
    private val platform: BackendPlatform,
    private val paths: FilePaths,
    private val replies: FileReplies,
    private val transfers: FileTransfers,
) {
    private val saveLock = Any()

    fun list(
        player: BackendPlayer,
        packet: FileRootsGetPacket,
    ) {
        val files = platform.config.files
        // Roots whose folder is missing are hidden, except from clients that manage roots and asked for them,
        // so root setup can fix or remove them.
        val includeUnavailable = files.clientSetup && packet.includeUnavailable
        val roots =
            platform.config.fileRoots().mapNotNull { configured ->
                val available = runCatching { paths.resolveRoot(configured) }.isSuccess
                // The built-in Backups root appears once the first backup made its folder.
                if (!available && (!includeUnavailable || configured !in files.roots)) return@mapNotNull null
                FileRootPacket(
                    configured.id,
                    configured.label,
                    configured.mode == BackendFileRootMode.READ_WRITE,
                    // The built-in Backups root isn't in the config, so root setup can't edit it.
                    configured.path.takeIf { files.clientSetup && configured in files.roots },
                    available,
                )
            }
        replies.sendData(player, FileRootsPacket("file_roots", packet.requestId, roots, files.clientSetup), FileRootsPacket.serializer())
    }

    fun save(
        player: BackendPlayer,
        packet: FileRootSavePacket,
    ) {
        try {
            if (!platform.config.files.clientSetup) {
                fail("setup_disabled", "File root setup from the panel is turned off in this server's config.")
            }
            val saved =
                synchronized(saveLock) {
                    platform.saveFileRoots { onDisk -> BackendFileRootSetup.apply(onDisk, packet, platform.serverDirectory) }
                }
            transfers.cancelOutside(platform.config.copy(files = platform.config.files.copy(roots = saved)).fileRoots())
            platform.logger.info("${player.name} ${if (packet.action == "remove") "removed" else "saved"} a Venus file root.")
            replies.sendSuccess(player, packet.requestId, "File roots saved.")
        } catch (e: FileRootSetupException) {
            replies.sendFailure(player, packet.requestId, FileFailure(e.code, e.message ?: "File root could not be saved."))
        } catch (e: FileFailure) {
            replies.sendFailure(player, packet.requestId, e)
        } catch (e: Exception) {
            platform.logger.warning("File root save failed for ${player.name}", e)
            replies.sendFailure(player, packet.requestId, FileFailure("io_error", "Could not save the server config."))
        }
    }
}
