package dev.ilgax.venus.files

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileMovesTest {
    private val dir: Path = createTempDirectory("venus-moves")

    @AfterTest
    fun cleanup() {
        dir.toFile().deleteRecursively()
    }

    @Test
    fun `commit without replace refuses an existing file and keeps both`() {
        val temp = dir.resolve(".part").apply { writeText("new") }
        val target = dir.resolve("target.txt").apply { writeText("old") }

        assertFailsWith<FileAlreadyExistsException> { FileMoves.commit(temp, target, replace = false) }

        assertEquals("old", target.readText())
        assertEquals("new", temp.readText())
    }

    @Test
    fun `commit puts the file in place and replaces only when asked`() {
        val target = dir.resolve("target.txt")
        FileMoves.commit(dir.resolve(".a").apply { writeText("first") }, target, replace = false)
        FileMoves.commit(dir.resolve(".b").apply { writeText("second") }, target, replace = true)

        assertEquals("second", target.readText())
        assertEquals(listOf("target.txt"), Files.list(dir).use { s -> s.map { it.fileName.toString() }.toList() })
    }

    @Test
    fun `move refuses an existing target unless replacing`() {
        val source = dir.resolve("a.txt").apply { writeText("a") }
        val target = dir.resolve("b.txt").apply { writeText("b") }

        assertFailsWith<FileAlreadyExistsException> { FileMoves.move(source, target, replace = false) }
        assertEquals("b", target.readText())

        FileMoves.move(source, target, replace = true)
        assertEquals("a", target.readText())
        assertFalse(source.exists())
    }

    @Test
    fun `the cross-disk path copies a folder tree into place and removes the source`() {
        val source = dir.resolve("world").apply { Files.createDirectories(resolve("region")) }
        source.resolve("level.dat").writeText("level")
        source.resolve("region/r.0.0.mca").writeText("region")
        val target = dir.resolve("backup")

        FileMoves.moveAcrossDisks(source, target, replace = false)

        assertFalse(source.exists())
        assertEquals("level", target.resolve("level.dat").readText())
        assertEquals("region", target.resolve("region/r.0.0.mca").readText())
        assertEquals(setOf("backup"), Files.list(dir).use { s -> s.map { it.fileName.toString() }.toList() }.toSet())
    }

    @Test
    fun `the cross-disk path moves a single file and leaves no staging file on failure`() {
        val source = dir.resolve("a.txt").apply { writeText("a") }
        val taken = dir.resolve("taken.txt").apply { writeText("taken") }

        assertFailsWith<FileAlreadyExistsException> { FileMoves.moveAcrossDisks(source, taken, replace = false) }
        assertTrue(source.exists())
        assertEquals(setOf("a.txt", "taken.txt"), Files.list(dir).use { s -> s.map { it.fileName.toString() }.toList() }.toSet())

        FileMoves.moveAcrossDisks(source, dir.resolve("moved.txt"), replace = false)
        assertEquals("a", dir.resolve("moved.txt").readText())
        assertFalse(source.exists())
    }
}
