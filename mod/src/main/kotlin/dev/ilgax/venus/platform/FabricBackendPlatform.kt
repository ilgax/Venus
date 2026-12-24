package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendActionOutcome
import dev.ilgax.venus.backend.BackendAddonEnvironment
import dev.ilgax.venus.backend.BackendAddonKind
import dev.ilgax.venus.backend.BackendBanRequest
import dev.ilgax.venus.backend.BackendConfig
import dev.ilgax.venus.backend.BackendFileRoot
import dev.ilgax.venus.backend.BackendLogger
import dev.ilgax.venus.backend.BackendMinekt
import dev.ilgax.venus.backend.BackendPlatform
import dev.ilgax.venus.backend.BackendPlayer
import dev.ilgax.venus.backend.BackendPlayerListSnapshot
import dev.ilgax.venus.backend.BackendPlayerProfile
import dev.ilgax.venus.backend.BackendPlayers
import dev.ilgax.venus.backend.BackendScheduler
import dev.ilgax.venus.backend.BackendServerLists
import dev.ilgax.venus.backend.BackendTask
import dev.ilgax.venus.backend.EventCommand
import dev.ilgax.venus.backend.EventPlayerPosition
import dev.ilgax.venus.network.ErrorPayload
import dev.ilgax.venus.network.TransferPayload
import dev.ilgax.venus.network.VenusRawAuthPayload
import dev.ilgax.venus.network.VenusRawDataPayload
import dev.ilgax.venus.network.VenusRawPayload
import dev.ilgax.venus.network.VenusRawReadyPayload
import dev.ilgax.venus.protocol.MAX_REASON_LENGTH
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerDetailPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.permissions.LevelBasedPermissionSet
import net.minecraft.server.players.NameAndId
import net.minecraft.server.players.UserBanListEntry
import net.minecraft.server.players.UserWhiteListEntry
import net.minecraft.world.level.GameType
import org.slf4j.Logger
import java.io.IOException
import java.nio.file.Path
import java.util.Date
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class FabricBackendPlatform(
    private val serverProvider: () -> MinecraftServer?,
    private val loggerDelegate: Logger,
    private val configProvider: () -> BackendConfig,
    private val rootSaver: ((List<BackendFileRoot>) -> List<BackendFileRoot>) -> List<BackendFileRoot>,
    override val dataDirectory: Path,
) : BackendPlatform {
    override val serverDirectory: Path =
        FabricLoader
            .getInstance()
            .gameDir
            .toAbsolutePath()
            .normalize()
    override val logger: BackendLogger =
        object : BackendLogger {
            override fun info(message: String) {
                loggerDelegate.info(message)
            }

            override fun warning(message: String) {
                loggerDelegate.warn(message)
            }

            override fun warning(
                message: String,
                error: Throwable,
            ) {
                loggerDelegate.warn(message, error)
            }
        }

    private val schedulerImpl = FabricBackendScheduler()
    override val scheduler: BackendScheduler = schedulerImpl
    override val config: BackendConfig
        get() = configProvider()
    private val players = FabricBackendPlayers(serverProvider)
    private val json = Json { explicitNulls = false }

    /** Gets the name, player and arguments of an event command that was run. */
    var onEventCommand: (String, String, String) -> Unit = { _, _, _ -> }
    private val eventCommands =
        FabricEventCommands(::isOperatorSource) { name, player, args -> onEventCommand(name, player, args) }

    init {
        ServerTickEvents.END_SERVER_TICK.register { schedulerImpl.tick() }
        // After the other mods, so a command of theirs is there first and is left alone.
        CommandRegistrationCallback.EVENT.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, COMMAND_PHASE)
        CommandRegistrationCallback.EVENT.register(COMMAND_PHASE) { dispatcher, _, _ -> eventCommands.register(dispatcher) }
    }

    override fun player(uuid: UUID): BackendPlayer? = serverProvider()?.playerList?.getPlayer(uuid)?.toBackendPlayer()

    override fun sendKey(
        player: BackendPlayer,
        data: String,
    ) = send(player, VenusRawPayload(data.toByteArray(Charsets.UTF_8)))

    override fun sendAuth(
        player: BackendPlayer,
        data: String,
    ) = send(player, VenusRawAuthPayload(data.toByteArray(Charsets.UTF_8)))

    override fun sendReady(
        player: BackendPlayer,
        data: String,
    ) = send(player, VenusRawReadyPayload(data.toByteArray(Charsets.UTF_8)))

    override fun sendError(
        player: BackendPlayer,
        data: String,
    ) = send(player, ErrorPayload(data))

    override fun sendData(
        player: BackendPlayer,
        data: String,
    ) = send(player, VenusRawDataPayload(data.toByteArray(Charsets.UTF_8)))

    override fun sendTransfer(
        player: BackendPlayer,
        data: String,
    ) = send(player, TransferPayload(data))

    override fun executeCommand(
        player: BackendPlayer,
        command: String,
        output: (String) -> Unit,
    ): Boolean =
        serverProvider()?.let {
            FabricCommandExecutor.execute(it, command, output)
        } ?: false

    override fun completeCommand(command: String): List<String> {
        val server = serverProvider() ?: return emptyList()
        val line = command.removePrefix("/")
        return runCatching {
            val dispatcher = server.commands.dispatcher
            val parse = dispatcher.parse(line, server.createCommandSourceStack())
            // Most suggestion providers answer at once; the timeout keeps a slow one from stalling the tick.
            dispatcher
                .getCompletionSuggestions(parse)
                .get(COMPLETION_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                .list
                .map { it.apply(line) }
        }.getOrDefault(emptyList())
    }

    override fun runServerCommand(command: String): Boolean =
        serverProvider()?.let { server ->
            FabricCommandExecutor.execute(server, command) { line -> loggerDelegate.info("[Venus event] {}", line) }
        } ?: false

    override fun captureServerCommand(
        command: String,
        output: (String) -> Unit,
    ): Boolean = serverProvider()?.let { FabricCommandExecutor.execute(it, command, output) } ?: false

    override fun hasCommand(name: String): Boolean =
        serverProvider()
            ?.commands
            ?.dispatcher
            ?.root
            ?.getChild(name) != null

    override fun broadcast(message: String) {
        val server = serverProvider() ?: return
        // Legacy section codes in a literal still color text, so &a etc. become them.
        val colored = LEGACY_COLOR.replace(message) { "\u00A7${it.groupValues[1].lowercase()}" }
        server.playerList.broadcastSystemMessage(Component.literal(colored), false)
    }

    override fun broadcastPlain(message: String): Boolean {
        val server = serverProvider() ?: return false
        val component = Component.literal(message)
        // Sent one by one: a system broadcast would come back through the chat events as a second line.
        server.sendSystemMessage(component)
        server.playerList.players.forEach { it.sendSystemMessage(component) }
        return true
    }

    override fun tell(
        name: String,
        message: String,
    ): Boolean {
        val player = onlinePlayer(name) ?: return false
        val colored = LEGACY_COLOR.replace(message) { "\u00A7${it.groupValues[1].lowercase()}" }
        player.sendSystemMessage(Component.literal(colored))
        return true
    }

    override fun isOperator(name: String): Boolean {
        val playerList = serverProvider()?.playerList ?: return false
        val player = onlinePlayer(name) ?: return false
        return playerList.isOp(player.nameAndId())
    }

    override fun onlinePlayerNames(): List<String> =
        serverProvider()
            ?.playerList
            ?.players
            ?.map { it.name.string }
            .orEmpty()

    private fun onlinePlayer(name: String): ServerPlayer? =
        serverProvider()?.playerList?.players?.firstOrNull { it.name.string.equals(name, ignoreCase = true) }

    override fun playerPositions(): List<EventPlayerPosition> =
        serverProvider()
            ?.playerList
            ?.players
            ?.map { EventPlayerPosition(it.name.string, it.level().worldId(), it.x, it.y, it.z) }
            .orEmpty()

    override fun setEventCommands(commands: List<EventCommand>) {
        val server = serverProvider() ?: return
        if (eventCommands.set(server.commands.dispatcher, commands)) {
            server.playerList.players.forEach(server.commands::sendCommands)
        }
    }

    /** Turns every event command off, for when the server stops. */
    fun clearEventCommands() {
        eventCommands.set(null, emptyList())
    }

    override fun commandTaken(name: String): Boolean = serverProvider()?.let { eventCommands.taken(it.commands.dispatcher, name) } ?: false

    override fun playerValue(
        name: String,
        key: String,
    ): String? = onlinePlayer(name)?.let { fabricPlayerValue(it, key) }

    override fun worldValue(
        player: String,
        key: String,
    ): String? {
        val level = onlinePlayer(player)?.level() ?: serverProvider()?.overworld() ?: return null
        return fabricWorldValue(level, key)
    }

    override fun score(
        player: String,
        objective: String,
    ): String? = serverProvider()?.let { fabricScore(it, player, objective) }

    private fun isOperatorSource(source: CommandSourceStack): Boolean =
        source.player?.let { source.server.playerList.isOp(it.nameAndId()) } ?: false

    override fun saveFileRoots(update: (List<BackendFileRoot>) -> List<BackendFileRoot>) = rootSaver(update)

    override fun buildStatsJson(requestedStats: List<String>): String =
        FabricStatsCollector.buildStatsJson(serverProvider(), requestedStats)

    override fun players(): BackendPlayers = players

    private val serverLists = FabricServerLists(serverProvider, players::remember)

    override fun serverLists(): BackendServerLists = serverLists

    override fun addons(): BackendAddonEnvironment {
        val loader = FabricLoader.getInstance()
        val minecraft =
            loader
                .getModContainer("minecraft")
                .map { it.metadata.version.friendlyString }
                .orElseThrow { IllegalStateException("Minecraft's version is unknown") }
        val self =
            loader
                .getModContainer("venus")
                .orElse(null)
                ?.origin
                ?.paths
                ?.firstOrNull { it.fileName?.toString()?.endsWith(".jar") == true }
        return BackendAddonEnvironment(
            kind = BackendAddonKind.MOD,
            // Quilt servers load Fabric mods too, so "fabric" covers both.
            loaders = listOf("fabric"),
            gameVersion = minecraft,
            directory = serverDirectory.resolve("mods"),
            selfFile = self,
        )
    }

    override fun minekt(): BackendMinekt? = FabricMinekt.current()

    private fun send(
        player: BackendPlayer,
        payload: CustomPacketPayload,
    ) {
        serverProvider()?.playerList?.getPlayer(player.uuid)?.let {
            ServerPlayNetworking.send(it, payload)
        }
    }
}

fun ServerPlayer.toBackendPlayer(): BackendPlayer = BackendPlayer(uuid, name.string)

private val LEGACY_COLOR = Regex("&([0-9a-fk-orA-FK-OR])")

private class FabricBackendScheduler : BackendScheduler {
    private val tasks = CopyOnWriteArrayList<ScheduledTask>()

    // Read from the file I/O threads when they schedule work.
    @Volatile
    private var tick = 0L

    override fun runLater(
        delayTicks: Long,
        task: () -> Unit,
    ): BackendTask {
        val scheduled = ScheduledTask(nextTick = tick + delayTicks, periodTicks = null, task = task)
        tasks.add(scheduled)
        return scheduled
    }

    override fun runRepeating(
        delayTicks: Long,
        periodTicks: Long,
        task: () -> Unit,
    ): BackendTask {
        val scheduled = ScheduledTask(nextTick = tick + delayTicks, periodTicks = periodTicks, task = task)
        tasks.add(scheduled)
        return scheduled
    }

    fun tick() {
        tick += 1
        tasks.forEach { scheduled ->
            if (scheduled.cancelled || scheduled.nextTick > tick) return@forEach
            scheduled.task()
            if (scheduled.cancelled) {
                tasks.remove(scheduled)
            } else if (scheduled.periodTicks == null) {
                scheduled.cancel()
                tasks.remove(scheduled)
            } else {
                scheduled.nextTick = tick + scheduled.periodTicks
            }
        }
    }

    private data class ScheduledTask(
        var nextTick: Long,
        val periodTicks: Long?,
        val task: () -> Unit,
        var cancelled: Boolean = false,
    ) : BackendTask {
        override fun cancel() {
            cancelled = true
        }
    }
}

private class FabricBackendPlayers(
    private val serverProvider: () -> MinecraftServer?,
) : BackendPlayers {
    // Names for players the server's lists don't hold: Venus's history, and profiles just looked up.
    @Volatile
    private var knownNames: (UUID) -> String? = { null }
    private val lookedUp = java.util.concurrent.ConcurrentHashMap<UUID, NameAndId>()

    override fun setKnownNames(lookup: (UUID) -> String?) {
        knownNames = lookup
    }

    /** Keeps the name of someone seen on a list, so taking them off can still be undone. */
    fun remember(identity: NameAndId) {
        lookedUp[identity.id()] = identity
    }

    override fun lookupProfile(name: String): BackendPlayerProfile? {
        val server = serverProvider() ?: return null
        val identity =
            if (!server.usesAuthentication()) {
                // Offline servers derive the uuid from the name, as the login does.
                NameAndId.createOffline(name)
            } else {
                server
                    .services()
                    .nameToIdCache()
                    .get(name)
                    .orElse(null)
                    ?: server
                        .services()
                        .profileResolver()
                        .fetchByName(name)
                        .map { NameAndId(it) }
                        .orElse(null)
            } ?: return null
        lookedUp[identity.id()] = identity
        return BackendPlayerProfile(identity.id(), identity.name())
    }

    override fun addToList(
        viewer: BackendPlayer,
        profile: BackendPlayerProfile,
        list: String,
        reason: String?,
        durationMinutes: Long?,
    ): BackendActionOutcome {
        val playerList = serverProvider()?.playerList ?: return BackendActionOutcome(false, "Server unavailable.")
        val identity = NameAndId(profile.uuid, profile.name)
        lookedUp[profile.uuid] = identity
        val result =
            when (list) {
                "whitelist" -> setWhitelisted(playerList, identity, true)
                "ban" -> {
                    val request = BackendBanRequest(true, reason?.trim()?.takeIf { it.isNotEmpty() }, durationMinutes)
                    setBanned(playerList, identity, playerList.getPlayer(profile.uuid), request)
                }
                "operator" -> setOperator(playerList, identity, true)
                else -> ActionResult.failure("Unknown list.")
            }
        return BackendActionOutcome(result.success, result.message)
    }

    /** The name and id of [uuid]: online, on a server list, just looked up or remembered by Venus. */
    private fun identityOf(
        playerList: net.minecraft.server.players.PlayerList,
        uuid: UUID,
    ): NameAndId? =
        playerList.getPlayer(uuid)?.nameAndId()
            ?: playerList.whiteList.entries
                .firstOrNull { it.user?.id() == uuid }
                ?.user
            ?: playerList.bans.entries
                .firstOrNull { it.user?.id() == uuid }
                ?.user
            ?: operatorIdentities(playerList).firstOrNull { it.id() == uuid }
            ?: lookedUp[uuid]
            ?: knownNames(uuid)?.let { NameAndId(uuid, it) }

    private fun operatorIdentities(playerList: net.minecraft.server.players.PlayerList): List<NameAndId> =
        try {
            playerList.ops.entries.mapNotNull { it.user }
        } catch (_: Exception) {
            emptyList()
        }

    override fun list(viewer: BackendPlayer): BackendPlayerListSnapshot {
        val server = serverProvider()
        val playerList = server?.playerList
        val onlinePlayers =
            playerList
                ?.players
                ?.map { it.toSummary(playerList.isWhiteListed(it.nameAndId()), playerList.isOp(it.nameAndId()), isBlocked(it.nameAndId())) }
                ?.sortedWith(playerSummaryComparator())
                ?: emptyList()
        val whitelistedPlayers =
            playerList
                ?.whiteList
                ?.entries
                ?.mapNotNull { entry ->
                    entry.user?.let { identity ->
                        identity.toSummary(
                            online = false,
                            whitelisted = true,
                            operator = playerList.isOp(identity),
                            blocked = isBlocked(identity),
                        )
                    }
                }?.sortedWith(playerSummaryComparator())
                ?: emptyList()
        val blockedPlayers =
            playerList
                ?.bans
                ?.entries
                ?.mapNotNull { entry ->
                    entry.user?.let { identity ->
                        identity.toSummary(
                            online = false,
                            whitelisted = playerList.isWhiteListed(identity),
                            operator = playerList.isOp(identity),
                            blocked = true,
                        )
                    }
                }?.sortedWith(playerSummaryComparator())
                ?: emptyList()
        val knownPlayers =
            playerList
                ?.let { list ->
                    operatorIdentities(list).mapNotNull {
                        it.toSummary(online = false, whitelisted = list.isWhiteListed(it), operator = true, blocked = isBlocked(it))
                    }
                }.orEmpty()
        return BackendPlayerListSnapshot(
            onlineCount = onlinePlayers.size,
            maxPlayers = server?.maxPlayers ?: 0,
            onlinePlayers = onlinePlayers,
            whitelistedPlayers = whitelistedPlayers,
            blockedPlayers = blockedPlayers,
            knownPlayers = knownPlayers,
        )
    }

    override fun detail(
        viewer: BackendPlayer,
        uuid: UUID,
    ): PlayerDetailPacket? {
        val playerList = serverProvider()?.playerList ?: return null
        val onlineTarget = playerList.getPlayer(uuid)
        val identity = identityOf(playerList, uuid) ?: return null
        val blocked = isBlocked(identity)
        val ban =
            if (blocked) playerList.bans.entries.firstOrNull { it.user?.id() == uuid } else null
        return PlayerDetailPacket(
            type = "player_detail",
            player =
                PlayerDetail(
                    uuid = identity.id().toString(),
                    name = identity.name(),
                    displayName = identity.name(),
                    online = onlineTarget != null,
                    operator = playerList.isOp(identity),
                    whitelisted = playerList.isWhiteListed(identity),
                    blocked = blocked,
                    banReason = ban?.reason?.take(MAX_REASON_LENGTH),
                    banSource = ban?.source?.take(MAX_REASON_LENGTH),
                    banCreated = ban?.created?.time,
                    banExpires = ban?.expires?.time,
                    gameMode =
                        onlineTarget
                            ?.gameMode
                            ?.gameModeForPlayer
                            ?.name
                            ?.lowercase(),
                    health = onlineTarget?.health?.toDouble(),
                    maxHealth = onlineTarget?.maxHealth?.toDouble(),
                    foodLevel = onlineTarget?.foodData?.foodLevel,
                    level = onlineTarget?.experienceLevel,
                    experienceProgress = onlineTarget?.experienceProgress,
                    world =
                        onlineTarget
                            ?.level()
                            ?.dimension()
                            ?.identifier()
                            ?.toString(),
                    x = onlineTarget?.x,
                    y = onlineTarget?.y,
                    z = onlineTarget?.z,
                ),
        )
    }

    override fun applyAction(
        viewer: BackendPlayer,
        packet: PlayerActionPacket,
    ): PlayerActionResultPacket {
        val playerList = serverProvider()?.playerList ?: return packet.toResult(false, "Server unavailable.")
        val uuid =
            try {
                UUID.fromString(packet.uuid)
            } catch (_: IllegalArgumentException) {
                return packet.toResult(false, "Invalid player uuid.")
            }
        val viewerPlayer = playerList.getPlayer(viewer.uuid) ?: return packet.toResult(false, "Player not found.")
        // Remembered, so someone who never joined can still be put back after being taken off a list.
        val targetIdentity =
            identityOf(playerList, uuid)?.also(::remember) ?: return packet.toResult(false, "Player not found.")
        val result = executeAction(playerList, viewerPlayer, targetIdentity, packet)
        return packet.toResult(result.success, result.message)
    }

    private fun executeAction(
        playerList: net.minecraft.server.players.PlayerList,
        viewer: ServerPlayer,
        targetIdentity: NameAndId,
        packet: PlayerActionPacket,
    ): ActionResult {
        val targetPlayer = playerList.getPlayer(targetIdentity.id())
        return when (packet.action) {
            "kick" ->
                withOnlineTarget(targetPlayer) { onlineTarget ->
                    onlineTarget.connection.disconnect(Component.literal("Kicked by Venus."))
                    ActionResult.success("Player kicked.")
                }
            "kill" ->
                withOnlineTarget(targetPlayer) { onlineTarget ->
                    executeServerCommand("kill ${onlineTarget.scoreboardName}")
                    ActionResult.success("Player killed.")
                }
            "heal" ->
                withOnlineTarget(targetPlayer) { onlineTarget ->
                    onlineTarget.health = onlineTarget.maxHealth
                    ActionResult.success("Player healed.")
                }
            "feed" ->
                withOnlineTarget(targetPlayer) { onlineTarget ->
                    onlineTarget.foodData.foodLevel = 20
                    ActionResult.success("Player fed.")
                }
            "set_whitelisted" -> {
                val value = packet.booleanValue() ?: return ActionResult.failure("Invalid whitelist value.")
                setWhitelisted(playerList, targetIdentity, value)
            }
            "set_blocked" -> {
                val request = BackendBanRequest.parse(packet.value) ?: return ActionResult.failure("Invalid blocked value.")
                if (request.banned) {
                    setBanned(playerList, targetIdentity, targetPlayer, request)
                } else {
                    playerList.bans.remove(targetIdentity)
                    persistBans(playerList) ?: return ActionResult.failure("Failed to save ban list.")
                    ActionResult.success("Player unbanned.")
                }
            }
            "set_operator" -> {
                val value = packet.booleanValue() ?: return ActionResult.failure("Invalid operator value.")
                setOperator(playerList, targetIdentity, value)
            }
            "set_game_mode" -> {
                val gameMode = packet.gameModeValue() ?: return ActionResult.failure("Invalid game mode.")
                withOnlineTarget(targetPlayer) { onlineTarget ->
                    if (onlineTarget.setGameMode(gameMode)) {
                        ActionResult.success("Game mode set to ${gameMode.name.lowercase()}.")
                    } else {
                        ActionResult.failure("Game mode change failed.")
                    }
                }
            }
            "teleport_admin_to_player" ->
                withOnlineTarget(targetPlayer) { onlineTarget ->
                    viewer.teleportTo(
                        onlineTarget.level(),
                        onlineTarget.x,
                        onlineTarget.y,
                        onlineTarget.z,
                        setOf(),
                        onlineTarget.yRot,
                        onlineTarget.xRot,
                        false,
                    )
                    ActionResult.success("Teleported to player.")
                }
            "teleport_player_to_admin" ->
                withOnlineTarget(targetPlayer) { onlineTarget ->
                    onlineTarget.teleportTo(
                        viewer.level(),
                        viewer.x,
                        viewer.y,
                        viewer.z,
                        setOf(),
                        viewer.yRot,
                        viewer.xRot,
                        false,
                    )
                    ActionResult.success("Teleported player to you.")
                }
            else -> ActionResult.failure("Unknown player action.")
        }
    }

    private fun setWhitelisted(
        playerList: net.minecraft.server.players.PlayerList,
        identity: NameAndId,
        value: Boolean,
    ): ActionResult {
        if (value) {
            playerList.whiteList.add(UserWhiteListEntry(identity))
        } else {
            playerList.whiteList.remove(identity)
        }
        persistWhitelist(playerList) ?: return ActionResult.failure("Failed to save whitelist.")
        return ActionResult.success(if (value) "Player whitelisted." else "Player removed from whitelist.")
    }

    private fun setBanned(
        playerList: net.minecraft.server.players.PlayerList,
        identity: NameAndId,
        online: ServerPlayer?,
        request: BackendBanRequest,
    ): ActionResult {
        val now = System.currentTimeMillis()
        val reason = request.reasonOrDefault()
        val expires = request.expiresAt(now)?.let { Date(it) }
        playerList.bans.add(UserBanListEntry(identity, Date(now), "Venus", expires, reason))
        persistBans(playerList) ?: return ActionResult.failure("Failed to save ban list.")
        online?.connection?.disconnect(Component.literal(reason))
        return ActionResult.success("Player banned.")
    }

    private fun setOperator(
        playerList: net.minecraft.server.players.PlayerList,
        identity: NameAndId,
        value: Boolean,
    ): ActionResult {
        if (value) {
            playerList.op(identity, java.util.Optional.of(LevelBasedPermissionSet.ADMIN), java.util.Optional.of(false))
        } else {
            playerList.deop(identity)
        }
        persistOps(playerList) ?: return ActionResult.failure("Failed to save operator list.")
        return ActionResult.success(if (value) "Player made operator." else "Player removed from operators.")
    }

    private fun executeServerCommand(command: String) {
        val server = serverProvider() ?: return
        server.commands.performPrefixedCommand(server.createCommandSourceStack(), command)
    }

    private fun persistWhitelist(playerList: net.minecraft.server.players.PlayerList): Unit? =
        try {
            playerList.whiteList.save()
            playerList.reloadWhiteList()
        } catch (_: IOException) {
            null
        }

    private fun persistBans(playerList: net.minecraft.server.players.PlayerList): Unit? =
        try {
            playerList.bans.save()
        } catch (_: IOException) {
            null
        }

    private fun persistOps(playerList: net.minecraft.server.players.PlayerList): Unit? =
        try {
            playerList.ops.save()
        } catch (_: IOException) {
            null
        }

    private fun withOnlineTarget(
        target: ServerPlayer?,
        action: (ServerPlayer) -> ActionResult,
    ): ActionResult {
        val onlineTarget = target ?: return ActionResult.failure("Player must be online.")
        return action(onlineTarget)
    }

    private fun PlayerActionPacket.booleanValue(): Boolean? = value?.jsonPrimitive?.booleanOrNull

    private fun PlayerActionPacket.gameModeValue(): GameType? =
        when (value?.jsonPrimitive?.contentOrNull?.lowercase()) {
            "survival" -> GameType.SURVIVAL
            "creative" -> GameType.CREATIVE
            "adventure" -> GameType.ADVENTURE
            "spectator" -> GameType.SPECTATOR
            else -> null
        }

    private fun NameAndId.toSummary(
        online: Boolean,
        whitelisted: Boolean,
        operator: Boolean,
        blocked: Boolean,
    ): PlayerSummaryPacket? {
        val playerName = name().takeIf { it.isNotBlank() } ?: return null
        return PlayerSummaryPacket(
            uuid = id().toString(),
            name = playerName,
            displayName = playerName,
            online = online,
            operator = operator,
            whitelisted = whitelisted,
            blocked = blocked,
        )
    }

    private fun ServerPlayer.toSummary(
        whitelisted: Boolean,
        operator: Boolean,
        blocked: Boolean,
    ): PlayerSummaryPacket = nameAndId().toSummary(true, whitelisted, operator, blocked)!!

    private fun isBlocked(identity: NameAndId): Boolean = serverProvider()?.playerList?.bans?.isBanned(identity) == true

    private fun playerSummaryComparator(): Comparator<PlayerSummaryPacket> =
        compareBy<PlayerSummaryPacket> { it.name.lowercase() }
            .thenBy { it.uuid }

    private fun PlayerActionPacket.toResult(
        success: Boolean,
        message: String,
    ): PlayerActionResultPacket =
        PlayerActionResultPacket(
            type = "player_action_result",
            requestId = requestId,
            uuid = uuid,
            action = action,
            success = success,
            message = message,
        )

    private data class ActionResult(
        val success: Boolean,
        val message: String,
    ) {
        companion object {
            fun success(message: String) = ActionResult(true, message)

            fun failure(message: String) = ActionResult(false, message)
        }
    }
}

private const val COMPLETION_TIMEOUT_MS = 250L
private val COMMAND_PHASE = Identifier.fromNamespaceAndPath("venus", "event_commands")
