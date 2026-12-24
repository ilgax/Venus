package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendActionOutcome
import dev.ilgax.venus.backend.BackendAddonEnvironment
import dev.ilgax.venus.backend.BackendAddonKind
import dev.ilgax.venus.backend.BackendBanRequest
import dev.ilgax.venus.backend.BackendConfig
import dev.ilgax.venus.backend.BackendFileRoot
import dev.ilgax.venus.backend.BackendLogger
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
import dev.ilgax.venus.config.VenusConfig
import dev.ilgax.venus.protocol.MAX_REASON_LENGTH
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerDetailPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.stats.StatsCollector
import io.papermc.paper.ban.BanListType
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.minecraft.server.players.NameAndId
import org.bukkit.BanEntry
import org.bukkit.GameMode
import org.bukkit.OfflinePlayer
import org.bukkit.attribute.Attribute
import org.bukkit.ban.ProfileBanList
import org.bukkit.craftbukkit.CraftServer
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import java.nio.file.Path
import java.util.Date
import java.util.UUID
import java.util.logging.Level

class PaperBackendPlatform(
    private val plugin: JavaPlugin,
    private val sendKeyPacket: (Player, String) -> Unit = { _, _ -> },
    private val sendAuthPacket: (Player, String) -> Unit = { _, _ -> },
    private val sendReadyPacket: (Player, String) -> Unit = { _, _ -> },
    private val sendErrorPacket: (Player, String) -> Unit = { _, _ -> },
    private val sendDataPacket: (Player, String) -> Unit = { _, _ -> },
    private val sendTransferPacket: (Player, String) -> Unit = { _, _ -> },
    /** Venus's own jar (JavaPlugin.getFile is only visible to the plugin class). */
    private val selfFile: () -> java.io.File? = { null },
) : BackendPlatform {
    override val serverDirectory: Path
        get() =
            plugin.server.worldContainer
                .toPath()
                .toAbsolutePath()
                .normalize()
    override val dataDirectory: Path
        get() =
            plugin.dataFolder
                .toPath()
                .toAbsolutePath()
                .normalize()
    override val logger: BackendLogger =
        object : BackendLogger {
            override fun info(message: String) {
                plugin.logger.info(message)
            }

            override fun warning(message: String) {
                plugin.logger.warning(message)
            }

            override fun warning(
                message: String,
                error: Throwable,
            ) {
                plugin.logger.log(Level.WARNING, message, error)
            }
        }

    override val scheduler: BackendScheduler =
        object : BackendScheduler {
            override fun runLater(
                delayTicks: Long,
                task: () -> Unit,
            ): BackendTask {
                val bukkitTask = plugin.server.scheduler.runTaskLater(plugin, Runnable(task), delayTicks)
                return BackendTask { bukkitTask.cancel() }
            }

            override fun runRepeating(
                delayTicks: Long,
                periodTicks: Long,
                task: () -> Unit,
            ): BackendTask {
                val bukkitTask = plugin.server.scheduler.runTaskTimer(plugin, Runnable(task), delayTicks, periodTicks)
                return BackendTask { bukkitTask.cancel() }
            }
        }

    override val config: BackendConfig
        get() =
            BackendConfig(
                maxUsers = VenusConfig.maxUsers,
                authTimeoutSeconds = VenusConfig.authTimeoutSeconds,
                files = VenusConfig.files,
                addons = VenusConfig.addons,
                events = VenusConfig.events,
                backups = VenusConfig.backups,
            )

    private val players = PaperBackendPlayers(plugin)

    /** Gets the name, player and arguments of an event command that was run. */
    var onEventCommand: (String, String, String) -> Unit = { _, _, _ -> }
    private val eventCommands = PaperEventCommands(plugin) { name, player, args -> onEventCommand(name, player, args) }

    override fun saveFileRoots(update: (List<BackendFileRoot>) -> List<BackendFileRoot>) = VenusConfig.saveRoots(plugin, update)

    override fun player(uuid: UUID): BackendPlayer? = plugin.server.getPlayer(uuid)?.toBackendPlayer()

    override fun sendKey(
        player: BackendPlayer,
        data: String,
    ) {
        plugin.server.getPlayer(player.uuid)?.let { sendKeyPacket(it, data) }
    }

    override fun sendAuth(
        player: BackendPlayer,
        data: String,
    ) {
        plugin.server.getPlayer(player.uuid)?.let { sendAuthPacket(it, data) }
    }

    override fun sendReady(
        player: BackendPlayer,
        data: String,
    ) {
        plugin.server.getPlayer(player.uuid)?.let { sendReadyPacket(it, data) }
    }

    override fun sendError(
        player: BackendPlayer,
        data: String,
    ) {
        plugin.server.getPlayer(player.uuid)?.let { sendErrorPacket(it, data) }
    }

    override fun sendData(
        player: BackendPlayer,
        data: String,
    ) {
        plugin.server.getPlayer(player.uuid)?.let { sendDataPacket(it, data) }
    }

    override fun sendTransfer(
        player: BackendPlayer,
        data: String,
    ) {
        plugin.server.getPlayer(player.uuid)?.let { sendTransferPacket(it, data) }
    }

    override fun executeCommand(
        player: BackendPlayer,
        command: String,
        output: (String) -> Unit,
    ): Boolean = captureServerCommand(command, output)

    override fun completeCommand(command: String): List<String> {
        val line = command.removePrefix("/")
        // Bukkit completes the last word only; put each back on the line so the client gets whole commands.
        val words =
            runCatching { plugin.server.commandMap.tabComplete(plugin.server.consoleSender, line) }.getOrNull()
                ?: return emptyList()
        val head = line.substringBeforeLast(' ', "")
        return words.map { if (' ' in line) "$head $it" else it }
    }

    override fun runServerCommand(command: String): Boolean = plugin.server.dispatchCommand(plugin.server.consoleSender, command)

    override fun captureServerCommand(
        command: String,
        output: (String) -> Unit,
    ): Boolean {
        // A sender with the console's permissions whose answers come back here instead of the log.
        val sender =
            plugin.server.createCommandSender { component ->
                output(PlainTextComponentSerializer.plainText().serialize(component))
            }
        return plugin.server.dispatchCommand(sender, command)
    }

    override fun hasCommand(name: String): Boolean {
        val server = plugin.server
        if (server.commandMap.getCommand(name) != null || server.pluginManager.getPlugin(name) != null) return true
        // Paper's built-in spark, in case its command isn't in the command map yet.
        return name == "spark" &&
            runCatching { Class.forName("me.lucko.spark.paper.PaperSparkPlugin", false, server.javaClass.classLoader) }.isSuccess
    }

    override fun broadcast(message: String) {
        plugin.server.broadcast(LegacyComponentSerializer.legacyAmpersand().deserialize(message))
    }

    override fun broadcastPlain(message: String): Boolean {
        val component = Component.text(message)
        // Sent one by one: Server.broadcast would come back through BroadcastMessageEvent as a second line.
        plugin.server.consoleSender.sendMessage(component)
        plugin.server.onlinePlayers.forEach { it.sendMessage(component) }
        return true
    }

    override fun tell(
        name: String,
        message: String,
    ): Boolean {
        val player = plugin.server.onlinePlayers.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return false
        player.sendMessage(LegacyComponentSerializer.legacyAmpersand().deserialize(message))
        return true
    }

    override fun isOperator(name: String): Boolean = plugin.server.operators.any { it.name.equals(name, ignoreCase = true) }

    override fun onlinePlayerNames(): List<String> = plugin.server.onlinePlayers.map { it.name }

    override fun playerPositions(): List<EventPlayerPosition> =
        plugin.server.onlinePlayers.map {
            val location = it.location
            EventPlayerPosition(it.name, it.world.worldId(), location.x, location.y, location.z)
        }

    override fun setEventCommands(commands: List<EventCommand>) = eventCommands.set(commands)

    /** Removes every event command, for when the plugin is disabled. */
    fun clearEventCommands() = eventCommands.set(emptyList())

    override fun commandTaken(name: String): Boolean = eventCommands.taken(name)

    override fun runVanillaCommand(command: String): Boolean = runServerCommand(vanillaCommand(command))

    override fun playerValue(
        name: String,
        key: String,
    ): String? = onlinePlayer(name)?.let { paperPlayerValue(it, key) }

    override fun worldValue(
        player: String,
        key: String,
    ): String? {
        // The first world is the overworld.
        val world = onlinePlayer(player)?.world ?: plugin.server.worlds.firstOrNull() ?: return null
        return paperWorldValue(world, key)
    }

    override fun score(
        player: String,
        objective: String,
    ): String? {
        val found =
            plugin.server.scoreboardManager.mainScoreboard
                .getObjective(objective) ?: return null
        return found
            .getScore(player)
            .takeIf { it.isScoreSet }
            ?.score
            ?.toString()
    }

    private fun onlinePlayer(name: String): Player? = plugin.server.onlinePlayers.firstOrNull { it.name.equals(name, ignoreCase = true) }

    override fun buildStatsJson(requestedStats: List<String>): String =
        StatsCollector
            .buildStatsJson(plugin.server, requestedStats)

    override fun players(): BackendPlayers = players

    private val serverLists = PaperServerLists(plugin, players::remember)

    override fun serverLists(): BackendServerLists = serverLists

    override fun addons(): BackendAddonEnvironment {
        val server = plugin.server
        // Purpur runs Paper plugins too, and some projects only tag Purpur.
        val purpur = server.name.equals("Purpur", ignoreCase = true)
        val loaders = listOf("paper", "spigot", "bukkit") + if (purpur) listOf("purpur") else emptyList()
        return BackendAddonEnvironment(
            kind = BackendAddonKind.PLUGIN,
            loaders = loaders,
            gameVersion = server.minecraftVersion,
            directory =
                plugin.dataFolder.parentFile
                    .toPath()
                    .toAbsolutePath()
                    .normalize(),
            updateDirectory =
                server.updateFolderFile
                    .toPath()
                    .toAbsolutePath()
                    .normalize(),
            selfFile = selfFile()?.toPath(),
        )
    }
}

fun Player.toBackendPlayer(): BackendPlayer = BackendPlayer(uniqueId, name)

/** How many offline players with saved data the list offers at most. */
private const val MAX_KNOWN_OFFLINE = 3000

private class PaperBackendPlayers(
    private val plugin: JavaPlugin,
) : BackendPlayers {
    // Names for players the server has no name on file for: Venus's history, and profiles just looked up.
    @Volatile
    private var knownNames: (UUID) -> String? = { null }
    private val lookedUp = java.util.concurrent.ConcurrentHashMap<UUID, String>()

    override fun list(viewer: BackendPlayer): BackendPlayerListSnapshot {
        val bannedUuids =
            plugin.server.bannedPlayers
                .map { it.uniqueId }
                .toSet()
        val onlinePlayers =
            plugin.server.onlinePlayers
                .mapNotNull { onlinePlayer -> onlinePlayer.toSummary(blocked = onlinePlayer.uniqueId in bannedUuids) }
                .sortedWith(playerSummaryComparator())
        val whitelistedPlayers =
            plugin.server.whitelistedPlayers
                .mapNotNull { offlinePlayer -> offlinePlayer.toSummary(blocked = offlinePlayer.uniqueId in bannedUuids) }
                .sortedWith(playerSummaryComparator())
        val blockedPlayers =
            plugin.server.bannedPlayers
                .mapNotNull { offlinePlayer -> offlinePlayer.toSummary(blocked = true) }
                .sortedWith(playerSummaryComparator())

        // Operators and everyone with saved player data; a failure here only costs the extra rows.
        val knownPlayers =
            try {
                (plugin.server.operators + plugin.server.offlinePlayers)
                    .filter { !it.isOnline }
                    .distinctBy { it.uniqueId }
                    .mapNotNull { it.toSummary(blocked = it.uniqueId in bannedUuids) }
                    .take(MAX_KNOWN_OFFLINE)
            } catch (_: Exception) {
                emptyList()
            }

        return BackendPlayerListSnapshot(
            onlineCount = plugin.server.onlinePlayers.size,
            maxPlayers = plugin.server.maxPlayers,
            onlinePlayers = onlinePlayers,
            whitelistedPlayers = whitelistedPlayers,
            blockedPlayers = blockedPlayers,
            knownPlayers = knownPlayers,
        )
    }

    override fun setKnownNames(lookup: (UUID) -> String?) {
        knownNames = lookup
    }

    /** Keeps the name of someone seen on a list, so taking them off can still be undone. */
    fun remember(
        uuid: UUID,
        name: String,
    ) {
        lookedUp[uuid] = name
    }

    override fun lookupProfile(name: String): BackendPlayerProfile? {
        val server = plugin.server
        val cached = server.getOfflinePlayerIfCached(name)
        if (cached != null) return BackendPlayerProfile(cached.uniqueId, cached.name ?: name).also { lookedUp[it.uuid] = it.name }
        if (!server.onlineMode) {
            // Offline servers derive the uuid from the name, as the login does.
            val uuid = UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray(Charsets.UTF_8))
            return BackendPlayerProfile(uuid, name).also { lookedUp[it.uuid] = it.name }
        }
        val profile = server.createProfile(name)
        if (!profile.complete(false)) return null
        val id = profile.id ?: return null
        return BackendPlayerProfile(id, profile.name ?: name).also { lookedUp[it.uuid] = it.name }
    }

    override fun addToList(
        viewer: BackendPlayer,
        profile: BackendPlayerProfile,
        list: String,
        reason: String?,
        durationMinutes: Long?,
    ): BackendActionOutcome {
        lookedUp[profile.uuid] = profile.name
        val server = plugin.server
        val cached = server.getOfflinePlayerIfCached(profile.name)
        return when (list) {
            "ban" -> {
                val request = BackendBanRequest(true, reason?.trim()?.takeIf { it.isNotEmpty() }, durationMinutes)
                ban(server.getOfflinePlayer(profile.uuid), profile.name, request)
                BackendActionOutcome(true, "${profile.name} banned.")
            }
            // A player the server has never cached has no name on file, so the vanilla commands do the adding.
            "whitelist" ->
                if (cached != null) {
                    cached.isWhitelisted = true
                    BackendActionOutcome(true, "${profile.name} whitelisted.")
                } else {
                    runConsole("whitelist add ${profile.name}", "${profile.name} whitelisted.")
                }
            "operator" ->
                if (cached != null) {
                    cached.isOp = true
                    BackendActionOutcome(true, "${profile.name} is now an operator.")
                } else {
                    runConsole("op ${profile.name}", "${profile.name} is now an operator.")
                }
            else -> BackendActionOutcome(false, "Unknown list.")
        }
    }

    private fun runConsole(
        command: String,
        done: String,
    ): BackendActionOutcome =
        if (plugin.server.dispatchCommand(plugin.server.consoleSender, command)) {
            BackendActionOutcome(true, done)
        } else {
            BackendActionOutcome(false, "The server refused that.")
        }

    /** Bans [target] (known as [name]) for the length [request] asks and kicks them if they are online. */
    private fun ban(
        target: OfflinePlayer,
        name: String?,
        request: BackendBanRequest,
    ) {
        val message = request.reasonOrDefault()
        val expires = request.expiresAt(System.currentTimeMillis())?.let { Date(it) }
        val profile =
            if (target.name == null && name != null) plugin.server.createProfile(target.uniqueId, name) else target.playerProfile
        profileBanList().addBan(profile, message, expires, "Venus")
        target.player?.kick(Component.text(message))
    }

    override fun detail(
        viewer: BackendPlayer,
        uuid: UUID,
    ): PlayerDetailPacket? {
        val target = resolvePlayer(uuid) ?: return null
        return PlayerDetailPacket(
            type = "player_detail",
            player = target.toDetail(blocked = isBlocked(target)),
        )
    }

    override fun applyAction(
        viewer: BackendPlayer,
        packet: PlayerActionPacket,
    ): PlayerActionResultPacket {
        val uuid =
            try {
                UUID.fromString(packet.uuid)
            } catch (_: IllegalArgumentException) {
                return packet.toResult(false, "Invalid player uuid.")
            }
        val target = resolvePlayer(uuid) ?: return packet.toResult(false, "Player not found.")
        val viewerPlayer = plugin.server.getPlayer(viewer.uuid) ?: return packet.toResult(false, "Player not found.")
        val result = executeAction(viewerPlayer, target, packet)
        return packet.toResult(result.success, result.message)
    }

    private fun executeAction(
        player: Player,
        target: OfflinePlayer,
        packet: PlayerActionPacket,
    ): ActionResult =
        when (packet.action) {
            "kick" ->
                withOnlineTarget(target) { onlineTarget ->
                    onlineTarget.kick(Component.text("Kicked by Venus."))
                    ActionResult.success("Player kicked.")
                }
            "kill" ->
                withOnlineTarget(target) { onlineTarget ->
                    if (plugin.server.dispatchCommand(plugin.server.consoleSender, "kill ${onlineTarget.name}")) {
                        ActionResult.success("Player killed.")
                    } else {
                        ActionResult.failure("Kill command failed.")
                    }
                }
            "heal" ->
                withOnlineTarget(target) { onlineTarget ->
                    onlineTarget.health = onlineTarget.maxHealthValue()
                    ActionResult.success("Player healed.")
                }
            "feed" ->
                withOnlineTarget(target) { onlineTarget ->
                    onlineTarget.foodLevel = 20
                    ActionResult.success("Player fed.")
                }
            "set_whitelisted" -> {
                val value = packet.booleanValue() ?: return ActionResult.failure("Invalid whitelist value.")
                named(target).isWhitelisted = value
                ActionResult.success(if (value) "Player whitelisted." else "Player removed from whitelist.")
            }
            "set_blocked" -> {
                val request = BackendBanRequest.parse(packet.value) ?: return ActionResult.failure("Invalid blocked value.")
                if (request.banned) {
                    ban(target, target.playerName(), request)
                    ActionResult.success("Player banned.")
                } else {
                    pardon(target)
                    ActionResult.success("Player unbanned.")
                }
            }
            "set_operator" -> {
                val value = packet.booleanValue() ?: return ActionResult.failure("Invalid operator value.")
                named(target).isOp = value
                ActionResult.success(if (value) "Player made operator." else "Player removed from operators.")
            }
            "set_game_mode" -> {
                val gameMode = packet.gameModeValue() ?: return ActionResult.failure("Invalid game mode.")
                withOnlineTarget(target) { onlineTarget ->
                    onlineTarget.gameMode = gameMode
                    ActionResult.success("Game mode set to ${gameMode.name.lowercase()}.")
                }
            }
            "teleport_admin_to_player" ->
                withOnlineTarget(target) { onlineTarget ->
                    if (player.teleport(onlineTarget.location)) {
                        ActionResult.success("Teleported to player.")
                    } else {
                        ActionResult.failure("Teleport failed.")
                    }
                }
            "teleport_player_to_admin" ->
                withOnlineTarget(target) { onlineTarget ->
                    if (onlineTarget.teleport(player.location)) {
                        ActionResult.success("Teleported player to you.")
                    } else {
                        ActionResult.failure("Teleport failed.")
                    }
                }
            else -> ActionResult.failure("Unknown player action.")
        }

    private fun withOnlineTarget(
        target: OfflinePlayer,
        action: (Player) -> ActionResult,
    ): ActionResult {
        val onlineTarget = target.player ?: return ActionResult.failure("Player must be online.")
        return action(onlineTarget)
    }

    private fun PlayerActionPacket.booleanValue(): Boolean? = value?.jsonPrimitive?.booleanOrNull

    private fun PlayerActionPacket.gameModeValue(): GameMode? =
        when (value?.jsonPrimitive?.contentOrNull?.lowercase()) {
            "survival" -> GameMode.SURVIVAL
            "creative" -> GameMode.CREATIVE
            "adventure" -> GameMode.ADVENTURE
            "spectator" -> GameMode.SPECTATOR
            else -> null
        }

    private fun profileBanList(): ProfileBanList = plugin.server.getBanList(BanListType.PROFILE)

    private fun pardon(target: OfflinePlayer) {
        profileBanList().pardon(target.playerProfile)
    }

    private fun resolvePlayer(uuid: UUID): OfflinePlayer? =
        plugin.server.getPlayer(uuid)
            ?: plugin.server.whitelistedPlayers.firstOrNull { it.uniqueId == uuid }
            ?: plugin.server.bannedPlayers.firstOrNull { it.uniqueId == uuid }
            ?: tryGetOfflinePlayer(uuid)

    /**
     * [target] ready to be put on or taken off a list. By uuid alone the server only has a name for players
     * who have joined, and would list anyone else with an empty one. So a name is remembered while the
     * list still has it, and given back when an Undo adds them again.
     */
    private fun named(target: OfflinePlayer): OfflinePlayer {
        if (target is Player) return target
        target.name?.let {
            lookedUp[target.uniqueId] = it
            return target
        }
        val name = lookedUp[target.uniqueId] ?: knownNames(target.uniqueId) ?: return target
        return (plugin.server as? CraftServer)?.getOfflinePlayer(NameAndId(target.uniqueId, name)) ?: target
    }

    private fun tryGetOfflinePlayer(uuid: UUID): OfflinePlayer? =
        try {
            plugin.server.getOfflinePlayer(uuid)
        } catch (_: Exception) {
            null
        }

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

    private fun OfflinePlayer.toSummary(blocked: Boolean): PlayerSummaryPacket? {
        val playerName = playerName() ?: return null
        return PlayerSummaryPacket(
            uuid = uniqueId.toString(),
            name = playerName,
            displayName = playerName,
            online = isOnline,
            operator = isOp,
            whitelisted = isWhitelisted,
            blocked = blocked,
        )
    }

    private fun OfflinePlayer.toDetail(blocked: Boolean): PlayerDetail {
        val playerName = playerName() ?: uniqueId.toString()
        val onlinePlayer = player
        val ban = if (blocked) banDetails(this) else null
        return PlayerDetail(
            uuid = uniqueId.toString(),
            name = playerName,
            displayName = playerName,
            online = isOnline,
            operator = isOp,
            whitelisted = isWhitelisted,
            blocked = blocked,
            gameMode = onlinePlayer?.gameMode?.name?.lowercase(),
            health = onlinePlayer?.health,
            maxHealth = onlinePlayer?.maxHealthValue(),
            foodLevel = onlinePlayer?.foodLevel,
            level = onlinePlayer?.level,
            experienceProgress = onlinePlayer?.exp,
            world = onlinePlayer?.world?.key?.toString(),
            x = onlinePlayer?.location?.x,
            y = onlinePlayer?.location?.y,
            z = onlinePlayer?.location?.z,
            banReason = ban?.reason?.take(MAX_REASON_LENGTH),
            banSource = ban?.source?.take(MAX_REASON_LENGTH),
            banCreated = ban?.created?.time,
            banExpires = ban?.expiration?.time,
        )
    }

    private fun OfflinePlayer.playerName(): String? = name ?: player?.name ?: lookedUp[uniqueId] ?: knownNames(uniqueId)

    /** The ban on [player] with its reason, source and times, or null when they aren't banned. */
    private fun banDetails(player: OfflinePlayer): BanEntry<*>? =
        try {
            profileBanList().getBanEntry(player.playerProfile)
        } catch (_: Exception) {
            null
        }

    private fun Player.maxHealthValue(): Double =
        try {
            getAttribute(Attribute.MAX_HEALTH)?.value ?: deprecatedMaxHealthValue()
        } catch (_: LinkageError) {
            deprecatedMaxHealthValue()
        } catch (_: IllegalArgumentException) {
            deprecatedMaxHealthValue()
        }

    @Suppress("DEPRECATION")
    private fun Player.deprecatedMaxHealthValue(): Double = maxHealth

    private fun isBlocked(player: OfflinePlayer): Boolean = plugin.server.bannedPlayers.any { it.uniqueId == player.uniqueId }

    private fun playerSummaryComparator(): Comparator<PlayerSummaryPacket> =
        compareBy<PlayerSummaryPacket> { it.name.lowercase() }
            .thenBy { it.uuid }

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
