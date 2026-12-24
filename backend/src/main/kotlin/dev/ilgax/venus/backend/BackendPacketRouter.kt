package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.AccessDecisionPacket
import dev.ilgax.venus.protocol.AccessKeysGetPacket
import dev.ilgax.venus.protocol.AccessRequestsGetPacket
import dev.ilgax.venus.protocol.AccessRevokePacket
import dev.ilgax.venus.protocol.ActivityGetPacket
import dev.ilgax.venus.protocol.AddonActionPacket
import dev.ilgax.venus.protocol.AddonInfoGetPacket
import dev.ilgax.venus.protocol.AddonInstalledGetPacket
import dev.ilgax.venus.protocol.AddonSearchPacket
import dev.ilgax.venus.protocol.AddonVersionsGetPacket
import dev.ilgax.venus.protocol.AlertSubscribePacket
import dev.ilgax.venus.protocol.BackupActionPacket
import dev.ilgax.venus.protocol.BackupRestorePreviewPacket
import dev.ilgax.venus.protocol.BackupSettingsSavePacket
import dev.ilgax.venus.protocol.BackupStatusGetPacket
import dev.ilgax.venus.protocol.ChatSendPacket
import dev.ilgax.venus.protocol.ChatSubscribePacket
import dev.ilgax.venus.protocol.CommandCompletePacket
import dev.ilgax.venus.protocol.ConfigFilesGetPacket
import dev.ilgax.venus.protocol.ConfigReadPacket
import dev.ilgax.venus.protocol.ConfigSavePacket
import dev.ilgax.venus.protocol.ConsoleCmdPacket
import dev.ilgax.venus.protocol.ConsoleLogSubscribePacket
import dev.ilgax.venus.protocol.EventBlockDeletePacket
import dev.ilgax.venus.protocol.EventBlockSavePacket
import dev.ilgax.venus.protocol.EventBlocksGetPacket
import dev.ilgax.venus.protocol.EventHistoryGetPacket
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventRulesGetPacket
import dev.ilgax.venus.protocol.FileActionPacket
import dev.ilgax.venus.protocol.FileDownloadStartPacket
import dev.ilgax.venus.protocol.FileListGetPacket
import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.FileRootsGetPacket
import dev.ilgax.venus.protocol.FileSearchPacket
import dev.ilgax.venus.protocol.FileTaskCancelPacket
import dev.ilgax.venus.protocol.FileTaskStartPacket
import dev.ilgax.venus.protocol.FileUploadStartPacket
import dev.ilgax.venus.protocol.IpBanPacket
import dev.ilgax.venus.protocol.LogCancelPacket
import dev.ilgax.venus.protocol.LogFilesGetPacket
import dev.ilgax.venus.protocol.LogReadPacket
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerAddPacket
import dev.ilgax.venus.protocol.PlayerDetailGetPacket
import dev.ilgax.venus.protocol.PlayerListGetPacket
import dev.ilgax.venus.protocol.ProfilerActionPacket
import dev.ilgax.venus.protocol.ProfilerStatusGetPacket
import dev.ilgax.venus.protocol.ServerListGetPacket
import dev.ilgax.venus.protocol.ServerSettingsGetPacket
import dev.ilgax.venus.protocol.ServerSettingsSavePacket
import dev.ilgax.venus.protocol.StatGetPacket
import dev.ilgax.venus.protocol.StatHistoryGetPacket
import dev.ilgax.venus.protocol.StatSubscribePacket
import dev.ilgax.venus.protocol.WhitelistSetPacket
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
    PLAYER_ADD("player_add"),
    FILE_ROOTS_GET("file_roots_get"),
    FILE_ROOT_SAVE("file_root_save"),
    FILE_LIST_GET("file_list_get"),
    FILE_ACTION("file_action"),
    FILE_UPLOAD_START("file_upload_start"),
    FILE_DOWNLOAD_START("file_download_start"),
    ADDON_INFO_GET("addon_info_get"),
    ADDON_SEARCH("addon_search"),
    ADDON_VERSIONS_GET("addon_versions_get"),
    ADDON_INSTALLED_GET("addon_installed_get"),
    ADDON_ACTION("addon_action"),
    EVENT_RULES_GET("event_rules_get"),
    EVENT_RULE_SAVE("event_rule_save"),
    EVENT_RULE_ACTION("event_rule_action"),
    EVENT_HISTORY_GET("event_history_get"),
    EVENT_BLOCKS_GET("event_blocks_get"),
    EVENT_BLOCK_SAVE("event_block_save"),
    EVENT_BLOCK_DELETE("event_block_delete"),
    PROFILER_STATUS_GET("profiler_status_get"),
    PROFILER_ACTION("profiler_action"),
    BACKUP_STATUS_GET("backup_status_get"),
    BACKUP_SETTINGS_SAVE("backup_settings_save"),
    BACKUP_ACTION("backup_action"),
    BACKUP_RESTORE_PREVIEW("backup_restore_preview"),
    SERVER_SETTINGS_GET("server_settings_get"),
    SERVER_SETTINGS_SAVE("server_settings_save"),
    CONFIG_FILES_GET("config_files_get"),
    CONFIG_READ("config_read"),
    CONFIG_SAVE("config_save"),
    ACTIVITY_GET("activity_get"),
    COMMAND_COMPLETE("command_complete"),
    ACCESS_REQUESTS_GET("access_requests_get"),
    ACCESS_DECIDE("access_decide"),
    SERVER_LIST_GET("server_list_get"),
    WHITELIST_SET("whitelist_set"),
    IP_BAN("ip_ban"),
    ACCESS_KEYS_GET("access_keys_get"),
    ACCESS_REVOKE("access_revoke"),
    ALERT_SUBSCRIBE("alert_subscribe"),
    STAT_HISTORY_GET("stat_history_get"),
    CHAT_SUBSCRIBE("chat_subscribe"),
    CHAT_SEND("chat_send"),
    SERVER_LOGS_GET("server_logs_get"),
    SERVER_LOG_READ("server_log_read"),
    SERVER_LOG_CANCEL("server_log_cancel"),
    FILE_TASK_START("file_task_start"),
    FILE_TASK_CANCEL("file_task_cancel"),
    FILE_SEARCH("file_search"),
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
    private val addonsHandler: BackendAddonsHandler? = null,
    private val eventsHandler: BackendEventsHandler? = null,
    private val profilerHandler: BackendProfilerHandler? = null,
    private val backupsHandler: BackendBackupsHandler? = null,
    private val serverSettingsHandler: BackendServerSettingsHandler? = null,
    private val configFilesHandler: BackendConfigFilesHandler? = null,
    private val activityHandler: BackendActivityHandler? = null,
    private val activityLog: BackendActivityLog? = null,
    private val errors: BackendRequestErrors = BackendRequestErrors(platform, json),
    private val accessHandler: BackendAccessHandler? = null,
    private val listsHandler: BackendServerListsHandler? = null,
    private val accessKeysHandler: BackendAccessKeysHandler? = null,
    private val alertsHandler: BackendAlertsHandler? = null,
    private val statHistoryHandler: BackendStatHistoryHandler? = null,
    private val chatHandler: BackendChatHandler? = null,
    private val serverLogsHandler: BackendServerLogsHandler? = null,
) {
    private val summaries =
        BackendActivitySummaries(platform, { id -> eventsHandler?.blockName(id) }) { id -> eventsHandler?.ruleName(id) }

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
                BackendCommandRoute.COMMAND_COMPLETE ->
                    dispatch(player, type, fields, CommandCompletePacket.serializer(), consoleHandler::complete)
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
                BackendCommandRoute.PLAYER_ADD ->
                    dispatch(player, type, fields, PlayerAddPacket.serializer(), playersHandler::handleAdd)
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
                BackendCommandRoute.ADDON_INFO_GET -> addon(player, type, fields, AddonInfoGetPacket.serializer()) { it::handleInfo }
                BackendCommandRoute.ADDON_SEARCH -> addon(player, type, fields, AddonSearchPacket.serializer()) { it::handleSearch }
                BackendCommandRoute.ADDON_VERSIONS_GET ->
                    addon(player, type, fields, AddonVersionsGetPacket.serializer()) { it::handleVersions }
                BackendCommandRoute.ADDON_INSTALLED_GET ->
                    addon(player, type, fields, AddonInstalledGetPacket.serializer()) { it::handleInstalled }
                BackendCommandRoute.ADDON_ACTION -> addon(player, type, fields, AddonActionPacket.serializer()) { it::handleAction }
                BackendCommandRoute.EVENT_RULES_GET -> event(player, type, fields, EventRulesGetPacket.serializer()) { it::handleRulesGet }
                BackendCommandRoute.EVENT_RULE_SAVE -> event(player, type, fields, EventRuleSavePacket.serializer()) { it::handleSave }
                BackendCommandRoute.EVENT_RULE_ACTION ->
                    event(player, type, fields, EventRuleActionPacket.serializer()) { it::handleAction }
                BackendCommandRoute.EVENT_HISTORY_GET ->
                    event(player, type, fields, EventHistoryGetPacket.serializer()) { it::handleHistoryGet }
                BackendCommandRoute.EVENT_BLOCKS_GET ->
                    event(
                        player,
                        type,
                        fields,
                        EventBlocksGetPacket.serializer(),
                    ) { it::handleBlocksGet }
                BackendCommandRoute.EVENT_BLOCK_SAVE ->
                    event(
                        player,
                        type,
                        fields,
                        EventBlockSavePacket.serializer(),
                    ) { it::handleBlockSave }
                BackendCommandRoute.EVENT_BLOCK_DELETE ->
                    event(player, type, fields, EventBlockDeletePacket.serializer()) { it::handleBlockDelete }
                BackendCommandRoute.PROFILER_STATUS_GET ->
                    profiler(player, type, fields, ProfilerStatusGetPacket.serializer()) { it::handleStatusGet }
                BackendCommandRoute.PROFILER_ACTION ->
                    profiler(player, type, fields, ProfilerActionPacket.serializer()) { it::handleAction }
                BackendCommandRoute.BACKUP_STATUS_GET ->
                    backup(
                        player,
                        type,
                        fields,
                        BackupStatusGetPacket.serializer(),
                    ) { it::handleStatusGet }
                BackendCommandRoute.BACKUP_SETTINGS_SAVE ->
                    backup(player, type, fields, BackupSettingsSavePacket.serializer()) { it::handleSettingsSave }
                BackendCommandRoute.BACKUP_ACTION -> backup(player, type, fields, BackupActionPacket.serializer()) { it::handleAction }
                BackendCommandRoute.BACKUP_RESTORE_PREVIEW ->
                    backup(player, type, fields, BackupRestorePreviewPacket.serializer()) { it::handleRestorePreview }
                BackendCommandRoute.SERVER_SETTINGS_GET ->
                    serverSettings(player, type, fields, ServerSettingsGetPacket.serializer()) { it::handleGet }
                BackendCommandRoute.SERVER_SETTINGS_SAVE ->
                    serverSettings(player, type, fields, ServerSettingsSavePacket.serializer()) { it::handleSave }
                BackendCommandRoute.CONFIG_FILES_GET ->
                    configFiles(
                        player,
                        type,
                        fields,
                        ConfigFilesGetPacket.serializer(),
                    ) { it::handleList }
                BackendCommandRoute.CONFIG_READ -> configFiles(player, type, fields, ConfigReadPacket.serializer()) { it::handleRead }
                BackendCommandRoute.CONFIG_SAVE -> configFiles(player, type, fields, ConfigSavePacket.serializer()) { it::handleSave }
                BackendCommandRoute.ACTIVITY_GET -> activity(player, type, fields, ActivityGetPacket.serializer()) { it::handleGet }
                BackendCommandRoute.ACCESS_REQUESTS_GET ->
                    access(player, type, fields, AccessRequestsGetPacket.serializer()) { it::handleGet }
                BackendCommandRoute.ACCESS_DECIDE -> access(player, type, fields, AccessDecisionPacket.serializer()) { it::handleDecide }
                BackendCommandRoute.SERVER_LIST_GET -> lists(player, type, fields, ServerListGetPacket.serializer()) { it::handleGet }
                BackendCommandRoute.WHITELIST_SET ->
                    lists(player, type, fields, WhitelistSetPacket.serializer()) { it::handleWhitelistSet }
                BackendCommandRoute.IP_BAN -> lists(player, type, fields, IpBanPacket.serializer()) { it::handleIpBan }
                BackendCommandRoute.ACCESS_KEYS_GET ->
                    accessKeys(player, type, fields, AccessKeysGetPacket.serializer()) { it::handleGet }
                BackendCommandRoute.ACCESS_REVOKE ->
                    accessKeys(player, type, fields, AccessRevokePacket.serializer()) { it::handleRevoke }
                BackendCommandRoute.ALERT_SUBSCRIBE ->
                    alerts(player, type, fields, AlertSubscribePacket.serializer()) { it::handleSubscribe }
                BackendCommandRoute.STAT_HISTORY_GET -> statHistory(player, type, fields)
                BackendCommandRoute.CHAT_SUBSCRIBE -> chat(player, type, fields, ChatSubscribePacket.serializer()) { it::handleSubscribe }
                BackendCommandRoute.CHAT_SEND -> chat(player, type, fields, ChatSendPacket.serializer()) { it::handleSend }
                BackendCommandRoute.SERVER_LOGS_GET ->
                    serverLogs(player, type, fields, LogFilesGetPacket.serializer()) { it::handleList }
                BackendCommandRoute.SERVER_LOG_READ -> serverLogs(player, type, fields, LogReadPacket.serializer()) { it::handleRead }
                BackendCommandRoute.SERVER_LOG_CANCEL ->
                    serverLogs(player, type, fields, LogCancelPacket.serializer()) { it::handleCancel }
                BackendCommandRoute.FILE_TASK_START ->
                    dispatch(player, type, fields, FileTaskStartPacket.serializer(), filesHandler::handleTaskStart)
                BackendCommandRoute.FILE_TASK_CANCEL ->
                    dispatch(player, type, fields, FileTaskCancelPacket.serializer(), filesHandler::handleTaskCancel)
                BackendCommandRoute.FILE_SEARCH ->
                    dispatch(player, type, fields, FileSearchPacket.serializer(), filesHandler::handleSearch)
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

    /** Like [dispatch] for the Plugins / Mods page, which a server without a plugins or mods folder doesn't offer. */
    private fun <T> addon(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendAddonsHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val addons = addonsHandler
        if (addons == null) {
            errors.send(player, fields, "unsupported", "This server can't manage plugins or mods.")
            return
        }
        dispatch(player, type, fields, serializer, handler(addons))
    }

    /** Like [dispatch] for the Events page. */
    private fun <T> event(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendEventsHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val events = eventsHandler
        if (events == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't have the Events page.")
            return
        }
        dispatch(player, type, fields, serializer, handler(events))
    }

    /** Like [dispatch] for the Profiler page. */
    private fun <T> profiler(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendProfilerHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val profiler = profilerHandler
        if (profiler == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't have the Profiler page.")
            return
        }
        dispatch(player, type, fields, serializer, handler(profiler))
    }

    /** Like [dispatch] for the Backups page. */
    private fun <T> backup(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendBackupsHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val backups = backupsHandler
        if (backups == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't have the Backups page.")
            return
        }
        dispatch(player, type, fields, serializer, handler(backups))
    }

    /** Like [dispatch] for the Server Settings page. */
    private fun <T> serverSettings(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendServerSettingsHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val settings = serverSettingsHandler
        if (settings == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't have the Server Settings page.")
            return
        }
        dispatch(player, type, fields, serializer, handler(settings))
    }

    /** Like [dispatch] for the Plugins / Mods tab of Server Settings. */
    private fun <T> configFiles(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendConfigFilesHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val configs = configFilesHandler
        if (configs == null) {
            errors.send(player, fields, "unsupported", "This server's Venus can't edit plugin or mod configs.")
            return
        }
        dispatch(player, type, fields, serializer, handler(configs))
    }

    /** Like [dispatch] for the Activity page. */
    private fun <T> activity(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendActivityHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val activity = activityHandler
        if (activity == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't have the Activity page.")
            return
        }
        dispatch(player, type, fields, serializer, handler(activity))
    }

    /** Like [dispatch] for the Access page. */
    private fun <T> access(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendAccessHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val access = accessHandler
        if (access == null) {
            errors.send(player, fields, "unsupported", "This server's Venus can't answer access requests from the panel.")
            return
        }
        dispatch(player, type, fields, serializer, handler(access))
    }

    /** Like [dispatch] for the Whitelist, Operators and Bans tabs. */
    private fun <T> lists(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendServerListsHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val lists = listsHandler
        if (lists == null) {
            errors.send(player, fields, "unsupported", "This server's Venus can't manage player lists.")
            return
        }
        dispatch(player, type, fields, serializer, handler(lists))
    }

    /** Like [dispatch] for the approved keys on the Access page. */
    private fun <T> accessKeys(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendAccessKeysHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val keys = accessKeysHandler
        if (keys == null) {
            errors.send(player, fields, "unsupported", "This server's Venus can't manage keys from the panel.")
            return
        }
        dispatch(player, type, fields, serializer, handler(keys))
    }

    /** Like [dispatch] for alert subscriptions. */
    private fun <T> alerts(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendAlertsHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val alerts = alertsHandler
        if (alerts == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't send alerts.")
            return
        }
        dispatch(player, type, fields, serializer, handler(alerts))
    }

    /** Like [dispatch] for the Dashboard's longer trend ranges. */
    private fun statHistory(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
    ) {
        val history = statHistoryHandler
        if (history == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't record stats history.")
            return
        }
        dispatch(player, type, fields, StatHistoryGetPacket.serializer(), history::handleGet)
    }

    /** Like [dispatch] for the Console page's Chat tab. */
    private fun <T> chat(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendChatHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val chat = chatHandler
        if (chat == null) {
            errors.send(player, fields, "unsupported", "This server's Venus doesn't have Chat.")
            return
        }
        dispatch(player, type, fields, serializer, handler(chat))
    }

    /** Like [dispatch] for the Console page's Logs tab. */
    private fun <T> serverLogs(
        player: BackendPlayer,
        type: String,
        fields: JsonObject,
        serializer: KSerializer<T>,
        handler: (BackendServerLogsHandler) -> (BackendPlayer, T) -> Unit,
    ) {
        val logs = serverLogsHandler
        if (logs == null) {
            errors.send(player, fields, "unsupported", "This server's Venus can't show log files.")
            return
        }
        dispatch(player, type, fields, serializer, handler(logs))
    }

    /** Writes the activity line for a decoded packet; reading routes have none. Logging must never stop a request. */
    private fun <T> recordActivity(
        player: BackendPlayer,
        type: String,
        packet: T,
    ) {
        val log = activityLog ?: return
        try {
            val summary = summaries.summarize(player, type, packet as Any) ?: return
            log.record(player, summary.category, summary.text)
        } catch (e: Exception) {
            platform.logger.warning("Could not log activity for ${player.name} ($type)", e)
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
        recordActivity(player, type, packet)
        handle(player, packet)
    }
}
