package dev.ilgax.venus.channel

import dev.ilgax.venus.client.ui.core.AlertSettings
import dev.ilgax.venus.protocol.AccessKeysPacket
import dev.ilgax.venus.protocol.AccessRequestsPacket
import dev.ilgax.venus.protocol.AccessResultPacket
import dev.ilgax.venus.protocol.ActivityListPacket
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonErrorPacket
import dev.ilgax.venus.protocol.AddonInfoGetPacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledGetPacket
import dev.ilgax.venus.protocol.AddonInstalledPacket
import dev.ilgax.venus.protocol.AddonSearchResultPacket
import dev.ilgax.venus.protocol.AddonVersionsPacket
import dev.ilgax.venus.protocol.AlertPacket
import dev.ilgax.venus.protocol.AlertSubscribePacket
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.BackupStatusPacket
import dev.ilgax.venus.protocol.ChatMessagesPacket
import dev.ilgax.venus.protocol.ChatResultPacket
import dev.ilgax.venus.protocol.CmdResponsePacket
import dev.ilgax.venus.protocol.CommandCompletionsPacket
import dev.ilgax.venus.protocol.ConfigContentPacket
import dev.ilgax.venus.protocol.ConfigFilesPacket
import dev.ilgax.venus.protocol.ConfigResultPacket
import dev.ilgax.venus.protocol.ConsoleLogPacket
import dev.ilgax.venus.protocol.ErrorPacket
import dev.ilgax.venus.protocol.EventBlocksGetPacket
import dev.ilgax.venus.protocol.EventBlocksPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRulesGetPacket
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.protocol.FileSearchResultPacket
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.protocol.FileTransferReadyPacket
import dev.ilgax.venus.protocol.LogFilesPacket
import dev.ilgax.venus.protocol.LogPagePacket
import dev.ilgax.venus.protocol.LogSanitizer
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetailPacket
import dev.ilgax.venus.protocol.PlayerListGetPacket
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.protocol.ProfilerStatusPacket
import dev.ilgax.venus.protocol.ReadyPacket
import dev.ilgax.venus.protocol.RequestErrorPacket
import dev.ilgax.venus.protocol.ServerListPacket
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsResultPacket
import dev.ilgax.venus.protocol.StatHistoryPacket
import dev.ilgax.venus.protocol.StatSubscribePacket
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.AccessKeysState
import dev.ilgax.venus.state.AccessState
import dev.ilgax.venus.state.ActivityState
import dev.ilgax.venus.state.AddonState
import dev.ilgax.venus.state.AlertState
import dev.ilgax.venus.state.BackupState
import dev.ilgax.venus.state.ChatState
import dev.ilgax.venus.state.ConfigState
import dev.ilgax.venus.state.EventState
import dev.ilgax.venus.state.ProfilerState
import dev.ilgax.venus.state.ServerListState
import dev.ilgax.venus.state.ServerLogState
import dev.ilgax.venus.state.ServerSettingsState
import dev.ilgax.venus.state.SessionState
import dev.ilgax.venus.state.SessionState.HandshakeState
import dev.ilgax.venus.state.StatHistoryState
import dev.ilgax.venus.state.fileToolsFeed
import dev.ilgax.venus.transfer.ClientFileTransferManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

class PacketHandler(
    private val json: Json,
    private val sendCommand: (String) -> Unit,
    private val log: (String) -> Unit = ::println,
    private val showAuthSuccess: () -> Unit = {},
    private val showAuthFailure: (String) -> Unit = {},
) {
    private var fileTransfers: ClientFileTransferManager? = null

    fun attachFileTransfers(manager: ClientFileTransferManager): PacketHandler = apply { fileTransfers = manager }

    fun handleReady(data: String) {
        val packet =
            try {
                json.decodeFromString(ReadyPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid ready packet - ${e.message}")
                return
            }
        if (packet.type != "ready") {
            log("Venus: unexpected ready packet type: ${packet.type}")
            return
        }
        if (SessionState.handshakeState != HandshakeState.EXPECTING_READY) {
            log("Venus: unexpected ready packet - not expecting handshake completion")
            return
        }

        SessionState.markActive()
        showAuthSuccess()
        log("Venus: session ready")
        sendCommand(statSubscribeJson(json))
        if (SessionState.serverProtocol.supports(VenusProtocol.ALERTS)) {
            sendCommand(alertSubscribeJson(json, AlertSettings.tpsThreshold))
        }
        // Says whether this server runs plugins or mods, which the menu and Ctrl+K name the page after.
        val requestId = UUID.randomUUID().toString()
        AddonState.beginInfo(requestId)
        sendCommand(json.encodeToString(AddonInfoGetPacket.serializer(), AddonInfoGetPacket("addon_info_get", requestId)))
    }

    fun handleData(data: String) {
        if (SessionState.handshakeState != HandshakeState.ACTIVE) {
            log("Venus: ignored data packet before active session")
            return
        }
        val type =
            try {
                json
                    .parseToJsonElement(data)
                    .jsonObject["type"]
                    ?.jsonPrimitive
                    ?.content
            } catch (e: Exception) {
                log("Venus: invalid data packet - ${e.message}")
                return
            }
        when (type) {
            "stats" -> handleStats(data)
            "console_log" -> handleConsoleLog(data)
            "cmd_response" -> handleCommandResponse(data)
            "command_completions" -> handleCompletions(data)
            "player_action_result" -> handlePlayerActionResult(data)
            "player_list" -> handlePlayerList(data)
            "player_detail" -> handlePlayerDetail(data)
            "file_roots" -> handleFileRoots(data)
            "file_list" -> handleFileList(data)
            "file_action_result" -> handleFileActionResult(data)
            "file_transfer_ready" -> handleFileTransferReady(data)
            "file_task" -> decodeInto(data, FileTaskPacket.serializer(), fileToolsFeed::updateTask)
            "file_search_result" -> decodeInto(data, FileSearchResultPacket.serializer(), fileToolsFeed::addSearch)
            "addon_info" -> decodeInto(data, AddonInfoPacket.serializer(), AddonState::updateInfo)
            "addon_search_result" -> decodeInto(data, AddonSearchResultPacket.serializer(), AddonState::updateSearch)
            "addon_versions" -> decodeInto(data, AddonVersionsPacket.serializer(), AddonState::updateVersions)
            "addon_installed" -> decodeInto(data, AddonInstalledPacket.serializer(), ::handleAddonInstalled)
            "addon_action_result" -> decodeInto(data, AddonActionResultPacket.serializer(), AddonState::updateActionResult)
            "addon_error" -> decodeInto(data, AddonErrorPacket.serializer(), AddonState::updateError)
            "event_rules" -> decodeInto(data, EventRulesPacket.serializer(), ::handleEventRules)
            "event_blocks" -> decodeInto(data, EventBlocksPacket.serializer(), ::handleEventBlocks)
            "event_result" -> decodeInto(data, EventResultPacket.serializer(), EventState::updateResult)
            "event_history" -> decodeInto(data, EventHistoryPacket.serializer(), EventState::updateHistory)
            "profiler_status" -> decodeInto(data, ProfilerStatusPacket.serializer(), ProfilerState::updateStatus)
            "profiler_result" -> decodeInto(data, ProfilerResultPacket.serializer(), ProfilerState::updateResult)
            "backup_status" -> decodeInto(data, BackupStatusPacket.serializer(), BackupState::updateStatus)
            "backup_result" -> decodeInto(data, BackupResultPacket.serializer(), BackupState::updateResult)
            "backup_restore_info" -> decodeInto(data, BackupRestoreInfoPacket.serializer(), BackupState::updateRestorePreview)
            "stat_history" -> decodeInto(data, StatHistoryPacket.serializer(), StatHistoryState::update)
            "activity_list" -> decodeInto(data, ActivityListPacket.serializer(), ActivityState::update)
            "access_requests" -> decodeInto(data, AccessRequestsPacket.serializer(), ::handleAccessRequests)
            "access_keys" -> decodeInto(data, AccessKeysPacket.serializer(), AccessKeysState::update)
            "alert" -> decodeInto(data, AlertPacket.serializer(), AlertState::onAlert)
            "access_result" -> decodeInto(data, AccessResultPacket.serializer(), AccessState::updateResult)
            "server_settings" -> decodeInto(data, ServerSettingsPacket.serializer(), ServerSettingsState::updateStatus)
            "server_settings_result" -> decodeInto(data, ServerSettingsResultPacket.serializer(), ServerSettingsState::updateResult)
            "config_files" -> decodeInto(data, ConfigFilesPacket.serializer(), ConfigState::updateFiles)
            "config_content" -> decodeInto(data, ConfigContentPacket.serializer(), ConfigState::updateContent)
            "config_result" -> decodeInto(data, ConfigResultPacket.serializer(), ConfigState::updateResult)
            "server_list" -> decodeInto(data, ServerListPacket.serializer(), ServerListState::update)
            "chat_messages" -> decodeInto(data, ChatMessagesPacket.serializer(), ChatState::update)
            "chat_result" -> decodeInto(data, ChatResultPacket.serializer(), ChatState::updateResult)
            "server_logs" -> decodeInto(data, LogFilesPacket.serializer(), ServerLogState::updateFiles)
            "server_log_page" -> decodeInto(data, LogPagePacket.serializer(), ServerLogState::updatePage)
            "request_error" -> handleRequestError(data)
            else -> log("Venus: unexpected data packet type: $type")
        }
    }

    fun handleError(data: String) {
        val packet =
            try {
                json.decodeFromString(ErrorPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid error packet - ${e.message}")
                return
            }
        if (packet.type != "error") {
            log("Venus: unexpected error packet type: ${packet.type}")
            return
        }
        val sanitizedReason = LogSanitizer.sanitize(packet.reason)
        SessionState.markIdle()
        SessionState.signInError =
            if (sanitizedReason == "auth_max_users") {
                "This server's key list is full. Ask a server admin."
            } else {
                authFailureMessage(sanitizedReason)
            }
        showAuthFailure(authFailureMessage(sanitizedReason))
        log("Venus: auth failed - $sanitizedReason")
    }

    private fun handleStats(data: String) {
        val packet =
            try {
                json.decodeFromString(StatsPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid stats packet - ${e.message}")
                return
            }
        SessionState.updateStats(packet)
    }

    private fun handleCommandResponse(data: String) {
        val packet =
            try {
                json.decodeFromString(CmdResponsePacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid cmd_response packet - ${e.message}")
                return
            }
        SessionState.addCommandResponse(packet)
    }

    private fun handleCompletions(data: String) {
        val packet =
            try {
                json.decodeFromString(CommandCompletionsPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid command_completions packet - ${e.message}")
                return
            }
        SessionState.commandCompletions = packet
    }

    private fun handleConsoleLog(data: String) {
        val packet =
            try {
                json.decodeFromString(ConsoleLogPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid console_log packet - ${e.message}")
                return
            }
        SessionState.addConsoleLines(packet.lines)
    }

    private fun handlePlayerList(data: String) {
        val packet =
            try {
                json.decodeFromString(PlayerListPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid player_list packet - ${e.message}")
                return
            }
        SessionState.mergePlayerList(packet)?.let { cursor ->
            sendPlayerListRequest(packet.requestId, cursor)
        }
    }

    private fun handlePlayerDetail(data: String) {
        val packet =
            try {
                json.decodeFromString(PlayerDetailPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid player_detail packet - ${e.message}")
                return
            }
        SessionState.updatePlayerDetail(packet.player)
    }

    private fun handlePlayerActionResult(data: String) {
        val packet =
            try {
                json.decodeFromString(PlayerActionResultPacket.serializer(), data)
            } catch (e: Exception) {
                log("Venus: invalid player_action_result packet - ${e.message}")
                return
            }
        SessionState.updatePlayerActionResult(packet)
        if (packet.success) {
            val requestId = UUID.randomUUID().toString()
            SessionState.beginPlayerListRequest(requestId)
            sendPlayerListRequest(requestId, null)
        }
    }

    private fun sendPlayerListRequest(
        requestId: String,
        cursor: String?,
    ) {
        sendCommand(
            json.encodeToString(
                PlayerListGetPacket.serializer(),
                PlayerListGetPacket("player_list_get", requestId, cursor),
            ),
        )
    }

    private fun handleFileRoots(data: String) {
        runCatching { json.decodeFromString(FileRootsPacket.serializer(), data) }
            .onSuccess(SessionState::updateFileRoots)
            .onFailure { log("Venus: invalid file_roots packet - ${it.message}") }
    }

    private fun handleFileList(data: String) {
        runCatching { json.decodeFromString(FileListPacket.serializer(), data) }
            .onSuccess(SessionState::updateFileList)
            .onFailure { log("Venus: invalid file_list packet - ${it.message}") }
    }

    private fun handleFileActionResult(data: String) {
        runCatching { json.decodeFromString(FileActionResultPacket.serializer(), data) }
            .onSuccess(::applyFileActionResult)
            .onFailure { log("Venus: invalid file_action_result packet - ${it.message}") }
    }

    private fun applyFileActionResult(result: FileActionResultPacket) {
        fileTransfers?.discardPending(result.requestId)
        SessionState.updateFileActionResult(result)
    }

    // The server couldn't answer a command; route the failure to whatever is waiting on it.
    private fun handleRequestError(data: String) {
        val packet =
            runCatching { json.decodeFromString(RequestErrorPacket.serializer(), data) }
                .getOrElse {
                    log("Venus: invalid request_error packet - ${it.message}")
                    return
                }
        val message = LogSanitizer.sanitize(packet.message)
        log("Venus: ${packet.requestType} failed - ${LogSanitizer.sanitize(packet.reason)}: $message")
        when (packet.requestType) {
            "player_list_get" -> SessionState.failPlayerListRequest(packet.requestId, message)
            "player_detail_get" -> SessionState.failPlayerDetail(message)
            "console_cmd" -> SessionState.addConsoleLines(listOf("Venus: $message"))
            "stat_history_get" -> packet.requestId?.let(StatHistoryState::updateError)
            "chat_subscribe", "chat_send" -> ChatState.updateError(packet.requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
            "server_logs_get", "server_log_read" ->
                packet.requestId?.let { ServerLogState.updateError(it, message.take(MAX_ACTION_MESSAGE_LENGTH)) }
            else -> {
                val requestId = packet.requestId ?: return
                if (packet.requestType in PLAYER_CHANGE_REQUESTS) {
                    SessionState.updatePlayerActionResult(
                        PlayerActionResultPacket("player_action_result", requestId, "", "", success = false, message = message),
                    )
                } else if (packet.requestType == "server_list_get") {
                    ServerListState.updateError(requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
                } else if (packet.requestType.startsWith("file_")) {
                    applyFileActionResult(FileActionResultPacket("file_action_result", requestId, false, packet.reason, message))
                } else if (packet.requestType == "addon_action") {
                    val text = message.take(MAX_ACTION_MESSAGE_LENGTH)
                    AddonState.updateActionResult(
                        AddonActionResultPacket("addon_action_result", requestId, "", false, text, AddonState.pendingChanges),
                    )
                } else if (packet.requestType.startsWith("addon_")) {
                    AddonState.updateError(AddonErrorPacket("addon_error", requestId, message.take(MAX_ACTION_MESSAGE_LENGTH)))
                } else if (packet.requestType.startsWith("event_")) {
                    EventState.updateError(requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
                } else if (packet.requestType.startsWith("config_")) {
                    ConfigState.updateError(requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
                } else if (packet.requestType.startsWith("server_settings_")) {
                    ServerSettingsState.updateError(requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
                } else if (packet.requestType == "access_decide" || packet.requestType == "access_revoke") {
                    AccessState.updateResult(AccessResultPacket("access_result", requestId, false, message.take(MAX_ACTION_MESSAGE_LENGTH)))
                } else if (packet.requestType == "activity_get") {
                    ActivityState.updateError(requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
                } else if (packet.requestType.startsWith("backup_")) {
                    BackupState.updateError(requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
                } else if (packet.requestType.startsWith("profiler_")) {
                    ProfilerState.updateError(requestId, message.take(MAX_ACTION_MESSAGE_LENGTH))
                }
            }
        }
    }

    private fun handleFileTransferReady(data: String) {
        runCatching { json.decodeFromString(FileTransferReadyPacket.serializer(), data) }
            .onSuccess { fileTransfers?.handleReady(it) }
            .onFailure { log("Venus: invalid file_transfer_ready packet - ${it.message}") }
    }

    /** The installed list arrives in pages; ask for the next one until it's complete. */
    private fun handleAddonInstalled(packet: AddonInstalledPacket) {
        AddonState.updateInstalled(packet)?.let { next ->
            sendCommand(
                json.encodeToString(
                    AddonInstalledGetPacket.serializer(),
                    AddonInstalledGetPacket("addon_installed_get", packet.requestId, next),
                ),
            )
        }
    }

    /** The rules arrive in pages; ask for the next one until they're complete. */
    private fun handleEventRules(packet: EventRulesPacket) {
        EventState.updateRules(packet)?.let { next ->
            sendCommand(
                json.encodeToString(
                    EventRulesGetPacket.serializer(),
                    EventRulesGetPacket("event_rules_get", packet.requestId, next),
                ),
            )
        }
    }

    private fun handleEventBlocks(packet: EventBlocksPacket) {
        EventState.updateBlocks(packet)?.let { next ->
            sendCommand(
                json.encodeToString(
                    EventBlocksGetPacket.serializer(),
                    EventBlocksGetPacket("event_blocks_get", packet.requestId, next),
                ),
            )
        }
    }

    private fun handleAccessRequests(packet: AccessRequestsPacket) {
        AccessState.update(packet)
        AlertState.onAccessRequests(packet.requests)
    }

    private fun <T> decodeInto(
        data: String,
        serializer: kotlinx.serialization.KSerializer<T>,
        handle: (T) -> Unit,
    ) {
        runCatching { json.decodeFromString(serializer, data) }
            .onSuccess(handle)
            .onFailure { log("Venus: invalid ${serializer.descriptor.serialName} packet - ${it.message}") }
    }

    private fun authFailureMessage(reason: String): String =
        when (reason) {
            "auth_denied" -> "Server denied access."
            "auth_timeout" -> "Server approval timed out."
            "auth_max_users" -> "This server has no room for another Venus key (max_users). Ask an admin to revoke one or raise the limit."
            "auth_revoked" -> "Your access was revoked on the server."
            "client_outdated" -> "This server needs a newer Venus. Update the mod."
            "auth_invalid_response" -> "Server rejected auth response."
            else -> reason.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
}

internal fun alertSubscribeJson(
    json: Json,
    tpsThreshold: Int,
): String = json.encodeToString(AlertSubscribePacket.serializer(), AlertSubscribePacket("alert_subscribe", tpsThreshold))

/** Every stat the client UI can display, refreshed once per second. */
internal fun statSubscribeJson(json: Json): String =
    json.encodeToString(
        StatSubscribePacket.serializer(),
        StatSubscribePacket(
            type = "stat_subscribe",
            intervalSeconds = 1,
            stats = listOf("tps", "ram", "mspt", "uptime", "players", "server", "cpu"),
        ),
    )

/** Requests answered with a `player_action_result`. */
private val PLAYER_CHANGE_REQUESTS = setOf("player_action", "player_add", "whitelist_set", "ip_ban")
