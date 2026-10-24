package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Server page: server.properties as a form. The server sends every key with its value (secrets left
 * blank) and saves changed values in place, keeping the file's comments and order. Most keys apply on the
 * next restart; a few also apply at once through their command.
 */

/** One key of server.properties. */
@Serializable
data class ServerProperty(
    val key: String,
    /** Blank for a [secret] key: the panel can only replace it. */
    val value: String,
    /** A password or token; never sent to the panel. */
    val secret: Boolean = false,
    /** Whether a secret key has a value. */
    @SerialName("has_value") val hasValue: Boolean = value.isNotEmpty(),
    /** The value was too long to send, so it can only be changed in Files. */
    @SerialName("read_only") val readOnly: Boolean = false,
)

@Serializable
data class ServerSettingsGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

@Serializable
data class ServerSettingsPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    /** In the file's order. */
    val properties: List<ServerProperty>,
    /** The file's last-modified time, sent back with a save so changes made meanwhile aren't overwritten. */
    @SerialName("modified_at") val modifiedAt: Long = 0,
    /** Why the file couldn't be read, e.g. it doesn't exist yet. */
    val problem: String? = null,
)

@Serializable
data class ServerSettingsSavePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    /** Key to new value; only the keys that changed. */
    val changes: Map<String, String>,
    @SerialName("modified_at") val modifiedAt: Long,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(changes.size <= MAX_SERVER_PROPERTIES) { "too many changes" }
    }
}

@Serializable
data class ServerSettingsResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val success: Boolean,
    val message: String,
    /** Keys that took effect at once; the rest wait for a restart. */
    val applied: List<String> = emptyList(),
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

/** The tabs of the Server page. [ALL] lists every key, the others only the known ones. */
enum class ServerSettingsTab(
    val label: String,
) {
    GENERAL("General"),
    WORLD("World"),
    PLAYERS("Players"),
    NETWORK("Network"),
    ALL("All keys"),
}

enum class ServerPropertyKind {
    TEXT,
    BOOLEAN,
    INTEGER,

    /** An integer picked on a slider between min and max. */
    RANGE,
    CHOICE,
}

/** What the panel knows about a key: where it goes, how it's edited and what it may hold. */
data class ServerPropertySpec(
    val key: String,
    val label: String,
    val tab: ServerSettingsTab,
    val kind: ServerPropertyKind,
    val hint: String = "",
    val min: Long = Long.MIN_VALUE,
    val max: Long = Long.MAX_VALUE,
    val choices: List<String> = emptyList(),
    /** Shown after the number, e.g. chunks. */
    val unit: String = "",
    /** Changing it asks for confirmation first. */
    val risky: Boolean = false,
    /** Also applied at once through a command. */
    val live: Boolean = false,
)

object ServerProperties {
    const val FILE_NAME = "server.properties"

    private fun text(
        key: String,
        label: String,
        tab: ServerSettingsTab,
        hint: String = "",
        risky: Boolean = false,
    ) = ServerPropertySpec(key, label, tab, ServerPropertyKind.TEXT, hint, risky = risky)

    private fun flag(
        key: String,
        label: String,
        tab: ServerSettingsTab,
        hint: String = "",
        risky: Boolean = false,
        live: Boolean = false,
    ) = ServerPropertySpec(key, label, tab, ServerPropertyKind.BOOLEAN, hint, risky = risky, live = live)

    private fun number(
        key: String,
        label: String,
        tab: ServerSettingsTab,
        min: Long,
        max: Long,
        unit: String = "",
        hint: String = "",
        risky: Boolean = false,
    ) = ServerPropertySpec(key, label, tab, ServerPropertyKind.INTEGER, hint, min, max, unit = unit, risky = risky)

    private fun range(
        key: String,
        label: String,
        tab: ServerSettingsTab,
        min: Long,
        max: Long,
        unit: String,
        hint: String,
    ) = ServerPropertySpec(key, label, tab, ServerPropertyKind.RANGE, hint, min, max, unit = unit)

    private fun choice(
        key: String,
        label: String,
        tab: ServerSettingsTab,
        choices: List<String>,
        hint: String = "",
        live: Boolean = false,
    ) = ServerPropertySpec(key, label, tab, ServerPropertyKind.CHOICE, hint, choices = choices, live = live)

    private val G = ServerSettingsTab.GENERAL
    private val W = ServerSettingsTab.WORLD
    private val P = ServerSettingsTab.PLAYERS
    private val N = ServerSettingsTab.NETWORK

    /** The keys with a proper control, in the order the page shows them. Keys a server's file lacks are left out. */
    val SPECS: List<ServerPropertySpec> =
        listOf(
            text("motd", "Message of the day", G, "Shown in the server list. & makes colour codes, \\n starts the second line."),
            number("max-players", "Max players", G, 0, Int.MAX_VALUE.toLong()),
            choice("gamemode", "Default game mode", G, listOf("survival", "creative", "adventure", "spectator")),
            flag("force-gamemode", "Force game mode", G, "Puts players in the default game mode every time they join."),
            choice(
                "difficulty",
                "Difficulty",
                G,
                listOf("peaceful", "easy", "normal", "hard"),
                "Also applied at once with /difficulty.",
                live = true,
            ),
            flag("hardcore", "Hardcore", G, "Players are banned when they die. Takes effect for new worlds."),
            flag("pvp", "PvP", G, "Lets players hurt each other."),
            flag("allow-flight", "Allow flight", G, "Stops kicking players who fly, e.g. with a flying mod."),
            flag("enable-command-block", "Command blocks", G),
            number(
                "spawn-protection",
                "Spawn protection",
                G,
                0,
                1_000_000,
                "blocks",
                "Radius around spawn only ops can build in. 0 turns it off.",
            ),
            number("player-idle-timeout", "Idle kick", G, 0, 1_000_000, "minutes", "Kicks players idle this long. 0 never kicks."),
            choice(
                "op-permission-level",
                "Op permission level",
                G,
                listOf("1", "2", "3", "4"),
                "What ops may do by default; 4 is everything.",
            ),
            flag("broadcast-console-to-ops", "Show console commands to ops", G),
            flag("enable-status", "Show in the server list", G, "Off makes the server look offline in the list; players can still join."),
            flag("hide-online-players", "Hide online players", G, "Leaves the player list out of the server list."),
            text("level-name", "World folder", W, "The world loaded at start. A missing folder makes a new world."),
            text("level-seed", "Seed", W, "Used only when a new world is made."),
            text("level-type", "World type", W, "e.g. minecraft:normal, minecraft:flat. Used only for new worlds."),
            flag("generate-structures", "Generate structures", W, "Villages, temples and so on in new chunks."),
            range("view-distance", "View distance", W, 3, 32, "chunks", "How far players see. Lower helps TPS with many players."),
            range("simulation-distance", "Simulation distance", W, 3, 32, "chunks", "How far from players the world keeps ticking."),
            flag("allow-nether", "Allow the Nether", W),
            flag("spawn-monsters", "Spawn monsters", W),
            number("max-world-size", "World border radius", W, 1, 29_999_984, "blocks"),
            number("entity-broadcast-range-percentage", "Entity range", W, 10, 1000, "%", "How far away entities are sent to players."),
            number(
                "pause-when-empty-seconds",
                "Pause when empty",
                W,
                0,
                1_000_000,
                "seconds",
                "Stops ticking after this long with nobody online. 0 never pauses.",
            ),
            flag("sync-chunk-writes", "Synchronous chunk writes", W),
            number(
                "max-tick-time",
                "Watchdog timeout",
                W,
                -1,
                Int.MAX_VALUE.toLong(),
                "ms",
                "A tick longer than this stops the server. -1 turns it off.",
            ),
            flag("white-list", "Whitelist", P, "Only listed players may join. Also applied at once with /whitelist.", live = true),
            flag("enforce-whitelist", "Kick players not on the whitelist", P, "Applies when the whitelist is reloaded."),
            flag(
                "online-mode",
                "Online mode",
                P,
                "Checks accounts with Mojang. Off lets anyone join with any name; keep it on unless behind a proxy.",
                risky = true,
            ),
            flag("enforce-secure-profile", "Require signed chat", P),
            flag("prevent-proxy-connections", "Block VPN and proxy joins", P),
            flag("accepts-transfers", "Accept transfers", P, "Lets other servers send players here with /transfer."),
            text("resource-pack", "Resource pack URL", P),
            text("resource-pack-sha1", "Resource pack SHA-1", P),
            text("resource-pack-prompt", "Resource pack prompt", P),
            flag("require-resource-pack", "Require the resource pack", P, "Kicks players who decline it."),
            flag("log-ips", "Log player IPs", P),
            text("server-ip", "Server IP", N, "The address to listen on. Leave it blank for all of them.", risky = true),
            number("server-port", "Port", N, 1, 65535, hint = "Players need the new port to connect after the restart.", risky = true),
            number(
                "network-compression-threshold",
                "Compression threshold",
                N,
                -1,
                65535,
                "bytes",
                "Packets bigger than this are compressed. -1 turns it off.",
            ),
            number("rate-limit", "Packet rate limit", N, 0, Int.MAX_VALUE.toLong(), "per second", "0 turns it off."),
            flag("enable-query", "Query protocol", N),
            number("query.port", "Query port", N, 1, 65535),
            flag("enable-rcon", "RCON", N, "Remote console over the network. Set a strong password first."),
            number("rcon.port", "RCON port", N, 1, 65535),
            text("rcon.password", "RCON password", N),
            flag("enable-jmx-monitoring", "JMX monitoring", N),
            flag("use-native-transport", "Native transport", N, "Faster networking on Linux."),
        )

    private val BY_KEY: Map<String, ServerPropertySpec> = SPECS.associateBy { it.key }

    fun spec(key: String): ServerPropertySpec? = BY_KEY[key]

    /** Passwords, secrets and tokens stay on the server. */
    fun isSecret(key: String): Boolean {
        val lower = key.lowercase()
        return "password" in lower || "secret" in lower || "token" in lower
    }

    /** How a key without a spec is edited, guessed from its value. */
    fun guessKind(value: String): ServerPropertyKind =
        when {
            value == "true" || value == "false" -> ServerPropertyKind.BOOLEAN
            value.toLongOrNull() != null -> ServerPropertyKind.INTEGER
            else -> ServerPropertyKind.TEXT
        }

    fun isKey(key: String): Boolean =
        key.isNotEmpty() && key.length <= MAX_SERVER_PROPERTY_KEY_LENGTH && key.all { it.isLetterOrDigit() || it in "-._" }
}

const val MAX_SERVER_PROPERTIES: Int = 512
const val MAX_SERVER_PROPERTY_KEY_LENGTH: Int = 128
const val MAX_SERVER_PROPERTY_VALUE_LENGTH: Int = 1024

/**
 * Why [value] can't be saved for [key], worded for the panel, or null when it can. [current] is the value in
 * the file, whose kind decides for keys the panel has no spec for.
 */
fun serverPropertyProblem(
    key: String,
    value: String,
    current: String?,
): String? {
    if (!ServerProperties.isKey(key)) return "$key isn't a valid key."
    if (value.length > MAX_SERVER_PROPERTY_VALUE_LENGTH) return "$key is longer than $MAX_SERVER_PROPERTY_VALUE_LENGTH characters."
    if ('\r' in value || ('\n' in value && key != "motd")) return "$key can't hold a line break."
    val spec = ServerProperties.spec(key)
    val kind = spec?.kind ?: current?.let(ServerProperties::guessKind) ?: ServerPropertyKind.TEXT
    val label = spec?.label ?: key
    return when (kind) {
        ServerPropertyKind.BOOLEAN -> if (value != "true" && value != "false") "$label must be true or false." else null
        ServerPropertyKind.INTEGER, ServerPropertyKind.RANGE -> {
            val number = value.toLongOrNull() ?: return "$label must be a whole number."
            val min = spec?.min ?: Long.MIN_VALUE
            val max = spec?.max ?: Long.MAX_VALUE
            if (number !in min..max) "$label must be $min to $max." else null
        }
        ServerPropertyKind.CHOICE ->
            if (spec != null &&
                value !in spec.choices
            ) {
                "$label must be one of ${spec.choices.joinToString(", ")}."
            } else {
                null
            }
        ServerPropertyKind.TEXT -> null
    }
}
