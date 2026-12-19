package dev.ilgax.venus.client.ui.page.players

import dev.ilgax.venus.client.ui.compose.ui.SortColumn
import dev.ilgax.venus.client.ui.compose.ui.TableSort
import dev.ilgax.venus.client.ui.page.PlayerTimes
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The player list filters. Whitelist and Operators need the server's player history. */
enum class PlayerFilter(
    val label: String,
    val needsHistory: Boolean = false,
) {
    ALL("All"),
    ONLINE("Online"),
    OFFLINE("Offline"),
    WHITELIST("Whitelist", needsHistory = true),
    OPERATORS("Operators", needsHistory = true),
    BANNED("Banned"),
}

/** One of the lists the Add player dialog can put a name on: the wire [id] and what the button says. */
data class AddList(
    val id: String,
    val label: String,
)

/** A ban length for the ban dialog; [minutes] is null for a permanent ban. */
data class BanDuration(
    val label: String,
    val minutes: Long?,
)

/** How a profile tile's little bar is coloured. The drawing code maps it to a theme colour. */
enum class TileMeter { HEALTH, FOOD }

/** One label-and-value box on a player's profile. [meter] (0..1) adds a bar along the bottom. */
data class DetailTile(
    val label: String,
    val value: String,
    val meter: Float? = null,
    val meterKind: TileMeter? = null,
)

/** One button in a player's actions row. */
data class PlayerAction(
    val id: String,
    val label: String,
    val danger: Boolean = false,
)

/** What clicking an action button should do first. */
enum class ActionRoute {
    /** Send the action straight away. */
    SEND,

    /** Open the ban dialog (reason and length). */
    BAN_DIALOG,

    /** Ask for confirmation, then ban (servers without player history have no dialog). */
    CONFIRM_BAN,
}

/** The outcome of checking the Add player dialog before it is sent. */
sealed interface AddCheck {
    /** The dialog cannot be sent yet; [message] says why. */
    data class Invalid(
        val message: String,
    ) : AddCheck

    /** Everything is in order: ask the server to add [name] to [list], with [reason] for bans. */
    data class Ready(
        val name: String,
        val list: String,
        val reason: String?,
    ) : AddCheck
}

/**
 * The Players page without any drawing: which players show for a filter and search, what a
 * profile's tiles and buttons say, and how the ban and add-player dialogs turn into requests.
 * Shared by the classic page and the Compose one so both behave the same, and free of Minecraft
 * so it can be unit tested.
 */
object PlayersModel {
    /** Player names the server accepts: letters, digits and `_ . -`, up to 32 of them. */
    private val PLAYER_NAME = Regex("[A-Za-z0-9_.\\-]{1,32}")

    /** How long the "player added" notice stays up. */
    const val NOTICE_MS = 5000L

    /** The longest player name the Add player dialog lets you type. */
    const val MAX_NAME_LENGTH = 32

    val ADD_LISTS = listOf(AddList("whitelist", "Whitelist"), AddList("ban", "Ban"), AddList("operator", "Operator"))

    val BAN_DURATIONS =
        listOf(
            BanDuration("Forever", null),
            BanDuration("1 hour", 60L),
            BanDuration("1 day", 1440L),
            BanDuration("7 days", 10_080L),
            BanDuration("30 days", 43_200L),
        )

    /** The filters on offer; [historySupported] unlocks Whitelist and Operators. */
    fun filters(historySupported: Boolean): List<PlayerFilter> = PlayerFilter.entries.filter { !it.needsHistory || historySupported }

    /** Every player the server told us about, each once: online first, then whitelisted, banned and known. */
    fun allPlayers(list: PlayerListPacket?): List<PlayerSummaryPacket> {
        list ?: return emptyList()
        val seen = HashSet<String>()
        return (list.onlinePlayers + list.whitelistedPlayers + list.blockedPlayers + list.knownPlayers).filter { seen.add(it.uuid) }
    }

    /** The players to show for [filter] and the search [query] (a case-insensitive name match). */
    fun visiblePlayers(
        list: PlayerListPacket?,
        filter: PlayerFilter,
        query: String,
    ): List<PlayerSummaryPacket> {
        list ?: return emptyList()
        val all = allPlayers(list)
        val byFilter =
            when (filter) {
                PlayerFilter.ALL -> all
                PlayerFilter.ONLINE -> all.filter { it.online }
                PlayerFilter.OFFLINE -> all.filter { !it.online }
                PlayerFilter.WHITELIST -> all.filter { it.whitelisted }
                PlayerFilter.OPERATORS -> all.filter { it.operator }
                PlayerFilter.BANNED -> list.blockedPlayers
            }
        val q = query.trim().lowercase()
        return if (q.isEmpty()) byFilter else byFilter.filter { it.displayName.lowercase().contains(q) }
    }

    /** The list entry for [uuid], whichever list holds it. */
    fun findSummary(
        list: PlayerListPacket?,
        uuid: String,
    ): PlayerSummaryPacket? =
        list?.onlinePlayers?.find { it.uuid == uuid }
            ?: list?.whitelistedPlayers?.find { it.uuid == uuid }
            ?: list?.blockedPlayers?.find { it.uuid == uuid }
            ?: list?.knownPlayers?.find { it.uuid == uuid }

    /** What the list's empty area says, or null when there are players to show. */
    fun emptyListText(
        visible: List<PlayerSummaryPacket>,
        listError: String?,
        query: String,
    ): String? =
        when {
            visible.isNotEmpty() -> null
            listError != null -> listError
            query.isBlank() -> "No players here yet"
            else -> "No players match \"$query\""
        }

    /** The boxes on a player's profile; [now] (epoch milliseconds) words the times. */
    fun detailTiles(
        detail: PlayerDetail,
        historySupported: Boolean,
        now: Long,
    ): List<DetailTile> =
        buildList {
            add(DetailTile("Game Mode", (detail.gameMode ?: "Unknown").replaceFirstChar { it.uppercase() }))
            if (detail.online) {
                val health = detail.health ?: 0.0
                val maxHealth = (detail.maxHealth ?: 20.0).coerceAtLeast(1.0)
                add(
                    DetailTile(
                        "Health",
                        "${String.format("%.1f", health)} / ${String.format("%.1f", maxHealth)}",
                        (health / maxHealth).toFloat(),
                        TileMeter.HEALTH,
                    ),
                )
                val food = detail.foodLevel ?: 20
                add(DetailTile("Food", "$food / 20", food / 20f, TileMeter.FOOD))
                add(DetailTile("Level", "${detail.level ?: 0}"))
                add(DetailTile("World", detail.world ?: "Unknown"))
                val x = detail.x
                val y = detail.y
                val z = detail.z
                if (x != null && y != null && z != null) add(DetailTile("Position", "${x.toInt()}, ${y.toInt()}, ${z.toInt()}"))
            }
            add(DetailTile("Whitelisted", if (detail.whitelisted) "Yes" else "No"))
            add(DetailTile("Banned", if (detail.blocked) "Yes" else "No"))
            if (historySupported) {
                add(DetailTile("Operator", if (detail.operator) "Yes" else "No"))
                detail.firstSeen?.let { add(DetailTile("First Seen", PlayerTimes.ago(now, it))) }
                if (detail.online) {
                    add(DetailTile("Last Seen", "Now"))
                } else {
                    detail.lastSeen?.let { add(DetailTile("Last Seen", PlayerTimes.ago(now, it))) }
                }
                detail.playtimeSeconds?.let { add(DetailTile("Playtime", PlayerTimes.duration(it))) }
                if (detail.pastNames.isNotEmpty()) add(DetailTile("Past Names", detail.pastNames.joinToString(", ")))
                if (detail.blocked) {
                    add(DetailTile("Ban Reason", detail.banReason ?: "None given"))
                    detail.banSource?.let { add(DetailTile("Banned By", it)) }
                    detail.banCreated?.let { add(DetailTile("Banned", PlayerTimes.ago(now, it))) }
                    add(DetailTile("Ban Expires", detail.banExpires?.let { PlayerTimes.until(now, it) } ?: "Never"))
                }
            }
        }

    /** The buttons under a profile. Kick and Op/Deop need player history; Heal, Feed and Teleport need the player online. */
    fun availableActions(
        detail: PlayerDetail,
        historySupported: Boolean,
    ): List<PlayerAction> = actions(detail.online, detail.whitelisted, detail.operator, detail.blocked, historySupported)

    /** The same actions for [player]'s row in the list, for its right-click menu. */
    fun rowActions(
        player: PlayerSummaryPacket,
        historySupported: Boolean,
    ): List<PlayerAction> = actions(player.online, player.whitelisted, player.operator, player.blocked, historySupported)

    private fun actions(
        online: Boolean,
        whitelisted: Boolean,
        operator: Boolean,
        blocked: Boolean,
        historySupported: Boolean,
    ): List<PlayerAction> =
        buildList {
            if (online) {
                add(PlayerAction("heal", "Heal"))
                add(PlayerAction("feed", "Feed"))
                add(PlayerAction("teleport_admin_to_player", "Teleport"))
                if (historySupported) add(PlayerAction("kick", "Kick", danger = true))
            }
            add(PlayerAction("set_whitelisted", if (whitelisted) "Unwhitelist" else "Whitelist"))
            if (historySupported) add(PlayerAction("set_operator", if (operator) "Deop" else "Op"))
            add(PlayerAction("set_blocked", if (blocked) "Unban" else "Ban", danger = true))
        }

    /** The value that goes with an action: toggles flip the current state, the rest carry none. */
    fun actionValue(
        actionId: String,
        detail: PlayerDetail,
    ): Boolean? =
        when (actionId) {
            "set_whitelisted" -> !detail.whitelisted
            "set_blocked" -> !detail.blocked
            "set_operator" -> !detail.operator
            else -> null
        }

    /** The value that goes with an action picked from [player]'s row. */
    fun rowActionValue(
        actionId: String,
        player: PlayerSummaryPacket,
    ): Boolean? =
        when (actionId) {
            "set_whitelisted" -> !player.whitelisted
            "set_blocked" -> !player.blocked
            "set_operator" -> !player.operator
            else -> null
        }

    /** What a row says about being here: "Online", when they were last seen, or "Offline" when the server doesn't say. */
    fun statusText(
        online: Boolean,
        lastSeen: Long?,
        now: Long,
    ): String =
        when {
            online -> "Online"
            else -> lastSeen?.let { "Last seen ${PlayerTimes.ago(now, it).replaceFirstChar(Char::lowercase)}" } ?: "Offline"
        }

    /** The exact time a player was last seen, or null when they are online or the server doesn't say. */
    fun lastSeenExact(
        online: Boolean,
        lastSeen: Long?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? = lastSeen?.takeIf { !online }?.let { EXACT_TIME.withZone(zone).format(Instant.ofEpochMilli(it)) }

    private val EXACT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** What a click on an action should do before (or instead of) sending it. */
    fun route(
        actionId: String,
        value: Boolean?,
        historySupported: Boolean,
    ): ActionRoute =
        when {
            actionId == "set_blocked" && value == true && historySupported -> ActionRoute.BAN_DIALOG
            actionId == "set_blocked" && value == true -> ActionRoute.CONFIRM_BAN
            else -> ActionRoute.SEND
        }

    /** Whether the dialog asks for a reason: always for a ban, and when adding to the ban list. */
    fun showsReason(
        isBanDialog: Boolean,
        addListIndex: Int,
    ): Boolean = isBanDialog || ADD_LISTS.getOrNull(addListIndex)?.id == "ban"

    /** Checks the Add player dialog. [rawName] and [rawReason] are what was typed. */
    fun checkAdd(
        rawName: String,
        addListIndex: Int,
        rawReason: String,
    ): AddCheck {
        val name = rawName.trim()
        if (name.isEmpty()) return AddCheck.Invalid("Enter a player name.")
        if (!PLAYER_NAME.matches(name)) return AddCheck.Invalid("That isn't a valid player name.")
        val list = ADD_LISTS[addListIndex].id
        val reason = if (list == "ban") rawReason.trim().ifEmpty { null } else null
        return AddCheck.Ready(name, list, reason)
    }

    /** The value sent with `set_blocked` from the ban dialog: always banned, plus a reason and length when given. */
    fun banValue(
        rawReason: String,
        durationIndex: Int,
    ): JsonObject {
        val reason = rawReason.trim().ifEmpty { null }
        val minutes = BAN_DURATIONS[durationIndex].minutes
        return buildJsonObject {
            put("banned", true)
            if (reason != null) put("reason", reason)
            if (minutes != null) put("duration_minutes", minutes)
        }
    }
}

/** The Players list's sortable columns and how they order players. */
object PlayersSort {
    val NAME = SortColumn("name", "Name")
    val STATUS = SortColumn("status", "Status")
    val ROLE = SortColumn("role", "Op", startAscending = false)
    val DEFAULT = TableSort(NAME.key, true)

    /** [players] in [sort]'s order; ties fall back to the name. */
    fun sorted(
        players: List<PlayerSummaryPacket>,
        sort: TableSort,
    ): List<PlayerSummaryPacket> {
        val byName = compareBy<PlayerSummaryPacket, String>(String.CASE_INSENSITIVE_ORDER) { it.displayName }
        val primary: Comparator<PlayerSummaryPacket> =
            when (sort.column) {
                STATUS.key -> compareByDescending<PlayerSummaryPacket> { it.online }
                ROLE.key -> compareBy { it.operator }
                else -> byName
            }
        val ordered = if (sort.ascending) primary else primary.reversed()
        return players.sortedWith(ordered.then(byName))
    }
}

/**
 * The line of text that shows after a successful add and then goes away by itself.
 * Time is passed in so tests do not need a clock.
 */
class PlayersNotice {
    private var text: String? = null
    private var until = 0L

    /** Shows [message] for [PlayersModel.NOTICE_MS] from [now]. */
    fun show(
        message: String,
        now: Long,
    ) {
        text = message
        until = now + PlayersModel.NOTICE_MS
    }

    /** The message while it is still due, otherwise null. */
    fun current(now: Long): String? = text?.takeIf { now < until }
}
