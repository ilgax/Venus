package dev.ilgax.venus.protocol

/**
 * The Venus feature protocol both sides announce in their key packets. It is separate from the signed
 * handshake format ([dev.ilgax.venus.auth.Handshake.PROTOCOL_VERSION]), so it can move without breaking
 * signatures.
 */
object VenusProtocol {
    /** Bumped whenever a packet changes in a way the other side has to know about. */
    const val VERSION = 2

    /** What a peer that announces nothing speaks: every release before versions were exchanged. */
    const val LEGACY_VERSION = 1

    /** The oldest peer this side still works with. */
    const val MIN_SUPPORTED_VERSION = 1

    /** File lists page with `after` / `next_after` cursors, not just offsets. */
    const val FILE_LIST_CURSOR = "file_list_cursor"

    /** File roots can be set up from the client. */
    const val FILE_ROOT_SETUP = "file_root_setup"

    /** Failed commands are answered with a `request_error` packet. */
    const val REQUEST_ERROR = "request_error"

    /** The Events page: rules, history and webhooks. */
    const val EVENTS = "events"

    /** The Profiler page, driving spark; also the Events "profile" action. */
    const val PROFILER = "profiler"

    /** The Backups page; also the Events "backup" action. */
    const val BACKUPS = "backups"

    /** The Server page: server.properties as a form. */
    const val SERVER_SETTINGS = "server_settings"

    /** The Plugins / Mods tab of Server Settings: config files as forms. */
    const val CONFIG_FILES = "config_files"

    /** Events rules made of blocks: if / repeat, variables, tell and stop. */
    const val EVENT_BLOCKS = "event_blocks"

    /** Events blocks: and / or / not conditions, maths in {…}, for-each-player and repeat-until loops. */
    const val EVENT_LOGIC = "event_logic"

    /**
     * Events extras: more triggers, values in number boxes, reading the game, player blocks, your own
     * blocks, lists and server-sent limits.
     */
    const val EVENT_EXTRAS = "event_extras"

    /** The Players page: history, known offline players, ban details, temp bans and adding by name. */
    const val PLAYER_HISTORY = "player_history"

    /** The Activity page: who did what through Venus. */
    const val ACTIVITY = "activity"

    /** The console's Tab key: `command_complete` asks, `command_completions` answers. */
    const val COMMAND_COMPLETION = "command_completion"

    /** The Access page: waiting clients are listed and approved or denied from the panel. */
    const val ACCESS_REQUESTS = "access_requests"

    /** The Players page's Whitelist, Operators and Bans tabs: `server_list_get`, `whitelist_set` and `ip_ban`. */
    const val SERVER_LISTS = "server_lists"

    /** The Access page's approved keys: listing them and revoking one. */
    const val ACCESS_KEYS = "access_keys"

    /** Alerts for a closed panel: `alert_subscribe` asks, `alert` tells. */
    const val ALERTS = "alerts"

    /** Restoring a backup at the next server start. */
    const val BACKUP_RESTORE = "backup_restore"

    /** The server records stats: `stat_history_get` asks for a range, `stat_history` answers. */
    const val STATS_HISTORY = "stats_history"

    /** The Console page's Chat tab. */
    const val CHAT = "chat"

    /** The Console page's Logs tab: the server's log files and crash reports. */
    const val SERVER_LOGS = "server_logs"

    /** Copy, move, zip, unzip and search on the Files page. */
    const val FILE_TOOLS = "file_tools"

    val CAPABILITIES: List<String> =
        listOf(
            FILE_LIST_CURSOR,
            FILE_ROOT_SETUP,
            REQUEST_ERROR,
            EVENTS,
            PROFILER,
            BACKUPS,
            SERVER_SETTINGS,
            CONFIG_FILES,
            EVENT_BLOCKS,
            PLAYER_HISTORY,
            ACTIVITY,
            COMMAND_COMPLETION,
            ACCESS_REQUESTS,
            EVENT_LOGIC,
            EVENT_EXTRAS,
            SERVER_LISTS,
            ACCESS_KEYS,
            ALERTS,
            BACKUP_RESTORE,
            STATS_HISTORY,
            CHAT,
            SERVER_LOGS,
            FILE_TOOLS,
        )
}

/** What a peer announced about itself; [LEGACY] for one that announced nothing. */
data class PeerProtocol(
    val version: Int,
    val capabilities: Set<String>,
) {
    fun supports(capability: String): Boolean = capability in capabilities

    companion object {
        val LEGACY = PeerProtocol(VenusProtocol.LEGACY_VERSION, emptySet())
    }
}

internal fun requireValidCapabilities(capabilities: List<String>) {
    require(capabilities.size <= MAX_CAPABILITIES) { "capabilities must have at most $MAX_CAPABILITIES entries" }
    require(capabilities.all { it.length <= MAX_CAPABILITY_LENGTH }) { "capability names must be at most $MAX_CAPABILITY_LENGTH chars" }
}

const val MAX_CAPABILITIES = 64
const val MAX_CAPABILITY_LENGTH = 64
