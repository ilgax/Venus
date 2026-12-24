package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.StatHistoryPacket
import dev.ilgax.venus.protocol.StatsPacket
import java.util.UUID

/** The server's answer for the range the Dashboard shows, and the live samples with the time they came in. */
object StatHistoryState {
    /** A live sample and when this computer got it, epoch milliseconds. */
    data class Live(
        val time: Long,
        val stats: StatsPacket,
    )

    data class View(
        val rangeSeconds: Int = 0,
        val requestId: String? = null,
        /** The last answer for [rangeSeconds]; null while the first one is on its way. */
        val answer: StatHistoryPacket? = null,
        /** When [answer] came in, on this computer's clock. */
        val receivedAt: Long = 0,
        val askedAt: Long = 0,
        val failed: Boolean = false,
    )

    @Volatile
    var view: View = View()
        private set

    internal var clock: () -> Long = System::currentTimeMillis

    private val lock = Any()
    private val live = ArrayDeque<Live>()

    /** Ten minutes of samples at one a second. */
    private const val MAX_LIVE = 600

    /** An answer is refreshed after this long, and a request that failed or got lost is tried again sooner. */
    private const val REFRESH_MS = 60_000L
    private const val RETRY_MS = 5_000L

    fun liveSamples(): List<Live> = synchronized(lock) { live.toList() }

    fun now(): Long = clock()

    fun addLive(
        stats: StatsPacket,
        time: Long = clock(),
    ) {
        synchronized(lock) {
            live.addLast(Live(time, stats))
            while (live.size > MAX_LIVE) live.removeFirst()
        }
    }

    /** The id to ask for [rangeSeconds] with when it is time to, else null. */
    fun claim(rangeSeconds: Int): String? =
        synchronized(lock) {
            val now = clock()
            val current = view
            val changed = current.rangeSeconds != rangeSeconds
            val wait = if (current.failed || current.answer == null) RETRY_MS else REFRESH_MS
            if (!changed && now - current.askedAt in 0 until wait) return null
            val id = UUID.randomUUID().toString()
            view = (if (changed) View(rangeSeconds) else current).copy(requestId = id, askedAt = now)
            id
        }

    fun update(packet: StatHistoryPacket) {
        synchronized(lock) {
            val current = view
            if (packet.requestId != current.requestId || packet.rangeSeconds != current.rangeSeconds) return
            view = current.copy(answer = packet, receivedAt = clock(), failed = false)
        }
    }

    fun updateError(requestId: String) {
        synchronized(lock) {
            if (requestId == view.requestId) view = view.copy(failed = true)
        }
    }

    fun reset() {
        synchronized(lock) {
            view = View()
            live.clear()
        }
    }
}
