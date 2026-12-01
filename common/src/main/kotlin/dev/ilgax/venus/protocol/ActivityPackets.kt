package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Activity page: who did what through Venus. The server keeps the log (newest entries in memory, the
 * rest in activity.log files) and the panel pages through it newest first with `before_id`.
 */

/** One thing somebody did through Venus. */
@Serializable
data class ActivityEntry(
    /** Grows with every entry, also across restarts. */
    val id: Long,
    /** Epoch milliseconds. */
    val time: Long,
    /** The Venus user's name, or "console" for something done from the server console. */
    val actor: String,
    @SerialName("actor_uuid") val actorUuid: String? = null,
    /** Short fingerprint of the key the actor signed in with, when known. */
    val key: String? = null,
    /** See [ACTIVITY_CATEGORIES]. */
    val category: String,
    val summary: String,
) {
    init {
        require(actor.length <= MAX_ACTIVITY_ACTOR_LENGTH) { "actor is too long" }
        require(summary.length <= MAX_ACTIVITY_SUMMARY_LENGTH) { "summary is too long" }
    }
}

/**
 * Asks for a page of the log, newest first. [beforeId] continues after the last entry of the previous page.
 * [query] matches actor and summary text, case-insensitively. [category] is one category or several
 * separated by commas.
 */
@Serializable
data class ActivityGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("before_id") val beforeId: Long? = null,
    val query: String? = null,
    val category: String? = null,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(query == null || query.length <= MAX_ACTIVITY_QUERY_LENGTH) { "query is too long" }
        require(category == null || category.length <= MAX_ACTIVITY_CATEGORY_FILTER_LENGTH) { "category is too long" }
    }
}

/** A page of the log. [nextBeforeId] is set while older entries may be left. */
@Serializable
data class ActivityListPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val entries: List<ActivityEntry>,
    @SerialName("next_before_id") val nextBeforeId: Long? = null,
) {
    init {
        require(entries.size <= MAX_ACTIVITY_PAGE_ENTRIES) { "entries must have at most $MAX_ACTIVITY_PAGE_ENTRIES items" }
    }
}

const val ACTIVITY_CONSOLE = "console"
const val ACTIVITY_FILES = "files"
const val ACTIVITY_PLAYERS = "players"
const val ACTIVITY_ADDONS = "addons"
const val ACTIVITY_EVENTS = "events"
const val ACTIVITY_BACKUPS = "backups"
const val ACTIVITY_SETTINGS = "settings"
const val ACTIVITY_CONFIGS = "configs"
const val ACTIVITY_PROFILER = "profiler"
const val ACTIVITY_ACCESS = "access"

val ACTIVITY_CATEGORIES: List<String> =
    listOf(
        ACTIVITY_CONSOLE,
        ACTIVITY_FILES,
        ACTIVITY_PLAYERS,
        ACTIVITY_ADDONS,
        ACTIVITY_EVENTS,
        ACTIVITY_BACKUPS,
        ACTIVITY_SETTINGS,
        ACTIVITY_CONFIGS,
        ACTIVITY_PROFILER,
        ACTIVITY_ACCESS,
    )

/** What the panel's "Other" filter covers. */
val ACTIVITY_OTHER_CATEGORIES: List<String> =
    listOf(ACTIVITY_EVENTS, ACTIVITY_BACKUPS, ACTIVITY_SETTINGS, ACTIVITY_CONFIGS, ACTIVITY_PROFILER, ACTIVITY_ACCESS)

const val MAX_ACTIVITY_ACTOR_LENGTH = 64
const val MAX_ACTIVITY_SUMMARY_LENGTH = 200
const val MAX_ACTIVITY_QUERY_LENGTH = 64
const val MAX_ACTIVITY_CATEGORY_FILTER_LENGTH = 128

/** Most entries in one page; a page is cut shorter when it wouldn't fit in a packet. */
const val MAX_ACTIVITY_PAGE_ENTRIES = 40
