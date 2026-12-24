package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.CmdResponsePacket
import dev.ilgax.venus.protocol.CommandCompletionsPacket
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.protocol.PeerProtocol
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.protocol.StatsPacket

object SessionState {
    enum class HandshakeState { IDLE, EXPECTING_READY, ACTIVE }

    /**
     * A server key waiting for the player's decision: a server met for the first time, or one whose
     * key no longer matches the trusted one ([previousFingerprint] set). The handshake stays stopped
     * until [accept] trusts the key and starts it again, or [decline] drops it.
     */
    class PendingTrust(
        val server: String,
        val fingerprint: String,
        val previousFingerprint: String?,
        val accept: () -> Unit,
        val decline: () -> Unit,
    ) {
        val changed: Boolean get() = previousFingerprint != null
    }

    /** The latest answer to the console's Tab key. */
    @Volatile
    var commandCompletions: CommandCompletionsPacket? = null

    /** The server key waiting for the player to trust it, if any. */
    @Volatile
    var pendingTrust: PendingTrust? = null

    /** The server key the player didn't trust, kept so they can look again; nothing trusts it meanwhile. */
    @Volatile
    var declinedTrust: PendingTrust? = null

    /** The server key that isn't trusted, whether its dialog is up or was closed. */
    val untrustedKey: PendingTrust? get() = pendingTrust ?: declinedTrust

    /** Why the last sign-in to this server failed, until another one starts or succeeds. */
    @Volatile
    var signInError: String? = null

    @Volatile
    var handshakeState: HandshakeState = HandshakeState.IDLE
        private set

    @Volatile
    var sessionActive: Boolean = false
        private set

    @Volatile
    var latestStats: StatsPacket? = null
        private set

    @Volatile
    var serverAddress: String? = null
        private set

    @Volatile
    var serverListName: String? = null
        private set

    @Volatile
    var latestPlayerList: PlayerListPacket? = null
        private set

    @Volatile
    var latestPlayerDetail: PlayerDetail? = null
        private set

    /** What the connected server announced; [PeerProtocol.LEGACY] until it says otherwise. */
    @Volatile
    var serverProtocol: PeerProtocol = PeerProtocol.LEGACY
        private set

    /** Why the last player detail request failed, until a detail arrives or another is requested. */
    @Volatile
    var playerDetailError: String? = null
        private set

    /** Why the last player list request failed, until a list arrives or another is requested. */
    @Volatile
    var playerListError: String? = null
        private set

    @Volatile
    var latestPlayerActionResult: PlayerActionResultPacket? = null
        private set

    @Volatile
    var latestFileRoots: FileRootsPacket? = null
        private set

    @Volatile
    var latestFileList: FileListPacket? = null
        private set

    @Volatile
    var latestFileActionResult: FileActionResultPacket? = null
        private set

    @Volatile
    var fileEditor: FileEditorState? = null
        private set

    private val fileTransfers = linkedMapOf<String, FileTransferView>()

    val activeFileTransfers: List<FileTransferView>
        get() = synchronized(fileTransfers) { fileTransfers.values.toList() }

    private val console = mutableListOf<String>()
    private val statHistory = mutableListOf<StatsPacket>()
    private val playerListLock = Any()
    private var playerListRequest: PlayerListRequest? = null

    val consoleLines: List<String>
        get() = synchronized(console) { console.toList() }

    val statsHistory: List<StatsPacket>
        get() = synchronized(statHistory) { statHistory.toList() }

    /** Puts a declined server key back before the player, who has to trust it in the dialog as before. */
    fun reviewTrust() {
        val declined = declinedTrust ?: return
        declinedTrust = null
        pendingTrust = declined
    }

    fun markExpectingReady() {
        handshakeState = HandshakeState.EXPECTING_READY
    }

    fun markActive() {
        handshakeState = HandshakeState.ACTIVE
        sessionActive = true
        signInError = null
        declinedTrust = null
    }

    fun markIdle() {
        handshakeState = HandshakeState.IDLE
        sessionActive = false
        synchronized(playerListLock) { playerListRequest = null }
    }

    fun setServerInfo(
        address: String?,
        name: String?,
    ) {
        serverAddress = address
        serverListName = name
    }

    fun setServerProtocol(protocol: PeerProtocol) {
        serverProtocol = protocol
    }

    fun updateStats(stats: StatsPacket) {
        latestStats = stats
        StatHistoryState.addLive(stats)
        synchronized(statHistory) {
            statHistory.add(stats)
            if (statHistory.size > MAX_STAT_HISTORY) {
                statHistory.subList(0, statHistory.size - MAX_STAT_HISTORY).clear()
            }
        }
    }

    fun updatePlayerList(playerList: PlayerListPacket) {
        latestPlayerList = playerList
        playerListError = null
        synchronized(playerListLock) { playerListRequest = null }
    }

    fun beginPlayerListRequest(requestId: String) {
        playerListError = null
        synchronized(playerListLock) {
            playerListRequest = PlayerListRequest(requestId)
        }
    }

    /** Ends the player list request [requestId] (or the current one, when null) because the server refused it. */
    fun failPlayerListRequest(
        requestId: String?,
        message: String,
    ) {
        synchronized(playerListLock) {
            val request = playerListRequest ?: return
            if (requestId != null && request.requestId != requestId) return
            playerListRequest = null
        }
        playerListError = message
    }

    fun mergePlayerList(page: PlayerListPacket): String? =
        synchronized(playerListLock) {
            val request = playerListRequest ?: return@synchronized null
            if (page.requestId != request.requestId || page.cursor != request.expectedCursor) return@synchronized null
            request.onlinePlayers += page.onlinePlayers
            request.whitelistedPlayers += page.whitelistedPlayers
            request.blockedPlayers += page.blockedPlayers
            request.knownPlayers += page.knownPlayers
            latestPlayerList =
                PlayerListPacket(
                    type = page.type,
                    requestId = page.requestId,
                    onlineCount = page.onlineCount,
                    maxPlayers = page.maxPlayers,
                    onlinePlayers = request.onlinePlayers.toList(),
                    whitelistedPlayers = request.whitelistedPlayers.toList(),
                    blockedPlayers = request.blockedPlayers.toList(),
                    knownPlayers = request.knownPlayers.toList(),
                    nextCursor = page.nextCursor,
                )
            request.expectedCursor = page.nextCursor
            playerListError = null
            if (page.nextCursor == null) playerListRequest = null
            page.nextCursor
        }

    fun updatePlayerDetail(playerDetail: PlayerDetail) {
        latestPlayerDetail = playerDetail
        playerDetailError = null
    }

    fun failPlayerDetail(message: String) {
        playerDetailError = message
    }

    fun clearPlayerDetailError() {
        playerDetailError = null
    }

    fun updatePlayerActionResult(result: PlayerActionResultPacket) {
        latestPlayerActionResult = result
    }

    fun updateFileRoots(roots: FileRootsPacket) {
        latestFileRoots = roots
    }

    fun updateFileList(list: FileListPacket) {
        latestFileList = list
    }

    fun updateFileActionResult(result: FileActionResultPacket) {
        latestFileActionResult = result
    }

    fun updateFileTransfer(view: FileTransferView) {
        synchronized(fileTransfers) {
            fileTransfers[view.transferId] = view
            while (fileTransfers.size > MAX_FILE_TRANSFER_HISTORY) fileTransfers.remove(fileTransfers.keys.first())
        }
    }

    fun openFileEditor(state: FileEditorState) {
        fileEditor = state
    }

    fun closeFileEditor() {
        fileEditor = null
    }

    fun addCommandResponse(response: CmdResponsePacket) {
        addConsoleLines(listOf("> ${response.command}") + response.lines)
    }

    fun addConsoleLines(lines: List<String>) {
        synchronized(console) {
            val bounded =
                if (lines.size > MAX_CONSOLE_LINES) {
                    lines.takeLast(MAX_CONSOLE_LINES)
                } else {
                    lines
                }
            console.addAll(bounded)
            if (console.size > MAX_CONSOLE_LINES) {
                console.subList(0, console.size - MAX_CONSOLE_LINES).clear()
            }
        }
    }

    fun clearConsole() {
        synchronized(console) {
            console.clear()
        }
    }

    fun reset() {
        markIdle()
        pendingTrust = null
        declinedTrust = null
        signInError = null
        commandCompletions = null
        latestStats = null
        serverAddress = null
        serverListName = null
        serverProtocol = PeerProtocol.LEGACY
        latestPlayerList = null
        latestPlayerDetail = null
        playerDetailError = null
        playerListError = null
        latestPlayerActionResult = null
        latestFileRoots = null
        latestFileList = null
        latestFileActionResult = null
        fileEditor = null
        AddonState.reset()
        EventState.reset()
        ProfilerState.reset()
        fileToolsFeed.reset()
        BackupState.reset()
        ActivityState.reset()
        ServerListState.reset()
        StatHistoryState.reset()
        AccessState.reset()
        AccessKeysState.reset()
        AlertState.reset()
        ServerSettingsState.reset()
        ConfigState.reset()
        ChatState.reset()
        ServerLogState.reset()
        synchronized(fileTransfers) { fileTransfers.clear() }
        synchronized(console) {
            console.clear()
        }
        synchronized(statHistory) {
            statHistory.clear()
        }
    }

    private const val MAX_CONSOLE_LINES = 500

    /** Ten minutes of samples at the one-second stat interval: the dashboard cards' trend lines. */
    const val MAX_STAT_HISTORY = 600
    private const val MAX_FILE_TRANSFER_HISTORY = 8
}

private data class PlayerListRequest(
    val requestId: String,
    var expectedCursor: String? = null,
    val onlinePlayers: MutableList<PlayerSummaryPacket> = mutableListOf(),
    val whitelistedPlayers: MutableList<PlayerSummaryPacket> = mutableListOf(),
    val blockedPlayers: MutableList<PlayerSummaryPacket> = mutableListOf(),
    val knownPlayers: MutableList<PlayerSummaryPacket> = mutableListOf(),
)
