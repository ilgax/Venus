package dev.ilgax.venus.backend

import java.io.IOException
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestoreApplierTest {
    private lateinit var server: Path
    private lateinit var data: Path
    private lateinit var zip: Path

    private val backup =
        mapOf(
            "world/level.dat" to "old level",
            "world/region/r.0.0.mca" to "old region",
            "server.properties" to "motd=old",
            "ops.json" to "old ops",
            "plugins/Foo/config.yml" to "a: old",
            "plugins/Foo/added/new.yml" to "only in the backup",
            // Never restored, though a backup can hold them.
            "plugins/Venus/authorized_keys.json" to "old keys",
            "plugins/venus/config.yml" to "old config",
            "plugins/Foo.jar" to "old jar",
            "plugins/.paper-remapped/index.json" to "old index",
            "logs/latest.log" to "old log",
            "world/session.lock" to "old lock",
            "backups/inner.zip" to "zip",
        )

    private val before =
        mapOf(
            "world/level.dat" to "new level",
            "world/region/r.0.0.mca" to "new region",
            "world/region/r.1.0.mca" to "a chunk made after the backup",
            "server.properties" to "motd=new",
            "plugins/Foo/config.yml" to "a: new",
            "plugins/Foo/data.db" to "stays",
            "plugins/Foo.jar" to "new jar",
            "plugins/Venus/authorized_keys.json" to "new keys",
        )

    /** A world is replaced whole, other files are written over, and nothing else goes. */
    private val after =
        mapOf(
            "world/level.dat" to "old level",
            "world/region/r.0.0.mca" to "old region",
            "server.properties" to "motd=old",
            "ops.json" to "old ops",
            "plugins/Foo/config.yml" to "a: old",
            "plugins/Foo/added/new.yml" to "only in the backup",
            "plugins/Foo/data.db" to "stays",
            "plugins/Foo.jar" to "new jar",
            "plugins/Venus/authorized_keys.json" to "new keys",
        )

    @BeforeTest
    fun setup() {
        server = createTempDirectory("venus-restore").toRealPath()
        data = server.resolve("plugins/Venus")
        before.forEach { (path, content) -> server.put(path, content) }
        zip = server.resolve("backups/b.zip")
        writeZip(zip, backup)
    }

    private fun schedule(
        root: Path = server,
        sha256: String = RestoreZip.sha256(root.resolve("backups/b.zip")),
        phase: String = PHASE_SCHEDULED,
    ) {
        RestoreStore(root.resolve("plugins/Venus")).write(
            RestoreFile(pending = PendingRestore("r1", "b.zip", "", "backups", sha256, 0, "Admin", "uuid", 1, "safety.zip", phase)),
        )
    }

    private fun applier(root: Path = server) = RestoreApplier(root.resolve("plugins/Venus"), silentLogger, root) { 2 }

    private fun read(root: Path = server) = RestoreStore(root.resolve("plugins/Venus")).read()

    private fun files(root: Path = server) = root.snapshot().filterKeys { !it.startsWith("backups/") }

    @Test
    fun restoresAndKeepsWhatItReplaced() {
        schedule()
        applier().run()

        assertEquals(after, files())
        val file = read()
        assertNull(file.pending)
        assertTrue(file.outcome!!.success)
        assertEquals("Admin", file.outcome.requestedBy)
        val old = server.resolve(".venus-restore/r1/old")
        assertEquals("a chunk made after the backup", old.resolve("world/region/r.1.0.mca").readText())
        assertEquals("motd=new", old.resolve("server.properties").readText())
        assertFalse(server.resolve(".venus-restore/r1/new").exists())
    }

    @Test
    fun runsOnlyOnce() {
        schedule()
        applier().run()
        server.put("server.properties", "motd=since")
        applier().run()

        assertEquals("motd=since", server.resolve("server.properties").readText())
    }

    @Test
    fun theNextRestoreClearsTheEarlierOnesFiles() {
        server.put(".venus-restore/older/old/world/level.dat", "x")
        server.put(".venus-restore/broken/KEEP", "x")
        schedule()
        applier().run()

        assertFalse(server.resolve(".venus-restore/older").exists())
        assertTrue(server.resolve(".venus-restore/broken/KEEP").exists())
    }

    @Test
    fun aWorldKeepsItsJars() {
        server.put("world/datapacks/pack.jar", "pack")
        schedule()
        applier().run()

        assertEquals("pack", server.resolve("world/datapacks/pack.jar").readText())
    }

    private fun assertUntouched(why: String) {
        assertEquals(before, files())
        val file = read()
        assertNull(file.pending)
        val outcome = assertNotNull(file.outcome)
        assertFalse(outcome.success)
        assertTrue(why in outcome.message, outcome.message)
        assertFalse(server.resolve(".venus-restore/r1").exists())
    }

    @Test
    fun aWorldInUseIsSaidInPlainWords() {
        schedule()
        val applier = applier()
        applier.move = { from, to ->
            if (from == server.resolve("world")) throw java.nio.file.AccessDeniedException(from.toString(), to.toString(), null)
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE)
        }
        applier.run()

        assertEquals(
            "The restore failed: world is in use by another program or is read-only. Close it and try again. " +
                "The original files were put back.",
            read().outcome!!.message,
        )
        assertEquals(before, files())
    }

    @Test
    fun aFileThatCannotBePlacedIsNamedWithoutTheWorkFolder() {
        schedule()
        val applier = applier()
        applier.move = { from, to ->
            if (to == server.resolve("server.properties") && from.toString().contains("new")) {
                throw java.nio.file.FileSystemException(from.toString(), null, "No space left on device")
            }
            if (to == server.resolve("ops.json")) throw java.nio.file.NoSuchFileException(from.toString())
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE)
        }
        applier.run()

        val message = read().outcome!!.message
        assertFalse(".venus-restore" in message, message)
        assertFalse(server.toString() in message, message)
        assertTrue("the disk is full" in message || "ops.json is missing" in message, message)
    }

    @Test
    fun aDamagedZipChangesNothing() {
        // Stored, so the bytes are in the zip as they are, and one of them can be flipped.
        ZipOutputStream(Files.newOutputStream(zip)).use { out ->
            out.setMethod(ZipOutputStream.STORED)
            backup.forEach { (name, content) ->
                val bytes = content.toByteArray()
                out.putNextEntry(
                    ZipEntry(name).apply {
                        size = bytes.size.toLong()
                        crc =
                            java.util.zip
                                .CRC32()
                                .apply { update(bytes) }
                                .value
                    },
                )
                out.write(bytes)
                out.closeEntry()
            }
        }
        val bytes = Files.readAllBytes(zip)
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("motd=old")
        bytes[at] = 'X'.code.toByte()
        Files.write(zip, bytes)
        schedule()
        applier().run()

        assertUntouched("checksum")
    }

    @Test
    fun aCutOffZipChangesNothing() {
        Files.write(zip, Files.readAllBytes(zip).copyOf(100))
        schedule()
        applier().run()

        assertUntouched("zip")
    }

    @Test
    fun aZipThatChangedSinceItWasConfirmedIsRefused() {
        schedule(sha256 = "0".repeat(64))
        applier().run()

        assertUntouched("changed")
    }

    @Test
    fun aNameThatLeavesTheServerFolderRefusesTheZip() {
        listOf("../evil.txt", "world/../../evil.txt", "/evil.txt", "a\\..\\evil.txt", "a//b").forEach { name ->
            writeZip(zip, mapOf("server.properties" to "motd=old", name to "evil"))
            schedule()
            applier().run()

            assertUntouched("unsafe")
            assertFalse(server.parent.resolve("evil.txt").exists())
        }
    }

    @Test
    fun aLinkInTheZipIsRefused() {
        val bytes = Files.readAllBytes(zip)
        // Mark the first central directory entry as a Unix symbolic link.
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("PK\u0001\u0002")
        bytes[at + 5] = 3
        bytes[at + 40] = 0xFF.toByte()
        bytes[at + 41] = 0xA1.toByte()
        Files.write(zip, bytes)
        schedule()
        applier().run()

        assertUntouched("symbolic link")
    }

    @Test
    fun aLinkOnTheServerIsNotWrittenThrough() {
        val outside = createTempDirectory("venus-outside")
        server.resolve("plugins/Foo/config.yml").let(Files::delete)
        Files.createSymbolicLink(server.resolve("plugins/Foo/config.yml"), outside.resolve("target.yml"))
        outside.put("target.yml", "a: new")
        schedule()
        applier().run()

        assertEquals("a: new", outside.resolve("target.yml").readText())
        assertFalse(read().outcome!!.success)
        assertEquals("motd=new", server.resolve("server.properties").readText())
    }

    @Test
    fun aWorldWithoutItsLevelDatInTheBackupIsNotMixed() {
        writeZip(zip, mapOf("world/region/r.0.0.mca" to "old region"))
        schedule()
        applier().run()

        assertUntouched("level.dat")
    }

    @Test
    fun tooLittleSpaceChangesNothing() {
        schedule()
        applier().apply { freeSpace = { 3 } }.run()

        assertUntouched("free space")
    }

    @Test
    fun aDiskThatFillsWhileUnpackingChangesNothing() {
        schedule()
        applier()
            .apply {
                output = {
                    object : OutputStream() {
                        override fun write(b: Int) = throw IOException("No space left on device")
                    }
                }
            }.run()

        assertUntouched("No space left")
    }

    /** Fails every move in turn: each time the server's files must be as before. */
    @Test
    fun aFailedMovePutsEverythingBack() {
        var failAt = 1
        while (true) {
            setup()
            schedule()
            var moves = 0
            applier()
                .apply {
                    move = { from, to ->
                        if (++moves == failAt) throw IOException("locked")
                        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE)
                    }
                }.run()
            if (read().outcome!!.success) break
            assertUntouched("put back")
            assertFalse(server.resolve("plugins/Foo/added").exists())
            failAt++
        }
        assertTrue(failAt > 8, "only $failAt moves were tried")
    }

    @Test
    fun originalsThatCannotBePutBackAreKeptAndReported() {
        schedule()
        var moves = 0
        applier()
            .apply {
                move = { from, to ->
                    if (++moves >= 4) throw IOException("locked")
                    Files.move(from, to, StandardCopyOption.ATOMIC_MOVE)
                }
            }.run()

        val outcome = read().outcome!!
        assertFalse(outcome.success)
        assertTrue(".venus-restore/r1/old" in outcome.message, outcome.message)
        assertTrue(server.resolve(".venus-restore/r1/KEEP").exists())
        val saved = files().values + server.resolve(".venus-restore/r1/old").snapshot().values
        assertTrue(before.values.all { it in saved }, "an original was lost")
    }

    /** Copies the whole server as each step is reached, which is what a crash there leaves, then starts it again. */
    @Test
    fun aCrashAtAnyStepEndsAllOldOrAllNew() {
        schedule()
        val crashes = linkedMapOf<String, Path>()
        applier()
            .apply {
                reached = { step ->
                    val copy = createTempDirectory("venus-crash").toRealPath()
                    copyTree(server, copy)
                    crashes[step] = copy
                }
            }.run()
        assertTrue(crashes.size > 8)

        crashes.forEach { (step, root) ->
            applier(root).run()
            val file = read(root)
            assertNull(file.pending, step)
            if (step == PHASE_SWAPPED) {
                assertEquals(after, files(root), step)
                assertTrue(file.outcome!!.success, step)
            } else {
                assertEquals(before, files(root), step)
                assertFalse(file.outcome!!.success, step)
            }
        }
    }

    @Test
    fun aCrashWhilePuttingBackCanBeFinished() {
        schedule()
        val crashes = mutableListOf<Path>()
        var moves = 0
        applier()
            .apply {
                move = { from, to ->
                    if (++moves == 7) throw IOException("locked")
                    Files.move(from, to, StandardCopyOption.ATOMIC_MOVE)
                    if (moves > 7) {
                        val copy = createTempDirectory("venus-crash").toRealPath()
                        copyTree(server, copy)
                        crashes.add(copy)
                    }
                }
            }.run()
        assertTrue(crashes.isNotEmpty())

        crashes.forEach { root ->
            applier(root).run()
            assertEquals(before, files(root))
        }
    }

    @Test
    fun aRunningServerLeavesTheRestoreWaiting() {
        schedule()
        FileChannel.open(server.resolve("world/session.lock").also { it.writeText("x") }, StandardOpenOption.WRITE).use { channel ->
            channel.lock()
            applier().run()
        }

        assertEquals("motd=new", server.resolve("server.properties").readText())
        assertNotNull(read().pending)
    }

    @Test
    fun aStateFileFromANewerVenusIsLeftAlone() {
        data.createDirectories()
        data.resolve(RestoreStore.FILE_NAME).writeText("{\"version\": 9}")
        applier().run()

        assertEquals("{\"version\": 9}", data.resolve(RestoreStore.FILE_NAME).readText())
    }
}
