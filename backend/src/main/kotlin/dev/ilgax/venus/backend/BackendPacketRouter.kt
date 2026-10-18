package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ConsoleCmdPacket
import dev.ilgax.venus.protocol.ConsoleLogSubscribePacket
import dev.ilgax.venus.protocol.FileActionPacket
import dev.ilgax.venus.protocol.FileDownloadStartPacket
import dev.ilgax.venus.protocol.FileListGetPacket
import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.FileRootsGetPacket
import dev.ilgax.venus.protocol.FileUploadStartPacket
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerDetailGetPacket
import dev.ilgax.venus.protocol.PlayerListGetPacket
import dev.ilgax.venus.protocol.StatGetPacket
import dev.ilgax.venus.protocol.StatSubscribePacket
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class BackendCommandRoute(
    val packetType: String,
) {
    CONSOLE_CMD("console_cmd"),
    LOG_SUBSCRIBE("log_subscribe"),
    STAT_SUBSCRIBE("stat_subscribe"),
    STAT_GET("stat_get"),
    PLAYER_LIST_GET("player_list_get"),
    PLAYER_DETAIL_GET("player_detail_get"),
    PLAYER_ACTION("player_action"),
    FILE_ROOTS_GET("file_roots_get"),
    FILE_ROOT_SAVE("file_root_save"),
    FILE_LIST_GET("file_list_get"),
    FILE_ACTION("file_action"),
    FILE_UPLOAD_START("file_upload_start"),
    FILE_DOWNLOAD_START("file_download_start"),
    ;

    companion object {
        fun fromPacketType(packetType: String): BackendCommandRoute? = entries.firstOrNull { it.packetType == packetType }
    }
}

class BackendPacketRouter(
    private val platform: BackendPlatform,
    private val json: Json,
    private val consoleHandler: BackendConsoleHandler,
    private val statsHandler: BackendStatsHandler,
    private val logHandler: BackendLogHandler,
    private val playersHandler: BackendPlayersHandler,
    private val filesHandler: BackendFilesHandler,
    private val sessionManager: SessionManager,
    private val errors: BackendRequestErrors = BackendRequestErrors(platform, json),
) {
    fun handleCommand(
        player: BackendPlayer,
        data: String,
    ) {
        if (!sessionManager.isActive(player.uuid)) {
            platform.logger.warning("${player.name} sent cmd packet without active session - ignoring")
            return
        }

        val jsonElement =
            try {
                json.parseToJsonElement(data)
            } catch (e: Throwable) {
                platform.logger.warning("${player.name} sent malformed cmd packet: ${e.message}")
                return
            }
        val type =
            try {
                jsonElement.jsonObject["type"]?.jsonPrimitive?.content
            } catch (e: RuntimeException) {
                platform.logger.warning("${player.name} sent malformed cmd packet: ${e.message}")
                return
            } ?: run {
                platform.logger.warning("${player.name} sent cmd packet without type field")
                errors.send(player, data, "invalid_request", "The server could not read this request.")
                return
            }

        val fields = jsonElement.jsonObject
        try {
            when (BackendCommandRoute.fromPacketType(type)) {
                BackendCommandRoute.CONSOLE_CMD -> dispatch(player, type, fields, ConsoleCmdPacket.serializer(), consoleHandler::handle)
                BackendCommandRoute.LOG_SUBSCRIBE ->
                    dispatch(player, type, fields, ConsoleLogSubscribePacket.serializer(), logHandler::handleSubscribe)
                BackendCommandRoute.STAT_SUBSCRIBE ->
                    dispatch(player, type, fields, StatSubscribePacket.serializer(), statsHandler::handleSubscribe)
                BackendCommandRoute.STAT_GET -> dispatch(player, type, fields, StatGetPacket.serializer(), statsHandler::handleGet)
                BackendCommandRoute.PLAYER_LIST_GET ->
                    dispatch(player, type, fields, PlayerListGetPacket.serializer(), playersHandler::handleListGet)
                BackendCommandRoute.PLAYER_DETAIL_GET ->
                    dispatch(player, type, fields, PlayerDetailGetPacket.serializer(), playersHandler::handleDetailGet)
                BackendCommandRoute.PLAYER_ACTION ->
                    dispatch(player, type, fields, PlayerActionPacket.serializer(), playersHandler::handleAction)
                BackendCommandRoute.FILE_ROOTS_GET ->
                    dispatch(
                        player,
                        type,
                        fields,
                        FileRootsGetPacket.serializer(),
                        filesHandler::handleRoots,
                    )
                BackendCommandRoute.FILE_ROOT_SAVE ->
                    dispatch(player, type, fields, FileRootSavePacket.serializer(), filesHandler::handleRootSave)
                BackendCommandRoute.FILE_LIST_GET ->
                    dispatch(
                        player,
                        type,
                        fields,
                        FileListGetPacket.serializer(),
                        filesHandler::handleList,
                    )
                BackendCommandRoute.FILE_ACTION -> dispatch(player, type, fields, FileActionPacket.serializer(), filesHandler::handleAction)
                BackendCommandRoute.FILE_UPLOAD_START ->
                    dispatch(player, type, fields, FileUploadStartPacket.serializer(), filesHandler::handleUploadStart)
                BackendCommandRoute.FILE_DOWNLOAD_START ->
                    dispatch(player, type, fields, FileDownloadStartPacket.serializer(), filesHandler::handleDownloadStart)
                null -> {
                    platform.logger.warning("${player.name} sent unknown cmd packet type: $type")
                    errors.send(player, fields, "unsupported", "This server's Venus version doesn't support that request.")
                }
            }
        } catch (e: Exception) {
            platform.logger.warning("Unexpected error handling cmd packet ($type) from ${player.name}", e)
            errors.send(player, fields, "server_error", "The server hit an error handling this request.")
        }
    }

    /** Turns the already parsed [fields] into the route's packet once, so handlers never see raw JSON. */
    private fun <T> dispatch(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handle: (BackendPlayer, T) -> Unit,
    ) {
        val packet =
            try {
                json.decodeFromJsonElement(serializer, fields)
            } catch (e: Exception) {
                platform.logger.warning("${player.name} sent malformed $type packet: ${e.message}")
                errors.send(player, fields, "invalid_request", "The server could not read this request.")
                return
            }
        handle(player, packet)
    }
}
