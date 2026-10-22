package dev.ilgax.venus.protocol

object LogSanitizer {
    // Terminal colour/style sequences (e.g. Paper's "System chat" lines); dropping only
    // the ESC byte would leave "[38;5;11m" in the text.
    private val ANSI_ESCAPE = Regex("\u001B\\[[0-?]*[ -/]*[@-~]")

    fun sanitize(s: String): String =
        s
            .replace(ANSI_ESCAPE, "")
            .replace("\\", "\\\\")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
            .filter { it.code >= 0x20 && it.code != 0x7F && it.code != 0x2028 && it.code != 0x2029 }

    /**
     * [s] made safe to show as one console line: colour codes and control characters are removed and tabs become
     * spaces. Unlike [sanitize] nothing is escaped, so text such as Windows paths reads as it did on the server.
     * Split multi-line text into lines before calling this.
     */
    fun sanitizeLine(s: String): String =
        s
            .replace(ANSI_ESCAPE, "")
            .replace("\t", "    ")
            .filter { it.code >= 0x20 && it.code != 0x7F && it.code != 0x2028 && it.code != 0x2029 }

    fun redactCommand(command: String): String = sanitize(command.trimStart().takeWhile { !it.isWhitespace() })
}
