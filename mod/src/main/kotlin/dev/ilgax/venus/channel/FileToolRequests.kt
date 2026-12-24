package dev.ilgax.venus.channel

import dev.ilgax.venus.protocol.FileSearchPacket
import dev.ilgax.venus.protocol.FileTaskCancelPacket
import dev.ilgax.venus.protocol.FileTaskStartPacket
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.state.FileTaskRequest
import kotlinx.serialization.json.Json
import java.util.UUID

/** The Files page's copy, move, zip, unzip, delete and search requests. */
class FileToolRequests(
    private val json: Json,
    private val send: (String) -> Unit,
) {
    fun start(request: FileTaskRequest): String {
        val requestId = UUID.randomUUID().toString()
        val data =
            json.encodeToString(
                FileTaskStartPacket.serializer(),
                FileTaskStartPacket(
                    "file_task_start",
                    requestId,
                    request.operation,
                    request.rootId,
                    request.paths,
                    request.destinationRootId,
                    request.destination,
                    request.resolutions,
                    request.resolveAll,
                ),
            )
        require(data.toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE) { "Too many long names at once. Pick fewer." }
        send(data)
        return requestId
    }

    fun cancel(requestId: String) {
        send(json.encodeToString(FileTaskCancelPacket.serializer(), FileTaskCancelPacket("file_task_cancel", requestId)))
    }

    fun search(
        rootId: String,
        path: String,
        query: String,
        mode: String,
    ): String {
        val requestId = UUID.randomUUID().toString()
        send(
            json.encodeToString(
                FileSearchPacket.serializer(),
                FileSearchPacket("file_search", requestId, rootId, path, query, mode),
            ),
        )
        return requestId
    }
}
