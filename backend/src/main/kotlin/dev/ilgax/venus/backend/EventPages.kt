package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventBlocksPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** What a page of rules says besides the rules. */
internal class EventRulesInfo(
    val webhooks: List<String>,
    val serverTime: String,
    val scripts: List<String>?,
    val notice: String?,
    val web: Boolean,
)

/** Cuts the Events lists into packets, each of which has to fit in one Venus payload. */
internal class EventPages(
    private val json: Json,
    private val logger: BackendLogger,
) {
    private fun <T> bytes(
        value: T,
        serializer: KSerializer<T>,
    ): Int = json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8).size

    private fun <T> fits(
        packet: T,
        serializer: KSerializer<T>,
    ): Boolean = bytes(packet, serializer) <= MAX_PACKET_SIZE

    /** How many of the first [items] fit in the packet [build] makes of them. */
    fun <T, P> count(
        items: List<T>,
        serializer: KSerializer<P>,
        build: (List<T>) -> P,
    ): Int {
        var count = items.size
        while (count > 0) {
            if (fits(build(items.subList(0, count)), serializer)) break
            count = (count * 3) / 4
        }
        return count
    }

    /**
     * The page of [book]'s rules from [from]. Every page holds at least one rule, so the list can't end
     * early; when one leaves no room for the webhook and script names, they follow on a page of their own.
     */
    fun rules(
        book: EventBook,
        requestId: String,
        from: Int,
        info: EventRulesInfo,
    ): EventRulesPacket {
        // A rule too big for any packet (only hand edits get that big) is left out rather than ending the list.
        val (shown, hidden) = book.rules.partition { bytes(it, EventRule.serializer()) <= MAX_SHOWN_BYTES }
        val offset = from.coerceAtMost(shown.size)
        val rest = shown.drop(offset)
        var hiddenProblems = emptyMap<String, String>()
        if (offset == 0 && hidden.isNotEmpty()) {
            hiddenProblems = hidden.take(MAX_HIDDEN_NOTES).associate { it.id to "Too big to show in the panel; edit events.json." }
            logger.warning("Venus events: too big to show in the panel: ${hidden.joinToString { it.name.take(40) }}")
        }

        fun build(
            slice: List<EventRule>,
            next: Int?,
            webhooks: List<String> = info.webhooks,
            scripts: List<String>? = info.scripts,
        ) = EventRulesPacket(
            "event_rules",
            requestId,
            offset,
            shown.size,
            slice,
            next,
            webhooks,
            info.serverTime,
            hiddenProblems +
                slice.mapNotNull { rule -> book.problems[rule.id]?.let { rule.id to it.take(MAX_PROBLEM_TEXT) } },
            info.notice,
            scripts,
            book.limits,
            info.web,
        )

        val serializer = EventRulesPacket.serializer()
        val whole = { slice: List<EventRule> -> build(slice, (offset + slice.size).takeIf { it < shown.size }) }
        val count = count(rest, serializer, whole)
        if (count > 0) return whole(rest.take(count))
        if (rest.isNotEmpty()) {
            val bare = { slice: List<EventRule> ->
                build(slice, offset + slice.size, emptyList(), info.scripts?.let { emptyList() })
            }
            return bare(rest.take(count(rest, serializer, bare)))
        }
        var scripts = info.scripts
        while (!scripts.isNullOrEmpty() && !fits(build(rest, null, scripts = scripts), serializer)) {
            scripts = scripts.take(scripts.size * 3 / 4)
        }
        return build(rest, null, scripts = scripts)
    }

    /** The page of [book]'s own blocks from [from]. */
    fun blocks(
        book: EventBook,
        requestId: String,
        from: Int,
    ): EventBlocksPacket {
        val shown = book.data.blocks.filter { bytes(it, EventBlockDef.serializer()) <= MAX_SHOWN_BYTES }
        val offset = from.coerceAtMost(shown.size)
        val rest = shown.drop(offset)
        val build = { slice: List<EventBlockDef> ->
            EventBlocksPacket(
                "event_blocks",
                requestId,
                offset,
                shown.size,
                slice,
                (offset + slice.size).takeIf { it < shown.size && slice.isNotEmpty() },
                slice.mapNotNull { block -> book.blockProblems[block.id]?.let { block.id to it.take(MAX_PROBLEM_TEXT) } }.toMap(),
            )
        }
        return build(rest.take(count(rest, EventBlocksPacket.serializer(), build)))
    }

    private companion object {
        /** A rule or own block above this can't go in any packet, with the rest of the page around it. */
        const val MAX_SHOWN_BYTES = MAX_PACKET_SIZE - 1_500
        const val MAX_HIDDEN_NOTES = 5
        const val MAX_PROBLEM_TEXT = 200
    }
}
