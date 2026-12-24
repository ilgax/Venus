package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ServerKeyPacket(
    val type: String,
    @SerialName("public_key") val publicKey: String,
    @SerialName("protocol_version") val protocolVersion: Int = VenusProtocol.LEGACY_VERSION,
    @SerialName("min_client_version") val minClientVersion: Int = VenusProtocol.LEGACY_VERSION,
    val capabilities: List<String> = emptyList(),
) {
    init {
        require(publicKey.length <= MAX_KEY_FIELD_LENGTH) { "public_key must be at most $MAX_KEY_FIELD_LENGTH chars" }
        requireValidCapabilities(capabilities)
    }

    val protocol: PeerProtocol
        get() = PeerProtocol(protocolVersion, capabilities.toSet())
}

@Serializable
data class ClientKeyPacket(
    val type: String,
    @SerialName("public_key") val publicKey: String,
    @SerialName("protocol_version") val protocolVersion: Int = VenusProtocol.LEGACY_VERSION,
    val capabilities: List<String> = emptyList(),
) {
    init {
        require(publicKey.length <= MAX_KEY_FIELD_LENGTH) { "public_key must be at most $MAX_KEY_FIELD_LENGTH chars" }
        requireValidCapabilities(capabilities)
    }

    val protocol: PeerProtocol
        get() = PeerProtocol(protocolVersion, capabilities.toSet())
}

@Serializable
data class AuthChallengePacket(
    val type: String,
    val challenge: String,
    @SerialName("server_sig") val serverSignature: String,
) {
    init {
        require(challenge.length <= MAX_KEY_FIELD_LENGTH) { "challenge must be at most $MAX_KEY_FIELD_LENGTH chars" }
        require(serverSignature.length <= MAX_KEY_FIELD_LENGTH) { "server_sig must be at most $MAX_KEY_FIELD_LENGTH chars" }
    }
}

@Serializable
data class AuthResponsePacket(
    val type: String,
    val challenge: String,
    @SerialName("client_sig") val clientSignature: String,
) {
    init {
        require(challenge.length <= MAX_KEY_FIELD_LENGTH) { "challenge must be at most $MAX_KEY_FIELD_LENGTH chars" }
        require(clientSignature.length <= MAX_KEY_FIELD_LENGTH) { "client_sig must be at most $MAX_KEY_FIELD_LENGTH chars" }
    }
}

@Serializable
data class ReadyPacket(
    val type: String,
)

@Serializable
data class ErrorPacket(
    val type: String,
    val reason: String,
) {
    init {
        require(reason.length <= MAX_REASON_LENGTH) { "reason must be at most $MAX_REASON_LENGTH chars" }
    }
}

/** Sent instead of silence when the server can't answer a command, so the client can stop waiting on it. */
@Serializable
data class RequestErrorPacket(
    val type: String,
    @SerialName("request_type") val requestType: String,
    @SerialName("request_id") val requestId: String? = null,
    val reason: String,
    val message: String,
) {
    init {
        require(requestType.length <= MAX_REASON_LENGTH) { "request_type must be at most $MAX_REASON_LENGTH chars" }
        require(requestId == null || requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(reason.length <= MAX_REASON_LENGTH) { "reason must be at most $MAX_REASON_LENGTH chars" }
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

@Serializable
data class StatSubscribePacket(
    val type: String,
    @SerialName("interval_seconds") val intervalSeconds: Int = 1,
    val stats: List<String> = listOf("tps", "ram"),
) {
    init {
        require(intervalSeconds in 1..300) { "interval_seconds must be in 1..300" }
        require(stats.size <= MAX_STATS_ENTRIES) { "stats list must have at most $MAX_STATS_ENTRIES entries" }
    }
}

@Serializable
data class StatGetPacket(
    val type: String,
    val stats: List<String> = listOf("tps", "ram"),
) {
    init {
        require(stats.size <= MAX_STATS_ENTRIES) { "stats list must have at most $MAX_STATS_ENTRIES entries" }
    }
}

@Serializable
data class ConsoleCmdPacket(
    val type: String,
    val command: String,
) {
    init {
        require(command.length <= MAX_COMMAND_LENGTH) { "command must be at most $MAX_COMMAND_LENGTH chars" }
    }
}

@Serializable
data class ConsoleLogSubscribePacket(
    val type: String,
)

@Serializable
data class ConsoleLogPacket(
    val type: String,
    val lines: List<String>,
) {
    init {
        require(lines.size <= MAX_LINES_PER_PACKET) { "lines must have at most $MAX_LINES_PER_PACKET entries" }
        requireEncodedPacketSize("console_log", consoleLogPacketSize(lines))
    }
}

@Serializable
data class CmdResponsePacket(
    val type: String,
    val command: String,
    val lines: List<String>,
) {
    init {
        require(command.length <= MAX_COMMAND_LENGTH) { "command must be at most $MAX_COMMAND_LENGTH chars" }
        require(lines.size <= MAX_LINES_PER_PACKET) { "lines must have at most $MAX_LINES_PER_PACKET entries" }
        requireEncodedPacketSize("cmd_response", cmdResponsePacketSize(command, lines))
    }
}

@Serializable
data class PlayerListGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val cursor: String? = null,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(cursor == null || cursor.length <= MAX_CURSOR_LENGTH) { "cursor is too long" }
    }
}

@Serializable
data class PlayerDetailGetPacket(
    val type: String,
    val uuid: String,
)

@Serializable
data class PlayerActionPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val uuid: String,
    val action: String,
    val value: JsonElement? = null,
)

/** Adds the player called [name] to a list: [list] is one of [PLAYER_ADD_LISTS]; [reason] is only used for bans. */
@Serializable
data class PlayerAddPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val name: String,
    val list: String,
    val reason: String? = null,
    /** How long a ban lasts; null for a permanent one. Only servers with the server lists capability read it. */
    @SerialName("duration_minutes") val durationMinutes: Long? = null,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(name.isNotBlank() && name.length <= MAX_PLAYER_NAME_LENGTH) { "name is invalid" }
        require(list in PLAYER_ADD_LISTS) { "list is invalid" }
        require(reason == null || reason.length <= MAX_REASON_LENGTH) { "reason must be at most $MAX_REASON_LENGTH chars" }
        require(durationMinutes == null || durationMinutes in 1..MAX_BAN_MINUTES) { "duration_minutes is invalid" }
    }
}

@Serializable
data class PlayerActionResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val uuid: String,
    val action: String,
    val success: Boolean,
    val message: String,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

@Serializable
data class PlayerSummaryPacket(
    val uuid: String,
    val name: String,
    @SerialName("display_name") val displayName: String,
    val online: Boolean,
    val operator: Boolean,
    val whitelisted: Boolean,
    val blocked: Boolean,
    /** When an offline player was last on the server, in epoch milliseconds; null when unknown or from an older server. */
    @SerialName("last_seen") val lastSeen: Long? = null,
)

@Serializable
data class PlayerListPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("online_count") val onlineCount: Int,
    @SerialName("max_players") val maxPlayers: Int,
    @SerialName("online_players") val onlinePlayers: List<PlayerSummaryPacket>,
    @SerialName("whitelisted_players") val whitelistedPlayers: List<PlayerSummaryPacket>,
    @SerialName("blocked_players") val blockedPlayers: List<PlayerSummaryPacket>,
    val cursor: String? = null,
    @SerialName("next_cursor") val nextCursor: String? = null,
    /**
     * Offline players on no list: seen by Venus before, or known to the server. Older servers send none.
     * Not size-limited like the lists above because the client joins every page into one packet; a page stays
     * under [MAX_PACKET_SIZE] anyway.
     */
    @SerialName("known_players") val knownPlayers: List<PlayerSummaryPacket> = emptyList(),
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(cursor == null || cursor.length <= MAX_CURSOR_LENGTH) { "cursor is too long" }
        require(nextCursor == null || nextCursor.length <= MAX_CURSOR_LENGTH) { "next_cursor is too long" }
        require(onlinePlayers.size <= MAX_PLAYERS_PER_LIST) { "online_players must have at most $MAX_PLAYERS_PER_LIST entries" }
        require(whitelistedPlayers.size <= MAX_PLAYERS_PER_LIST) { "whitelisted_players must have at most $MAX_PLAYERS_PER_LIST entries" }
        require(blockedPlayers.size <= MAX_PLAYERS_PER_LIST) { "blocked_players must have at most $MAX_PLAYERS_PER_LIST entries" }
    }
}

@Serializable
data class PlayerDetailPacket(
    val type: String,
    val player: PlayerDetail,
)

@Serializable
data class PlayerDetail(
    val uuid: String,
    val name: String,
    @SerialName("display_name") val displayName: String,
    val online: Boolean,
    val operator: Boolean,
    val whitelisted: Boolean,
    val blocked: Boolean,
    @SerialName("game_mode") val gameMode: String? = null,
    val health: Double? = null,
    @SerialName("max_health") val maxHealth: Double? = null,
    @SerialName("food_level") val foodLevel: Int? = null,
    val level: Int? = null,
    @SerialName("experience_progress") val experienceProgress: Float? = null,
    val world: String? = null,
    val x: Double? = null,
    val y: Double? = null,
    val z: Double? = null,
    /** Epoch milliseconds Venus first saw the player join. */
    @SerialName("first_seen") val firstSeen: Long? = null,
    /** Epoch milliseconds of the player's last visit (now, while online). */
    @SerialName("last_seen") val lastSeen: Long? = null,
    @SerialName("playtime_seconds") val playtimeSeconds: Long? = null,
    /** Earlier names, newest first. */
    @SerialName("past_names") val pastNames: List<String> = emptyList(),
    @SerialName("ban_reason") val banReason: String? = null,
    @SerialName("ban_source") val banSource: String? = null,
    /** Epoch milliseconds the ban was made. */
    @SerialName("ban_created") val banCreated: Long? = null,
    /** Epoch milliseconds the ban ends; null for a permanent one. */
    @SerialName("ban_expires") val banExpires: Long? = null,
)

@Serializable
data class StatsPacket(
    val type: String,
    val tps: Double? = null,
    val mspt: Double? = null,
    @SerialName("cpu_load") val cpuLoad: Double? = null,
    @SerialName("ram_used") val ramUsed: Long? = null,
    @SerialName("ram_max") val ramMax: Long? = null,
    val uptime: Long? = null,
    @SerialName("online_players") val onlinePlayers: Int? = null,
    @SerialName("max_players") val maxPlayers: Int? = null,
    @SerialName("server_name") val serverName: String? = null,
    @SerialName("minecraft_version") val minecraftVersion: String? = null,
)

const val MAX_PACKET_SIZE: Int = 16_384
const val MAX_STATS_ENTRIES: Int = 32
const val MAX_COMMAND_LENGTH: Int = 256
const val MAX_LINES_PER_PACKET: Int = 100
const val MAX_PLAYERS_PER_LIST: Int = 200
const val MAX_PLAYER_NAME_LENGTH: Int = 32

/** The lists a `player_add` can put someone on. */
val PLAYER_ADD_LISTS: Set<String> = setOf("whitelist", "ban", "operator")
const val MAX_KEY_FIELD_LENGTH: Int = 512
const val MAX_REASON_LENGTH: Int = 256
const val MAX_ACTION_MESSAGE_LENGTH: Int = 256
const val MAX_REQUEST_ID_LENGTH: Int = 64
const val MAX_CURSOR_LENGTH: Int = 64
const val PRE_AUTH_RATE_LIMIT: Int = 5
const val PRE_AUTH_RATE_WINDOW_MS: Long = 10_000

private fun requireEncodedPacketSize(
    packetType: String,
    size: Int,
) {
    require(size <= MAX_PACKET_SIZE) { "$packetType packet must be at most $MAX_PACKET_SIZE bytes when encoded" }
}

/** Encoded size of a console_log packet with no lines. */
val CONSOLE_LOG_EMPTY_BYTES: Int = """{"type":"console_log","lines":[]}""".toByteArray(Charsets.UTF_8).size

/** Bytes [line] adds to a console_log packet, not counting the comma before every line but the first. */
fun consoleLogLineBytes(line: String): Int = jsonStringSize(line)

private fun consoleLogPacketSize(lines: List<String>): Int =
    CONSOLE_LOG_EMPTY_BYTES +
        lines.sumOf(::jsonStringSize) +
        (lines.size - 1).coerceAtLeast(0)

private fun cmdResponsePacketSize(
    command: String,
    lines: List<String>,
): Int =
    """{"type":"cmd_response","command":,"lines":[]}""".toByteArray(Charsets.UTF_8).size +
        jsonStringSize(command) +
        lines.sumOf(::jsonStringSize) +
        (lines.size - 1).coerceAtLeast(0)

/** UTF-8 size of [value] as a JSON string, counting an emoji or other surrogate pair as its real 4 bytes. */
private fun jsonStringSize(value: String): Int {
    var size = 2
    var index = 0
    while (index < value.length) {
        val char = value[index]
        size +=
            when {
                char == '\\' || char == '"' || char == '\n' || char == '\r' || char == '\t' || char == '\b' || char == '\u000C' -> 2
                char < ' ' -> 6
                char.code < 0x80 -> 1
                char.code < 0x800 -> 2
                char.isHighSurrogate() && index + 1 < value.length && value[index + 1].isLowSurrogate() -> {
                    index += 1
                    4
                }
                // An unpaired surrogate is encoded as '?'.
                char.isSurrogate() -> 1
                else -> 3
            }
        index += 1
    }
    return size
}
