package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.MAX_EVENT_HISTORY

/** The runs going on and the recent ones. Not thread safe: the engine calls it with its lock held. */
internal class EventRuns {
    private val running = LinkedHashMap<String, EventRun>()

    /** The newest first. */
    val history = ArrayDeque<EventRun>()

    val full: Boolean get() = running.size >= MAX_RUNNING

    fun isRunning(key: String): Boolean = key in running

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

    /** Stops the remaining actions of every run of the rule [ruleId]. */
    fun stop(
        ruleId: String,
        why: String,
    ) {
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
    }

    private companion object {
        const val MAX_RUNNING = 100
    }
}
