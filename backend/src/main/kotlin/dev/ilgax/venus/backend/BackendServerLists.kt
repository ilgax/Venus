package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.ServerListEntry
import java.util.UUID

/** The server's whitelist, operator and ban lists. Every call runs on the server thread. */
interface BackendServerLists {
    /** Everyone on [list] (one of the `LIST_*` ids) in no order, without `self` set; null when the server isn't there. */
    fun entries(list: String): List<ServerListEntry>?

    fun whitelistOn(): Boolean

    /** Turns the whitelist on or off, kicking unlisted players where the server enforces it. */
    fun setWhitelistOn(enabled: Boolean): BackendActionOutcome

    /** The level a newly made operator gets, or null when unknown. */
    fun defaultOpLevel(): Int? = null

    /** The address [viewer] is connected from, or null when unknown. */
    fun addressOf(viewer: UUID): String? = null

    /** Bans [ip] (a checked IPv4 address) and kicks whoever is connected from it. */
    fun banIp(
        ip: String,
        reason: String,
        expiresAt: Long?,
    ): BackendActionOutcome

    fun pardonIp(ip: String): BackendActionOutcome
}
