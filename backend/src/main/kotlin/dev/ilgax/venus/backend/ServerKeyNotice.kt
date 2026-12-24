package dev.ilgax.venus.backend

/** What both servers say about their key, so admins can compare it with the trust screen. */
object ServerKeyNotice {
    /** Logged when the server starts. */
    fun startupLine(fingerprint: String) =
        "Venus server key: $fingerprint (players compare this on first connect; /venus key shows it again)"

    /** The answer to `venus key`. */
    fun commandLines(fingerprint: String) =
        listOf(
            "Venus server key: $fingerprint",
            "Players see this on the Venus trust screen the first time they connect.",
        )
}
