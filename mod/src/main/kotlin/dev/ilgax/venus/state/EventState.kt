package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventBlocksPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.EventRunPacket

/** What the Events page knows: the server's rules and own blocks, its recent runs, and the answer to the last change. */
object EventState {
    @Volatile
    var rules: EventRulesView = EventRulesView()
        private set

    /** The server's own blocks; only servers with event extras have any. */
    @Volatile
    var blocks: EventBlocksView = EventBlocksView()
        private set

    @Volatile
    var history: EventHistoryView = EventHistoryView()
        private set

    @Volatile
    var result: EventResultPacket? = null
        private set

    private val lock = Any()

    fun beginRules(requestId: String) {
        synchronized(lock) {
            rules =
                rules.copy(requestId = requestId, loading = true, error = null, collecting = emptyList(), collectingProblems = emptyMap())
        }
    }

    /** Merges one page; returns the next offset to ask for, or null when the list is complete. */
    fun updateRules(packet: EventRulesPacket): Int? {
        synchronized(lock) {
            val current = rules
            if (packet.requestId != current.requestId) return null
            val collected = if (packet.offset == 0) packet.rules else current.collecting + packet.rules
            val problems = if (packet.offset == 0) packet.problems else current.collectingProblems + packet.problems
            val next = packet.nextOffset?.takeIf { packet.rules.isNotEmpty() }
            rules =
                if (next != null) {
                    current.copy(collecting = collected, collectingProblems = problems)
                } else {
                    EventRulesView(
                        requestId = current.requestId,
                        rules = collected,
                        problems = problems,
                        webhooks = packet.webhooks,
                        serverTime = packet.serverTime,
                        notice = packet.notice,
                        scripts = packet.scripts,
                        limits = packet.limits ?: EventLimits.LEGACY,
                        web = packet.web,
                        loaded = true,
                    )
                }
            return next
        }
    }

    fun beginBlocks(requestId: String) {
        synchronized(lock) {
            blocks =
                blocks.copy(requestId = requestId, loading = true, error = null, collecting = emptyList(), collectingProblems = emptyMap())
        }
    }

    /** Merges one page of own blocks; returns the next offset to ask for, or null when the list is complete. */
    fun updateBlocks(packet: EventBlocksPacket): Int? {
        synchronized(lock) {
            val current = blocks
            if (packet.requestId != current.requestId) return null
            val collected = if (packet.offset == 0) packet.blocks else current.collecting + packet.blocks
            val problems = if (packet.offset == 0) packet.problems else current.collectingProblems + packet.problems
            val next = packet.nextOffset?.takeIf { packet.blocks.isNotEmpty() }
            blocks =
                if (next != null) {
                    current.copy(collecting = collected, collectingProblems = problems)
                } else {
                    EventBlocksView(current.requestId, collected, problems, loaded = true)
                }
            return next
        }
    }

    fun beginHistory(requestId: String) {
        synchronized(lock) {
            history = history.copy(requestId = requestId, loading = true, error = null)
        }
    }

    fun updateHistory(packet: EventHistoryPacket) {
        synchronized(lock) {
            if (packet.requestId != history.requestId) return
            history = EventHistoryView(packet.requestId, packet.runs, loaded = true)
        }
    }

    fun updateResult(packet: EventResultPacket) {
        synchronized(lock) {
            result = packet
        }
    }

    /** A request the server couldn't answer: fail whatever was waiting on it. */
    fun updateError(
        requestId: String,
        message: String,
    ) {
        synchronized(lock) {
            when (requestId) {
                rules.requestId -> rules = rules.copy(loading = false, error = message)
                blocks.requestId -> blocks = blocks.copy(loading = false, error = message)
                history.requestId -> history = history.copy(loading = false, error = message)
                else -> result = EventResultPacket("event_result", requestId, "", false, message)
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            rules = EventRulesView()
            history = EventHistoryView()
            blocks = EventBlocksView()
            result = null
        }
    }
}

data class EventRulesView(
    val requestId: String? = null,
    val rules: List<EventRule> = emptyList(),
    /** Rules the server keeps but won't run, by id, with why. */
    val problems: Map<String, String> = emptyMap(),
    val webhooks: List<String> = emptyList(),
    val serverTime: String = "",
    val notice: String? = null,
    /** Minekt's scripts on the server, or null when it has no Minekt. */
    val scripts: List<String>? = null,
    val limits: EventLimits = EventLimits.LEGACY,
    /** Whether the server's web server for web request triggers is listening. */
    val web: Boolean = false,
    val collecting: List<EventRule> = emptyList(),
    val collectingProblems: Map<String, String> = emptyMap(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

data class EventBlocksView(
    val requestId: String? = null,
    val blocks: List<EventBlockDef> = emptyList(),
    /** Blocks that can't run, by id, with why. */
    val problems: Map<String, String> = emptyMap(),
    val collecting: List<EventBlockDef> = emptyList(),
    val collectingProblems: Map<String, String> = emptyMap(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

data class EventHistoryView(
    val requestId: String? = null,
    val runs: List<EventRunPacket> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)
