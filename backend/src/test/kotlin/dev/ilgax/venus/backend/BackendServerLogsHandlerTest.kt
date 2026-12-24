package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.LOG_KIND_CRASH
import dev.ilgax.venus.protocol.LOG_KIND_DEBUG
import dev.ilgax.venus.protocol.LOG_KIND_LATEST
import dev.ilgax.venus.protocol.LOG_KIND_LOG
import dev.ilgax.venus.protocol.LogCancelPacket
import dev.ilgax.venus.protocol.LogFilesGetPacket
import dev.ilgax.venus.protocol.LogFilesPacket
import dev.ilgax.venus.protocol.LogPagePacket
import dev.ilgax.venus.protocol.LogReadPacket
import dev.ilgax.venus.protocol.MAX_LOG_LINE_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.outputStream
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackendServerLogsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val root: Path = Files.createTempDirectory("venus-logs")
    private val platform = mockk<BackendPlatform>(relaxed = true)
    private val alex = BackendPlayer(UUID.randomUUID(), "Alex")
    private val sent = mutableListOf<String>()
    private val queued = ArrayDeque<Runnable>()
    private var immediate = true

    private val executor =
        object : AbstractExecutorService() {
            override fun execute(command: Runnable) {
                if (immediate) command.run() else queued.add(command)
            }

            override fun shutdown() = Unit

            override fun shutdownNow(): List<Runnable> = emptyList()

            override fun isShutdown() = false

            override fun isTerminated() = false

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ) = true
        }

    init {
        every { platform.serverDirectory } returns root
        every { platform.sendData(alex, any()) } answers { sent += secondArg<String>() }
        root.resolve("logs").createDirectories()
        root.resolve("crash-reports").createDirectories()
    }

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    private fun handler(maxBytes: Long = 1_000_000) = BackendServerLogsHandler(platform, json, executor, maxBytes)

    private fun write(
        path: String,
        text: String,
    ) = root.resolve(path).writeText(text)

    private fun gzip(
        path: String,
        text: String,
    ) = GZIPOutputStream(root.resolve(path).outputStream()).use { it.write(text.toByteArray()) }

    private fun files(): List<LogFilesPacket> {
        sent.clear()
        handler().handleList(alex, LogFilesGetPacket("server_logs_get", "l"))
        return sent.map { json.decodeFromString(LogFilesPacket.serializer(), it) }
    }

    private fun read(
        file: String,
        handler: BackendServerLogsHandler = handler(),
        change: (LogReadPacket) -> LogReadPacket = { it },
    ): List<LogPagePacket> {
        sent.clear()
        handler.handleRead(alex, change(LogReadPacket("server_log_read", "r", file)))
        assertTrue(sent.all { it.toByteArray().size <= MAX_PACKET_SIZE })
        return sent.map { json.decodeFromString(LogPagePacket.serializer(), it) }
    }

    private fun List<LogPagePacket>.lines() = flatMap { it.lines }

    private val log = (1..1000).joinToString("\n") { "[12:00:00] [Server thread/${if (it % 100 == 0) "WARN" else "INFO"}]: line $it" }

    @Test
    fun `lists only log files and crash reports with their kind`() {
        write("logs/latest.log", "a")
        gzip("logs/2026-12-01-1.log.gz", "b")
        write("logs/debug.log", "c")
        write("logs/notes.txt", "no")
        write("crash-reports/crash-1-server.txt", "d")
        write("server.properties", "no")

        val kinds = files().flatMap { it.files }.associate { it.id to it.kind }

        assertEquals(
            mapOf(
                "log:latest.log" to LOG_KIND_LATEST,
                "log:2026-12-01-1.log.gz" to LOG_KIND_LOG,
                "log:debug.log" to LOG_KIND_DEBUG,
                "crash:crash-1-server.txt" to LOG_KIND_CRASH,
            ),
            kinds,
        )
    }

    @Test
    fun `a long list comes in parts that fit packets`() {
        repeat(300) { write("logs/2026-01-01-$it.log", "x") }

        val parts = files()

        assertTrue(parts.size > 1)
        assertEquals(List(parts.size - 1) { false } + true, parts.map { it.done })
        assertEquals(300, parts.sumOf { it.files.size })
    }

    @Test
    fun `symbolic links are neither listed nor read`() {
        write("secret.txt", "password")
        Files.createSymbolicLink(root.resolve("logs/link.log"), root.resolve("secret.txt"))

        assertEquals(emptyList(), files().flatMap { it.files })
        sent.clear()
        handler().handleRead(alex, LogReadPacket("server_log_read", "r", "log:link.log"))
        assertTrue("not_found" in sent.single())
    }

    @Test
    fun `a file is only named by its listed id`() {
        write("secret.log", "password")
        write("logs/latest.log", "a")

        for (id in listOf("../secret.log", "log:../secret.log", "latest.log", "log:${root.resolve("secret.log")}")) {
            sent.clear()
            handler().handleRead(alex, LogReadPacket("server_log_read", "r", id))
            assertTrue("not_found" in sent.single(), id)
        }
    }

    @Test
    fun `without a position the last page is sent, then pages before and after it`() {
        write("logs/latest.log", log)

        val last = read("log:latest.log")
        assertEquals(600, last.first().from)
        assertEquals(1000, last.first().total)
        assertEquals(400, last.lines().size)
        assertTrue(last.lines().last().endsWith("line 1000"))

        val before = read("log:latest.log") { it.copy(before = 600) }
        assertEquals(200, before.first().from)
        assertTrue(before.lines().last().endsWith("line 600"))

        val start = read("log:latest.log") { it.copy(before = 200) }
        assertEquals(0, start.first().from)
        assertEquals(200, start.lines().size)

        val after = read("log:latest.log") { it.copy(from = 900) }
        assertEquals(900, after.first().from)
        assertEquals(100, after.lines().size)
    }

    @Test
    fun `gz files are searched and filtered over the whole file, keeping stack traces`() {
        gzip(
            "logs/old.log.gz",
            "$log\n[12:00:01] [Server thread/ERROR]: Boom\njava.lang.Error: boom\n\tat a.b.C\n[12:00:02] [Server thread/INFO]: after",
        )

        val errors = read("log:old.log.gz") { it.copy(level = 2) }
        assertEquals(listOf("Boom", "java.lang.Error: boom", "    at a.b.C"), errors.lines().map { it.substringAfter("]: ") })

        val found = read("log:old.log.gz") { it.copy(query = "LINE 5") }
        assertEquals(111, found.first().total)
    }

    @Test
    fun `reading stops at the unpacked size limit`() {
        gzip("logs/bomb.log.gz", "0\n".repeat(100_000))

        val page = read("log:bomb.log.gz", handler(maxBytes = 1_000))

        assertEquals(500, page.first().total)
        assertTrue(page.last().truncated)
    }

    @Test
    fun `very long lines are cut`() {
        write("logs/latest.log", "x".repeat(100_000) + "\nshort")

        val lines = read("log:latest.log").lines()

        assertEquals(listOf(MAX_LOG_LINE_LENGTH, 5), lines.map { it.length })
    }

    @Test
    fun `a crash report carries its headline`() {
        write(
            "crash-reports/crash-a.txt",
            "---- Minecraft Crash Report ----\n// Oops\n\nDescription: Ticking entity\n\njava.lang.NullPointerException: gone\n\tat a.b",
        )

        val page = read("crash:crash-a.txt") { it.copy(from = 0) }

        assertEquals(listOf("Description: Ticking entity", "java.lang.NullPointerException: gone"), page.first().headline)
    }

    @Test
    fun `a cancelled read sends nothing, and copying doesn't cancel the page`() {
        write("logs/latest.log", log)
        immediate = false
        val handler = handler()
        handler.handleRead(alex, LogReadPacket("server_log_read", "a", "log:latest.log"))
        handler.handleCancel(alex, LogCancelPacket("server_log_cancel", "a"))
        queued.removeFirst().run()
        assertTrue(sent.isEmpty())

        handler.handleRead(alex, LogReadPacket("server_log_read", "page", "log:latest.log"))
        handler.handleRead(alex, LogReadPacket("server_log_read", "copy", "log:latest.log", from = 0, limit = 3_000))
        while (queued.isNotEmpty()) queued.removeFirst().run()

        val answered = sent.map { json.decodeFromString(LogPagePacket.serializer(), it).requestId }.distinct()
        assertEquals(listOf("page", "copy"), answered)
    }
}
