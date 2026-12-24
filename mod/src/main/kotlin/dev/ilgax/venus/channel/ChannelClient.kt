package dev.ilgax.venus.channel

import dev.ilgax.venus.auth.Handshake
import dev.ilgax.venus.auth.KeyManager
import dev.ilgax.venus.auth.ServerKeyStore
import dev.ilgax.venus.client.ui.core.AlertSettings
import dev.ilgax.venus.client.ui.module.LogReadRequest
import dev.ilgax.venus.network.AuthResponsePayload
import dev.ilgax.venus.network.ClientKeyPayload
import dev.ilgax.venus.network.CmdPayload
import dev.ilgax.venus.network.ErrorPayload
import dev.ilgax.venus.network.HelloPayload
import dev.ilgax.venus.network.TransferPayload
import dev.ilgax.venus.network.VenusPayloads
import dev.ilgax.venus.network.VenusRawAuthPayload
import dev.ilgax.venus.network.VenusRawDataPayload
import dev.ilgax.venus.network.VenusRawPayload
import dev.ilgax.venus.network.VenusRawReadyPayload
import dev.ilgax.venus.protocol.AccessDecisionPacket
import dev.ilgax.venus.protocol.AccessKeysGetPacket
import dev.ilgax.venus.protocol.AccessRequestsGetPacket
import dev.ilgax.venus.protocol.AccessRevokePacket
import dev.ilgax.venus.protocol.ActivityGetPacket
import dev.ilgax.venus.protocol.AddonActionPacket
import dev.ilgax.venus.protocol.AddonInfoGetPacket
import dev.ilgax.venus.protocol.AddonInstalledGetPacket
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.AddonSearchPacket
import dev.ilgax.venus.protocol.AddonVersionsGetPacket
import dev.ilgax.venus.protocol.AuthChallengePacket
import dev.ilgax.venus.protocol.AuthResponsePacket
import dev.ilgax.venus.protocol.BackupActionPacket
import dev.ilgax.venus.protocol.BackupRestorePreviewPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.BackupSettingsSavePacket
import dev.ilgax.venus.protocol.BackupStatusGetPacket
import dev.ilgax.venus.protocol.ChatSendPacket
import dev.ilgax.venus.protocol.ChatSubscribePacket
import dev.ilgax.venus.protocol.ClientKeyPacket
import dev.ilgax.venus.protocol.CommandCompletePacket
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ConfigFilesGetPacket
import dev.ilgax.venus.protocol.ConfigReadPacket
import dev.ilgax.venus.protocol.ConfigSavePacket
import dev.ilgax.venus.protocol.ConsoleCmdPacket
import dev.ilgax.venus.protocol.ConsoleLogSubscribePacket
import dev.ilgax.venus.protocol.ErrorPacket
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventBlockDeletePacket
import dev.ilgax.venus.protocol.EventBlockSavePacket
import dev.ilgax.venus.protocol.EventBlocksGetPacket
import dev.ilgax.venus.protocol.EventHistoryGetPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventRulesGetPacket
import dev.ilgax.venus.protocol.FileActionPacket
import dev.ilgax.venus.protocol.FileDownloadStartPacket
import dev.ilgax.venus.protocol.FileListGetPacket
import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.FileRootsGetPacket
import dev.ilgax.venus.protocol.FileUploadStartPacket
import dev.ilgax.venus.protocol.IpBanPacket
import dev.ilgax.venus.protocol.LogCancelPacket
import dev.ilgax.venus.protocol.LogFilesGetPacket
import dev.ilgax.venus.protocol.LogReadPacket
import dev.ilgax.venus.protocol.MAX_ACTIVITY_QUERY_LENGTH
import dev.ilgax.venus.protocol.MAX_CHAT_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_COMMAND_LENGTH
import dev.ilgax.venus.protocol.MAX_LOG_COPY_LINES
import dev.ilgax.venus.protocol.MAX_LOG_PAGE_LINES
import dev.ilgax.venus.protocol.MAX_LOG_QUERY_LENGTH
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerAddPacket
import dev.ilgax.venus.protocol.PlayerDetailGetPacket
import dev.ilgax.venus.protocol.PlayerListGetPacket
import dev.ilgax.venus.protocol.ProfilerActionPacket
import dev.ilgax.venus.protocol.ProfilerStatusGetPacket
import dev.ilgax.venus.protocol.ServerKeyPacket
import dev.ilgax.venus.protocol.ServerListGetPacket
import dev.ilgax.venus.protocol.ServerSettingsGetPacket
import dev.ilgax.venus.protocol.ServerSettingsSavePacket
import dev.ilgax.venus.protocol.StatHistoryGetPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.protocol.WhitelistSetPacket
import dev.ilgax.venus.state.AccessState
import dev.ilgax.venus.state.ActivityState
import dev.ilgax.venus.state.AddonState
import dev.ilgax.venus.state.BackupState
import dev.ilgax.venus.state.ChatState
import dev.ilgax.venus.state.ConfigState
import dev.ilgax.venus.state.EventState
import dev.ilgax.venus.state.ProfilerState
import dev.ilgax.venus.state.ServerLogState
import dev.ilgax.venus.state.ServerSettingsState
import dev.ilgax.venus.state.SessionState
import dev.ilgax.venus.transfer.ClientFileTransferManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.resolver.ServerAddress
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.Base64
import java.util.UUID

class ChannelClient(
    private val json: Json,
    private val keyManager: KeyManager,
    private val log: (String) -> Unit,
    private val showAuthFailure: (String) -> Unit = {},
    /** Tells the player a server key waits for their decision; true when the key changed. */
    private val showTrustNeeded: (Boolean) -> Unit = {},
) {
    internal var payloadSender: (CustomPacketPayload) -> Unit = { payload -> ClientPlayNetworking.send(payload) }
    val fileTransfers = ClientFileTransferManager(json, ::sendTransfer, log)
    val fileTools = FileToolRequests(json, ::sendCommand)

    fun register(packetHandler: PacketHandler) {
        VenusPayloads.registerPayloadTypes()

        ClientPlayNetworking.registerGlobalReceiver(VenusRawPayload.TYPE) { payload, _ ->
            handleServerKey(payload.bytes().toString(Charsets.UTF_8))
        }
        ClientPlayNetworking.registerGlobalReceiver(VenusRawAuthPayload.TYPE) { payload, _ ->
            handleAuthChallenge(payload.bytes().toString(Charsets.UTF_8))
        }
        ClientPlayNetworking.registerGlobalReceiver(VenusRawReadyPayload.TYPE) { payload, _ ->
            packetHandler.handleReady(payload.bytes().toString(Charsets.UTF_8))
        }
        ClientPlayNetworking.registerGlobalReceiver(VenusRawDataPayload.TYPE) { payload, _ ->
            packetHandler.handleData(payload.bytes().toString(Charsets.UTF_8))
        }
        ClientPlayNetworking.registerGlobalReceiver(ErrorPayload.TYPE) { payload, _ ->
            packetHandler.handleError(payload.data)
        }
        ClientPlayNetworking.registerGlobalReceiver(TransferPayload.TYPE) { payload, _ ->
            fileTransfers.handle(payload.data)
        }
    }

    fun sendHello() {
        SessionState.signInError = null
        payloadSender(HelloPayload)
    }

    fun canSendHello(): Boolean = ClientPlayNetworking.canSend(HelloPayload.TYPE)

    /** Commands only go over an authenticated session: the server ignores, and logs, any sent before. */
    fun sendCommand(data: String) {
        if (!SessionState.sessionActive) return
        payloadSender(CmdPayload(data))
    }

    private fun sendTransfer(data: String) {
        payloadSender(TransferPayload(data))
    }

    fun requestAddonInfo(): String {
        val requestId = UUID.randomUUID().toString()
        AddonState.beginInfo(requestId)
        sendCommand(json.encodeToString(AddonInfoGetPacket.serializer(), AddonInfoGetPacket("addon_info_get", requestId)))
        return requestId
    }

    /** Starts a new search, or with [append] asks for the next page of the current one. */
    fun searchAddons(
        query: String,
        sort: String,
        allVersions: Boolean,
        source: String,
        append: Boolean,
    ): String {
        val requestId = UUID.randomUUID().toString()
        val offset = if (append) AddonState.search.nextOffset ?: return requestId else 0
        // The next page comes from wherever the current results did.
        val from = if (append) AddonState.search.source else source
        AddonState.beginSearch(requestId, query, sort, allVersions, from, append)
        sendCommand(
            json.encodeToString(
                AddonSearchPacket.serializer(),
                AddonSearchPacket("addon_search", requestId, query, sort, offset, allVersions, from),
            ),
        )
        return requestId
    }

    fun requestAddonVersions(
        project: AddonProjectPacket,
        allVersions: Boolean,
    ): String {
        val requestId = UUID.randomUUID().toString()
        AddonState.beginVersions(requestId, project, allVersions)
        sendCommand(
            json.encodeToString(
                AddonVersionsGetPacket.serializer(),
                AddonVersionsGetPacket("addon_versions_get", requestId, project.projectId, allVersions, project.source),
            ),
        )
        return requestId
    }

    fun requestInstalledAddons(refresh: Boolean): String {
        val requestId = UUID.randomUUID().toString()
        AddonState.beginInstalled(requestId)
        sendCommand(
            json.encodeToString(
                AddonInstalledGetPacket.serializer(),
                AddonInstalledGetPacket("addon_installed_get", requestId, 0, refresh),
            ),
        )
        return requestId
    }

    fun sendAddonAction(
        action: String,
        projectId: String?,
        versionId: String?,
        file: String?,
        source: String,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                AddonActionPacket.serializer(),
                AddonActionPacket("addon_action", requestId, action, projectId, versionId, file, source),
            ),
        )
        return requestId
    }

    fun requestEventRules(): String {
        val requestId = UUID.randomUUID().toString()
        EventState.beginRules(requestId)
        sendCommand(json.encodeToString(EventRulesGetPacket.serializer(), EventRulesGetPacket("event_rules_get", requestId)))
        return requestId
    }

    fun requestEventHistory(): String {
        val requestId = UUID.randomUUID().toString()
        EventState.beginHistory(requestId)
        sendCommand(json.encodeToString(EventHistoryGetPacket.serializer(), EventHistoryGetPacket("event_history_get", requestId)))
        return requestId
    }

    fun saveEventRule(rule: EventRule): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(EventRuleSavePacket.serializer(), EventRuleSavePacket("event_rule_save", requestId, rule)))
        return requestId
    }

    fun requestEventBlocks(): String {
        val requestId = UUID.randomUUID().toString()
        EventState.beginBlocks(requestId)
        sendCommand(json.encodeToString(EventBlocksGetPacket.serializer(), EventBlocksGetPacket("event_blocks_get", requestId)))
        return requestId
    }

    fun saveEventBlock(block: EventBlockDef): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(EventBlockSavePacket.serializer(), EventBlockSavePacket("event_block_save", requestId, block)))
        return requestId
    }

    fun deleteEventBlock(blockId: String): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(EventBlockDeletePacket.serializer(), EventBlockDeletePacket("event_block_delete", requestId, blockId)),
        )
        return requestId
    }

    fun requestConfigFiles(): String {
        val requestId = UUID.randomUUID().toString()
        ConfigState.beginFiles(requestId)
        sendCommand(json.encodeToString(ConfigFilesGetPacket.serializer(), ConfigFilesGetPacket("config_files_get", requestId)))
        return requestId
    }

    fun readConfig(
        path: String,
        offset: Int,
    ): String {
        val requestId = UUID.randomUUID().toString()
        ConfigState.beginContent(path, requestId, offset)
        sendCommand(json.encodeToString(ConfigReadPacket.serializer(), ConfigReadPacket("config_read", requestId, path, offset)))
        return requestId
    }

    fun saveConfig(
        path: String,
        modifiedAt: Long,
        changes: List<ConfigChange>,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                ConfigSavePacket.serializer(),
                ConfigSavePacket("config_save", requestId, path, modifiedAt, changes),
            ),
        )
        return requestId
    }

    fun requestServerSettings(): String {
        val requestId = UUID.randomUUID().toString()
        ServerSettingsState.beginStatus(requestId)
        sendCommand(json.encodeToString(ServerSettingsGetPacket.serializer(), ServerSettingsGetPacket("server_settings_get", requestId)))
        return requestId
    }

    fun saveServerSettings(
        changes: Map<String, String>,
        modifiedAt: Long,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                ServerSettingsSavePacket.serializer(),
                ServerSettingsSavePacket("server_settings_save", requestId, changes, modifiedAt),
            ),
        )
        return requestId
    }

    /** Asks for a page of the activity log; [beforeId] continues the list the panel shows, null starts it over. */
    fun requestActivity(
        beforeId: Long?,
        query: String,
        categories: String,
    ): String {
        val requestId = UUID.randomUUID().toString()
        ActivityState.begin(requestId, append = beforeId != null)
        val packet =
            ActivityGetPacket(
                "activity_get",
                requestId,
                beforeId,
                query.takeIf { it.isNotBlank() }?.take(MAX_ACTIVITY_QUERY_LENGTH),
                categories.takeIf { it.isNotBlank() },
            )
        sendCommand(json.encodeToString(ActivityGetPacket.serializer(), packet))
        return requestId
    }

    /** Asks for the server's recorded stats over the last [rangeSeconds], in about [points] points. */
    fun requestStatHistory(
        requestId: String,
        rangeSeconds: Int,
        points: Int,
    ) {
        val packet = StatHistoryGetPacket("stat_history_get", requestId, rangeSeconds, points)
        sendCommand(json.encodeToString(StatHistoryGetPacket.serializer(), packet))
    }

    /** Asks for the chat so far and everything said from now on. */
    fun subscribeChat() {
        ChatState.subscribed()
        sendCommand(json.encodeToString(ChatSubscribePacket.serializer(), ChatSubscribePacket("chat_subscribe")))
    }

    fun sendChat(message: String): String {
        val requestId = UUID.randomUUID().toString()
        val packet = ChatSendPacket("chat_send", requestId, message.take(MAX_CHAT_MESSAGE_LENGTH))
        sendCommand(json.encodeToString(ChatSendPacket.serializer(), packet))
        return requestId
    }

    fun requestLogFiles(): String {
        val requestId = UUID.randomUUID().toString()
        ServerLogState.beginFiles(requestId)
        sendCommand(json.encodeToString(LogFilesGetPacket.serializer(), LogFilesGetPacket("server_logs_get", requestId)))
        return requestId
    }

    /** Asks for a page of a log file; a [LogReadRequest.copy] one is kept apart from the page on screen. */
    fun readLog(request: LogReadRequest): String {
        val requestId = UUID.randomUUID().toString()
        if (request.copy) ServerLogState.beginCopy(requestId) else ServerLogState.beginPage(requestId)
        val packet =
            LogReadPacket(
                "server_log_read",
                requestId,
                request.file,
                request.from,
                request.before,
                request.level,
                request.query.take(MAX_LOG_QUERY_LENGTH),
                if (request.copy) MAX_LOG_COPY_LINES else MAX_LOG_PAGE_LINES,
            )
        sendCommand(json.encodeToString(LogReadPacket.serializer(), packet))
        return requestId
    }

    fun cancelLogRead(requestId: String) {
        ServerLogState.cancelPage()
        sendCommand(json.encodeToString(LogCancelPacket.serializer(), LogCancelPacket("server_log_cancel", requestId)))
    }

    /** Asks for the clients waiting to be let in. */
    fun requestAccessRequests(): String {
        val requestId = UUID.randomUUID().toString()
        AccessState.begin()
        sendCommand(json.encodeToString(AccessRequestsGetPacket.serializer(), AccessRequestsGetPacket("access_requests_get", requestId)))
        return requestId
    }

    /** Lets the client of request [id] in ([allow]) or turns it away. */
    fun decideAccess(
        id: String,
        allow: Boolean,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(AccessDecisionPacket.serializer(), AccessDecisionPacket("access_decide", requestId, id, allow)))
        return requestId
    }

    fun requestBackupStatus(): String {
        val requestId = UUID.randomUUID().toString()
        BackupState.beginStatus(requestId)
        sendCommand(json.encodeToString(BackupStatusGetPacket.serializer(), BackupStatusGetPacket("backup_status_get", requestId)))
        return requestId
    }

    fun saveBackupSettings(settings: BackupSettings): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                BackupSettingsSavePacket.serializer(),
                BackupSettingsSavePacket("backup_settings_save", requestId, settings),
            ),
        )
        return requestId
    }

    fun requestAccessKeys(): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(AccessKeysGetPacket.serializer(), AccessKeysGetPacket("access_keys_get", requestId)))
        return requestId
    }

    fun revokeAccessKey(fingerprint: String): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(AccessRevokePacket.serializer(), AccessRevokePacket("access_revoke", requestId, fingerprint)))
        return requestId
    }

    /** Tells the server the alert threshold changed; nothing to do without a session on a server that alerts. */
    fun subscribeAlerts() {
        if (!SessionState.sessionActive || !SessionState.serverProtocol.supports(VenusProtocol.ALERTS)) return
        sendCommand(alertSubscribeJson(json, AlertSettings.tpsThreshold))
    }

    fun sendBackupAction(
        action: String,
        name: String,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(BackupActionPacket.serializer(), BackupActionPacket("backup_action", requestId, action, name)))
        return requestId
    }

    fun requestRestorePreview(name: String): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                BackupRestorePreviewPacket.serializer(),
                BackupRestorePreviewPacket("backup_restore_preview", requestId, name),
            ),
        )
        return requestId
    }

    fun requestProfilerStatus(): String {
        val requestId = UUID.randomUUID().toString()
        ProfilerState.beginStatus(requestId)
        sendCommand(
            json.encodeToString(ProfilerStatusGetPacket.serializer(), ProfilerStatusGetPacket("profiler_status_get", requestId)),
        )
        return requestId
    }

    fun sendProfilerAction(
        action: String,
        durationSeconds: Int,
        onlySpikes: Boolean,
        saveToFile: Boolean,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                ProfilerActionPacket.serializer(),
                ProfilerActionPacket("profiler_action", requestId, action, durationSeconds, onlySpikes, saveToFile),
            ),
        )
        return requestId
    }

    fun sendEventRuleAction(
        action: String,
        ruleId: String,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                EventRuleActionPacket.serializer(),
                EventRuleActionPacket("event_rule_action", requestId, action, ruleId),
            ),
        )
        return requestId
    }

    fun requestFileRoots(): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                FileRootsGetPacket.serializer(),
                FileRootsGetPacket("file_roots_get", requestId, includeUnavailable = true),
            ),
        )
        return requestId
    }

    fun saveFileRoot(
        action: String,
        id: String?,
        label: String,
        path: String,
        writable: Boolean,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                FileRootSavePacket.serializer(),
                FileRootSavePacket("file_root_save", requestId, action, id, label, path, writable),
            ),
        )
        return requestId
    }

    fun requestFileList(
        rootId: String,
        path: String,
        offset: Int = 0,
        after: String? = null,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                FileListGetPacket.serializer(),
                FileListGetPacket(
                    "file_list_get",
                    requestId,
                    rootId,
                    path,
                    offset,
                    // Older servers only page by offset.
                    after = after.takeIf { SessionState.serverProtocol.supports(VenusProtocol.FILE_LIST_CURSOR) },
                ),
            ),
        )
        return requestId
    }

    fun sendFileAction(
        rootId: String,
        action: String,
        path: String,
        destination: String? = null,
        overwrite: Boolean = false,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                FileActionPacket.serializer(),
                FileActionPacket("file_action", requestId, rootId, action, path, destination, overwrite),
            ),
        )
        return requestId
    }

    fun uploadFile(
        localSource: String,
        rootId: String,
        destination: String,
        overwrite: Boolean = false,
        expectedSha256: String? = null,
    ): String {
        val requestId = UUID.randomUUID().toString()
        val size = fileTransfers.prepareUpload(requestId, localSource, destination)
        sendCommand(
            json.encodeToString(
                FileUploadStartPacket.serializer(),
                FileUploadStartPacket("file_upload_start", requestId, rootId, destination, size, overwrite, expectedSha256),
            ),
        )
        return requestId
    }

    fun downloadFile(
        rootId: String,
        source: String,
        localDestination: String,
        overwrite: Boolean = false,
    ): String {
        val requestId = UUID.randomUUID().toString()
        fileTransfers.prepareDownload(requestId, localDestination, source, overwrite)
        sendCommand(
            json.encodeToString(
                FileDownloadStartPacket.serializer(),
                FileDownloadStartPacket("file_download_start", requestId, rootId, source),
            ),
        )
        return requestId
    }

    fun openFileEditor(
        rootId: String,
        source: String,
    ): String {
        val requestId = UUID.randomUUID().toString()
        fileTransfers.prepareEditorDownload(requestId, rootId, source)
        sendCommand(
            json.encodeToString(
                FileDownloadStartPacket.serializer(),
                FileDownloadStartPacket("file_download_start", requestId, rootId, source),
            ),
        )
        return requestId
    }

    fun saveEditedFile(
        rootId: String,
        destination: String,
        content: String,
        expectedSha256: String,
        force: Boolean = false,
    ): String {
        val requestId = UUID.randomUUID().toString()
        val size = fileTransfers.prepareEditorUpload(requestId, content, destination)
        sendCommand(
            json.encodeToString(
                FileUploadStartPacket.serializer(),
                FileUploadStartPacket(
                    "file_upload_start",
                    requestId,
                    rootId,
                    destination,
                    size,
                    overwrite = true,
                    expectedSha256 = if (force) null else expectedSha256,
                ),
            ),
        )
        return requestId
    }

    /** Asks the server how [command] could go on, for the console's Tab key; returns the request id, or "" when unsupported. */
    fun requestCompletions(command: String): String {
        if (!SessionState.serverProtocol.supports(VenusProtocol.COMMAND_COMPLETION)) return ""
        val requestId = UUID.randomUUID().toString()
        val packet = CommandCompletePacket("command_complete", requestId, command.take(MAX_COMMAND_LENGTH))
        sendCommand(json.encodeToString(CommandCompletePacket.serializer(), packet))
        return requestId
    }

    fun sendConsoleCommand(command: String) {
        val data =
            json.encodeToString(
                ConsoleCmdPacket.serializer(),
                ConsoleCmdPacket(type = "console_cmd", command = command),
            )
        sendCommand(data)
    }

    fun sendLogSubscribe() {
        val data =
            json.encodeToString(
                ConsoleLogSubscribePacket.serializer(),
                ConsoleLogSubscribePacket(type = "log_subscribe"),
            )
        sendCommand(data)
    }

    fun sendStatSubscribe() {
        sendCommand(statSubscribeJson(json))
    }

    fun sendPlayerListGet() {
        val requestId = UUID.randomUUID().toString()
        SessionState.beginPlayerListRequest(requestId)
        val data =
            json.encodeToString(
                PlayerListGetPacket.serializer(),
                PlayerListGetPacket(type = "player_list_get", requestId = requestId),
            )
        sendCommand(data)
    }

    fun sendPlayerDetailGet(uuid: String) {
        val data =
            json.encodeToString(
                PlayerDetailGetPacket.serializer(),
                PlayerDetailGetPacket(type = "player_detail_get", uuid = uuid),
            )
        sendCommand(data)
    }

    fun sendPlayerAction(
        uuid: String,
        action: String,
        value: JsonElement? = null,
    ): String {
        val requestId = UUID.randomUUID().toString()
        val data =
            json.encodeToString(
                PlayerActionPacket.serializer(),
                PlayerActionPacket(
                    type = "player_action",
                    requestId = requestId,
                    uuid = uuid,
                    action = action,
                    value = value,
                ),
            )
        sendCommand(data)
        return requestId
    }

    /** Asks the server to put the player called [name] on [list] (whitelist, ban or operator); returns the request id. */
    fun sendPlayerAdd(
        name: String,
        list: String,
        reason: String?,
        durationMinutes: Long? = null,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                PlayerAddPacket.serializer(),
                PlayerAddPacket("player_add", requestId, name, list, reason, durationMinutes),
            ),
        )
        return requestId
    }

    fun requestServerList(
        list: String,
        query: String,
        sort: String,
        ascending: Boolean,
        offset: Int,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(
            json.encodeToString(
                ServerListGetPacket.serializer(),
                ServerListGetPacket("server_list_get", requestId, list, query.ifEmpty { null }, sort, ascending, offset),
            ),
        )
        return requestId
    }

    fun setWhitelist(enabled: Boolean): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(WhitelistSetPacket.serializer(), WhitelistSetPacket("whitelist_set", requestId, enabled)))
        return requestId
    }

    fun sendIpBan(
        ip: String,
        banned: Boolean,
        reason: String?,
        durationMinutes: Long?,
    ): String {
        val requestId = UUID.randomUUID().toString()
        sendCommand(json.encodeToString(IpBanPacket.serializer(), IpBanPacket("ip_ban", requestId, ip, banned, reason, durationMinutes)))
        return requestId
    }

    fun sendPlayerAction(
        uuid: String,
        action: String,
        value: Boolean,
    ): String = sendPlayerAction(uuid, action, JsonPrimitive(value))

    fun sendPlayerAction(
        uuid: String,
        action: String,
        value: String,
    ): String = sendPlayerAction(uuid, action, JsonPrimitive(value))

    private fun handleServerKey(data: String) {
        SessionState.signInError = null
        // A new handshake: whatever key it offers is judged again.
        SessionState.declinedTrust = null
        val packet =
            try {
                json.decodeFromString(ServerKeyPacket.serializer(), data)
            } catch (e: Exception) {
                failAuth("Invalid server key packet.", "Venus: invalid server key packet - ${e.message}")
                return
            }
        if (packet.type != "server_key") {
            failAuth(
                "Unexpected server key packet.",
                "Venus: unexpected server key packet type: ${packet.type}",
            )
            return
        }
        if (packet.minClientVersion > VenusProtocol.VERSION) {
            failAuth(
                "This server needs a newer Venus. Update the mod.",
                "Venus: server needs protocol ${packet.minClientVersion}, this client speaks ${VenusProtocol.VERSION}",
            )
            sendError("client_outdated")
            return
        }
        if (packet.protocolVersion < VenusProtocol.MIN_SUPPORTED_VERSION) {
            failAuth(
                "This server runs an older Venus. Update it on the server.",
                "Venus: server speaks protocol ${packet.protocolVersion}, this client needs ${VenusProtocol.MIN_SUPPORTED_VERSION}",
            )
            sendError("server_outdated")
            return
        }
        SessionState.setServerProtocol(packet.protocol)

        val serverKeyBase64 = packet.publicKey

        val identity =
            getServerAddress() ?: run {
                failAuth("Could not determine server address.", "Venus: could not determine server address")
                return
            }
        val storedKey = ServerKeyStore.getStoredKey(identity)
        if (storedKey == null) {
            val print =
                fingerprintOf(serverKeyBase64) ?: run {
                    failAuth("Invalid server key.", "Venus: invalid server key from $identity")
                    return
                }
            log("Venus: first connection to $identity; waiting for the player to trust its key")
            askTrust(identity, serverKeyBase64, print, null)
            return
        } else if (storedKey != serverKeyBase64) {
            log("Venus: WARNING server key mismatch for $identity")
            sendError("mitm_key_mismatch")
            val print = fingerprintOf(serverKeyBase64)
            if (print == null) {
                failAuth("Server key mismatch.", "Venus: mismatched key from $identity is not even a valid key")
                return
            }
            askTrust(identity, serverKeyBase64, print, fingerprintOf(storedKey) ?: "unreadable")
            return
        }

        val keyPacket =
            json.encodeToString(
                ClientKeyPacket.serializer(),
                ClientKeyPacket(
                    type = "client_key",
                    publicKey = keyManager.publicKeyBase64,
                    protocolVersion = VenusProtocol.VERSION,
                    capabilities = VenusProtocol.CAPABILITIES,
                ),
            )
        payloadSender(ClientKeyPayload(keyPacket))
    }

    private fun handleAuthChallenge(data: String) {
        val packet =
            try {
                json.decodeFromString(AuthChallengePacket.serializer(), data)
            } catch (e: Exception) {
                failAuth("Invalid auth challenge packet.", "Venus: invalid auth challenge packet - ${e.message}")
                return
            }
        if (packet.type != "auth_challenge") {
            failAuth(
                "Unexpected auth challenge packet.",
                "Venus: unexpected auth challenge packet type: ${packet.type}",
            )
            return
        }
        val challenge =
            try {
                Base64.getDecoder().decode(packet.challenge)
            } catch (_: IllegalArgumentException) {
                failAuth("Invalid auth challenge.", "Venus: invalid Base64 in auth challenge")
                return
            }
        val serverSig =
            try {
                Base64.getDecoder().decode(packet.serverSignature)
            } catch (_: IllegalArgumentException) {
                failAuth("Invalid auth signature.", "Venus: invalid Base64 in auth signature")
                return
            }

        val identity =
            getServerAddress() ?: run {
                failAuth("Could not determine server address.", "Venus: could not determine server address")
                return
            }
        val storedKeyB64 = ServerKeyStore.getStoredKey(identity)
        if (storedKeyB64 == null) {
            failAuth("No trusted server key was found.", "Venus: no stored server key")
            return
        }
        val serverPublicKey =
            try {
                Handshake.decodePublicKey(storedKeyB64)
            } catch (e: Exception) {
                failAuth("Stored server key is invalid.", "Venus: invalid stored server key - ${e.message}")
                return
            }
        if (!Handshake.verifyTranscript(
                serverPublicKey,
                keyManager.publicKey,
                challenge,
                Handshake.ROLE_SERVER,
                serverSig,
                serverPublicKey,
            )
        ) {
            failAuth("Server signature verification failed.", "Venus: WARNING - server signature verification failed")
            sendError("mitm_sig_fail")
            return
        }

        val clientSig =
            Handshake.signTranscript(
                serverPublicKey,
                keyManager.publicKey,
                challenge,
                Handshake.ROLE_CLIENT,
                keyManager.privateKey,
            )
        val response =
            json.encodeToString(
                AuthResponsePacket.serializer(),
                AuthResponsePacket(
                    type = "auth_response",
                    challenge = packet.challenge,
                    clientSignature = Base64.getEncoder().encodeToString(clientSig),
                ),
            )
        payloadSender(AuthResponsePayload(response))
        SessionState.markExpectingReady()
    }

    private fun sendError(reason: String) {
        val data =
            json.encodeToString(
                ErrorPacket.serializer(),
                ErrorPacket(type = "error", reason = reason),
            )
        payloadSender(ErrorPayload(data))
    }

    /** The SHA256 fingerprint `venus key` prints on the server for [keyBase64]; null for a key that won't decode. */
    private fun fingerprintOf(keyBase64: String): String? =
        runCatching { Handshake.fingerprint(Handshake.decodePublicKey(keyBase64)) }.getOrNull()

    /**
     * Stops the handshake until the player decides about [key]: trusting it stores it and says hello
     * again, so the server starts over and finds the key trusted; declining keeps whatever was trusted.
     */
    private fun askTrust(
        identity: ServerKeyStore.ServerIdentity,
        key: String,
        fingerprint: String,
        previous: String?,
    ) {
        SessionState.markIdle()
        lateinit var pending: SessionState.PendingTrust
        pending =
            SessionState.PendingTrust(
                server = identity.toString(),
                fingerprint = fingerprint,
                previousFingerprint = previous,
                accept = { trust(identity, key, pending) },
                decline = {
                    if (SessionState.pendingTrust === pending) {
                        SessionState.pendingTrust = null
                        SessionState.declinedTrust = pending
                    }
                },
            )
        SessionState.pendingTrust = pending
        showTrustNeeded(previous != null)
    }

    private fun trust(
        identity: ServerKeyStore.ServerIdentity,
        key: String,
        pending: SessionState.PendingTrust,
    ) {
        if (SessionState.pendingTrust !== pending) return
        SessionState.pendingTrust = null
        // Still on the same server? Otherwise this decision belongs to a connection that is gone.
        if (getServerAddress() != identity) return
        try {
            ServerKeyStore.storeKey(identity, key)
        } catch (e: Exception) {
            failAuth("Couldn't save the server key.", "Venus: couldn't store the key for $identity - ${e.message}")
            return
        }
        log("Venus: the player trusted the key of $identity")
        if (canSendHello()) sendHello()
    }

    private fun failAuth(
        toastMessage: String,
        logMessage: String,
    ) {
        log(logMessage)
        showAuthFailure(toastMessage)
        SessionState.markIdle()
        SessionState.signInError = toastMessage
    }

    private fun getServerAddress(): ServerKeyStore.ServerIdentity? {
        val serverInfo = Minecraft.getInstance().currentServer ?: return null
        if (!ServerAddress.isValidAddress(serverInfo.ip)) return null
        val address = ServerAddress.parseString(serverInfo.ip)
        val host = address.host
        return ServerKeyStore.ServerIdentity(
            host = ServerKeyStore.normalizeHost(host),
            port = address.port,
        )
    }
}
