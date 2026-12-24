package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Players page's Whitelist, Operators and Bans tabs. The server holds the lists; the panel asks for a
 * searched and sorted page at a time and polls, using `revision` to notice changes made elsewhere. Changes to
 * player entries reuse `player_action` and `player_add`; only the whitelist switch and IP bans are new.
 */

const val LIST_WHITELIST = "whitelist"
const val LIST_OPERATORS = "operators"
const val LIST_BANS = "bans"
const val LIST_IP_BANS = "ip_bans"

val SERVER_LIST_IDS: Set<String> = setOf(LIST_WHITELIST, LIST_OPERATORS, LIST_BANS, LIST_IP_BANS)

/** Sort keys a list request may use; anything else sorts by name. */
const val SORT_NAME = "name"
const val SORT_LEVEL = "level"
const val SORT_SOURCE = "source"
const val SORT_CREATED = "created"
const val SORT_EXPIRES = "expires"

val SERVER_LIST_SORTS: Set<String> = setOf(SORT_NAME, SORT_LEVEL, SORT_SOURCE, SORT_CREATED, SORT_EXPIRES)

const val MAX_LIST_QUERY_LENGTH = 64

/** Most entries in one page; a page is cut shorter when it wouldn't fit in a packet. */
const val MAX_LIST_PAGE_ENTRIES = 100

/** Long enough for any written IPv6 address. */
const val MAX_IP_LENGTH = 45

/** Ten years; longer bans should be permanent. */
const val MAX_BAN_MINUTES = 5_256_000L

/** One line of a list. An IP ban has an empty [uuid] and the address as its [name]. */
@Serializable
data class ServerListEntry(
    val uuid: String,
    val name: String,
    /** An operator's level (1 to 4), where the server can tell. */
    val level: Int? = null,
    val reason: String? = null,
    val source: String? = null,
    /** Epoch milliseconds the ban was made. */
    val created: Long? = null,
    /** Epoch milliseconds the ban ends; null for a permanent one. */
    val expires: Long? = null,
    /** Whether this entry is the player asking. */
    val self: Boolean = false,
)

@Serializable
data class ServerListGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val list: String,
    val query: String? = null,
    val sort: String = SORT_NAME,
    val ascending: Boolean = true,
    val offset: Int = 0,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(list in SERVER_LIST_IDS) { "list is invalid" }
        require(query == null || query.length <= MAX_LIST_QUERY_LENGTH) { "query is too long" }
        require(sort in SERVER_LIST_SORTS) { "sort is invalid" }
        require(offset >= 0) { "offset is invalid" }
    }
}

@Serializable
data class ServerListPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val list: String,
    val entries: List<ServerListEntry>,
    /** How many entries match the query, over all pages. */
    val total: Int,
    val offset: Int = 0,
    /** Changes whenever the list (or the whitelist switch) does. */
    val revision: String,
    @SerialName("whitelist_on") val whitelistOn: Boolean = false,
    /** Whether the player asking is on the whitelist. */
    @SerialName("viewer_listed") val viewerListed: Boolean = false,
    @SerialName("viewer_name") val viewerName: String = "",
    /** The asking player's own address, sent with the IP bans so banning it can be questioned first. */
    @SerialName("viewer_ip") val viewerIp: String? = null,
    /** The level a player gets when made an operator, where the server can tell. */
    @SerialName("default_op_level") val defaultOpLevel: Int? = null,
) {
    init {
        require(entries.size <= MAX_LIST_PAGE_ENTRIES) { "entries must have at most $MAX_LIST_PAGE_ENTRIES items" }
    }
}

/** Turns the server's whitelist on or off. Answered with a `player_action_result`. */
@Serializable
data class WhitelistSetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val enabled: Boolean,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** Bans or pardons an IP address. Answered with a `player_action_result`. */
@Serializable
data class IpBanPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val ip: String,
    val banned: Boolean,
    val reason: String? = null,
    @SerialName("duration_minutes") val durationMinutes: Long? = null,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(ip.isNotBlank() && ip.length <= MAX_IP_LENGTH) { "ip is invalid" }
        require(reason == null || reason.length <= MAX_REASON_LENGTH) { "reason must be at most $MAX_REASON_LENGTH chars" }
        require(durationMinutes == null || durationMinutes in 1..MAX_BAN_MINUTES) { "duration_minutes is invalid" }
    }
}

private val IPV4 = Regex("((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])")

/** Whether [ip] is a plain dotted IPv4 address, the only kind a new ban takes: vanilla can't match IPv6 bans. */
fun isIpv4(ip: String): Boolean = IPV4.matches(ip)
