package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FileActionResultPacket
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Sends file packets: results on the data channel on the next tick, transfer packets right away. */
internal class FileReplies(
    private val platform: BackendPlatform,
    private val json: Json,
) {
    fun <T> sendData(
        player: BackendPlayer,
        packet: T,
        serializer: KSerializer<T>,
    ) {
        val data = json.encodeToString(serializer, packet)
        platform.scheduler.runLater(0) { platform.sendData(player, data) }
    }

    fun <T> sendTransfer(
        player: BackendPlayer,
        packet: T,
        serializer: KSerializer<T>,
    ) {
        // Sent straight from the calling thread instead of waiting for the next tick: both platforms hand the
        // packet to the connection, which is thread-safe, and waiting a tick per chunk capped transfer speed.
        platform.sendTransfer(player, json.encodeToString(serializer, packet))
    }

    fun sendFailure(
        player: BackendPlayer,
        requestId: String,
        failure: FileFailure,
    ) = sendData(
        player,
        FileActionResultPacket("file_action_result", requestId, false, failure.code, failure.message ?: "File request failed."),
        FileActionResultPacket.serializer(),
    )

    fun sendSuccess(
        player: BackendPlayer,
        requestId: String,
        message: String,
    ) = sendData(
        player,
        FileActionResultPacket("file_action_result", requestId, true, "ok", message),
        FileActionResultPacket.serializer(),
    )

    fun <T> encodedSize(
        value: T,
        serializer: KSerializer<T>,
    ): Int = json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8).size
}
