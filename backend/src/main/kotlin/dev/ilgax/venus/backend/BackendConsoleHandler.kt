package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.CmdResponsePacket
import dev.ilgax.venus.protocol.CommandCompletePacket
import dev.ilgax.venus.protocol.CommandCompletionsPacket
import dev.ilgax.venus.protocol.ConsoleCmdPacket
import dev.ilgax.venus.protocol.LogSanitizer
import dev.ilgax.venus.protocol.MAX_COMMAND_LENGTH
import dev.ilgax.venus.protocol.MAX_COMPLETIONS
import dev.ilgax.venus.protocol.MAX_LINES_PER_PACKET
import kotlinx.serialization.json.Json

class BackendConsoleHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val errors: BackendRequestErrors = BackendRequestErrors(platform, json),
    private val suppressOwnExecutionLog: (BackendPlayer, String) -> Unit = { _, _ -> },
) {
    fun handle(
        player: BackendPlayer,
        packet: ConsoleCmdPacket,
    ) {
        if (packet.command.isBlank()) {
            platform.logger.warning("${player.name} sent blank console command - ignoring")
            errors.send(player, packet.type, null, "invalid_request", "The command is empty.")
            return
        }
        val executionLog = "${player.name} executed console command: ${LogSanitizer.redactCommand(packet.command)}"
        suppressOwnExecutionLog(player, executionLog)
        platform.logger.info(executionLog)
        val lines = ArrayDeque<String>()
        val dispatched = platform.executeCommand(player, packet.command) { appendBoundedLine(packet.command, lines, it) }
        if (!dispatched && lines.isEmpty()) {
            appendBoundedLine(packet.command, lines, "Unknown command.")
        }
        val response =
            json.encodeToString(
                CmdResponsePacket.serializer(),
                CmdResponsePacket(type = "cmd_response", command = packet.command, lines = lines.toList()),
            )
        platform.sendData(player, response)
    }

    /** Answers the console's Tab key with the platform's completions for what was typed. */
    fun complete(
        player: BackendPlayer,
        packet: CommandCompletePacket,
    ) {
        val suggestions = mutableListOf<String>()
        var room = COMPLETION_BUDGET
        for (line in platform.completeCommand(packet.command).distinct()) {
            if (suggestions.size >= MAX_COMPLETIONS || line.length > MAX_COMMAND_LENGTH) continue
            if (line.length > room) break
            suggestions += line
            room -= line.length + 4
        }
        val answer = CommandCompletionsPacket("command_completions", packet.requestId, packet.command, suggestions)
        platform.sendData(player, json.encodeToString(CommandCompletionsPacket.serializer(), answer))
    }

    private fun appendBoundedLine(
        command: String,
        lines: ArrayDeque<String>,
        line: String,
    ) {
        lines.addLast(line)
        while (lines.size > MAX_LINES_PER_PACKET) lines.removeFirst()
        while (!fitsPacket(command, lines) && lines.size > 1) lines.removeFirst()
        if (!fitsPacket(command, lines)) {
            lines[lines.lastIndex] = fitSingleLine(command, lines.last())
        }
    }

    private fun fitsPacket(
        command: String,
        lines: Collection<String>,
    ): Boolean = runCatching { CmdResponsePacket("cmd_response", command, lines.toList()) }.isSuccess

    private companion object {
        /** Characters of suggestions per answer, well inside one packet. */
        const val COMPLETION_BUDGET = 8_000
    }

    private fun fitSingleLine(
        command: String,
        line: String,
    ): String {
        var low = 0
        var high = line.length
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (fitsPacket(command, listOf(line.take(middle)))) {
                low = middle
            } else {
                high = middle - 1
            }
        }
        return line.take(low)
    }
}
