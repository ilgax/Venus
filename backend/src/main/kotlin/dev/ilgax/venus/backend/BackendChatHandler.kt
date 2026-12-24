package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ACTIVITY_CONSOLE
import dev.ilgax.venus.protocol.CHAT_KIND_CHAT
import dev.ilgax.venus.protocol.CHAT_KIND_PANEL
import dev.ilgax.venus.protocol.ChatEntry
import dev.ilgax.venus.protocol.ChatMessagesPacket
import dev.ilgax.venus.protocol.ChatResultPacket
import dev.ilgax.venus.protocol.ChatSendPacket
import dev.ilgax.venus.protocol.ChatSubscribePacket
import dev.ilgax.venus.protocol.LogSanitizer
import dev.ilgax.venus.protocol.MAX_CHAT_HISTORY
import dev.ilgax.venus.protocol.MAX_CHAT_NAME_LENGTH
import dev.ilgax.venus.protocol.MAX_CHAT_TEXT_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * The Console page's Chat tab. The platforms report chat through [record] as their events fire, on any
 * thread; the newest [MAX_CHAT_HISTORY] lines are kept in memory only. Panels that subscribed get what is new
 * from a task on the server thread, which runs only while somebody is subscribed.
 */
class BackendChatHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessionManager: SessionManager,
    private val activity: BackendActivityLog? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val entries = ArrayDeque<ChatEntry>()
    private var nextId = 1L

    // Each subscriber's last sent entry, and the flush task. Only touched on the server thread.
    private val cursors = HashMap<UUID, Long>()
    private var task: BackendTask? = null

    // When each player's latest messages were sent, for the rate limit.
    private val sent = HashMap<UUID, ArrayDeque<Long>>()

    /** Remembers one line of [kind] from or about [name]; [text] is cleaned of colour codes and control characters. */
    fun record(
        kind: String,
        name: String,
        uuid: UUID?,
        text: String,
    ) {
        val clean = clean(text).take(MAX_CHAT_TEXT_LENGTH)
        if (clean.isBlank()) return
        synchronized(lock) {
            entries.addLast(ChatEntry(nextId++, clock(), kind, clean(name).take(MAX_CHAT_NAME_LENGTH), uuid?.toString(), clean))
            while (entries.size > MAX_CHAT_HISTORY) entries.removeFirst()
        }
    }

    /** A player's own chat message. */
    fun onChat(
        name: String,
        uuid: UUID,
        text: String,
    ) = record(CHAT_KIND_CHAT, name, uuid, text)

    @Suppress("UNUSED_PARAMETER")
    fun handleSubscribe(
        player: BackendPlayer,
        packet: ChatSubscribePacket,
    ) {
        val history = synchronized(lock) { entries.toList() }
        cursors[player.uuid] = history.lastOrNull()?.id ?: 0L
        send(player, history, history = true)
        if (task == null) task = platform.scheduler.runRepeating(FLUSH_TICKS, FLUSH_TICKS, ::flush)
    }

    fun handleSend(
        player: BackendPlayer,
        packet: ChatSendPacket,
    ) {
        val message = clean(packet.message).trim()
        val refusal =
            when {
                message.isEmpty() -> "The message is empty."
                message.startsWith("/") -> "Commands aren't run from chat. Use the Live tab."
                !allow(player.uuid) -> "You're sending messages too fast. Wait a few seconds."
                !platform.broadcastPlain("$PANEL_PREFIX [${player.name}] $message") -> "This server can't send chat from the panel."
                else -> null
            }
        if (refusal == null) {
            record(CHAT_KIND_PANEL, player.name, player.uuid, message)
            activity?.record(player, ACTIVITY_CONSOLE, "said \"$message\" in chat")
        }
        val result = ChatResultPacket("chat_result", packet.requestId, refusal == null, refusal ?: "Sent.")
        platform.sendData(player, json.encodeToString(ChatResultPacket.serializer(), result))
    }

    fun unsubscribe(uuid: UUID) {
        cursors.remove(uuid)
        sent.remove(uuid)
        stopWhenIdle()
    }

    /** Sends every subscriber what came in since its last packet. */
    fun flush() {
        if (cursors.isEmpty()) return
        val newest = synchronized(lock) { entries.lastOrNull()?.id ?: 0L }
        for (uuid in cursors.keys.toList()) {
            val player = platform.player(uuid)
            if (player == null || !sessionManager.isActive(uuid)) {
                unsubscribe(uuid)
                continue
            }
            val cursor = cursors.getValue(uuid)
            if (cursor >= newest) continue
            val fresh = synchronized(lock) { entries.filter { it.id > cursor } }
            cursors[uuid] = fresh.lastOrNull()?.id ?: cursor
            send(player, fresh, history = false)
        }
    }

    fun shutdown() {
        cursors.clear()
        sent.clear()
        stopWhenIdle()
        synchronized(lock) { entries.clear() }
    }

    private fun stopWhenIdle() {
        if (cursors.isNotEmpty()) return
        task?.cancel()
        task = null
    }

    private fun allow(uuid: UUID): Boolean {
        val now = clock()
        val times = sent.getOrPut(uuid) { ArrayDeque() }
        while (times.isNotEmpty() && now - times.first() >= RATE_WINDOW_MS) times.removeFirst()
        if (times.size >= RATE_LIMIT) return false
        times.addLast(now)
        return true
    }

    /** As many packets as [lines] needs; history sends one even when empty, so the panel knows it has it all. */
    private fun send(
        player: BackendPlayer,
        lines: List<ChatEntry>,
        history: Boolean,
    ) {
        var first = true
        var from = 0
        while (from < lines.size || (history && first)) {
            var bytes = PACKET_OVERHEAD
            var to = from
            while (to < lines.size) {
                val size = json.encodeToString(ChatEntry.serializer(), lines[to]).toByteArray().size + 1
                if (to > from && bytes + size > MAX_PACKET_SIZE) break
                bytes += size
                to++
            }
            val packet = ChatMessagesPacket("chat_messages", lines.subList(from, to), history, history && first)
            platform.sendData(player, json.encodeToString(ChatMessagesPacket.serializer(), packet))
            from = to
            first = false
        }
    }

    private fun clean(text: String): String = LogSanitizer.sanitizeLine(text.replace(SECTION_CODE, "").replace('\n', ' '))

    companion object {
        /** Marks a message as coming from the panel rather than from a player in the game. */
        const val PANEL_PREFIX = "[Panel]"
        const val RATE_LIMIT = 5
        const val RATE_WINDOW_MS = 10_000L
        private const val FLUSH_TICKS = 5L
        private const val PACKET_OVERHEAD = 128
        private val SECTION_CODE = Regex("\u00A7.?")
    }
}
