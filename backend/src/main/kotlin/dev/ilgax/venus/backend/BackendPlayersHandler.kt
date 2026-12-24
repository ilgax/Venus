package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.MAX_PLAYERS_PER_LIST
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerAddPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerDetailGetPacket
import dev.ilgax.venus.protocol.PlayerListGetPacket
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class BackendPlayersHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val errors: BackendRequestErrors = BackendRequestErrors(platform, json),
    /** Joins and leaves Venus has seen; null leaves the page with online, whitelisted and banned players only. */
    private val history: PlayerHistoryStore? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Name lookups may call Mojang, so they run here. */
    private val lookups: Executor =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Venus player lookups").apply { isDaemon = true } },
) {
    private val listSnapshots = ConcurrentHashMap<UUID, PlayerListCursorState>()
    private val adds = BackendRateLimit(MAX_ADDS_PER_WINDOW, clock)

    fun handleListGet(
        player: BackendPlayer,
        packet: PlayerListGetPacket,
    ) {
        val state =
            if (packet.cursor == null) {
                createCursorState(packet.requestId, withLastSeen(withKnownPlayers(platform.players().list(player)))).also {
                    listSnapshots[player.uuid] =
                        it
                }
            } else {
                listSnapshots[player.uuid]?.takeIf {
                    it.requestId == packet.requestId && it.nextCursor == packet.cursor
                }
            }
        if (state == null) {
            platform.logger.warning("${player.name} sent stale player list cursor")
            errors.send(player, packet.type, packet.requestId, "stale_cursor", "The player list changed while loading. Reload it.")
            return
        }
        val page = synchronized(state) { buildPage(packet, state) }
        if (page == null) {
            listSnapshots.remove(player.uuid, state)
            platform.logger.warning("Player list entry for ${player.name} exceeded the packet limit")
            errors.send(player, packet.type, packet.requestId, "too_large", "A player entry is too large to send.")
            return
        }
        if (page.nextCursor == null) listSnapshots.remove(player.uuid, state)
        platform.sendData(player, json.encodeToString(PlayerListPacket.serializer(), page))
    }

    fun handleDetailGet(
        player: BackendPlayer,
        packet: PlayerDetailGetPacket,
    ) {
        val uuid =
            try {
                UUID.fromString(packet.uuid)
            } catch (_: IllegalArgumentException) {
                platform.logger.warning("${player.name} requested invalid player uuid: ${packet.uuid}")
                errors.send(player, packet.type, null, "invalid_request", "Invalid player uuid.")
                return
            }
        if (!sendDetailSnapshot(player, uuid)) {
            errors.send(player, packet.type, null, "not_found", "That player could not be found.")
        }
    }

    fun handleAction(
        player: BackendPlayer,
        packet: PlayerActionPacket,
    ) {
        try {
            UUID.fromString(packet.uuid)
        } catch (_: IllegalArgumentException) {
            sendActionResult(player, packet, success = false, message = "Invalid player uuid.")
            return
        }
        val result =
            try {
                platform.players().applyAction(player, packet)
            } catch (e: Exception) {
                platform.logger.warning("${player.name} sent invalid player_action value: ${e.message}")
                sendActionResult(player, packet, success = false, message = "Invalid player action value.")
                return
            }
        platform.sendData(player, json.encodeToString(result))
        if (result.success) {
            cleanupPlayer(player.uuid)
            sendDetailSnapshot(player, UUID.fromString(packet.uuid))
        }
    }

    /** Looks [PlayerAddPacket.name] up (off the main thread) and puts the player on the chosen list. */
    fun handleAdd(
        player: BackendPlayer,
        packet: PlayerAddPacket,
    ) {
        val name = packet.name.trim()
        // Names go into console commands on some paths, so nothing but the characters a name can have gets through.
        if (!PLAYER_NAME.matches(name)) {
            sendAddResult(player, packet, ZERO_UUID, false, "That isn't a valid player name.")
            return
        }
        if (!adds.allow(player.uuid)) {
            sendAddResult(player, packet, ZERO_UUID, false, "Too many changes. Try again in a moment.")
            return
        }
        lookups.execute {
            var missing = "No player named $name was found."
            val profile =
                try {
                    platform.players().lookupProfile(name)
                } catch (e: Exception) {
                    platform.logger.warning("Venus could not look up player $name", e)
                    missing = "Could not look up $name. Try again in a moment."
                    null
                }
            if (profile == null) {
                platform.scheduler.runLater(1) { sendAddResult(player, packet, ZERO_UUID, false, missing) }
                return@execute
            }
            history?.remember(profile.uuid, profile.name)
            platform.scheduler.runLater(1) {
                val outcome =
                    try {
                        platform.players().addToList(player, profile, packet.list, cleanReason(packet.reason), packet.durationMinutes)
                    } catch (e: Exception) {
                        platform.logger.warning("Venus could not add ${profile.name} to ${packet.list}", e)
                        BackendActionOutcome(false, "Could not add ${profile.name}.")
                    }
                sendAddResult(player, packet, profile.uuid.toString(), outcome.success, outcome.message)
            }
        }
    }

    fun cleanupPlayer(uuid: UUID) {
        listSnapshots.remove(uuid)
    }

    fun shutdown() {
        (lookups as? ExecutorService)?.shutdownNow()
    }

    /** Adds the offline players Venus has seen (and the platform knows) that are on no list, most recent first. */
    private fun withKnownPlayers(snapshot: BackendPlayerListSnapshot): BackendPlayerListSnapshot {
        val store = history ?: return snapshot
        val listed = (snapshot.onlinePlayers + snapshot.whitelistedPlayers + snapshot.blockedPlayers).mapTo(HashSet()) { it.uuid }
        val fromPlatform = snapshot.knownPlayers.filter { listed.add(it.uuid) }
        val records = store.all().associate { it.first.toString() to it.second }
        val fromHistory =
            records
                .filterKeys { it !in listed }
                .map { (uuid, record) -> PlayerSummaryPacket(uuid, record.name, record.name, false, false, false, false) }
        val known =
            (fromPlatform + fromHistory)
                .sortedWith(compareByDescending<PlayerSummaryPacket> { records[it.uuid]?.lastSeen ?: 0L }.thenBy { it.name.lowercase() })
                .take(MAX_KNOWN_PLAYERS)
        return snapshot.copy(knownPlayers = known)
    }

    /** Adds when each offline player was last here, where Venus has seen them. */
    private fun withLastSeen(snapshot: BackendPlayerListSnapshot): BackendPlayerListSnapshot {
        val store = history ?: return snapshot
        val online = snapshot.onlinePlayers.mapTo(HashSet()) { it.uuid }
        val seen = store.all().associate { it.first.toString() to it.second.lastSeen }

        fun List<PlayerSummaryPacket>.dated() =
            map { player ->
                val time = seen[player.uuid]?.takeIf { it > 0 && !player.online && player.uuid !in online }
                if (time == null) player else player.copy(lastSeen = time)
            }
        return snapshot.copy(
            whitelistedPlayers = snapshot.whitelistedPlayers.dated(),
            blockedPlayers = snapshot.blockedPlayers.dated(),
            knownPlayers = snapshot.knownPlayers.dated(),
        )
    }

    private fun withHistory(detail: PlayerDetail): PlayerDetail {
        val record = runCatching { UUID.fromString(detail.uuid) }.getOrNull()?.let { history?.get(it) } ?: return detail
        val now = clock()
        return detail.copy(
            firstSeen = record.firstSeen.takeIf { it > 0 },
            lastSeen = if (detail.online) now else record.lastSeen.takeIf { it > 0 },
            playtimeSeconds = record.playtimeAt(now) / 1000,
            pastNames = record.pastNames,
        )
    }

    private fun sendAddResult(
        player: BackendPlayer,
        packet: PlayerAddPacket,
        uuid: String,
        success: Boolean,
        message: String,
    ) {
        val result =
            PlayerActionResultPacket(
                type = "player_action_result",
                requestId = packet.requestId,
                uuid = uuid,
                action = "add_${packet.list}",
                success = success,
                message = message.take(MAX_ACTION_MESSAGE_LENGTH),
            )
        platform.sendData(player, json.encodeToString(result))
    }

    private fun createCursorState(
        requestId: String,
        snapshot: BackendPlayerListSnapshot,
    ): PlayerListCursorState =
        PlayerListCursorState(
            requestId = requestId,
            snapshot = snapshot,
            entries =
                snapshot.onlinePlayers.map { CategorizedPlayer(PlayerCategory.ONLINE, it) } +
                    snapshot.whitelistedPlayers.map { CategorizedPlayer(PlayerCategory.WHITELISTED, it) } +
                    snapshot.blockedPlayers.map { CategorizedPlayer(PlayerCategory.BLOCKED, it) } +
                    snapshot.knownPlayers.map { CategorizedPlayer(PlayerCategory.KNOWN, it) },
        )

    private fun buildPage(
        request: PlayerListGetPacket,
        state: PlayerListCursorState,
    ): PlayerListPacket? {
        val online = mutableListOf<PlayerSummaryPacket>()
        val whitelisted = mutableListOf<PlayerSummaryPacket>()
        val blocked = mutableListOf<PlayerSummaryPacket>()
        val known = mutableListOf<PlayerSummaryPacket>()
        val start = state.index
        while (state.index < state.entries.size && state.index - start < MAX_PLAYERS_PER_LIST) {
            val entry = state.entries[state.index]
            val destination =
                when (entry.category) {
                    PlayerCategory.ONLINE -> online
                    PlayerCategory.WHITELISTED -> whitelisted
                    PlayerCategory.BLOCKED -> blocked
                    PlayerCategory.KNOWN -> known
                }
            destination += entry.player
            val candidate =
                pagePacket(
                    request,
                    state,
                    online,
                    whitelisted,
                    blocked,
                    known,
                    "00000000-0000-0000-0000-000000000000",
                )
            if (json.encodeToString(PlayerListPacket.serializer(), candidate).toByteArray(Charsets.UTF_8).size > MAX_PACKET_SIZE) {
                destination.removeLast()
                break
            }
            state.index += 1
        }
        if (state.index == start && state.index < state.entries.size) return null
        val nextCursor = if (state.index < state.entries.size) UUID.randomUUID().toString() else null
        state.nextCursor = nextCursor
        return pagePacket(request, state, online, whitelisted, blocked, known, nextCursor)
    }

    private fun pagePacket(
        request: PlayerListGetPacket,
        state: PlayerListCursorState,
        online: List<PlayerSummaryPacket>,
        whitelisted: List<PlayerSummaryPacket>,
        blocked: List<PlayerSummaryPacket>,
        known: List<PlayerSummaryPacket>,
        nextCursor: String?,
    ) = PlayerListPacket(
        type = "player_list",
        requestId = request.requestId,
        onlineCount = state.snapshot.onlineCount,
        maxPlayers = state.snapshot.maxPlayers,
        onlinePlayers = online,
        whitelistedPlayers = whitelisted,
        blockedPlayers = blocked,
        knownPlayers = known,
        cursor = request.cursor,
        nextCursor = nextCursor,
    )

    private fun sendDetailSnapshot(
        player: BackendPlayer,
        uuid: UUID,
    ): Boolean {
        val detail = platform.players().detail(player, uuid) ?: return false
        platform.sendData(player, json.encodeToString(detail.copy(player = withHistory(detail.player))))
        return true
    }

    private fun sendActionResult(
        player: BackendPlayer,
        packet: PlayerActionPacket,
        success: Boolean,
        message: String,
    ) {
        val response =
            PlayerActionResultPacket(
                type = "player_action_result",
                requestId = packet.requestId,
                uuid = packet.uuid,
                action = packet.action,
                success = success,
                message = message,
            )
        platform.sendData(player, json.encodeToString(response))
    }
}

private data class PlayerListCursorState(
    val requestId: String,
    val snapshot: BackendPlayerListSnapshot,
    val entries: List<CategorizedPlayer>,
    var index: Int = 0,
    var nextCursor: String? = null,
)

private data class CategorizedPlayer(
    val category: PlayerCategory,
    val player: PlayerSummaryPacket,
)

private enum class PlayerCategory { ONLINE, WHITELISTED, BLOCKED, KNOWN }

private const val ZERO_UUID = "00000000-0000-0000-0000-000000000000"
private const val MAX_KNOWN_PLAYERS = 2000
private const val MAX_ADDS_PER_WINDOW = 20
private val PLAYER_NAME = Regex("[A-Za-z0-9_.\\-]{1,32}")
