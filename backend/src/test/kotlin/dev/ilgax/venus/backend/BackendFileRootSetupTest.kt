package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.FileRootSavePacket
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BackendFileRootSetupTest {
    private lateinit var server: java.io.File

    @BeforeTest
    fun setup() {
        server = createTempDirectory("venus-root-setup").toFile()
        server.resolve("config/paper").mkdirs()
        server.resolve("logs").mkdirs()
    }

    @AfterTest
    fun teardown() {
        server.parentFile.resolve("${server.name}-outside").deleteRecursively()
        server.deleteRecursively()
    }

    @Test
    fun `adds a root inside the server folder with an id from its name`() {
        val roots = apply(emptyList(), save(label = "Server Config", path = "config\\paper/../", writable = true))

        assertEquals(listOf(BackendFileRoot("server-config", "Server Config", "config", BackendFileRootMode.READ_WRITE)), roots)
    }

    @Test
    fun `an empty path means the server folder itself`() {
        val roots = apply(emptyList(), save(label = "Server", path = " "))

        assertEquals(BackendFileRoot("server", "Server", ".", BackendFileRootMode.READ_ONLY), roots.single())
    }

    @Test
    fun `new ids never clash with existing ones`() {
        val existing = listOf(BackendFileRoot("logs", "Logs", "logs", BackendFileRootMode.READ_ONLY))

        val roots = apply(existing, save(label = "Logs", path = "logs"))

        assertEquals(listOf("logs", "logs-2"), roots.map { it.id })
    }

    @Test
    fun `saving with an id edits that root in place`() {
        val existing =
            listOf(
                BackendFileRoot("logs", "Logs", "logs", BackendFileRootMode.READ_ONLY),
                BackendFileRoot("cfg", "Config", "config", BackendFileRootMode.READ_ONLY),
            )

        val roots = apply(existing, save(id = "logs", label = "All logs", path = "logs", writable = true))

        assertEquals(BackendFileRoot("logs", "All logs", "logs", BackendFileRootMode.READ_WRITE), roots.first())
        assertEquals(existing[1], roots[1])
    }

    @Test
    fun `remove drops the root`() {
        val existing = listOf(BackendFileRoot("logs", "Logs", "logs", BackendFileRootMode.READ_ONLY))

        assertEquals(emptyList(), apply(existing, FileRootSavePacket("file_root_save", "r", "remove", id = "logs")))
        assertCode("root_not_found") { apply(existing, FileRootSavePacket("file_root_save", "r", "remove", id = "nope")) }
    }

    @Test
    fun `rejects folders outside the server folder`() {
        val outside = server.parentFile.resolve("${server.name}-outside").apply { mkdirs() }

        assertCode("outside_server") { apply(emptyList(), save(label = "Up", path = "..")) }
        assertCode("outside_server") { apply(emptyList(), save(label = "Abs", path = outside.absolutePath)) }
    }

    @Test
    fun `rejects missing folders, files and bad names`() {
        server.resolve("server.properties").writeText("motd=hi")

        assertCode("not_directory") { apply(emptyList(), save(label = "Gone", path = "missing")) }
        assertCode("not_directory") { apply(emptyList(), save(label = "File", path = "server.properties")) }
        assertCode("invalid_root") { apply(emptyList(), save(label = "  ", path = "logs")) }
        assertCode("invalid_root") { apply(emptyList(), save(label = "a\u0007b", path = "logs")) }
        assertCode("invalid_path") { apply(emptyList(), save(label = "Logs", path = "logs\u0000x")) }
    }

    private fun apply(
        current: List<BackendFileRoot>,
        request: FileRootSavePacket,
    ) = BackendFileRootSetup.apply(current, request, server.toPath())

    @Test
    fun `a hand-set root keeps its unchanged path when renamed`() {
        val outside = BackendFileRoot("backups", "Backups", "/srv/backups", BackendFileRootMode.READ_ONLY)

        val saved = apply(listOf(outside), save(id = "backups", label = "Old backups", path = "/srv/backups", writable = true))

        assertEquals(listOf(BackendFileRoot("backups", "Old backups", "/srv/backups", BackendFileRootMode.READ_WRITE)), saved)
        assertCode("outside_server") { apply(listOf(outside), save(id = "backups", label = "Old backups", path = "/srv/other")) }
    }

    private fun save(
        id: String? = null,
        label: String,
        path: String,
        writable: Boolean = false,
    ) = FileRootSavePacket("file_root_save", "r", "save", id, label, path, writable)

    private fun assertCode(
        code: String,
        block: () -> Unit,
    ) {
        val error = assertFailsWith<FileRootSetupException> { block() }
        assertEquals(code, error.code)
    }
}
