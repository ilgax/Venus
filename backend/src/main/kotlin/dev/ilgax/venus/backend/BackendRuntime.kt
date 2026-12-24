package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.KeyInfoStore
import dev.ilgax.venus.auth.KeyManager
import dev.ilgax.venus.auth.SessionManager
import kotlinx.serialization.json.Json
import java.util.UUID

class BackendRuntime private constructor(
    val authHandler: BackendAuthHandler,
    val channelHandler: BackendChannelHandler,
    val logHandler: BackendLogHandler,
    val statSubscriptions: BackendStatSubscriptionManager,
    val approvals: BackendApprovalService,
    val files: BackendFilesHandler,
    /** Start it once the server is up; the platform reports joins, leaves and chat to it. */
    val events: BackendEventsHandler,
    /** The platform reports chat, joins, leaves, deaths and broadcasts to it. */
    val chat: BackendChatHandler,
    private val serverLogs: BackendServerLogsHandler,
    private val profiler: BackendProfilerHandler,
    private val backups: BackendBackupsHandler,
    private val addons: BackendAddonsHandler,
    private val players: BackendPlayersHandler,
    private val history: PlayerHistoryStore,
    private val activity: BackendActivityLog,
    private val keyInfo: KeyInfoStore,
    private val alerts: BackendAlertsHandler,
    private val statHistory: BackendStatHistoryHandler,
    private val sessionManager: SessionManager,
    private val endSession: (UUID) -> Unit,
) {
    /** Call once the server is up. */
    fun startStatHistory() = statHistory.start()

    /** A player joined: Venus's player history and the Events rules both hear of it. */
    fun onPlayerJoin(player: BackendPlayer) {
        history.onJoin(player.uuid, player.name)
        events.onPlayerJoin(player.name)
    }

    /** A player left: ends their Venus session, notes the visit in the player history and fires Events rules. */
    fun onPlayerQuit(player: BackendPlayer) {
        authHandler.onPlayerQuit(player)
        channelHandler.cleanupPlayer(player.uuid)
        endSession(player.uuid)
        history.onLeave(player.uuid, player.name)
        events.onPlayerLeave(player.name)
    }

    fun shutdown() {
        players.shutdown()
        history.shutdown()
        authHandler.cancelAllTimeouts()
        statSubscriptions.cancelAll()
        files.shutdown()
        addons.shutdown()
        events.shutdown()
        chat.shutdown()
        serverLogs.shutdown()
        profiler.shutdown()
        backups.shutdown()
        alerts.shutdown()
        activity.shutdown()
        keyInfo.shutdown()
        statHistory.shutdown()
        sessionManager.clearAll()
    }

    companion object {
        fun create(
            platform: BackendPlatform,
            json: Json,
            keyManager: KeyManager,
        ): BackendRuntime {
            val sessionManager = SessionManager()
            val statSubscriptions = BackendStatSubscriptionManager(platform, sessionManager)
            val logHandler = BackendLogHandler(platform, json, sessionManager)
            val activityLog = BackendActivityLog(platform, json, sessionManager)
            val keyInfo =
                KeyInfoStore(platform.dataDirectory.resolve("keys").resolve(KeyInfoStore.FILE_NAME), platform.logger)
            val authHandler =
                BackendAuthHandler(
                    platform,
                    json,
                    keyManager,
                    statSubscriptions,
                    sessionManager,
                    activityLog,
                    keyInfo,
                )
            val filesHandler = BackendFilesHandler(platform, json, sessionManager, activityLog = activityLog)
            val history = PlayerHistoryStore(platform.dataDirectory.resolve(PlayerHistoryStore.FILE_NAME), platform.logger)
            platform.players().setKnownNames(history::nameOf)
            val playersHandler = BackendPlayersHandler(platform, json, history = history)
            val listsHandler = BackendServerListsHandler(platform, json)
            val addonsHandler = BackendAddonsHandler(platform, json, sessionManager)
            val profilerHandler = BackendProfilerHandler(platform, json)
            // spark's late answers (the upload link) may only reach the console, so the profiler reads the log too.
            logHandler.observeLines(profilerHandler::onConsoleLine)
            val backupsHandler = BackendBackupsHandler(platform, json)
            // A restore carried out at this start is noted under whoever asked for it.
            runCatching { backupsHandler.restores.logOutcome(activityLog) }
                .onFailure { platform.logger.warning("Venus could not log the last restore", it) }
            val eventsHandler = BackendEventsHandler(platform, json, profiler = profilerHandler, backups = backupsHandler)
            var alertsHandler: BackendAlertsHandler? = null
            val statHistory = BackendStatHistoryHandler(platform, json)
            val chatHandler = BackendChatHandler(platform, json, sessionManager, activityLog)
            val serverLogsHandler = BackendServerLogsHandler(platform, json)
            // Frees what a Venus session holds. Quitting and key revocation both end here, so a new per-player
            // resource only needs adding once.
            val endSession = { uuid: UUID ->
                statSubscriptions.cancel(uuid)
                logHandler.unsubscribe(uuid)
                filesHandler.cleanupPlayer(uuid)
                playersHandler.cleanupPlayer(uuid)
                listsHandler.cleanupPlayer(uuid)
                alertsHandler?.unsubscribe(uuid)
                statHistory.cleanupPlayer(uuid)
                chatHandler.unsubscribe(uuid)
                serverLogsHandler.cleanupPlayer(uuid)
            }
            val approvals = BackendApprovalService(platform, authHandler, sessionManager, endSession, activityLog, keyInfo)
            val accessHandler = BackendAccessHandler(platform, json, sessionManager, approvals)
            authHandler.onApprovalsChanged = accessHandler::broadcast
            val alerts = BackendAlertsHandler(platform, json, sessionManager, accessHandler)
            alertsHandler = alerts
            backupsHandler.onFailure = alerts::backupFailed
            val packetRouter =
                BackendPacketRouter(
                    platform,
                    json,
                    BackendConsoleHandler(platform, json) { player, marker ->
                        logHandler.suppressNextFor(player.uuid, marker)
                    },
                    BackendStatsHandler(platform, statSubscriptions),
                    logHandler,
                    playersHandler,
                    filesHandler,
                    sessionManager,
                    addonsHandler,
                    eventsHandler,
                    profilerHandler,
                    backupsHandler,
                    BackendServerSettingsHandler(platform, json),
                    BackendConfigFilesHandler(platform, json),
                    BackendActivityHandler(platform, json, activityLog),
                    activityLog,
                    accessHandler = accessHandler,
                    listsHandler = listsHandler,
                    accessKeysHandler = BackendAccessKeysHandler(platform, json, sessionManager, approvals, keyInfo),
                    alertsHandler = alerts,
                    statHistoryHandler = statHistory,
                    chatHandler = chatHandler,
                    serverLogsHandler = serverLogsHandler,
                )
            return BackendRuntime(
                authHandler = authHandler,
                channelHandler = BackendChannelHandler(authHandler, packetRouter, filesHandler, sessionManager, platform.logger),
                logHandler = logHandler,
                statSubscriptions = statSubscriptions,
                approvals = approvals,
                files = filesHandler,
                events = eventsHandler,
                chat = chatHandler,
                serverLogs = serverLogsHandler,
                profiler = profilerHandler,
                backups = backupsHandler,
                addons = addonsHandler,
                players = playersHandler,
                history = history,
                activity = activityLog,
                keyInfo = keyInfo,
                alerts = alerts,
                statHistory = statHistory,
                sessionManager = sessionManager,
                endSession = endSession,
            )
        }
    }
}
