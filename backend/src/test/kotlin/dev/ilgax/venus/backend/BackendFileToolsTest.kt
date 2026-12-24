package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.FILE_SEARCH_CONTENTS
import dev.ilgax.venus.protocol.FILE_SEARCH_NAMES
import dev.ilgax.venus.protocol.FILE_SEARCH_STOPPED_RESULTS
import dev.ilgax.venus.protocol.FILE_TASK_DELETE
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileSearchHit
import dev.ilgax.venus.protocol.FileSearchPacket
import dev.ilgax.venus.protocol.FileSearchResultPacket
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.protocol.FileTaskStartPacket
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyPairGenerator
import java.util.UUID
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackendFileToolsTest {
    private lateinit var server: File
    private lateinit var platform: BackendPlatform
    private lateinit var tools: BackendFileTools
    private val json = Json { ignoreUnknownKeys = true }
    private val sent = mutableListOf<String>()
    private val queued = ArrayDeque<Runnable>()
    private val player = BackendPlayer(UUID.randomUUID(), "Tester")

    /** Runs work only when the test asks, so what is running can be looked at. */
    private val executor =
        object : AbstractExecutorService() {
            override fun execute(command: Runnable) {
                queued.addLast(command)
            }

            override fun shutdown() = Unit

            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

            override fun isShutdown() = false

            override fun isTerminated() = false

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ) = true
        }

    @BeforeTest
    fun setup() {
        server = createTempDirectory("venus-tools-test").toFile()
        platform = mockk(relaxed = true)
        val scheduler = mockk<BackendScheduler>()
        val later = slot<() -> Unit>()
        every { scheduler.runLater(any(), capture(later)) } answers {
            later.captured.invoke()
            BackendTask {}
        }
        every { platform.scheduler } returns scheduler
        every { platform.serverDirectory } returns server.toPath()
        every { platform.dataDirectory } returns server.toPath().resolve("plugins/Venus")
        every { platform.config } returns
            BackendConfig(
                files =
                    BackendFileConfig(
                        roots = listOf(BackendFileRoot("server", "Server", ".", BackendFileRootMode.READ_WRITE)),
                        reservedFreeBytes = 0,
                    ),
            )
        every { platform.sendData(any(), any()) } answers { sent += invocation.args[1] as String }
        val sessions = SessionManager()
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        tools =
            BackendFileTools(platform, sessions, FilePaths(platform), FileReplies(platform, json), null, executor, executor)
    }

    @AfterTest
    fun teardown() {
        server.deleteRecursively()
    }

    private fun drain() {
        while (queued.isNotEmpty()) queued.removeFirst().run()
    }

    private fun write(
        path: String,
        text: String,
    ) = server.resolve(path).apply {
        parentFile.mkdirs()
        writeText(text)
    }

    private fun search(
        query: String,
        mode: String,
    ): Pair<List<FileSearchHit>, FileSearchResultPacket> {
        sent.clear()
        tools.search(player, FileSearchPacket("file_search", "s", "server", "", query, mode))
        drain()
        val packets = sent.map { json.decodeFromString(FileSearchResultPacket.serializer(), it) }
        return packets.flatMap { it.hits } to packets.last()
    }

    @Test
    fun `names match anywhere ignoring case, without temp files or key files`() {
        write("plugins/Essentials/Config.yml", "")
        write(".venus-config.part", "")
        write("plugins/Venus/keys/config_private.key", "")

        val (hits, last) = search("CONFIG", FILE_SEARCH_NAMES)

        assertEquals(listOf("plugins/Essentials/Config.yml"), hits.map { it.path })
        assertTrue(last.done)
    }

    @Test
    fun `contents give the line and a snippet, and count what was skipped`() {
        write("a.txt", "one\nthe Needle is here\n")
        write("plugins/Venus/keys/server_private.key", "needle")
        server.resolve("blob.bin").writeBytes(byteArrayOf(0, 1, 2))
        write("huge.log", "needle".repeat(200_000))

        val (hits, last) = search("needle", FILE_SEARCH_CONTENTS)

        assertEquals(listOf(FileSearchHit("a.txt", "file", 2, "the Needle is here")), hits)
        assertEquals(1, last.skippedBinary)
        assertEquals(1, last.skippedLarge)
    }

    @Test
    fun `results stop at the cap`() {
        repeat(250) { write("many/file-$it.txt", "") }

        val (hits, last) = search("file-", FILE_SEARCH_NAMES)

        assertEquals(200, hits.size)
        assertEquals(FILE_SEARCH_STOPPED_RESULTS, last.stopped)
    }

    @Test
    fun `a second operation is refused while one is waiting to run`() {
        write("a.txt", "a")
        val start = { id: String ->
            tools.start(player, FileTaskStartPacket("file_task_start", id, FILE_TASK_DELETE, "server", listOf("a.txt")))
        }
        start("first")
        start("second")

        assertEquals("busy", json.decodeFromString(FileActionResultPacket.serializer(), sent.single()).code)
        drain()
        assertEquals("done", json.decodeFromString(FileTaskPacket.serializer(), sent.last()).state)
    }
}
