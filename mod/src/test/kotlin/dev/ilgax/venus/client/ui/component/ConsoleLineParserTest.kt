package dev.ilgax.venus.client.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals

class ConsoleLineParserTest {
    @Test
    fun `parses timestamp and level`() {
        val parsed = ConsoleLineParser.parse("[12:34:56] [INFO] Server started")
        assertEquals("12:34:56", parsed.timestamp)
        assertEquals("INFO", parsed.level)
        assertEquals("[INFO] Server started", parsed.text)
    }

    @Test
    fun `parses level without timestamp`() {
        val parsed = ConsoleLineParser.parse("[WARN] Low memory")
        assertEquals("", parsed.timestamp)
        assertEquals("WARN", parsed.level)
        assertEquals("Low memory", parsed.text)
    }

    @Test
    fun `returns raw text for unrecognized lines`() {
        val parsed = ConsoleLineParser.parse("some random output")
        assertEquals("", parsed.timestamp)
        assertEquals("", parsed.level)
        assertEquals("some random output", parsed.text)
    }

    @Test
    fun `handles ERROR and SEVERE levels`() {
        assertEquals("ERROR", ConsoleLineParser.parse("[ERROR] crash").level)
        assertEquals("SEVERE", ConsoleLineParser.parse("[SEVERE] crash").level)
    }

    @Test
    fun `handles DEBUG and TRACE`() {
        assertEquals("DEBUG", ConsoleLineParser.parse("[DEBUG] trace").level)
        assertEquals("TRACE", ConsoleLineParser.parse("[TRACE] trace").level)
    }

    @Test
    fun `extracts logger name from bracket`() {
        val parsed = ConsoleLineParser.parse("[12:34:56] [net.minecraft.server.MinecraftServer] Starting server")
        assertEquals("12:34:56", parsed.timestamp)
        assertEquals("net.minecraft.server.MinecraftServer", parsed.logger)
        assertEquals("Starting server", parsed.message)
    }

    @Test
    fun `extracts level from logger bracket with slash`() {
        val parsed = ConsoleLineParser.parse("[12:34:56] [Server thread/INFO] Starting server")
        assertEquals("12:34:56", parsed.timestamp)
        assertEquals("Server thread", parsed.logger)
        assertEquals("INFO", parsed.level)
        assertEquals("Starting server", parsed.message)
    }

    @Test
    fun `treats bracket containing only level as level not logger`() {
        val parsed = ConsoleLineParser.parse("[12:34:56] [INFO] Server started")
        assertEquals("12:34:56", parsed.timestamp)
        assertEquals("INFO", parsed.level)
        assertEquals("", parsed.logger)
        assertEquals("Server started", parsed.message)
    }

    @Test
    fun `simplifyLoggerName takes last segment`() {
        assertEquals("MinecraftServer", ConsoleLineParser.simplifyLoggerName("net.minecraft.server.MinecraftServer"))
        assertEquals("MyPlugin", ConsoleLineParser.simplifyLoggerName("com.example.MyPlugin"))
    }

    @Test
    fun `simplifyLoggerName keeps names without dots`() {
        assertEquals("Server thread", ConsoleLineParser.simplifyLoggerName("Server thread"))
        assertEquals("", ConsoleLineParser.simplifyLoggerName(""))
    }
}
