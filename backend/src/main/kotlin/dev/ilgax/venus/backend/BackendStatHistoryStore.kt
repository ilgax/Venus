package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.MAX_STAT_HISTORY_VALUE
import dev.ilgax.venus.protocol.StatHistoryPacket
import dev.ilgax.venus.protocol.StatHistorySeries
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.TreeMap
import kotlin.math.roundToInt

/** One sample of the recorded stats; a null metric wasn't measured. */
data class StatSample(
    val tps: Double?,
    val mspt: Double?,
    val ramMb: Double?,
    val players: Double?,
)

/**
 * The recorded stats: buckets of 10 s for 2 hours, 1 minute for 24 hours and 10 minutes for 7 days, at most
 * 3168 in all. Each bucket keeps the average and the worst value of every metric.
 *
 * On disk each finished bucket is a line appended to `stats-history.log`; the file is rewritten (atomically)
 * once it holds mostly outdated lines. Lines that can't be read are skipped, and a later line for a bucket
 * replaces an earlier one. Not thread-safe: the handler uses it from its worker thread only.
 */
class BackendStatHistoryStore(
    private val file: Path,
    private val logger: BackendLogger,
) {
    private class Value(
        var count: Int = 0,
        var sum: Double = 0.0,
        var worst: Double = 0.0,
    ) {
        fun add(
            other: Value,
            lowIsWorst: Boolean,
        ) {
            if (other.count == 0) return
            worst =
                when {
                    count == 0 -> other.worst
                    lowIsWorst -> minOf(worst, other.worst)
                    else -> maxOf(worst, other.worst)
                }
            count += other.count
            sum += other.sum
        }
    }

    private class Bucket(
        val values: List<Value> = List(METRICS) { Value() },
    )

    private class Tier(
        val seconds: Int,
        val slots: Int,
    ) {
        val buckets = TreeMap<Long, Bucket>()

        /** The bucket still being filled, which isn't on disk yet. */
        var open: Long? = null

        /** Drops whatever is furthest from [current], so a clock set back doesn't cost the newest data. */
        fun trim(current: Long) {
            while (buckets.size > slots) {
                if (buckets.lastKey() > current) buckets.pollLastEntry() else buckets.pollFirstEntry()
            }
        }
    }

    private val tiers = listOf(Tier(10, 720), Tier(60, 1440), Tier(600, 1008))
    private var lines = 0
    private var loaded = false

    fun add(
        time: Long,
        sample: StatSample,
    ) {
        load()
        val values = listOf(sample.tps, sample.mspt, sample.ramMb, sample.players)
        val finished = StringBuilder()
        for (tier in tiers) {
            val slot = Math.floorDiv(time, tier.seconds * 1000L)
            val open = tier.open
            if (open != null && open != slot) tier.buckets[open]?.let { finished.appendLine(line(tier, open, it)) }
            tier.open = slot
            val bucket = tier.buckets.getOrPut(slot) { Bucket() }
            values.forEachIndexed { i, value ->
                if (value != null && value.isFinite()) bucket.values[i].add(Value(1, value, value), lowIsWorst = i == TPS)
            }
            tier.trim(slot)
        }
        if (finished.isNotEmpty()) append(finished.toString())
    }

    /** Writes the buckets still being filled. */
    fun flush() {
        val text = StringBuilder()
        for (tier in tiers) {
            val slot = tier.open ?: continue
            tier.buckets[slot]?.let { text.appendLine(line(tier, slot, it)) }
        }
        if (text.isNotEmpty()) append(text.toString())
    }

    /** The last [rangeSeconds] up to [now] in at most [points] points. */
    fun query(
        requestId: String,
        now: Long,
        rangeSeconds: Int,
        points: Int,
    ): StatHistoryPacket {
        load()
        // The finest tier that reaches back far enough.
        val tier = tiers.firstOrNull { it.seconds.toLong() * it.slots >= rangeSeconds } ?: tiers.last()
        val slotsInRange = (rangeSeconds + tier.seconds - 1) / tier.seconds
        val factor = ((slotsInRange + points - 1) / points).coerceAtLeast(1)
        val count = (slotsInRange + factor - 1) / factor
        val current = Math.floorDiv(now, tier.seconds * 1000L)
        val first = (Math.floorDiv(current, factor.toLong()) - count + 1) * factor
        val merged =
            List(count) { index ->
                val from = first + index.toLong() * factor
                val into = Bucket()
                tier.buckets.subMap(from, true, minOf(from + factor - 1, current), true).values.forEach {
                    into.values.forEachIndexed { i, value -> value.add(it.values[i], lowIsWorst = i == TPS) }
                }
                into
            }

        fun series(metric: Int): StatHistorySeries =
            StatHistorySeries(
                avg = merged.map { bucket -> bucket.values[metric].takeIf { it.count > 0 }?.let { tenths(it.sum / it.count) } },
                worst = merged.map { bucket -> bucket.values[metric].takeIf { it.count > 0 }?.let { tenths(it.worst) } },
            )
        val oldest = tier.buckets.ceilingKey(first)?.takeIf { it <= current }
        // Anything older than the range means the whole range is covered.
        val before = tier.buckets.lowerKey(first) != null
        return StatHistoryPacket(
            type = "stat_history",
            requestId = requestId,
            rangeSeconds = rangeSeconds,
            now = now,
            start = first * tier.seconds * 1000L,
            bucketSeconds = tier.seconds * factor,
            oldest = if (before) first * tier.seconds * 1000L else oldest?.let { it * tier.seconds * 1000L },
            tps = series(TPS),
            mspt = series(1),
            ram = series(2),
            players = series(3),
        )
    }

    private fun tenths(value: Double): Int = (value * 10).roundToInt().coerceIn(0, MAX_STAT_HISTORY_VALUE)

    private fun line(
        tier: Tier,
        slot: Long,
        bucket: Bucket,
    ): String = "${tier.seconds} $slot " + bucket.values.joinToString(" ") { "${it.count} ${it.sum} ${it.worst}" } + " ;"

    private fun load() {
        if (loaded) return
        loaded = true
        if (!Files.isRegularFile(file)) return
        var damaged = false
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                logger.warning("Venus stats history is too large and was started over")
                rewrite()
                return
            }
            // Bytes that aren't text decode to replacement characters, so only their lines are lost.
            val text = String(Files.readAllBytes(file), Charsets.UTF_8)
            damaged = text.isNotEmpty() && !text.endsWith('\n')
            text.lineSequence().filter { it.isNotEmpty() }.forEach {
                lines++
                if (!read(it)) damaged = true
            }
        } catch (e: IOException) {
            logger.warning("Venus could not read its stats history: ${e.message}")
            return
        }
        // A torn last line would otherwise swallow the next one appended to it.
        if (damaged) rewrite()
    }

    private fun read(line: String): Boolean {
        val parts = line.split(' ')
        if (parts.size != 3 + METRICS * 3 || parts.last() != ";") return false
        val tier = tiers.firstOrNull { it.seconds == parts[0].toIntOrNull() } ?: return false
        val slot = parts[1].toLongOrNull() ?: return false
        val values =
            List(METRICS) { i ->
                val count = parts[2 + i * 3].toIntOrNull()?.takeIf { it >= 0 } ?: return false
                val sum = parts[3 + i * 3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return false
                val worst = parts[4 + i * 3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return false
                Value(count, sum, worst)
            }
        tier.buckets[slot] = Bucket(values)
        // Lines are in the order they were written, so this one is about as current as the file gets.
        tier.trim(slot)
        return true
    }

    private fun append(text: String) {
        try {
            Files.createDirectories(file.parent)
            Files.write(file, text.toByteArray(Charsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            lines += text.count { it == '\n' }
            if (lines > COMPACT_LINES) rewrite()
        } catch (e: IOException) {
            logger.warning("Venus could not save its stats history: ${e.message}")
        }
    }

    private fun rewrite() {
        val text = StringBuilder()
        var count = 0
        for (tier in tiers) {
            tier.buckets.forEach { (slot, bucket) ->
                text.appendLine(line(tier, slot, bucket))
                count++
            }
        }
        try {
            val temp = file.resolveSibling("${file.fileName}.tmp")
            Files.createDirectories(file.parent)
            Files.write(temp, text.toString().toByteArray(Charsets.UTF_8))
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
            }
            lines = count
        } catch (e: IOException) {
            logger.warning("Venus could not save its stats history: ${e.message}")
        }
    }

    companion object {
        const val FILE_NAME = "stats-history.log"

        /** Three times what is kept, about a day's appends. */
        const val COMPACT_LINES = 9_500
        private const val MAX_FILE_BYTES = 8L * 1024 * 1024
        private const val METRICS = 4
        private const val TPS = 0
    }
}
