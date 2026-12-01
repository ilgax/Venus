package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.ACTIVITY_CATEGORIES
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.protocol.ActivityGetPacket
import dev.ilgax.venus.protocol.ActivityListPacket
import dev.ilgax.venus.protocol.MAX_ACTIVITY_PAGE_ENTRIES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import kotlinx.serialization.json.Json

/** Answers `activity_get` with a page of the log that fits in one packet. */
class BackendActivityHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val log: BackendActivityLog,
) {
    fun handleGet(
        player: BackendPlayer,
        packet: ActivityGetPacket,
    ) {
        val categories =
            packet.category
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it in ACTIVITY_CATEGORIES }
                ?.toSet()
                .orEmpty()
        log.query(packet.beforeId, packet.query, categories, MAX_ACTIVITY_PAGE_ENTRIES) { page ->
            platform.sendData(player, json.encodeToString(ActivityListPacket.serializer(), fit(packet.requestId, page)))
        }
    }

    /** Drops entries from the page's end until it encodes below the packet limit. */
    private fun fit(
        requestId: String,
        page: BackendActivityLog.Page,
    ): ActivityListPacket {
        var entries: List<ActivityEntry> = page.entries
        var cut = false

        fun build() =
            ActivityListPacket(
                "activity_list",
                requestId,
                entries,
                if (page.hasMore || cut) entries.lastOrNull()?.id else null,
            )
        while (entries.size > 1 && json.encodeToString(ActivityListPacket.serializer(), build()).toByteArray().size > MAX_PACKET_SIZE) {
            entries = entries.dropLast(1)
            cut = true
        }
        return build()
    }
}
