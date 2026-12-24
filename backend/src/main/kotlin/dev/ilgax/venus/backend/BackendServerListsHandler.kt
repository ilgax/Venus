package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.IpBanPacket
import dev.ilgax.venus.protocol.LIST_IP_BANS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_LIST_PAGE_ENTRIES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.MAX_REASON_LENGTH
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.SORT_CREATED
import dev.ilgax.venus.protocol.SORT_EXPIRES
import dev.ilgax.venus.protocol.SORT_LEVEL
import dev.ilgax.venus.protocol.SORT_SOURCE
import dev.ilgax.venus.protocol.ServerListEntry
import dev.ilgax.venus.protocol.ServerListGetPacket
import dev.ilgax.venus.protocol.ServerListPacket
import dev.ilgax.venus.protocol.WhitelistSetPacket
import dev.ilgax.venus.protocol.isIpv4
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Answers the Whitelist, Operators and Bans tabs, on the server thread. */
class BackendServerListsHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val errors: BackendRequestErrors = BackendRequestErrors(platform, json),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val reads = BackendRateLimit(READS_PER_WINDOW, clock)
    private val writes = BackendRateLimit(WRITES_PER_WINDOW, clock)

    fun handleGet(
        player: BackendPlayer,
        packet: ServerListGetPacket,
    ) {
        if (!reads.allow(player.uuid)) {
            errors.send(player, packet.type, packet.requestId, "rate_limited", "Too many requests. Try again in a moment.")
            return
        }
        val lists = platform.serverLists()
        val all = lists?.entries(packet.list)
        if (lists == null || all == null) {
            errors.send(player, packet.type, packet.requestId, "unsupported", "This server can't read its player lists.")
            return
        }
        val now = clock()
        val current = all.filter { it.expires == null || it.expires!! > now }
        val whitelist = if (packet.list == LIST_WHITELIST) current else lists.entries(LIST_WHITELIST).orEmpty()
        val whitelistOn = lists.whitelistOn()
        val needle = packet.query?.trim().orEmpty()
        val matched =
            current
                .filter { entry ->
                    needle.isEmpty() ||
                        entry.name.contains(needle, ignoreCase = true) ||
                        entry.reason?.contains(needle, ignoreCase = true) == true ||
                        entry.source?.contains(needle, ignoreCase = true) == true
                }.sortedWith(comparator(packet.sort, packet.ascending))
        val page =
            ServerListPacket(
                type = "server_list",
                requestId = packet.requestId,
                list = packet.list,
                entries = emptyList(),
                total = matched.size,
                offset = packet.offset,
                revision = revision(current, whitelistOn),
                whitelistOn = whitelistOn,
                viewerListed = whitelist.any { it.uuid == player.uuid.toString() },
                viewerName = player.name,
                viewerIp = if (packet.list == LIST_IP_BANS) lists.addressOf(player.uuid) else null,
                defaultOpLevel = lists.defaultOpLevel(),
            )
        var room = MAX_PACKET_SIZE - size(page)
        val fitting = ArrayList<ServerListEntry>()
        for (entry in matched.asSequence().drop(packet.offset).take(MAX_LIST_PAGE_ENTRIES)) {
            val sent =
                entry.copy(
                    reason = entry.reason?.take(MAX_REASON_LENGTH),
                    source = entry.source?.take(MAX_REASON_LENGTH),
                    self = entry.uuid == player.uuid.toString(),
                )
            room -= json.encodeToString(ServerListEntry.serializer(), sent).toByteArray(Charsets.UTF_8).size + 1
            if (room < 0) break
            fitting += sent
        }
        platform.sendData(player, json.encodeToString(ServerListPacket.serializer(), page.copy(entries = fitting)))
    }

    fun handleWhitelistSet(
        player: BackendPlayer,
        packet: WhitelistSetPacket,
    ) {
        change(player, packet.requestId, "set_whitelist_on") { it.setWhitelistOn(packet.enabled) }
    }

    fun handleIpBan(
        player: BackendPlayer,
        packet: IpBanPacket,
    ) {
        change(player, packet.requestId, "ip_ban") { lists ->
            val ip = packet.ip.trim()
            when {
                // A pardon takes whatever the list holds, such as an IPv6 entry added from the console.
                !packet.banned -> {
                    if (lists.entries(LIST_IP_BANS).orEmpty().none { it.name == ip }) {
                        BackendActionOutcome(false, "That address isn't banned.")
                    } else {
                        lists.pardonIp(ip)
                    }
                }
                !isIpv4(ip) -> BackendActionOutcome(false, "Enter an IPv4 address like 203.0.113.5.")
                else -> {
                    val request = BackendBanRequest(true, cleanReason(packet.reason), packet.durationMinutes)
                    lists.banIp(ip, request.reasonOrDefault(), request.expiresAt(clock()))
                }
            }
        }
    }

    fun cleanupPlayer(uuid: UUID) {
        reads.forget(uuid)
        writes.forget(uuid)
    }

    private fun change(
        player: BackendPlayer,
        requestId: String,
        action: String,
        run: (BackendServerLists) -> BackendActionOutcome,
    ) {
        val lists = platform.serverLists()
        val outcome =
            when {
                lists == null -> BackendActionOutcome(false, "This server can't change its player lists.")
                !writes.allow(player.uuid) -> BackendActionOutcome(false, "Too many changes. Try again in a moment.")
                else ->
                    try {
                        run(lists)
                    } catch (e: Exception) {
                        platform.logger.warning("Venus could not do $action for ${player.name}", e)
                        BackendActionOutcome(false, "The server could not do that.")
                    }
            }
        val result =
            PlayerActionResultPacket(
                type = "player_action_result",
                requestId = requestId,
                uuid = "",
                action = action,
                success = outcome.success,
                message = outcome.message.take(MAX_ACTION_MESSAGE_LENGTH),
            )
        platform.sendData(player, json.encodeToString(PlayerActionResultPacket.serializer(), result))
    }

    private fun size(page: ServerListPacket): Int =
        json.encodeToString(ServerListPacket.serializer(), page).toByteArray(Charsets.UTF_8).size

    private fun comparator(
        sort: String,
        ascending: Boolean,
    ): Comparator<ServerListEntry> {
        val byName = compareBy<ServerListEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        val primary: Comparator<ServerListEntry> =
            when (sort) {
                SORT_LEVEL -> compareBy { it.level ?: 0 }
                SORT_SOURCE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.source.orEmpty() }
                SORT_CREATED -> compareBy { it.created ?: 0L }
                // A permanent ban ends last.
                SORT_EXPIRES -> compareBy { it.expires ?: Long.MAX_VALUE }
                else -> byName
            }
        return (if (ascending) primary else primary.reversed()).then(byName).thenBy { it.uuid }
    }

    private fun revision(
        entries: List<ServerListEntry>,
        whitelistOn: Boolean,
    ): String {
        // Summed, so the server's own (unordered) list order doesn't count as a change.
        val sum = entries.sumOf { it.hashCode().toLong() }
        return "${entries.size}-$sum-$whitelistOn"
    }

    private companion object {
        /** Enough for a poll every few seconds plus paging through a long list. */
        const val READS_PER_WINDOW = 60
        const val WRITES_PER_WINDOW = 60
    }
}

/** At most [limit] requests per player in each ten seconds. */
class BackendRateLimit(
    private val limit: Int,
    private val clock: () -> Long,
) {
    private data class Window(
        val start: Long,
        var count: Int,
    )

    private val windows = ConcurrentHashMap<UUID, Window>()

    fun allow(player: UUID): Boolean {
        val now = clock()
        val window = windows[player]?.takeIf { now - it.start < WINDOW_MS } ?: Window(now, 0).also { windows[player] = it }
        window.count += 1
        return window.count <= limit
    }

    fun forget(player: UUID) {
        windows.remove(player)
    }

    private companion object {
        const val WINDOW_MS = 10_000L
    }
}

/** A ban reason without control or formatting characters, or null when nothing is left. */
fun cleanReason(reason: String?): String? =
    reason
        ?.filterNot { it.isISOControl() || it == '\u00A7' }
        ?.trim()
        ?.take(MAX_REASON_LENGTH)
        ?.takeIf { it.isNotEmpty() }
