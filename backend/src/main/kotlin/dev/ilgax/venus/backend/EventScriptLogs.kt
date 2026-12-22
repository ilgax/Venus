package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.MAX_EVENT_SCRIPT_LOG_LINE
import dev.ilgax.venus.protocol.MAX_EVENT_SCRIPT_LOG_LINES

/** What the Events page shows of Minekt: the scripts a rule can run, and the logs of those that ran. */
internal class EventScriptLogs(
    private val platform: BackendPlatform,
) {
    /** The scripts Minekt can run, or null without Minekt; capped so the rules packet keeps room for rules. */
    fun names(): List<String>? {
        val minekt = runCatching { platform.minekt() }.getOrNull() ?: return null
        return try {
            minekt.scripts().take(MAX_SCRIPT_NAMES)
        } catch (e: Exception) {
            platform.logger.warning("Venus could not list Minekt's scripts", e)
            emptyList()
        }
    }

    /**
     * Adds the end of the script's log to the newest few script runs, each given with Minekt's job number.
     * Read now, so a script that keeps running can be followed by reopening the history.
     */
    fun withLogs(runs: List<Pair<EventRunPacket, Int?>>): List<EventRunPacket> {
        val minekt = runCatching { platform.minekt() }.getOrNull() ?: return runs.map { it.first }
        var left = SCRIPT_LOGS_IN_HISTORY
        return runs.map { (run, job) ->
            val script = run.script
            if (script == null || left <= 0) return@map run
            left--
            val lines =
                try {
                    // Read further back when only one run's lines are wanted, since others share the file.
                    minekt.logTail(script, if (job == null) MAX_EVENT_SCRIPT_LOG_LINES else SCRIPT_LOG_SCAN_LINES)
                } catch (e: Exception) {
                    platform.logger.warning("Venus could not read Minekt's log for $script", e)
                    emptyList()
                }
            val own = if (job == null) lines else linesOfJob(lines, job)
            run.copy(
                log = own.takeLast(MAX_EVENT_SCRIPT_LOG_LINES).map { BackendEventsHandler.clean(it).take(MAX_EVENT_SCRIPT_LOG_LINE) },
            )
        }
    }

    /** The lines Minekt tagged `#job`, with the untagged detail lines (stack traces) that follow them. */
    private fun linesOfJob(
        lines: List<String>,
        job: Int,
    ): List<String> {
        var keep = false
        return lines.filter { line ->
            LOG_JOB.find(line)?.let { keep = it.groupValues[1].toIntOrNull() == job }
            keep
        }
    }

    private companion object {
        const val MAX_SCRIPT_NAMES = 200
        const val SCRIPT_LOGS_IN_HISTORY = 3

        /** How far back to look for one run's lines; Minekt caps a tail at 200. */
        const val SCRIPT_LOG_SCAN_LINES = 200

        /** A Minekt log line: `yyyy-MM-dd HH:mm:ss LEVEL #job text`. */
        val LOG_JOB = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\s+\S+\s+#(\d+)\b""")
    }
}
