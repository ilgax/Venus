package dev.ilgax.venus.backend

/**
 * Minekt's server scripts, for the Events "script" action. Only Fabric servers with Minekt have it; the
 * platform reaches it through Minekt's documented `minekt:host` object share, never its internals.
 */
interface BackendMinekt {
    /** The scripts in the server's `minekt/` folder that can run, sorted. */
    fun scripts(): List<String>

    /**
     * Starts [name] with [args] exactly as given. [began] gets null once the script compiled and its body
     * began, or why it didn't start. If it started, [ended] later gets how it ended (finished, stopped,
     * error, killed or server_stopping) and its first error, if any. [job] gets the run's job number,
     * which tags its log lines, before [began] when it started. All may be called on any thread.
     */
    fun run(
        name: String,
        args: List<String>,
        began: (String?) -> Unit,
        ended: (reason: String, error: String?) -> Unit,
        job: (Int) -> Unit = {},
    )

    /** The last [lines] lines of the script's log, oldest first; empty when it has none. */
    fun logTail(
        name: String,
        lines: Int,
    ): List<String>
}
