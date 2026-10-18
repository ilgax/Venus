package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.FILE_CHUNK_BYTES
import dev.ilgax.venus.protocol.FILE_WINDOW_CHUNKS
import dev.ilgax.venus.protocol.FileAckPacket
import dev.ilgax.venus.protocol.FileActionPacket
import dev.ilgax.venus.protocol.FileActionResultPacket
import dev.ilgax.venus.protocol.FileCancelPacket
import dev.ilgax.venus.protocol.FileChunkPacket
import dev.ilgax.venus.protocol.FileDownloadStartPacket
import dev.ilgax.venus.protocol.FileFinishPacket
import dev.ilgax.venus.protocol.FileListGetPacket
import dev.ilgax.venus.protocol.FileListPacket
import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.FileRootsGetPacket
import dev.ilgax.venus.protocol.FileRootsPacket
import dev.ilgax.venus.protocol.FileTransferReadyPacket
import dev.ilgax.venus.protocol.FileTransferResultPacket
import dev.ilgax.venus.protocol.FileUploadStartPacket
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.serialization.json.Json
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackendFilesHandlerTest {
    private lateinit var tempDir: java.io.File
    private lateinit var root: java.io.File
    private lateinit var platform: BackendPlatform
    private lateinit var sessions: SessionManager
    private lateinit var handler: BackendFilesHandler
    private val dataPackets = ConcurrentLinkedQueue<String>()
    private val transferPackets = ConcurrentLinkedQueue<String>()
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Tester")

    @BeforeTest
    fun setup() {
        tempDir = createTempDirectory("venus-files-test").toFile()
        root = tempDir.resolve("root").apply { mkdirs() }
        platform = mockk(relaxed = true)
        sessions = SessionManager()
        val scheduler = mockk<BackendScheduler>()
        val later = slot<() -> Unit>()
        every { scheduler.runLater(any(), capture(later)) } answers {
            later.captured.invoke()
            BackendTask {}
        }
        every { scheduler.runRepeating(any(), any(), any()) } returns BackendTask {}
        every { platform.scheduler } returns scheduler
        every { platform.serverDirectory } returns tempDir.toPath()
        every { platform.config } returns
            BackendConfig(
                files =
                    BackendFileConfig(
                        roots = listOf(BackendFileRoot("files", "Files", "root", BackendFileRootMode.READ_WRITE)),
                        reservedFreeBytes = 0,
                    ),
            )
        every { platform.sendData(any(), any()) } answers { dataPackets += invocation.args[1] as String }
        every { platform.sendTransfer(any(), any()) } answers { transferPackets += invocation.args[1] as String }
        handler = BackendFilesHandler(platform, json, sessions)
    }

    @AfterTest
    fun teardown() {
        handler.shutdown()
        tempDir.deleteRecursively()
    }

    @Test
    fun `listing rejects traversal outside configured root`() {
        tempDir.resolve("outside").mkdirs()
        handler.handleList(
            player,
            json.encodeToString(
                FileListGetPacket.serializer(),
                FileListGetPacket("file_list_get", "request", "files", "../outside"),
            ),
        )

        val response = await(dataPackets)
        assertTrue(response.contains("invalid_path"))
        assertTrue(!response.contains(tempDir.absolutePath))
    }

    @Test
    fun `roots expose configured available directories`() {
        handler.handleRoots(
            player,
            json.encodeToString(FileRootsGetPacket.serializer(), FileRootsGetPacket("file_roots_get", "request")),
        )

        val packet = json.decodeFromString(FileRootsPacket.serializer(), await(dataPackets))
        assertEquals("request", packet.requestId)
        assertEquals(listOf("files"), packet.roots.map { it.id })
        assertTrue(packet.roots.single().writable)
        assertTrue(packet.canManage)
        assertEquals("root", packet.roots.single().path)
    }

    @Test
    fun `root save persists the updated roots through the platform`() {
        val update = slot<(List<BackendFileRoot>) -> List<BackendFileRoot>>()
        var saved = emptyList<BackendFileRoot>()
        // The platform hands the update the roots currently on disk, which may differ from the loaded config.
        val handAdded = BackendFileRoot("hand", "Hand", ".", BackendFileRootMode.READ_ONLY)
        every { platform.saveFileRoots(capture(update)) } answers { update.captured(listOf(handAdded)).also { saved = it } }
        tempDir.resolve("logs").mkdir()

        handler.handleRootSave(
            player,
            json.encodeToString(
                FileRootSavePacket.serializer(),
                FileRootSavePacket("file_root_save", "save", "save", label = "Logs", path = "logs"),
            ),
        )

        val result = json.decodeFromString(FileActionResultPacket.serializer(), await(dataPackets))
        assertTrue(result.success)
        assertEquals(listOf("hand", "logs"), saved.map { it.id })
        assertEquals(BackendFileRootMode.READ_ONLY, saved.last().mode)
    }

    @Test
    fun `root save is refused when client setup is off`() {
        every { platform.config } returns BackendConfig(files = BackendFileConfig(clientSetup = false))

        handler.handleRootSave(
            player,
            json.encodeToString(
                FileRootSavePacket.serializer(),
                FileRootSavePacket("file_root_save", "save", "save", label = "Server", path = ""),
            ),
        )

        val result = json.decodeFromString(FileActionResultPacket.serializer(), await(dataPackets))
        assertFalse(result.success)
        assertEquals("setup_disabled", result.code)
        io.mockk.verify(exactly = 0) { platform.saveFileRoots(any()) }
    }

    @Test
    fun `listing returns directories first with file metadata`() {
        root.resolve("z-file.txt").writeText("content")
        root.resolve("a-directory").mkdir()
        handler.handleList(
            player,
            json.encodeToString(
                FileListGetPacket.serializer(),
                FileListGetPacket("file_list_get", "request", "files"),
            ),
        )

        val packet = json.decodeFromString(FileListPacket.serializer(), await(dataPackets))
        assertEquals(listOf("a-directory", "z-file.txt"), packet.entries.map { it.name })
        assertEquals("directory", packet.entries.first().kind)
        assertEquals(7, packet.entries.last().sizeBytes)
        assertTrue(packet.entries.last().editable)
    }

    @Test
    fun `listing pages by cursor so entries added between pages are not repeated`() {
        listOf("b", "c", "d", "e").forEach { root.resolve("$it.txt").writeText(it) }
        val list = { after: String? ->
            handler.handleList(
                player,
                json.encodeToString(
                    FileListGetPacket.serializer(),
                    FileListGetPacket("file_list_get", "request", "files", limit = 2, after = after),
                ),
            )
            json.decodeFromString(FileListPacket.serializer(), await(dataPackets))
        }

        val first = list(null)
        root.resolve("a.txt").writeText("a")
        val second = list(first.nextAfter)

        assertEquals(listOf("b.txt", "c.txt"), first.entries.map { it.name })
        assertEquals(listOf("d.txt", "e.txt"), second.entries.map { it.name })
        assertEquals(null, second.nextAfter)
        assertEquals(null, second.nextOffset)
    }

    @Test
    fun `move refuses an existing destination and a folder into itself`() {
        root.resolve("a.txt").writeText("a")
        root.resolve("b.txt").writeText("b")
        root.resolve("folder").mkdir()

        action("move", "a.txt", "b.txt", expectedSuccess = false)
        action("move", "folder", "folder/inner", expectedSuccess = false)

        assertEquals("b", root.resolve("b.txt").readText())
        assertTrue(root.resolve("a.txt").exists())
    }

    @Test
    fun `removing a root from the panel stops a download from it`() {
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        root.resolve("download.txt").writeText("content")
        every { platform.saveFileRoots(any()) } returns emptyList()
        handler.handleDownloadStart(
            player,
            json.encodeToString(
                FileDownloadStartPacket.serializer(),
                FileDownloadStartPacket("file_download_start", "request", "files", "download.txt"),
            ),
        )
        val ready = json.decodeFromString(FileTransferReadyPacket.serializer(), await(dataPackets))

        handler.handleRootSave(
            player,
            json.encodeToString(FileRootSavePacket.serializer(), FileRootSavePacket("file_root_save", "remove", "remove", id = "files")),
        )

        val result = json.decodeFromString(FileTransferResultPacket.serializer(), await(transferPackets))
        assertEquals(ready.transferId, result.transferId)
        assertEquals("root_not_found", result.code)
        assertTrue(json.decodeFromString(FileActionResultPacket.serializer(), await(dataPackets)).success)
    }

    @Test
    fun `roots with a missing folder are sent only to root setup`() {
        every { platform.config } returns
            BackendConfig(
                files =
                    BackendFileConfig(
                        roots =
                            listOf(
                                BackendFileRoot("files", "Files", "root", BackendFileRootMode.READ_WRITE),
                                BackendFileRoot("gone", "Gone", "missing", BackendFileRootMode.READ_ONLY),
                            ),
                    ),
            )
        val roots = { includeUnavailable: Boolean ->
            handler.handleRoots(
                player,
                json.encodeToString(FileRootsGetPacket.serializer(), FileRootsGetPacket("file_roots_get", "request", includeUnavailable)),
            )
            json.decodeFromString(FileRootsPacket.serializer(), await(dataPackets)).roots
        }

        assertEquals(listOf("files"), roots(false).map { it.id })
        assertEquals(listOf(true, false), roots(true).map { it.available })
    }

    @Test
    fun `listing hides venus temp files and marks binary files as not editable`() {
        root.resolve("notes.txt").writeText("héllo")
        root.resolve("image.png").writeBytes(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 0, 0, 1))
        root.resolve("latin1.txt").writeBytes(byteArrayOf('a'.code.toByte(), 0xE9.toByte(), 'b'.code.toByte()))
        val stale = root.resolve(".venus-old.part").apply { writeText("x") }
        stale.setLastModified(System.currentTimeMillis() - 2 * 60 * 60 * 1000)
        val fresh = root.resolve(".venus-new.part").apply { writeText("x") }
        handler.handleList(
            player,
            json.encodeToString(FileListGetPacket.serializer(), FileListGetPacket("file_list_get", "request", "files")),
        )

        val entries = json.decodeFromString(FileListPacket.serializer(), await(dataPackets)).entries.associateBy { it.name }

        assertEquals(setOf("image.png", "latin1.txt", "notes.txt"), entries.keys)
        assertTrue(entries.getValue("notes.txt").editable)
        assertFalse(entries.getValue("image.png").editable)
        assertFalse(entries.getValue("latin1.txt").editable)
        assertFalse(stale.exists(), "a temp file idle for an hour is cleaned up")
        assertTrue(fresh.exists(), "a recent temp file may belong to a running upload")
    }

    @Test
    fun `one player's queued file work does not wait on another player's`() {
        val executor = QueuedExecutorService()
        handler.shutdown()
        handler = BackendFilesHandler(platform, json, sessions, executor)
        val other = BackendPlayer(UUID.randomUUID(), "Other")
        val create = { who: BackendPlayer, name: String ->
            val packet = FileActionPacket("file_action", name, "files", "create_file", name)
            handler.handleAction(who, json.encodeToString(FileActionPacket.serializer(), packet))
        }

        create(player, "first.txt")
        create(player, "second.txt")
        create(other, "other.txt")

        // One pool task per player: this player's two requests run in order in the first, the other player's in its own.
        executor.runNext()
        assertTrue(root.resolve("first.txt").exists() && root.resolve("second.txt").exists())
        assertFalse(root.resolve("other.txt").exists())
        executor.runNext()
        assertTrue(root.resolve("other.txt").exists())
    }

    @Test
    fun `file actions create move and recursively delete content`() {
        action("create_directory", "folder")
        action("create_file", "folder/file.txt")
        action("move", "folder/file.txt", "moved.txt")
        root.resolve("folder/nested").mkdirs()
        root.resolve("folder/nested/data.txt").writeText("data")
        action("delete", "folder")

        assertTrue(root.resolve("moved.txt").isFile)
        assertFalse(root.resolve("folder").exists())
    }

    @Test
    fun `unsupported action and existing upload return typed failures`() {
        root.resolve("existing.txt").writeText("existing")
        action("unsupported", "existing.txt", expectedSuccess = false)
        handler.handleUploadStart(
            player,
            json.encodeToString(
                FileUploadStartPacket.serializer(),
                FileUploadStartPacket("file_upload_start", "upload", "files", "existing.txt", 1),
            ),
        )

        assertTrue(await(dataPackets).contains("already_exists"))
    }

    @Test
    fun `read only root rejects mutation`() {
        every { platform.config } returns
            BackendConfig(
                files =
                    BackendFileConfig(
                        roots = listOf(BackendFileRoot("files", "Files", "root", BackendFileRootMode.READ_ONLY)),
                        reservedFreeBytes = 0,
                    ),
            )
        val packet = FileActionPacket("file_action", "request", "files", "create_file", "blocked.txt")
        handler.handleAction(
            player,
            json.encodeToString(FileActionPacket.serializer(), packet),
        )

        assertTrue(await(dataPackets).contains("read_only"))
        assertTrue(!root.resolve("blocked.txt").exists())
    }

    @Test
    fun `verified upload commits atomically`() {
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        val bytes = "hello venus".toByteArray()
        handler.handleUploadStart(
            player,
            json.encodeToString(
                FileUploadStartPacket.serializer(),
                FileUploadStartPacket("file_upload_start", "request", "files", "hello.txt", bytes.size.toLong()),
            ),
        )
        val readyJson = await(dataPackets)
        val ready = json.decodeFromString(FileTransferReadyPacket.serializer(), readyJson)
        handler.handleTransfer(
            player,
            json.encodeToString(
                FileChunkPacket.serializer(),
                FileChunkPacket("file_chunk", ready.transferId, 0, Base64.getEncoder().encodeToString(bytes)),
            ),
        )
        val ack = json.decodeFromString(FileAckPacket.serializer(), await(transferPackets))
        assertEquals(bytes.size.toLong(), ack.nextOffset)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        handler.handleTransfer(
            player,
            json.encodeToString(
                FileFinishPacket.serializer(),
                FileFinishPacket("file_finish", ready.transferId, bytes.size.toLong(), hash),
            ),
        )

        val result = await(transferPackets)
        assertTrue(result.contains("\"success\":true"))
        assertEquals("hello venus", root.resolve("hello.txt").readText())
        assertTrue(root.listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test
    fun `V27 player cleanup removes active upload partial file`() {
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        handler.handleUploadStart(
            player,
            json.encodeToString(
                FileUploadStartPacket.serializer(),
                FileUploadStartPacket("file_upload_start", "request", "files", "partial.txt", 10),
            ),
        )
        await(dataPackets)

        handler.cleanupPlayer(player.uuid)

        assertTrue(root.listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test
    fun `V35 player cleanup discards queued file work`() {
        val executor = QueuedExecutorService()
        handler.shutdown()
        handler = BackendFilesHandler(platform, json, sessions, executor)
        val packet = FileActionPacket("file_action", "request", "files", "create_file", "stale.txt")
        handler.handleAction(player, json.encodeToString(FileActionPacket.serializer(), packet))

        handler.cleanupPlayer(player.uuid)
        executor.runNext()

        assertFalse(root.resolve("stale.txt").exists())
        assertTrue(dataPackets.isEmpty())
    }

    @Test
    fun `V35 file work that started before cleanup may finish`() {
        val executor = QueuedExecutorService()
        handler.shutdown()
        handler = BackendFilesHandler(platform, json, sessions, executor)
        val packet = FileActionPacket("file_action", "request", "files", "create_file", "started.txt")
        handler.handleAction(player, json.encodeToString(FileActionPacket.serializer(), packet))

        executor.runNext()
        handler.cleanupPlayer(player.uuid)

        assertTrue(root.resolve("started.txt").exists())
        assertTrue(await(dataPackets).contains("\"success\":true"))
    }

    @Test
    fun `V20 download success is rejected before server finishes streaming`() {
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        root.resolve("download.txt").writeText("content")
        handler.handleDownloadStart(
            player,
            json.encodeToString(
                FileDownloadStartPacket.serializer(),
                FileDownloadStartPacket("file_download_start", "request", "files", "download.txt"),
            ),
        )
        val ready = json.decodeFromString(FileTransferReadyPacket.serializer(), await(dataPackets))

        handler.handleTransfer(
            player,
            json.encodeToString(
                FileTransferResultPacket.serializer(),
                FileTransferResultPacket("file_transfer_result", ready.transferId, true, "ok", "done"),
            ),
        )

        assertTrue(await(transferPackets).contains("invalid_request"))
    }

    @Test
    fun `download streams chunks and completes after client result`() {
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        val bytes = "download content".toByteArray()
        root.resolve("download.txt").writeBytes(bytes)
        handler.handleDownloadStart(
            player,
            json.encodeToString(
                FileDownloadStartPacket.serializer(),
                FileDownloadStartPacket("file_download_start", "request", "files", "download.txt"),
            ),
        )
        val ready = json.decodeFromString(FileTransferReadyPacket.serializer(), await(dataPackets))

        handler.handleTransfer(
            player,
            json.encodeToString(FileAckPacket.serializer(), FileAckPacket("file_ack", ready.transferId, 0)),
        )
        val chunk = json.decodeFromString(FileChunkPacket.serializer(), await(transferPackets))
        assertTrue(Base64.getDecoder().decode(chunk.data).contentEquals(bytes))
        handler.handleTransfer(
            player,
            json.encodeToString(
                FileAckPacket.serializer(),
                FileAckPacket("file_ack", ready.transferId, bytes.size.toLong()),
            ),
        )
        val finish = json.decodeFromString(FileFinishPacket.serializer(), await(transferPackets))
        assertEquals(bytes.size.toLong(), finish.sizeBytes)
        handler.handleTransfer(
            player,
            json.encodeToString(
                FileTransferResultPacket.serializer(),
                FileTransferResultPacket("file_transfer_result", ready.transferId, true, "ok", "done"),
            ),
        )

        assertTrue(transferPackets.isEmpty())
    }

    @Test
    fun `download keeps a window of chunks in flight and finishes after the last ack`() {
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        val bytes = ByteArray(FILE_CHUNK_BYTES * (FILE_WINDOW_CHUNKS + 4)) { it.toByte() }
        root.resolve("big.bin").writeBytes(bytes)
        handler.handleDownloadStart(
            player,
            json.encodeToString(
                FileDownloadStartPacket.serializer(),
                FileDownloadStartPacket("file_download_start", "request", "files", "big.bin"),
            ),
        )
        val ready = json.decodeFromString(FileTransferReadyPacket.serializer(), await(dataPackets))
        val ack = { offset: Long ->
            handler.handleTransfer(
                player,
                json.encodeToString(FileAckPacket.serializer(), FileAckPacket("file_ack", ready.transferId, offset)),
            )
        }
        val received = java.io.ByteArrayOutputStream()
        val nextChunk = {
            json.decodeFromString(FileChunkPacket.serializer(), await(transferPackets)).also {
                assertEquals(received.size().toLong(), it.offset)
                received.write(Base64.getDecoder().decode(it.data))
            }
        }

        ack(0)
        repeat(FILE_WINDOW_CHUNKS) { nextChunk() }
        Thread.sleep(100)
        assertTrue(transferPackets.isEmpty(), "no more than the window is sent before an ack")
        ack(FILE_CHUNK_BYTES * 4L)
        repeat(4) { nextChunk() }
        ack(bytes.size.toLong() - 1)
        Thread.sleep(100)
        assertTrue(transferPackets.isEmpty(), "finish waits until every byte is acked")
        ack(bytes.size.toLong())
        val finish = json.decodeFromString(FileFinishPacket.serializer(), await(transferPackets))

        assertTrue(received.toByteArray().contentEquals(bytes))
        assertEquals(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, finish.sha256)
    }

    @Test
    fun `download rejects an ack past the bytes sent`() {
        sessions.activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public)
        root.resolve("download.txt").writeText("content")
        handler.handleDownloadStart(
            player,
            json.encodeToString(
                FileDownloadStartPacket.serializer(),
                FileDownloadStartPacket("file_download_start", "request", "files", "download.txt"),
            ),
        )
        val ready = json.decodeFromString(FileTransferReadyPacket.serializer(), await(dataPackets))

        handler.handleTransfer(player, json.encodeToString(FileAckPacket.serializer(), FileAckPacket("file_ack", ready.transferId, 99)))

        assertTrue(await(transferPackets).contains("invalid_request"))
    }

    @Test
    fun `inactive session transfer packets are ignored`() {
        handler.handleTransfer(
            player,
            json.encodeToString(FileCancelPacket.serializer(), FileCancelPacket("file_cancel", "missing")),
        )

        assertTrue(transferPackets.isEmpty())
    }

    private fun action(
        action: String,
        path: String,
        destination: String? = null,
        expectedSuccess: Boolean = true,
    ) {
        val packet = FileActionPacket("file_action", UUID.randomUUID().toString(), "files", action, path, destination)
        handler.handleAction(player, json.encodeToString(FileActionPacket.serializer(), packet))
        assertEquals(expectedSuccess, await(dataPackets).contains("\"success\":true"))
    }

    private fun await(queue: ConcurrentLinkedQueue<String>): String {
        repeat(200) {
            queue.poll()?.let { return it }
            Thread.sleep(10)
        }
        error("Timed out waiting for packet")
    }
}

private class QueuedExecutorService : AbstractExecutorService() {
    private val tasks = ArrayDeque<Runnable>()
    private var shutdown = false

    override fun execute(command: Runnable) {
        tasks.addLast(command)
    }

    fun runNext() {
        tasks.removeFirst().run()
    }

    override fun shutdown() {
        shutdown = true
    }

    override fun shutdownNow(): MutableList<Runnable> {
        shutdown = true
        return tasks.toMutableList().also { tasks.clear() }
    }

    override fun isShutdown(): Boolean = shutdown

    override fun isTerminated(): Boolean = shutdown && tasks.isEmpty()

    override fun awaitTermination(
        timeout: Long,
        unit: TimeUnit,
    ): Boolean = isTerminated
}
