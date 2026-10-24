package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.MAX_SERVER_PROPERTIES
import dev.ilgax.venus.protocol.MAX_SERVER_PROPERTY_VALUE_LENGTH
import dev.ilgax.venus.protocol.ServerProperties
import dev.ilgax.venus.protocol.ServerProperty
import dev.ilgax.venus.protocol.ServerSettingsGetPacket
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsResultPacket
import dev.ilgax.venus.protocol.ServerSettingsSavePacket
import dev.ilgax.venus.protocol.serverPropertyProblem
import kotlinx.serialization.json.Json
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties

/**
 * The Server page's engine: reads server.properties for the panel and writes changed values back in place,
 * line by line, so comments, order and every other line stay as they were. The running server keeps its own
 * copy, so most changes wait for a restart; difficulty and the whitelist are also applied by command.
 */
class BackendServerSettingsHandler(
    private val platform: BackendPlatform,
    private val json: Json,
) {
    private val file: Path get() = platform.serverDirectory.resolve(ServerProperties.FILE_NAME)

    fun handleGet(
        player: BackendPlayer,
        packet: ServerSettingsGetPacket,
    ) {
        val parsed =
            try {
                read()
            } catch (e: Exception) {
                send(player, ServerSettingsPacket("server_settings", packet.requestId, emptyList(), problem = readProblem(e)))
                return
            }
        val properties =
            parsed.entries.take(MAX_SERVER_PROPERTIES).map { entry ->
                when {
                    ServerProperties.isSecret(
                        entry.key,
                    ) -> ServerProperty(entry.key, "", secret = true, hasValue = entry.value.isNotEmpty())
                    entry.value.length > MAX_SERVER_PROPERTY_VALUE_LENGTH -> ServerProperty(entry.key, "", readOnly = true, hasValue = true)
                    else -> ServerProperty(entry.key, entry.value)
                }
            }
        val reply = ServerSettingsPacket("server_settings", packet.requestId, properties, parsed.modifiedAt)
        val encoded = json.encodeToString(ServerSettingsPacket.serializer(), reply)
        if (encoded.toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE) {
            platform.sendData(player, encoded)
        } else {
            val problem = "${ServerProperties.FILE_NAME} is too big to show here. Edit it in Files."
            send(player, ServerSettingsPacket("server_settings", packet.requestId, emptyList(), parsed.modifiedAt, problem))
        }
    }

    fun handleSave(
        player: BackendPlayer,
        packet: ServerSettingsSavePacket,
    ) {
        val applied =
            when (val outcome = save(packet.changes, packet.modifiedAt)) {
                is SaveOutcome.Refused -> {
                    result(player, packet.requestId, false, outcome.message)
                    return
                }
                is SaveOutcome.Saved -> outcome.applied
            }
        platform.logger.info("${player.name} changed ${ServerProperties.FILE_NAME}: ${packet.changes.keys.sorted().joinToString(", ")}")
        val count = packet.changes.size
        val saved = if (count == 1) "Saved 1 change." else "Saved $count changes."
        val message =
            when {
                applied.size == count -> "$saved Applied already."
                applied.isNotEmpty() -> "$saved ${applied.joinToString(", ")} applied now, the rest on the next restart."
                else -> "$saved Restart the server to apply."
            }
        result(player, packet.requestId, true, message, applied)
    }

    private sealed interface SaveOutcome {
        data class Saved(
            val applied: List<String>,
        ) : SaveOutcome

        data class Refused(
            val message: String,
        ) : SaveOutcome
    }

    private fun save(
        changes: Map<String, String>,
        modifiedAt: Long,
    ): SaveOutcome {
        if (changes.isEmpty()) return SaveOutcome.Refused("Nothing to save.")
        val before =
            try {
                read()
            } catch (e: Exception) {
                return SaveOutcome.Refused(readProblem(e))
            }
        if (before.modifiedAt != modifiedAt) {
            return SaveOutcome.Refused("${ServerProperties.FILE_NAME} changed since you opened it. Refresh and try again.")
        }
        val current = before.entries.associate { it.key to it.value }
        for ((key, value) in changes) {
            val old = current[key] ?: return SaveOutcome.Refused("$key isn't in ${ServerProperties.FILE_NAME}.")
            if (old.length >
                MAX_SERVER_PROPERTY_VALUE_LENGTH
            ) {
                return SaveOutcome.Refused("$key is too long to change here. Edit it in Files.")
            }
            serverPropertyProblem(key, value, old)?.let { return SaveOutcome.Refused(it) }
        }
        // These commands make the server write its own copy of the file, so they run before Venus writes.
        val applied = applyLive(changes.filter { (key, value) -> current[key] != value })
        return try {
            write(read(), changes)
            SaveOutcome.Saved(applied)
        } catch (e: Exception) {
            platform.logger.warning("Venus could not write ${ServerProperties.FILE_NAME}", e)
            SaveOutcome.Refused("Couldn't write ${ServerProperties.FILE_NAME}: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun applyLive(changes: Map<String, String>): List<String> {
        val applied = mutableListOf<String>()
        changes["difficulty"]?.let { if (platform.runServerCommand("minecraft:difficulty $it")) applied += "difficulty" }
        changes["white-list"]?.let {
            if (platform.runServerCommand("minecraft:whitelist ${if (it == "true") "on" else "off"}")) applied += "white-list"
        }
        return applied
    }

    // ---- The file ----

    /** One key=value entry, spanning [first]..[last] of the file's lines (more than one when continued). */
    private data class Entry(
        val key: String,
        val value: String,
        val first: Int,
        val last: Int,
    )

    private class Parsed(
        /** Each line with its line break, so writing them back joined gives the same bytes. */
        val lines: List<String>,
        val entries: List<Entry>,
        val charset: Charset,
        val modifiedAt: Long,
    )

    private fun read(): Parsed {
        val path = file
        val modifiedAt = Files.getLastModifiedTime(path).toMillis()
        val bytes = Files.readAllBytes(path)
        // The server reads it as UTF-8 and falls back to ISO-8859-1, like this.
        val (text, charset) =
            try {
                Charsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString() to Charsets.UTF_8
            } catch (_: CharacterCodingException) {
                String(bytes, Charsets.ISO_8859_1) to Charsets.ISO_8859_1
            }
        val lines = splitLines(text)
        return Parsed(lines, parseEntries(lines), charset, modifiedAt)
    }

    private fun write(
        parsed: Parsed,
        changes: Map<String, String>,
    ) {
        val lines = parsed.lines.toMutableList()
        // From the bottom up, so earlier entries keep their line numbers.
        for (entry in parsed.entries.sortedByDescending { it.first }) {
            val value = changes[entry.key] ?: continue
            val ending = lineEnding(lines[entry.last]) ?: System.lineSeparator().takeIf { entry.last < lines.size - 1 }.orEmpty()
            for (i in entry.last downTo entry.first + 1) lines.removeAt(i)
            lines[entry.first] = "${escape(entry.key, isKey = true)}=${escape(value, isKey = false)}$ending"
        }
        val path = file
        val temporary = path.resolveSibling("${path.fileName}.venus.tmp")
        Files.write(temporary, lines.joinToString("").toByteArray(parsed.charset))
        try {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun readProblem(e: Exception): String =
        if (e is java.nio.file.NoSuchFileException) {
            "There's no ${ServerProperties.FILE_NAME} in the server folder yet. The server makes one when it starts."
        } else {
            "Couldn't read ${ServerProperties.FILE_NAME}: ${e.message ?: e.javaClass.simpleName}"
        }

    private fun result(
        player: BackendPlayer,
        requestId: String,
        success: Boolean,
        message: String,
        applied: List<String> = emptyList(),
    ) {
        val packet =
            ServerSettingsResultPacket("server_settings_result", requestId, success, message.take(MAX_ACTION_MESSAGE_LENGTH), applied)
        platform.sendData(player, json.encodeToString(ServerSettingsResultPacket.serializer(), packet))
    }

    private fun send(
        player: BackendPlayer,
        packet: ServerSettingsPacket,
    ) {
        platform.sendData(player, json.encodeToString(ServerSettingsPacket.serializer(), packet))
    }

    internal companion object {
        /** Splits after each \n, \r\n or lone \r, keeping the breaks. */
        fun splitLines(text: String): List<String> {
            val lines = mutableListOf<String>()
            var start = 0
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\n' || c == '\r') {
                    val end = if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i + 2 else i + 1
                    lines += text.substring(start, end)
                    start = end
                    i = end
                } else {
                    i++
                }
            }
            if (start < text.length) lines += text.substring(start)
            return lines
        }

        private fun lineEnding(line: String): String? =
            when {
                line.endsWith("\r\n") -> "\r\n"
                line.endsWith("\n") -> "\n"
                line.endsWith("\r") -> "\r"
                else -> null
            }

        private fun content(line: String): String = line.trimEnd('\r', '\n')

        /** A line whose content ends in an odd number of backslashes carries on to the next one. */
        private fun continues(line: String): Boolean = content(line).takeLastWhile { it == '\\' }.length % 2 == 1

        /** The key=value entries of a properties file, read the way java.util.Properties reads them. */
        private fun parseEntries(lines: List<String>): List<Entry> {
            val entries = mutableListOf<Entry>()
            var i = 0
            while (i < lines.size) {
                val trimmed = content(lines[i]).trimStart(' ', '\t', '\u000c')
                if (trimmed.isEmpty() || trimmed[0] == '#' || trimmed[0] == '!') {
                    i++
                    continue
                }
                val first = i
                while (continues(lines[i]) && i + 1 < lines.size) i++
                val logical = (first..i).joinToString("\n") { content(lines[it]) }
                val properties = Properties().apply { load(StringReader(logical)) }
                properties.stringPropertyNames().singleOrNull()?.let { key ->
                    entries.removeAll { it.key == key }
                    entries += Entry(key, properties.getProperty(key), first, i)
                }
                i++
            }
            return entries
        }

        /** Escapes like Properties.store, with anything outside printable ASCII as \uXXXX so any reader gets it. */
        fun escape(
            text: String,
            isKey: Boolean,
        ): String =
            buildString {
                text.forEachIndexed { index, c ->
                    when {
                        c == ' ' && (index == 0 || isKey) -> append("\\ ")
                        c == '\\' -> append("\\\\")
                        c == '\t' -> append("\\t")
                        c == '\n' -> append("\\n")
                        c == '\r' -> append("\\r")
                        c == '\u000c' -> append("\\f")
                        c in "=:#!" -> append('\\').append(c)
                        c < ' ' || c > '~' ->
                            append("\\u").append(
                                c.code
                                    .toString(16)
                                    .uppercase()
                                    .padStart(4, '0'),
                            )
                        else -> append(c)
                    }
                }
            }
    }
}
