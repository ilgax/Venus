package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ALERT_BACKUP_FAILED
import dev.ilgax.venus.protocol.ALERT_LOW_TPS
import dev.ilgax.venus.protocol.AlertPacket
import dev.ilgax.venus.protocol.AlertSubscribePacket
import dev.ilgax.venus.protocol.MAX_ALERT_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.protocol.VenusProtocol
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID

/**
 * Pushes alerts to the sessions that asked for them: TPS staying low and failed backups. Access requests
 * are pushed by [BackendAccessHandler]; a new subscriber gets the waiting ones. Runs on the server thread.
 */
class BackendAlertsHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessionManager: SessionManager,
    private val access: BackendAccessHandler? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** One subscriber's view of TPS: an episode fires once, and ends when TPS has recovered for a while. */
    private class Watch(
        var threshold: Int,
    ) {
        var low = 0
        var good = 0
        var armed = true
    }

    private val watches = LinkedHashMap<UUID, Watch>()

    /** When each player last heard of low TPS; kept across reconnects, so rejoining doesn't repeat it. */
    private val lastLowTps = HashMap<UUID, Long>()
    private var sampler: BackendTask? = null

    fun handleSubscribe(
        player: BackendPlayer,
        packet: AlertSubscribePacket,
    ) {
        val watch = watches[player.uuid]
        if (watch == null) {
            watches[player.uuid] = Watch(packet.tpsThreshold)
            access?.sendCurrent(player)
        } else if (watch.threshold != packet.tpsThreshold) {
            watch.threshold = packet.tpsThreshold
            watch.low = 0
            watch.good = 0
        }
        if (sampler == null) sampler = platform.scheduler.runRepeating(SAMPLE_TICKS, SAMPLE_TICKS, ::sample)
    }

    fun unsubscribe(uuid: UUID) {
        watches.remove(uuid)
        if (watches.isEmpty()) stopSampling()
    }

    fun shutdown() {
        watches.clear()
        stopSampling()
    }

    /** A backup failed; may be called from any thread. */
    fun backupFailed(reason: String) {
        platform.scheduler.runLater(0) {
            watches.keys.toList().forEach { send(it, ALERT_BACKUP_FAILED, reason) }
        }
    }

    private fun sample() {
        val tps =
            runCatching { json.decodeFromString(StatsPacket.serializer(), platform.buildStatsJson(listOf("tps"))).tps }
                .getOrNull() ?: return
        watches.entries.toList().forEach { (uuid, watch) -> check(uuid, watch, tps.toDouble()) }
    }

    private fun check(
        uuid: UUID,
        watch: Watch,
        tps: Double,
    ) {
        if (tps < watch.threshold) {
            watch.good = 0
            watch.low++
            if (watch.low < SUSTAIN_SAMPLES || !watch.armed) return
            val last = lastLowTps[uuid]
            if (last != null && clock() - last < COOLDOWN_MS) return
            watch.armed = false
            lastLowTps[uuid] = clock()
            val reading = String.format(Locale.ROOT, "%.1f", tps)
            send(uuid, ALERT_LOW_TPS, "TPS is $reading, under ${watch.threshold} for ${SUSTAIN_SAMPLES}s.")
        } else {
            watch.low = 0
            // A reading just over the line doesn't end the episode.
            watch.good = if (tps >= watch.threshold + RECOVERY_MARGIN) watch.good + 1 else 0
            if (watch.good >= SUSTAIN_SAMPLES) watch.armed = true
        }
    }

    private fun send(
        uuid: UUID,
        kind: String,
        message: String,
    ) {
        if (!sessionManager.isActive(uuid) || !sessionManager.peerProtocol(uuid).supports(VenusProtocol.ALERTS)) return
        val player = platform.player(uuid) ?: return
        platform.sendData(
            player,
            json.encodeToString(AlertPacket.serializer(), AlertPacket("alert", kind, message.take(MAX_ALERT_MESSAGE_LENGTH))),
        )
    }

    private fun stopSampling() {
        sampler?.cancel()
        sampler = null
    }

    companion object {
        /** One sample a second. */
        const val SAMPLE_TICKS = 20L
        const val SUSTAIN_SAMPLES = 30
        const val RECOVERY_MARGIN = 1.0
        const val COOLDOWN_MS = 10 * 60 * 1000L
    }
}
