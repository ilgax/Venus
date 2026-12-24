package dev.ilgax.venus.client.ui.page.chat

import dev.ilgax.venus.protocol.CHAT_KIND_CHAT
import dev.ilgax.venus.protocol.CHAT_KIND_PANEL
import dev.ilgax.venus.protocol.ChatEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One row of the chat list: a message's first line, or a further line of a long one. */
data class ChatRow(
    val entry: ChatEntry,
    val text: String,
    val first: Boolean,
)

object ChatModel {
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss")

    fun time(
        millis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = TIME.withZone(zone).format(Instant.ofEpochMilli(millis))

    fun fullTime(
        millis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = DATE.withZone(zone).format(Instant.ofEpochMilli(millis))

    /** Whether someone said it (their name leads the line), rather than a quieter line about the server. */
    fun spoken(entry: ChatEntry): Boolean = entry.kind == CHAT_KIND_CHAT || entry.kind == CHAT_KIND_PANEL

    /**
     * The list's rows: each message cut into lines of at most [width] pixels, the first one shorter by what
     * [lead] takes for the name before it.
     */
    fun rows(
        messages: List<ChatEntry>,
        width: Int,
        measure: (String) -> Int,
        lead: (ChatEntry) -> Int,
    ): List<ChatRow> =
        messages.flatMap { entry ->
            wrap(entry.text, width - lead(entry), width, measure).mapIndexed { index, line -> ChatRow(entry, line, index == 0) }
        }

    /** [text] cut at spaces (or mid-word when a word alone is too long) into lines that fit. */
    fun wrap(
        text: String,
        firstWidth: Int,
        width: Int,
        measure: (String) -> Int,
    ): List<String> {
        val lines = ArrayList<String>()
        var rest = text
        while (rest.isNotEmpty()) {
            val room = if (lines.isEmpty()) firstWidth else width
            if (measure(rest) <= room) {
                lines += rest
                break
            }
            var cut = 1
            while (cut < rest.length && measure(rest.substring(0, cut + 1)) <= room) cut++
            val space = rest.lastIndexOf(' ', cut)
            if (space > 0) cut = space
            // Not between the two halves of an emoji.
            if (cut > 1 && rest[cut - 1].isHighSurrogate()) cut--
            lines += rest.substring(0, cut)
            rest = rest.substring(cut).trimStart()
        }
        return lines.ifEmpty { listOf("") }
    }
}
