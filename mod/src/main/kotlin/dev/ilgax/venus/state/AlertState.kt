package dev.ilgax.venus.state

import dev.ilgax.venus.client.ui.core.AlertSettings
import dev.ilgax.venus.protocol.ALERT_BACKUP_FAILED
import dev.ilgax.venus.protocol.ALERT_LOW_TPS
import dev.ilgax.venus.protocol.AccessRequestEntry
import dev.ilgax.venus.protocol.AlertPacket
import dev.ilgax.venus.protocol.LogSanitizer

enum class AlertKind { ACCESS, LOW_TPS, BACKUP_FAILED }

data class AlertNotice(
    val kind: AlertKind,
    val title: String,
    val message: String,
)

/**
 * What to tell the player about while the panel is closed, and which page the next opening of the panel
 * goes to. With the panel open nothing is shown: its own dots and toasts cover it.
 */
object AlertState {
    /** Shows a notice; the client sets the in-game toast here. */
    @Volatile
    var present: (AlertNotice) -> Unit = {}

    @Volatile
    var panelOpen: () -> Boolean = { false }

    /** The player's switches. */
    var enabled: (AlertKind) -> Boolean = AlertSettings::isOn
    var clock: () -> Long = System::currentTimeMillis

    private var seenRequests: Set<String> = emptySet()
    private var pending: Pair<AlertKind, Long>? = null

    /** The server's list of who waits to be let in. New ones are told of together. */
    fun onAccessRequests(requests: List<AccessRequestEntry>) {
        val ids = requests.map { it.id }.toSet()
        val fresh = ids - seenRequests
        seenRequests = ids
        if (ids.isEmpty() && pending?.first == AlertKind.ACCESS) pending = null
        if (fresh.isEmpty()) return
        val message =
            requests.singleOrNull()?.let { "${LogSanitizer.sanitize(it.playerName)} asks to use Venus." }
                ?: "${requests.size} people ask to use Venus."
        show(AlertNotice(AlertKind.ACCESS, "Venus: access request", message))
    }

    fun onAlert(packet: AlertPacket) {
        val (kind, title) =
            when (packet.kind) {
                ALERT_LOW_TPS -> AlertKind.LOW_TPS to "Venus: low TPS"
                ALERT_BACKUP_FAILED -> AlertKind.BACKUP_FAILED to "Venus: backup failed"
                // A newer server may know kinds this client doesn't.
                else -> return
            }
        show(AlertNotice(kind, title, LogSanitizer.sanitize(packet.message)))
    }

    /** What the last notice was about, once, if it is recent enough to still be what the player opens the panel for. */
    fun takePending(): AlertKind? {
        val (kind, at) = pending ?: return null
        pending = null
        return kind.takeIf { clock() - at <= PENDING_MS }
    }

    fun reset() {
        seenRequests = emptySet()
        pending = null
    }

    private fun show(notice: AlertNotice) {
        if (panelOpen() || !enabled(notice.kind)) return
        pending = notice.kind to clock()
        present(notice)
    }

    const val PENDING_MS = 5 * 60 * 1000L
}
