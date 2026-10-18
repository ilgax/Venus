package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import kotlinx.serialization.json.Json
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

        try {
            when (BackendCommandRoute.fromPacketType(type)) {
                BackendCommandRoute.CONSOLE_CMD -> consoleHandler.handle(player, data)
                BackendCommandRoute.LOG_SUBSCRIBE -> logHandler.handleSubscribe(player, data)
                BackendCommandRoute.STAT_SUBSCRIBE -> statsHandler.handleSubscribe(player, data)
                BackendCommandRoute.STAT_GET -> statsHandler.handleGet(player, data)
                BackendCommandRoute.PLAYER_LIST_GET -> playersHandler.handleListGet(player, data)
                BackendCommandRoute.PLAYER_DETAIL_GET -> playersHandler.handleDetailGet(player, data)
                BackendCommandRoute.PLAYER_ACTION -> playersHandler.handleAction(player, data)
                BackendCommandRoute.FILE_ROOTS_GET -> filesHandler.handleRoots(player, data)
                BackendCommandRoute.FILE_ROOT_SAVE -> filesHandler.handleRootSave(player, data)
                BackendCommandRoute.FILE_LIST_GET -> filesHandler.handleList(player, data)
                BackendCommandRoute.FILE_ACTION -> filesHandler.handleAction(player, data)
                BackendCommandRoute.FILE_UPLOAD_START -> filesHandler.handleUploadStart(player, data)
                BackendCommandRoute.FILE_DOWNLOAD_START -> filesHandler.handleDownloadStart(player, data)
                null -> {
                    platform.logger.warning("${player.name} sent unknown cmd packet type: $type")
                    errors.send(player, data, "unsupported", "This server's Venus version doesn't support that request.")
                }
            }
        } catch (e: Exception) {
            platform.logger.warning("Unexpected error handling cmd packet ($type) from ${player.name}", e)
            errors.send(player, data, "server_error", "The server hit an error handling this request.")
        }
    }
}
