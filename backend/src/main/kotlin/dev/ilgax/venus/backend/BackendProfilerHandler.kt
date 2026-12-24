package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.LogSanitizer
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.MAX_RECENT_PROFILES
import dev.ilgax.venus.protocol.PROFILE_KIND_CPU
import dev.ilgax.venus.protocol.PROFILE_KIND_HEAP
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
import dev.ilgax.venus.protocol.PROFILE_STATE_CANCELLED
import dev.ilgax.venus.protocol.PROFILE_STATE_DONE
import dev.ilgax.venus.protocol.PROFILE_STATE_FAILED
import dev.ilgax.venus.protocol.PROFILE_STATE_RUNNING
import dev.ilgax.venus.protocol.PROFILE_STATE_STARTING
import dev.ilgax.venus.protocol.PROFILE_STATE_UPLOADING
import dev.ilgax.venus.protocol.ProfileRunPacket
import dev.ilgax.venus.protocol.ProfilerActionPacket
import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.protocol.ProfilerStatusGetPacket
import dev.ilgax.venus.protocol.ProfilerStatusPacket
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The Profiler page's engine. It runs spark's own commands as the console and follows spark's answers:
 * the lines spark sends back to the command, and the copies spark broadcasts to the console, which end up
 * in the log. spark only keeps a weak hold on a command's sender, so a late answer like the upload link
 * may reach the console alone; the platform feeds every console line to [onConsoleLine].
 *
 * One profile runs at a time, whether the panel or an event rule started it.
 */
class BackendProfilerHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val file: Path by lazy { platform.dataDirectory.resolve(FILE_NAME) }

    /** Finished profiles, newest first. */
    private val recent = ArrayDeque<ProfileRunPacket>()
    private var loaded = false

    @Volatile
    private var active: Active? = null
    private var tickTask: BackendTask? = null

    /** The profile in progress. Its fields change under [lock]. */
    private class Active(
        var run: ProfileRunPacket,
        /** Event rules waiting on it. */
        val done: ((ProfileRunPacket) -> Unit)?,
        var since: Long,
    ) {
        /** spark said the upload finished; the next line on its own is the link. */
        var expectingLink = false
        var stopRequested = false
    }

    /** Why this server can't profile, or null when spark is there. */
    fun unavailableReason(): String? =
        if (runCatching { platform.hasCommand("spark") }.getOrDefault(false)) {
            null
        } else {
            "spark isn't on this server. Paper has it built in; on Fabric, add the spark mod."
        }

    // ---- Panel requests ----

    fun handleStatusGet(
        player: BackendPlayer,
        packet: ProfilerStatusGetPacket,
    ) {
        val reason = unavailableReason()
        val (current, finished) =
            synchronized(lock) {
                loadRecent()
                active?.run?.let(::withRemaining) to recent.toList()
            }
        var shown = finished
        while (true) {
            val status = ProfilerStatusPacket("profiler_status", packet.requestId, reason == null, reason, current, shown)
            val encoded = json.encodeToString(ProfilerStatusPacket.serializer(), status)
            if (encoded.toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE || shown.isEmpty()) {
                platform.sendData(player, encoded)
                return
            }
            shown = shown.dropLast(1)
        }
    }

    fun handleAction(
        player: BackendPlayer,
        packet: ProfilerActionPacket,
    ) {
        val refused =
            when (packet.action) {
                "start" -> start(PROFILE_KIND_CPU, packet.durationSeconds, packet.onlySpikes, packet.saveToFile, player.name, null)
                "heap" -> start(PROFILE_KIND_HEAP, 0, false, packet.saveToFile, player.name, null)
                "stop" -> stop(player.name, packet.saveToFile)
                else -> cancel(player.name)
            }
        val message =
            refused ?: when (packet.action) {
                "start" -> "Profiler started."
                "heap" -> "Reading the heap..."
                "stop" -> "Stopping the profiler..."
                else -> "Profiler cancelled."
            }
        send(
            player,
            ProfilerResultPacket(
                "profiler_result",
                packet.requestId,
                packet.action,
                refused == null,
                message.take(MAX_ACTION_MESSAGE_LENGTH),
            ),
            ProfilerResultPacket.serializer(),
        )
    }

    /**
     * Starts a timed CPU profile for an event rule. [done] gets the finished profile, from any thread.
     * Returns why it didn't start, or null.
     */
    fun startForEvent(
        seconds: Int,
        onlySpikes: Boolean,
        startedBy: String,
        done: (ProfileRunPacket) -> Unit,
    ): String? = start(PROFILE_KIND_CPU, seconds, onlySpikes, false, startedBy, done)

    fun shutdown() {
        synchronized(lock) {
            tickTask?.cancel()
            tickTask = null
        }
    }

    // ---- Driving spark ----

    private fun start(
        kind: String,
        durationSeconds: Int,
        onlySpikes: Boolean,
        saveToFile: Boolean,
        startedBy: String,
        done: ((ProfileRunPacket) -> Unit)?,
    ): String? {
        unavailableReason()?.let { return it }
        val run =
            synchronized(lock) {
                loadRecent()
                active?.let { return "A ${label(it.run)} is already running, started by ${it.run.startedBy}." }
                ProfileRunPacket(
                    id = EventStore.newId(recent.map { it.id }),
                    kind = kind,
                    startedBy = startedBy.take(MAX_STARTED_BY),
                    startedAt = clock(),
                    durationSeconds = if (kind == PROFILE_KIND_CPU) durationSeconds else 0,
                    onlySpikes = kind == PROFILE_KIND_CPU && onlySpikes,
                    saveToFile = saveToFile,
                    state = PROFILE_STATE_STARTING,
                ).also {
                    active = Active(it, done, clock())
                    ensureTick()
                }
            }
        val command =
            if (kind == PROFILE_KIND_HEAP) {
                "spark heapsummary" + if (saveToFile) " --save-to-file" else ""
            } else {
                buildString {
                    append("spark profiler start")
                    if (durationSeconds > 0) append(" --timeout ").append(durationSeconds)
                    if (onlySpikes) append(" --only-ticks-over ").append(PROFILE_SPIKE_MILLIS)
                    // An open-ended profile is told where to go when it's stopped instead.
                    if (durationSeconds > 0 && saveToFile) append(" --save-to-file")
                }
            }
        platform.logger.info("$startedBy started a spark ${label(run)} from Venus")
        if (!runSpark(command)) {
            synchronized(lock) { if (active?.run?.id == run.id) active = null }
            return "The spark command didn't run. Is spark installed?"
        }
        return null
    }

    private fun stop(
        by: String,
        saveToFile: Boolean,
    ): String? {
        val save =
            synchronized(lock) {
                val current = active ?: return "No profile is running."
                if (current.run.kind != PROFILE_KIND_CPU) return "A heap summary finishes by itself."
                if (current.run.state == PROFILE_STATE_UPLOADING) return "The profile is already being uploaded."
                val save = current.run.saveToFile || saveToFile
                current.run = current.run.copy(saveToFile = save)
                current.stopRequested = true
                current.since = clock()
                save
            }
        platform.logger.info("$by stopped the spark profiler from Venus")
        if (!runSpark("spark profiler stop" + if (save) " --save-to-file" else "")) return "The spark command didn't run."
        return null
    }

    private fun cancel(by: String): String? {
        synchronized(lock) {
            val current = active ?: return "No profile is running."
            if (current.run.kind != PROFILE_KIND_CPU) return "A heap summary can't be cancelled."
        }
        platform.logger.info("$by cancelled the spark profiler from Venus")
        if (!runSpark("spark profiler cancel")) return "The spark command didn't run."
        finish(PROFILE_STATE_CANCELLED, "Cancelled by $by")
        return null
    }

    private fun runSpark(command: String): Boolean =
        try {
            platform.captureServerCommand(command, ::onConsoleLine)
        } catch (e: Exception) {
            platform.logger.warning("Venus could not run /$command", e)
            false
        }

    // ---- Following spark ----

    /** One line of console output, or of a spark command's answer. Safe from any thread. */
    fun onConsoleLine(raw: String) {
        if (active == null) return
        val line = normalize(raw)
        if (line.isEmpty()) return
        var outcome: Pair<String, String>? = null
        var link: String? = null
        var savedTo: String? = null
        synchronized(lock) {
            val current = active ?: return
            val run = current.run
            when (val signal = interpret(run.kind, line)) {
                null -> return
                Signal.Started ->
                    if (run.state == PROFILE_STATE_STARTING) {
                        update(current, PROFILE_STATE_RUNNING, if (run.kind == PROFILE_KIND_HEAP) "Reading the heap..." else "")
                    }
                Signal.AlreadyRunning ->
                    if (run.state == PROFILE_STATE_STARTING) {
                        outcome =
                            PROFILE_STATE_FAILED to
                            "spark is already running a profile that wasn't started here. Stop it with /spark profiler stop."
                    }
                is Signal.Refused -> if (run.state == PROFILE_STATE_STARTING) outcome = PROFILE_STATE_FAILED to signal.message
                // A timed profile that goes to a file still finishes with spark's "Uploading results".
                is Signal.Uploading ->
                    update(current, PROFILE_STATE_UPLOADING, if (signal.saving || run.saveToFile) "Saving..." else "Uploading...")
                Signal.LinkNext -> {
                    current.expectingLink = true
                    if (run.state != PROFILE_STATE_UPLOADING) update(current, PROFILE_STATE_UPLOADING, "Uploading...")
                }
                is Signal.Link ->
                    if (current.expectingLink) {
                        link = signal.url
                        outcome = PROFILE_STATE_DONE to "Uploaded"
                    }
                is Signal.SavedTo ->
                    if (run.state != PROFILE_STATE_STARTING) {
                        savedTo = signal.path
                        outcome = PROFILE_STATE_DONE to "Saved to a file"
                    }
                Signal.SavingInstead -> update(current, PROFILE_STATE_UPLOADING, "The upload failed, so spark is saving it to a file.")
                is Signal.Failed -> outcome = PROFILE_STATE_FAILED to signal.message
                Signal.Cancelled -> outcome = PROFILE_STATE_CANCELLED to "Cancelled in spark"
                Signal.NoneRunning -> if (current.stopRequested) outcome = PROFILE_STATE_FAILED to "spark had no profile running."
            }
        }
        outcome?.let { (state, message) -> finish(state, message, link, savedTo) }
    }

    private fun update(
        current: Active,
        state: String,
        message: String,
    ) {
        if (current.run.state != state) current.since = clock()
        current.run = current.run.copy(state = state, message = message)
    }

    /** Ends the active profile, keeps it in the recent list and tells whoever was waiting. */
    private fun finish(
        state: String,
        message: String,
        link: String? = null,
        savedTo: String? = null,
    ) {
        val (finished, done, saveError) =
            synchronized(lock) {
                val current = active ?: return
                active = null
                val run =
                    current.run.copy(
                        state = state,
                        message = message.take(MAX_MESSAGE),
                        link = link ?: current.run.link,
                        file = savedTo ?: current.run.file,
                        remainingSeconds = null,
                    )
                recent.addFirst(run)
                while (recent.size > MAX_RECENT_PROFILES) recent.removeLast()
                Triple(run, current.done, saveRecent())
            }
        // spark's last line can get here from inside the console log appender, where log4j drops anything
        // logged ("Recursive call to appender"), so what may log waits for the next tick.
        platform.scheduler.runLater(0) {
            saveError?.let { platform.logger.warning("Venus could not save ${file.fileName}: $it") }
            val outcome = finished.link ?: finished.file ?: finished.message
            platform.logger.info("Venus spark ${label(finished)} ${finished.state}: $outcome")
            done?.let { callback ->
                try {
                    callback(finished)
                } catch (e: Exception) {
                    platform.logger.warning("Venus profile callback failed", e)
                }
            }
        }
    }

    private fun ensureTick() {
        if (tickTask == null) tickTask = platform.scheduler.runRepeating(TICKS_PER_SECOND, TICKS_PER_SECOND) { tick() }
    }

    /** Once a second while a profile runs: gives up on one spark has gone quiet about. */
    internal fun tick() {
        val stuck =
            synchronized(lock) {
                val current = active
                if (current == null) {
                    tickTask?.cancel()
                    tickTask = null
                    return
                }
                val run = current.run
                val now = clock()
                val quietFor = now - current.since
                when (run.state) {
                    PROFILE_STATE_STARTING -> quietFor > START_TIMEOUT_MS
                    PROFILE_STATE_UPLOADING -> quietFor > UPLOAD_TIMEOUT_MS
                    else ->
                        if (current.stopRequested) {
                            quietFor > UPLOAD_TIMEOUT_MS
                        } else if (run.kind == PROFILE_KIND_HEAP) {
                            quietFor > HEAP_TIMEOUT_MS
                        } else {
                            run.durationSeconds > 0 && now > run.startedAt + run.durationSeconds * 1000L + UPLOAD_TIMEOUT_MS
                        }
                }
            }
        if (stuck) finish(PROFILE_STATE_FAILED, "spark didn't report a result. Check the server console.")
    }

    private fun withRemaining(run: ProfileRunPacket): ProfileRunPacket {
        if (run.state != PROFILE_STATE_RUNNING || run.durationSeconds <= 0) return run
        val left = run.startedAt + run.durationSeconds * 1000L - clock()
        return run.copy(remainingSeconds = ((left + 999) / 1000).coerceAtLeast(0).toInt())
    }

    // ---- Recent profiles ----

    @Serializable
    private data class ProfilesFile(
        val version: Int = 1,
        val profiles: List<ProfileRunPacket> = emptyList(),
    )

    /** Call with [lock] held. */
    private fun loadRecent() {
        if (loaded) return
        loaded = true
        if (!Files.isRegularFile(file)) return
        try {
            val stored = FILE_JSON.decodeFromString(ProfilesFile.serializer(), Files.readString(file))
            recent.clear()
            recent.addAll(stored.profiles.take(MAX_RECENT_PROFILES))
        } catch (e: Exception) {
            platform.logger.warning("Venus could not read ${file.fileName}: ${e.message}")
        }
    }

    /** Call with [lock] held. Returns why it couldn't save, for the caller to log. */
    private fun saveRecent(): String? =
        try {
            Files.createDirectories(file.parent)
            val temporary = file.resolveSibling("${file.fileName}.tmp")
            Files.writeString(
                temporary,
                FILE_JSON.encodeToString(ProfilesFile.serializer(), ProfilesFile(profiles = recent.toList())) + "\n",
            )
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
            }
            null
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }

    private fun <T> send(
        player: BackendPlayer,
        packet: T,
        serializer: KSerializer<T>,
    ) {
        platform.sendData(player, json.encodeToString(serializer, packet))
    }

    /** What a line of spark's output means for the profile in progress. */
    internal sealed interface Signal {
        data object Started : Signal

        data object AlreadyRunning : Signal

        data class Refused(
            val message: String,
        ) : Signal

        data class Uploading(
            val saving: Boolean,
        ) : Signal

        /** The upload finished and the link comes on the next line. */
        data object LinkNext : Signal

        data class Link(
            val url: String,
        ) : Signal

        data class SavedTo(
            val path: String,
        ) : Signal

        data object SavingInstead : Signal

        data class Failed(
            val message: String,
        ) : Signal

        data object Cancelled : Signal

        data object NoneRunning : Signal
    }

    companion object {
        const val FILE_NAME = "profiles.json"
        private const val TICKS_PER_SECOND = 20L
        private const val START_TIMEOUT_MS = 20_000L
        private const val UPLOAD_TIMEOUT_MS = 120_000L
        private const val HEAP_TIMEOUT_MS = 300_000L
        private const val MAX_MESSAGE = 200
        private const val MAX_STARTED_BY = 80
        private const val MAX_LINK = 512
        private val FILE_JSON =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            }
        private val COLOR_CODE = Regex("§[0-9a-fk-orA-FK-OR]")

        /** spark's "[⚡]" tag, however the console renders the bolt. */
        private val PREFIX = Regex("^\\[[^\\]]{1,3}]\\s*")
        private val URL = Regex("https?://\\S+")
        private val HEAP_LINK_NEXT = Regex("heap dump summ+ary output", RegexOption.IGNORE_CASE)

        internal fun normalize(raw: String): String =
            LogSanitizer
                .sanitizeLine(raw)
                .replace(COLOR_CODE, "")
                .trim()
                .replace(PREFIX, "")
                .trim()

        internal fun label(run: ProfileRunPacket): String = if (run.kind == PROFILE_KIND_HEAP) "heap summary" else "CPU profile"

        /** Reads one of spark's answers (already [normalize]d), worded as in spark's SamplerModule and HeapAnalysisModule. */
        internal fun interpret(
            kind: String,
            line: String,
        ): Signal? {
            if (URL.matches(line)) return if (line.length <= MAX_LINK) Signal.Link(line) else null
            return when {
                // Before the generic upload error: this one keeps going.
                line.contains("Attempting to save to disk instead") -> Signal.SavingInstead
                line.contains("An error occurred whilst saving the data") -> Signal.Failed("spark couldn't save the result to a file.")
                kind == PROFILE_KIND_HEAP ->
                    when {
                        line.contains("Creating a new heap dump summary") -> Signal.Started
                        HEAP_LINK_NEXT.containsMatchIn(line) -> Signal.LinkNext
                        line.startsWith("Heap dump summary written to:") -> Signal.SavedTo(line.substringAfter(':').trim())
                        line.contains("An error occurred whilst inspecting the heap") -> Signal.Failed("spark couldn't read the heap.")
                        else -> null
                    }
                line.contains("Profiler is now running") -> Signal.Started
                line.contains("Profiler is already running") -> Signal.AlreadyRunning
                line.contains("Tick counting is not supported") ->
                    Signal.Refused("This server can't count ticks, so \"only lag spikes\" doesn't work here.")
                line.contains("timeout is not long enough") -> Signal.Refused("spark needs a profile to run longer than 10 seconds.")
                line.contains("The active profiler has completed") -> Signal.Uploading(saving = false)
                line.contains("Stopping the profiler & saving") -> Signal.Uploading(saving = true)
                line.contains("Stopping the profiler & uploading") -> Signal.Uploading(saving = false)
                line.contains("upload complete!") -> Signal.LinkNext
                line.startsWith("Data has been written to:") -> Signal.SavedTo(line.substringAfter(':').trim())
                line.contains(
                    "Profiler operation failed unexpectedly",
                ) -> Signal.Failed("spark's profiler failed. Check the server console.")
                line.contains("Profiler has been cancelled") -> Signal.Cancelled
                line.contains("There isn't an active profiler running") -> Signal.NoneRunning
                else -> null
            }
        }
    }
}
