package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ConsoleTabPacketsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `chat packets round trip`() {
        val entry = ChatEntry(3, 1000, CHAT_KIND_CHAT, "Alex", "u-1", "hello")
        val packet = ChatMessagesPacket("chat_messages", listOf(entry), history = true, reset = true)

        assertEquals(packet, json.decodeFromString(ChatMessagesPacket.serializer(), encode(ChatMessagesPacket.serializer(), packet)))
    }

    @Test
    fun `a chat message over the limit is refused`() {
        assertFailsWith<IllegalArgumentException> { ChatSendPacket("chat_send", "r", "x".repeat(MAX_CHAT_MESSAGE_LENGTH + 1)) }
    }

    @Test
    fun `log read packets round trip and check their fields`() {
        val packet = LogReadPacket("server_log_read", "r", "log:latest.log", before = 400, level = 2, query = "boom")

        assertEquals(packet, json.decodeFromString(LogReadPacket.serializer(), encode(LogReadPacket.serializer(), packet)))
        assertFailsWith<IllegalArgumentException> { packet.copy(level = 3) }
        assertFailsWith<IllegalArgumentException> { packet.copy(from = -1) }
        assertFailsWith<IllegalArgumentException> { packet.copy(limit = MAX_LOG_COPY_LINES + 1) }
        assertFailsWith<IllegalArgumentException> { packet.copy(query = "x".repeat(MAX_LOG_QUERY_LENGTH + 1)) }
    }

    @Test
    fun `log lines are graded by their header`() {
        assertEquals(2, LogLineLevels.severity("[12:00:00] [Server thread/ERROR]: Boom"))
        assertEquals(1, LogLineLevels.severity("[12:00:00] [Server thread/WARN]: Slow"))
        assertEquals(1, LogLineLevels.severity("[12:00:00 WARN]: Slow"))
        assertEquals(2, LogLineLevels.severity("[24Dec2026 12:00:00.123] [Server thread/FATAL] [minecraft/Main]: Dead"))
        assertEquals(0, LogLineLevels.severity("[12:00:00] [Server thread/INFO]: <Alex> [WARN] not really"))
        assertEquals(-1, LogLineLevels.severity("    at net.minecraft.Server.tick(Server.java:1)"))
        assertEquals(-1, LogLineLevels.severity("java.lang.IllegalStateException: boom"))
    }

    private fun <T> encode(
        serializer: kotlinx.serialization.KSerializer<T>,
        value: T,
    ) = json.encodeToString(serializer, value)
}
