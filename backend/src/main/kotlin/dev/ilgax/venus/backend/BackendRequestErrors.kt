package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_REASON_LENGTH
import dev.ilgax.venus.protocol.MAX_REQUEST_ID_LENGTH
import dev.ilgax.venus.protocol.RequestErrorPacket
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Tells a client its command failed, so it can stop waiting instead of hanging on a request the server dropped. */
class BackendRequestErrors(
    private val platform: BackendPlatform,
    private val json: Json,
) {
    /** Answers the raw command [data], reading its type and request id when they can be read at all. */
    fun send(
        player: BackendPlayer,
        data: String,
        reason: String,
        message: String,
    ) {
        send(player, runCatching { json.parseToJsonElement(data) as? JsonObject }.getOrNull(), reason, message)
    }

    /** Answers a command whose JSON is already parsed into [fields]. */
    fun send(
        player: BackendPlayer,
        fields: JsonObject?,
        reason: String,
        message: String,
    ) {
        val requestType = (fields?.get("type") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "unknown"
        val requestId = (fields?.get("request_id") as? JsonPrimitive)?.takeIf { it.isString }?.content
        send(player, requestType, requestId, reason, message)
    }

    fun send(
        player: BackendPlayer,
        requestType: String,
        requestId: String?,
        reason: String,
        message: String,
    ) {
        val packet =
            RequestErrorPacket(
                type = "request_error",
                requestType = requestType.take(MAX_REASON_LENGTH),
                requestId = requestId?.takeIf { it.isNotBlank() && it.length <= MAX_REQUEST_ID_LENGTH },
                reason = reason,
                message = message.take(MAX_ACTION_MESSAGE_LENGTH),
            )
        platform.sendData(player, json.encodeToString(RequestErrorPacket.serializer(), packet))
    }
}
