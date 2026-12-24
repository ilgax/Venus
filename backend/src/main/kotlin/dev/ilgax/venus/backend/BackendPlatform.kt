package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetailPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import java.nio.file.Path
import java.util.UUID

data class BackendPlayer(
    val uuid: UUID,
    val name: String,
)

fun interface BackendTask {
    fun cancel()
}

interface BackendScheduler {
    fun runLater(
        delayTicks: Long,
        task: () -> Unit,
    ): BackendTask

    fun runRepeating(
        delayTicks: Long,
        periodTicks: Long,
        task: () -> Unit,
    ): BackendTask
}

interface BackendLogger {
    fun info(message: String)

    fun warning(message: String)

    /** Logs an unexpected failure with its stack trace. */
    fun warning(
        message: String,
        error: Throwable,
    ) = warning("$message\n${error.stackTraceToString()}")
}

interface BackendPlayers {
    fun list(viewer: BackendPlayer): BackendPlayerListSnapshot

    fun detail(
        viewer: BackendPlayer,
        uuid: UUID,
    ): PlayerDetailPacket?

    fun applyAction(
        viewer: BackendPlayer,
        packet: PlayerActionPacket,
    ): PlayerActionResultPacket

    /** Gives the platform a way to name players Venus has seen but the server's own lists don't hold. */
    fun setKnownNames(lookup: (UUID) -> String?) {}

    /** The player called [name], or null when there is none. May call Mojang, so never run it on the main thread. */
    fun lookupProfile(name: String): BackendPlayerProfile? = null

    /** Puts [profile] on [list] (`whitelist`, `ban` or `operator`). Runs on the main thread. */
    fun addToList(
        viewer: BackendPlayer,
        profile: BackendPlayerProfile,
        list: String,
        reason: String?,
        /** How long a ban lasts; null for a permanent one. */
        durationMinutes: Long? = null,
    ): BackendActionOutcome = BackendActionOutcome(false, "This server can't add players by name.")
}

data class BackendPlayerProfile(
    val uuid: UUID,
    val name: String,
)

data class BackendActionOutcome(
    val success: Boolean,
    val message: String,
)

data class BackendPlayerListSnapshot(
    val onlineCount: Int,
    val maxPlayers: Int,
    val onlinePlayers: List<PlayerSummaryPacket>,
    val whitelistedPlayers: List<PlayerSummaryPacket>,
    val blockedPlayers: List<PlayerSummaryPacket>,
    /** Offline players the platform knows besides the lists above (operators, players with saved data). */
    val knownPlayers: List<PlayerSummaryPacket> = emptyList(),
)

/** Where an online player is, for area triggers. */
data class EventPlayerPosition(
    val name: String,
    val world: String,
    val x: Double,
    val y: Double,
    val z: Double,
)

/** A command an enabled rule listens for, without the slash. */
data class EventCommand(
    val name: String,
    val opsOnly: Boolean,
)

interface BackendPlatform {
    val logger: BackendLogger
    val scheduler: BackendScheduler
    val config: BackendConfig
    val serverDirectory: Path

    /** Venus's own folder (keys, config.yml, events.json). */
    val dataDirectory: Path

    fun player(uuid: UUID): BackendPlayer?

    fun sendKey(
        player: BackendPlayer,
        data: String,
    )

    fun sendAuth(
        player: BackendPlayer,
        data: String,
    )

    fun sendReady(
        player: BackendPlayer,
        data: String,
    )

    fun sendError(
        player: BackendPlayer,
        data: String,
    )

    fun sendData(
        player: BackendPlayer,
        data: String,
    )

    fun sendTransfer(
        player: BackendPlayer,
        data: String,
    )

    fun executeCommand(
        player: BackendPlayer,
        command: String,
        output: (String) -> Unit,
    ): Boolean

    /**
     * How [command], typed so far, could go on when run as the console: whole command lines with the
     * last word completed, best first. Empty when the platform can't tell.
     */
    fun completeCommand(command: String): List<String> = emptyList()

    /** Runs [command] as the server console, for event rules. Returns whether a command ran. */
    fun runServerCommand(command: String): Boolean

    /**
     * Runs [command] as the server console and hands [output] each line it answers, including lines that
     * come later from another thread. Returns whether a command ran.
     */
    fun captureServerCommand(
        command: String,
        output: (String) -> Unit,
    ): Boolean

    /** Whether a command called [name] is registered, e.g. to find out if spark is installed. */
    fun hasCommand(name: String): Boolean

    /** Shows [message] to every online player; `&` color codes like `&a` are turned into colors. */
    fun broadcast(message: String)

    /**
     * Shows [message] to every online player and in the server log exactly as written, with no colour codes,
     * and without the platform reporting it back as chat. Returns false when it can't.
     */
    fun broadcastPlain(message: String): Boolean = false

    /**
     * Re-reads the file roots from the config file, applies [update] to them, writes the result back and
     * makes it live, so hand edits made since the last load are kept. Returns the saved roots.
     */
    fun saveFileRoots(update: (List<BackendFileRoot>) -> List<BackendFileRoot>): List<BackendFileRoot>

    fun buildStatsJson(requestedStats: List<String>): String

    fun players(): BackendPlayers

    /** The whitelist, operator and ban lists, or null when this platform can't manage them. */
    fun serverLists(): BackendServerLists? = null

    /** Where this server keeps its plugins or mods, or null when the page isn't supported here. */
    fun addons(): BackendAddonEnvironment? = null

    /**
     * Sends [message] to the online player called [name] (any case), with `&` color codes like [broadcast].
     * Returns false when nobody of that name is online.
     */
    fun tell(
        name: String,
        message: String,
    ): Boolean = false

    /** Whether the player called [name] is a server operator. */
    fun isOperator(name: String): Boolean = false

    /** The names of the players online now, for the Events "for each player" block. */
    fun onlinePlayerNames(): List<String> = emptyList()

    /** Minekt's scripts, or null when Minekt isn't installed (it only exists for Fabric). */
    fun minekt(): BackendMinekt? = null

    /** Where the online players are, for area triggers. */
    fun playerPositions(): List<EventPlayerPosition> = emptyList()

    /**
     * Makes the registered event commands match [commands]. Called on the server thread at start and whenever
     * the enabled set changes; running one is reported to [BackendEventsHandler.onCommand].
     */
    fun setEventCommands(commands: List<EventCommand>) {}

    /** Whether a command called [name] exists that isn't an event command. */
    fun commandTaken(name: String): Boolean = false

    /** Like [runServerCommand] for a command that must reach the game's own implementation. */
    fun runVanillaCommand(command: String): Boolean = runServerCommand(command)

    /**
     * The {who.[key]} of the online player [name]: health, max_health, food, level, x, y, z, world, gamemode,
     * item or item_count. Numbers are plain, x, y and z whole, ids without "minecraft:". Null when unknown.
     */
    fun playerValue(
        name: String,
        key: String,
    ): String? = null

    /**
     * The {world.[key]} of the world [player] is in, or of the overworld when they aren't online (or
     * [player] is empty): time, day, weather or difficulty. Null when unknown.
     */
    fun worldValue(
        player: String,
        key: String,
    ): String? = null

    /** The score of [player] in the scoreboard [objective], or null when there is none. */
    fun score(
        player: String,
        objective: String,
    ): String? = null
}

enum class BackendAddonKind(
    val id: String,
) {
    PLUGIN("plugin"),
    MOD("mod"),
}

data class BackendAddonEnvironment(
    val kind: BackendAddonKind,
    /** Modrinth loader names this server can run, e.g. paper, spigot, bukkit or fabric. */
    val loaders: List<String>,
    val gameVersion: String,
    /** The plugins or mods folder. */
    val directory: Path,
    /** Paper's update folder: a jar here replaces the one with the same name on the next start. */
    val updateDirectory: Path? = null,
    /** Venus's own jar, which the panel must not remove. */
    val selfFile: Path? = null,
)
