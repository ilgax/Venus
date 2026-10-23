package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.CONSOLE_LOG_EMPTY_BYTES
import dev.ilgax.venus.protocol.ConsoleLogPacket
import dev.ilgax.venus.protocol.ConsoleLogSubscribePacket
import dev.ilgax.venus.protocol.LogSanitizer
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.consoleLogLineBytes
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class BackendLogHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessionManager: SessionManager,
) {
    private val queue = ConcurrentLinkedQueue<LogLine>()
    private val queueSize = AtomicInteger(0)

    // Lines dropped because the queue was full, reported to viewers on the next flush.
    private val skippedLines = AtomicInteger(0)
    private val subscribers = ConcurrentHashMap<UUID, Boolean>()
    private val suppressedMarkers = ConcurrentHashMap<UUID, String>()

    private val lineObservers = CopyOnWriteArrayList<(String) -> Unit>()

    // Only touched by flush(), which runs on a single thread.
    private var carryOver: LogLine? = null

    @Suppress("UNUSED_PARAMETER")
    fun handleSubscribe(
        player: BackendPlayer,
        packet: ConsoleLogSubscribePacket,
    ) {
        subscribers[player.uuid] = true
    }

    fun unsubscribe(uuid: UUID) {
        subscribers.remove(uuid)
        suppressedMarkers.remove(uuid)
    }

    fun suppressNextFor(
        uuid: UUID,
        marker: String,
    ) {
        suppressedMarkers[uuid] = marker
    }

    fun queueFormattedLine(line: String) {
        val suppressed =
            synchronized(suppressedMarkers) {
                val entry = suppressedMarkers.entries.firstOrNull { (_, marker) -> line.contains(marker) }
                if (entry != null) {
                    suppressedMarkers.remove(entry.key)
                    entry.key
                } else {
                    null
                }
            }
        queue.add(LogLine(line.take(MAX_LINE_LENGTH), suppressed))
        queueSize.incrementAndGet()
        while (queueSize.get() > MAX_QUEUE_LINES) {
            if (queue.poll() != null) {
                queueSize.decrementAndGet()
                skippedLines.incrementAndGet()
            } else {
                break
            }
        }
    }

    /** Queues one log event: each line of [message], then the stack trace of [thrown] when there is one. */
    fun queueEvent(
        loggerName: String,
        message: String,
        thrown: Throwable? = null,
        instant: Instant = Instant.now(),
    ) {
        if (lineObservers.isNotEmpty()) message.lineSequence().forEach { line -> lineObservers.forEach { it(line) } }
        formatLines(loggerName, message, thrown, instant).forEach(::queueFormattedLine)
    }

    /** [observer] sees each line of every log message as it is logged, on the logging thread; it must be quick. */
    fun observeLines(observer: (String) -> Unit) {
        lineObservers += observer
    }

    /**
     * The console lines for one log event. The first carries the time and logger like the server console does;
     * the rest of a multi-line message and its stack trace follow as their own lines, capped at [MAX_EVENT_LINES].
     */
    fun formatLines(
        loggerName: String,
        message: String,
        thrown: Throwable? = null,
        instant: Instant = Instant.now(),
    ): List<String> {
        val text = if (thrown == null) message else message + "\n" + thrown.stackTraceToString()
        val lines = text.lines().dropLastWhile { it.isBlank() }.ifEmpty { listOf("") }
        val shown = lines.take(MAX_EVENT_LINES).map(LogSanitizer::sanitizeLine).toMutableList()
        if (lines.size > MAX_EVENT_LINES) shown += "... ${lines.size - MAX_EVENT_LINES} more lines"
        shown[0] = "[${TIME_FORMAT.format(instant)}] [$loggerName] ${shown[0]}"
        return shown
    }

    fun flush() {
        if (subscribers.isEmpty() || (carryOver == null && queue.isEmpty())) return
        val lines = mutableListOf<LogLine>()
        // A running total instead of re-measuring the whole packet for every line added.
        var bytes = CONSOLE_LOG_EMPTY_BYTES
        val skipped = skippedLines.getAndSet(0)
        if (skipped > 0) {
            val notice = LogLine("[Venus] $skipped console lines were skipped because they came in too fast.", null)
            lines += notice
            bytes += consoleLogLineBytes(notice.text)
        }
        while (lines.size < MAX_LINES_PER_PACKET) {
            val line = carryOver?.also { carryOver = null } ?: pollQueued() ?: break
            val lineBytes = consoleLogLineBytes(line.text) + if (lines.isEmpty()) 0 else 1
            if (lines.isNotEmpty() && bytes + lineBytes > MAX_PACKET_SIZE) {
                carryOver = line
                break
            }
            lines += line
            bytes += lineBytes
        }
        if (lines.isEmpty()) return
        subscribers.keys.forEach { uuid ->
            val player = platform.player(uuid)
            if (player == null || !sessionManager.isActive(uuid)) {
                unsubscribe(uuid)
                return@forEach
            }
            val visibleLines = lines.filter { it.hiddenFrom != uuid }.map { it.text }
            if (visibleLines.isNotEmpty()) {
                platform.sendData(player, encode(visibleLines))
            }
        }
    }

    private fun pollQueued(): LogLine? = queue.poll()?.also { queueSize.decrementAndGet() }

    private fun encode(lines: List<String>): String =
        json.encodeToString(
            ConsoleLogPacket.serializer(),
            ConsoleLogPacket(type = "console_log", lines = lines),
        )

    private data class LogLine(
        val text: String,
        val hiddenFrom: UUID?,
    )

    companion object {
        /** Every tick, so console lines reach the panel as they are logged (at most one tick late) while bursts still share a packet. */
        const val FLUSH_INTERVAL_TICKS = 1L
        private const val MAX_LINES_PER_PACKET = 50
        private const val MAX_QUEUE_LINES = 1000

        // Keeps one huge stack trace from pushing everything else out of the queue.
        private const val MAX_EVENT_LINES = 200

        // Worst case 3 UTF-8 bytes per char keeps a single line well inside MAX_PACKET_SIZE.
        private const val MAX_LINE_LENGTH = 4096
        private val TIME_FORMAT: DateTimeFormatter =
            DateTimeFormatter
                .ofPattern("HH:mm:ss")
                .withZone(ZoneId.systemDefault())
    }
}
