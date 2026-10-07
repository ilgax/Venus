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

    fun redactCommand(command: String): String = sanitize(command.trimStart().takeWhile { !it.isWhitespace() })
}
