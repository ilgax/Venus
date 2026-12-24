package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FILE_CONFLICT_KEEP_BOTH
import dev.ilgax.venus.protocol.FILE_CONFLICT_REPLACE
import dev.ilgax.venus.protocol.FILE_CONFLICT_SKIP
import dev.ilgax.venus.protocol.FILE_TASK_COPY
import dev.ilgax.venus.protocol.FILE_TASK_DELETE
import dev.ilgax.venus.protocol.FILE_TASK_MOVE
import dev.ilgax.venus.protocol.FILE_TASK_UNZIP
import dev.ilgax.venus.protocol.FILE_TASK_ZIP
import dev.ilgax.venus.protocol.FileTaskPacket
import dev.ilgax.venus.protocol.FileTaskStartPacket
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileTaskTest {
    private lateinit var server: File
    private lateinit var files: File
    private lateinit var other: File
    private lateinit var saved: File
    private lateinit var platform: BackendPlatform
    private var reserve = 0L
    private val audits = mutableListOf<String>()

    @BeforeTest
    fun setup() {
        server = createTempDirectory("venus-task-test").toFile()
        files = server.resolve("files").apply { mkdirs() }
        other = server.resolve("other").apply { mkdirs() }
        saved = server.resolve("saved").apply { mkdirs() }
        platform = mockk(relaxed = true)
        every { platform.serverDirectory } returns server.toPath()
        every { platform.config } answers {
            BackendConfig(
                files =
                    BackendFileConfig(
                        roots =
                            listOf(
                                BackendFileRoot("files", "Files", "files", BackendFileRootMode.READ_WRITE),
                                BackendFileRoot("other", "Other", "other", BackendFileRootMode.READ_WRITE),
                                BackendFileRoot("saved", "Saved", "saved", BackendFileRootMode.READ_ONLY),
                            ),
                        reservedFreeBytes = reserve,
                    ),
            )
        }
    }

    @AfterTest
    fun teardown() {
        server.deleteRecursively()
    }

    private fun run(
        operation: String,
        paths: List<String>,
        destination: String = "",
        root: String = "files",
        destinationRoot: String = "",
        resolutions: Map<String, String> = emptyMap(),
        resolveAll: String? = null,
        copyMoves: Boolean = false,
        limits: UnzipLimits = UnzipLimits(),
        cancelled: () -> Boolean = { false },
    ): FileTaskPacket {
        val packet =
            FileTaskStartPacket(
                "file_task_start",
                "request",
                operation,
                root,
                paths,
                destinationRoot,
                destination,
                resolutions,
                resolveAll,
            )
        val task = FileTask(platform, FilePaths(platform), packet, cancelled, {}, limits, copyMoves)
        return task.run { audits += it }
    }

    private fun write(
        path: String,
        text: String = path,
        root: File = files,
    ): File =
        root.resolve(path).apply {
            parentFile.mkdirs()
            writeText(text)
        }

    private fun leftovers(): List<String> =
        server
            .walk()
            .map { it.name }
            .filter { it.startsWith(".venus-") }
            .toList()

    @Test
    fun `copy takes files and folders within and across roots`() {
        write("a.txt")
        write("dir/sub/b.txt")
        files.resolve("into").mkdirs()

        assertEquals("done", run(FILE_TASK_COPY, listOf("a.txt", "dir"), "into").state)
        assertEquals("dir/sub/b.txt", files.resolve("into/dir/sub/b.txt").readText())
        assertTrue(files.resolve("a.txt").exists())
        assertEquals("done", run(FILE_TASK_COPY, listOf("dir"), destinationRoot = "other").state)
        assertTrue(other.resolve("dir/sub/b.txt").exists())
        assertEquals("copied a.txt, dir to into", audits.first())
        assertEquals(emptyList(), leftovers())
    }

    @Test
    fun `a taken name is asked about before anything changes`() {
        write("a.txt", "new")
        write("b.txt", "new b")
        write("into/a.txt", "old")

        val asked = run(FILE_TASK_COPY, listOf("a.txt", "b.txt"), "into")

        assertEquals("conflicts", asked.state)
        assertEquals(listOf("a.txt"), asked.conflicts)
        assertFalse(files.resolve("into/b.txt").exists())
        assertEquals(emptyList(), audits)
    }

    @Test
    fun `replace, keep both and skip each do only that`() {
        write("dir/new.txt")
        write("a.txt", "new")
        write("into/a.txt", "old")
        write("into/dir/old.txt")

        run(FILE_TASK_COPY, listOf("a.txt"), "into", resolutions = mapOf("a.txt" to FILE_CONFLICT_SKIP))
        assertEquals("old", files.resolve("into/a.txt").readText())
        run(FILE_TASK_COPY, listOf("a.txt", "dir"), "into", resolveAll = FILE_CONFLICT_KEEP_BOTH)
        assertEquals("old", files.resolve("into/a.txt").readText())
        assertEquals("new", files.resolve("into/a (2).txt").readText())
        assertTrue(files.resolve("into/dir (2)/new.txt").exists())
        run(FILE_TASK_COPY, listOf("dir"), "into", resolveAll = FILE_CONFLICT_REPLACE)
        // Replaced as a whole, never merged.
        assertEquals(listOf("new.txt"), files.resolve("into/dir").list()!!.toList())
        assertEquals(emptyList(), leftovers())
    }

    @Test
    fun `a folder cannot go into itself and nothing replaces a folder it is in`() {
        write("dir/sub/dir/x.txt")

        assertEquals("invalid_path", assertFailsWith<FileFailure> { run(FILE_TASK_COPY, listOf("dir"), "dir/sub") }.code)
        assertEquals("invalid_path", assertFailsWith<FileFailure> { run(FILE_TASK_MOVE, listOf("dir"), "dir") }.code)
        val result = run(FILE_TASK_MOVE, listOf("dir/sub/dir"), resolveAll = FILE_CONFLICT_REPLACE)
        assertEquals("failed", result.state)
        assertTrue(files.resolve("dir/sub/dir/x.txt").exists())
    }

    @Test
    fun `a read-only root can only be copied from`() {
        write("keep.zip", root = saved)

        assertEquals("done", run(FILE_TASK_COPY, listOf("keep.zip"), root = "saved", destinationRoot = "files").state)
        for (attempt in listOf(
            { run(FILE_TASK_MOVE, listOf("keep.zip"), root = "saved", destinationRoot = "files") },
            { run(FILE_TASK_DELETE, listOf("keep.zip"), root = "saved") },
            { run(FILE_TASK_COPY, listOf("keep.zip"), destinationRoot = "saved") },
            { run(FILE_TASK_ZIP, listOf("keep.zip"), "x.zip", root = "saved") },
        )) {
            assertEquals("read_only", assertFailsWith<FileFailure> { attempt() }.code)
        }
        assertTrue(saved.resolve("keep.zip").exists())
    }

    @Test
    fun `paths outside the root are refused`() {
        write("a.txt")
        assertFailsWith<FileFailure> { run(FILE_TASK_COPY, listOf("../other")) }
        assertFailsWith<FileFailure> { run(FILE_TASK_COPY, listOf("a.txt"), "../other") }
        assertFailsWith<FileFailure> { run(FILE_TASK_ZIP, listOf("a.txt"), "../out.zip") }
        assertFailsWith<FileFailure> { run(FILE_TASK_DELETE, listOf("")) }
    }

    @Test
    fun `a move by rename or across disks ends with only the destination`() {
        for (copyMoves in listOf(false, true)) {
            write("dir/sub/b.txt")
            val result = run(FILE_TASK_MOVE, listOf("dir"), destinationRoot = "other", copyMoves = copyMoves, resolveAll = "replace")
            assertEquals("done", result.state)
            assertEquals("dir/sub/b.txt", other.resolve("dir/sub/b.txt").readText())
            assertFalse(files.resolve("dir").exists())
        }
        assertEquals(emptyList(), leftovers())
    }

    @Test
    fun `a cancelled copy or move across disks leaves the source and no partial output`() {
        write("dir/a.txt", "x".repeat(200_000))
        write("dir/b.txt", "y".repeat(200_000))
        for (operation in listOf(FILE_TASK_COPY, FILE_TASK_MOVE)) {
            // Lets the first few reads through, then cancels part way.
            var checks = 0
            val result = run(operation, listOf("dir"), destinationRoot = "other", copyMoves = true, cancelled = { ++checks > 8 })
            assertEquals("cancelled", result.state)
            assertEquals(emptyList(), other.list()!!.toList())
            assertEquals(2, files.resolve("dir").list()!!.size)
        }
    }

    @Test
    fun `one item failing leaves the rest of the batch going`() {
        write("a.txt")
        val result = run(FILE_TASK_DELETE, listOf("gone.txt", "a.txt"))

        assertEquals("done", result.state)
        assertEquals(1, result.failed)
        assertTrue(result.errors.single().startsWith("gone.txt:"))
        assertFalse(files.resolve("a.txt").exists())
    }

    @Test
    fun `the free-space reserve stops a copy before it writes`() {
        write("a.txt")
        files.resolve("into").mkdirs()
        reserve = Long.MAX_VALUE / 2

        assertEquals("insufficient_space", assertFailsWith<FileFailure> { run(FILE_TASK_COPY, listOf("a.txt"), "into") }.code)
        assertEquals(emptyList(), files.resolve("into").list()!!.toList())
    }

    @Test
    fun `zip and unzip give the same tree back`() {
        write("a.txt")
        write("dir/sub/b.txt")
        files.resolve("dir/empty").mkdirs()

        assertEquals("done", run(FILE_TASK_ZIP, listOf("a.txt", "dir"), "pack.zip").state)
        ZipFile(files.resolve("pack.zip")).use { zip ->
            assertTrue(zip.getEntry("dir/sub/b.txt") != null)
        }
        assertEquals("done", run(FILE_TASK_UNZIP, listOf("pack.zip"), "pack").state)
        assertEquals("dir/sub/b.txt", files.resolve("pack/dir/sub/b.txt").readText())
        assertTrue(files.resolve("pack/dir/empty").isDirectory)
        assertEquals("conflicts", run(FILE_TASK_UNZIP, listOf("pack.zip"), "pack").state)
        assertEquals("conflicts", run(FILE_TASK_ZIP, listOf("a.txt"), "pack.zip").state)
        assertEquals(emptyList(), leftovers())
    }

    private fun archive(vararg entries: Pair<String, ByteArray>) {
        ZipOutputStream(Files.newOutputStream(files.resolve("bad.zip").toPath())).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
    }

    @Test
    fun `an unsafe archive is refused whole`() {
        val unsafe =
            listOf("../escape.txt", "/abs.txt", "a/../../b", "a\\b", "c:/x", "con.txt", "nul", "dot./x", "space ", ".venus-x.part")
        for (name in unsafe) {
            archive("ok.txt" to byteArrayOf(1), name to byteArrayOf(1))
            val result = run(FILE_TASK_UNZIP, listOf("bad.zip"), "out")
            assertEquals("failed", result.state, name)
            assertFalse(files.resolve("out").exists(), name)
        }
        assertFalse(server.resolve("escape.txt").exists())
        assertEquals(emptyList(), leftovers())
    }

    @Test
    fun `an archive past the entry, size or ratio limit is refused`() {
        archive("a" to ByteArray(100_000), "b" to ByteArray(100_000))
        val limits =
            listOf(
                UnzipLimits(entries = 1),
                UnzipLimits(bytes = 150_000),
                UnzipLimits(ratio = 2, ratioFloorBytes = 1_000),
            )
        for (limit in limits) {
            val result =
                runCatching { run(FILE_TASK_UNZIP, listOf("bad.zip"), "out", limits = limit) }
                    .getOrElse { error -> FileTaskPacket("file_task", "request", "failed", message = error.message.orEmpty()) }
            assertEquals("failed", result.state, limit.toString())
            assertFalse(files.resolve("out").exists())
        }
        assertEquals(emptyList(), leftovers())
    }

    @Test
    fun `links are left out of copies`() {
        write("dir/a.txt")
        val link = runCatching { Files.createSymbolicLink(files.resolve("dir/link").toPath(), server.toPath()) }
        if (link.isFailure) return

        val result = run(FILE_TASK_COPY, listOf("dir"), destinationRoot = "other")

        assertEquals(listOf("a.txt"), other.resolve("dir").list()!!.toList())
        assertTrue("left out 1 link" in result.message)
    }
}
