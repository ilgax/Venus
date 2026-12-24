package dev.ilgax.venus.client.ui.page.players

import dev.ilgax.venus.client.ui.compose.ui.SortColumn
import dev.ilgax.venus.client.ui.page.PlayerTimes
import dev.ilgax.venus.protocol.LIST_BANS
import dev.ilgax.venus.protocol.LIST_IP_BANS
import dev.ilgax.venus.protocol.LIST_OPERATORS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.SORT_CREATED
import dev.ilgax.venus.protocol.SORT_EXPIRES
import dev.ilgax.venus.protocol.SORT_LEVEL
import dev.ilgax.venus.protocol.SORT_NAME
import dev.ilgax.venus.protocol.SORT_SOURCE
import dev.ilgax.venus.protocol.ServerListEntry
import dev.ilgax.venus.protocol.isIpv4

/** The tabs at the top of the Players page. */
enum class PlayersTab(
    val label: String,
) {
    PLAYERS("Players"),
    WHITELIST("Whitelist"),
    OPERATORS("Operators"),
    BANS("Bans"),
}

/** A yes-or-no question asked before a change that is hard to take back. */
data class ListQuestion(
    val title: String,
    val message: String,
)

/** The Whitelist, Operators and Bans tabs without any drawing. */
object ServerListsModel {
    val BAN_KINDS = listOf("Players", "IP addresses")

    fun listId(
        tab: PlayersTab,
        ips: Boolean,
    ): String? =
        when (tab) {
            PlayersTab.PLAYERS -> null
            PlayersTab.WHITELIST -> LIST_WHITELIST
            PlayersTab.OPERATORS -> LIST_OPERATORS
            PlayersTab.BANS -> if (ips) LIST_IP_BANS else LIST_BANS
        }

    fun nameColumn(list: String) = SortColumn(SORT_NAME, if (list == LIST_IP_BANS) "Address" else "Name")

    /** The columns over the rows' right side; narrow panels leave out who made a ban. */
    fun trailingColumns(
        list: String,
        narrow: Boolean,
    ): List<SortColumn> =
        when (list) {
            LIST_OPERATORS -> listOf(SortColumn(SORT_LEVEL, "Level", startAscending = false))
            LIST_BANS, LIST_IP_BANS ->
                listOfNotNull(
                    SortColumn(SORT_SOURCE, "By").takeUnless { narrow },
                    SortColumn(SORT_CREATED, "When", startAscending = false),
                    SortColumn(SORT_EXPIRES, "Expires"),
                )
            else -> emptyList()
        }

    fun removeLabel(list: String): String =
        when (list) {
            LIST_WHITELIST -> "Remove"
            LIST_OPERATORS -> "Deop"
            else -> "Pardon"
        }

    fun addLabel(list: String): String =
        when (list) {
            LIST_WHITELIST -> "Add player"
            LIST_OPERATORS -> "Add operator"
            LIST_BANS -> "Ban player"
            else -> "Ban IP"
        }

    fun emptyText(
        list: String,
        query: String,
    ): String =
        when {
            query.isNotBlank() -> "No entries match \"$query\""
            list == LIST_WHITELIST -> "Nobody is on the whitelist"
            list == LIST_OPERATORS -> "No operators"
            list == LIST_BANS -> "No banned players"
            else -> "No banned addresses"
        }

    /** A ban's second line: why, and by whom. */
    fun banLine(entry: ServerListEntry): String =
        (entry.reason?.takeIf { it.isNotBlank() } ?: "No reason") +
            entry.source
                ?.takeIf { it.isNotBlank() }
                ?.let { " · by $it" }
                .orEmpty()

    fun expiryText(
        entry: ServerListEntry,
        now: Long,
    ): String = entry.expires?.let { "Ends ${PlayerTimes.until(now, it).replaceFirstChar(Char::lowercase)}" } ?: "Permanent"

    fun madeText(
        entry: ServerListEntry,
        now: Long,
    ): String = entry.created?.let { PlayerTimes.ago(now, it) }.orEmpty()

    /**
     * What to ask before taking [targets] off [list], or null when it can simply be done: taking off
     * your own entry, losing an unusual operator level, or lifting a ban.
     */
    fun removeQuestion(
        list: String,
        targets: List<ServerListEntry>,
        defaultOpLevel: Int?,
    ): ListQuestion? {
        val one = targets.singleOrNull()
        val self = targets.any { it.self }
        return when (list) {
            LIST_WHITELIST ->
                if (!self) {
                    null
                } else {
                    ListQuestion(
                        if (one != null) "Remove your whitelist entry?" else "Remove ${targets.size} players?",
                        "You are one of them. While the whitelist is on you may not be able to join again.",
                    )
                }
            LIST_OPERATORS ->
                when {
                    self ->
                        ListQuestion(
                            if (one != null) "Deop yourself?" else "Deop ${targets.size} operators?",
                            "You will lose your operator rights in game and could lock yourself out.",
                        )
                    !keepsLevel(targets, defaultOpLevel) ->
                        ListQuestion(
                            "Deop ${one?.name ?: "${targets.size} operators"}?",
                            "Adding them again gives level $defaultOpLevel, not the level they have now.",
                        )
                    else -> null
                }
            else ->
                ListQuestion(
                    "Pardon ${one?.name ?: "${targets.size} entries"}?",
                    "The reason and length of the ban are not kept.",
                )
        }
    }

    /** Whether adding [targets] again would give them the operator level they have now. */
    fun keepsLevel(
        targets: List<ServerListEntry>,
        defaultOpLevel: Int?,
    ): Boolean = defaultOpLevel == null || targets.all { it.level == null || it.level == defaultOpLevel }

    /** Checks the dialog for an IP ban; the problem, or null when [raw] is fine. */
    fun checkIp(raw: String): String? {
        val ip = raw.trim()
        return when {
            ip.isEmpty() -> "Enter an IP address."
            !isIpv4(ip) -> "Enter an IPv4 address like 203.0.113.5."
            else -> null
        }
    }
}
