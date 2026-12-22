package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.MAX_EVENT_HISTORY

/** An automatic firing that waits for the run before it, with what it was fired with. */
internal class EventFiring(
    val rule: EventRule,
    val reason: String,
    val values: Map<String, String>,
    val chain: Int,
)

/** The runs going on, the firings waiting behind them and the recent runs. Not thread safe: the engine calls it with its lock held. */
internal class EventRuns(
    /** Told that a run ended with firings waiting behind it. */
    private val freed: (String) -> Unit,
) {
    private val running = LinkedHashMap<String, EventRun>()
    private val queued = mutableMapOf<String, ArrayDeque<EventFiring>>()

    /** The newest first. */
    val history = ArrayDeque<EventRun>()

    val full: Boolean get() = running.size >= MAX_RUNNING

    fun isRunning(key: String): Boolean = key in running

    fun running(key: String): EventRun? = running[key]

    fun hasQueued(key: String): Boolean = key in queued

    /** Puts [firing] last in [key]'s line; dropped when the line is full. */
    fun queue(
        key: String,
        firing: EventFiring,
    ) {
        val line = queued.getOrPut(key) { ArrayDeque() }
        if (line.size < MAX_QUEUED) line.addLast(firing)
    }

    /** The next firing of [key]'s line, or null when nothing waits. */
    fun next(key: String): EventFiring? {
        val line = queued[key] ?: return null
        val firing = line.removeFirst()
        if (line.isEmpty()) queued.remove(key)
        return firing
    }

    fun add(run: EventRun) {
        running[run.key] = run
        history.addFirst(run)
        while (history.size > MAX_EVENT_HISTORY) {
            // A burst of a rule that fires often gives way to itself before it pushes out other rules.
            val repeated = history.indexOfLast { old -> old.frequent && history.count { it.ruleId == old.ruleId } > 1 }
            if (repeated >= 0) history.removeAt(repeated) else history.removeLast()
        }
    }

    /** Ends [run] normally. */
    fun finish(run: EventRun) {
        run.finished = true
        run.task = null
        if (running[run.key] === run) running.remove(run.key)
        settle(run)
        if (hasQueued(run.key)) freed(run.key)
    }

    /**
     * Folds a successful run of a rule that fires often into the rule's newest other history entry, so
     * such rules can't push everything else out.
     */
    fun settle(run: EventRun) {
        if (!run.frequent || !run.succeeded || run.link != null || run.script != null) return
        val other = history.firstOrNull { it !== run && it.ruleId == run.ruleId && it.finished } ?: return
        if (!other.succeeded || other.link != null || other.script != null) return
        val listed = history.indexOf(run)
        if (listed < 0 || history.indexOf(other) < listed) {
            other.count += run.count
            if (listed >= 0) history.removeAt(listed)
        } else {
            run.count += other.count
            history.remove(other)
        }
    }

    /** Stops the remaining actions of every run of the rule [ruleId], and drops its waiting firings. */
    fun stop(
        ruleId: String,
        why: String,
    ) {
        queued.values.removeAll { it.first().rule.id == ruleId }
        val stopping = running.values.filter { it.ruleId == ruleId }
        stopping.forEach { run ->
            running.remove(run.key)
            run.task?.cancel()
            run.task = null
            run.stopped = why
            run.finished = true
        }
    }

    fun clear() {
        running.values.forEach {
            it.task?.cancel()
            it.stopped = "Stopped: the server is shutting down"
        }
        running.clear()
        queued.clear()
    }

    private companion object {
        const val MAX_RUNNING = 100
        const val MAX_QUEUED = 100
    }
}
