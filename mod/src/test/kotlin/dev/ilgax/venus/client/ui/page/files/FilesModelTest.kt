package dev.ilgax.venus.client.ui.page.files

import dev.ilgax.venus.state.FileTransferView
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesModelTest {
    @Test
    fun `sizes are written in the largest unit that fits`() {
        assertEquals("0 B", FilesModel.formatBytes(0))
        assertEquals("1023 B", FilesModel.formatBytes(1023))
        assertEquals("1.0 KiB", FilesModel.formatBytes(1024))
        assertEquals("1.5 MiB", FilesModel.formatBytes(1_572_864))
        assertEquals("2.0 GiB", FilesModel.formatBytes(2_147_483_648))
    }

    @Test
    fun `only files show a size`() {
        assertEquals("2.0 KiB", FilesModel.sizeLabel(fileEntry("a.txt")))
        assertEquals("", FilesModel.sizeLabel(folderEntry("world")))
        assertEquals("", FilesModel.sizeLabel(fileEntry("link", kind = "symlink")))
    }

    @Test
    fun `a list answers only the request in flight for its folder`() {
        val packet = fileList("latest", emptyList(), root = "r1", path = "logs")
        assertTrue(FilesModel.isCurrentFileList(packet, "r1", "logs", "latest"))
        assertFalse(FilesModel.isCurrentFileList(packet, "r1", "logs", "stale"))
        assertFalse(FilesModel.isCurrentFileList(packet, "r2", "logs", "latest"))
        assertFalse(FilesModel.isCurrentFileList(packet, "r1", "", "latest"))
    }

    @Test
    fun `roots are requested once per live session`() {
        assertFalse(FilesModel.shouldRequestFileRoots(sessionActive = false, requestedRoots = false))
        assertTrue(FilesModel.shouldRequestFileRoots(sessionActive = true, requestedRoots = false))
        assertFalse(FilesModel.shouldRequestFileRoots(sessionActive = true, requestedRoots = true))
    }

    @Test
    fun `paths are normalised and walked up`() {
        assertEquals("a/b", FilesModel.normalizePath("\\a\\b/"))
        assertEquals("", FilesModel.normalizePath("/"))
        assertEquals("a", FilesModel.parentPath("a/b"))
        assertEquals("", FilesModel.parentPath("a"))
        assertEquals("", FilesModel.parentPath(""))
        assertEquals("a/", FilesModel.destinationFolderOf("a/b.txt"))
        assertEquals("", FilesModel.destinationFolderOf("b.txt"))
    }

    @Test
    fun `the destination box means a folder or a full path`() {
        val entries = listOf(folderEntry("world"), fileEntry("notes.txt"))
        // Empty: the folder being shown.
        assertEquals("notes.txt", FilesModel.destinationFor("", "", entries, "notes.txt"))
        assertEquals("logs/notes.txt", FilesModel.destinationFor("  ", "logs", entries, "notes.txt"))
        // A trailing slash is a folder.
        assertEquals("archive/notes.txt", FilesModel.destinationFor("archive/", "", entries, "notes.txt"))
        assertEquals("archive/old/notes.txt", FilesModel.destinationFor("archive\\old\\", "", entries, "notes.txt"))
        // A listed folder is a folder; a listed file or anything else is the full path.
        assertEquals("world/notes.txt", FilesModel.destinationFor("world", "", entries, "notes.txt"))
        assertEquals("notes.txt", FilesModel.destinationFor("notes.txt", "", entries, "x"))
        assertEquals("renamed.txt", FilesModel.destinationFor("renamed.txt", "", entries, "notes.txt"))
    }

    @Test
    fun `the breadcrumb has a crumb for the root and each folder`() {
        assertEquals(listOf(Crumb("World", "")), FilesModel.breadcrumbs("World", ""))
        assertEquals(
            listOf(Crumb("World", ""), Crumb("plugins", "plugins"), Crumb("Essentials", "plugins/Essentials")),
            FilesModel.breadcrumbs("World", "plugins/Essentials"),
        )
    }

    @Test
    fun `a deep breadcrumb folds its middle into a crumb that opens the deepest hidden folder`() {
        val deep = FilesModel.breadcrumbs("World", "a/b/c/d/e")
        val folded = FilesModel.collapseCrumbs(deep)
        assertEquals(listOf("World", "...", "d", "e"), folded.map { it.label })
        assertEquals("a/b/c", folded[1].path)
        // Short ones are untouched.
        val short = FilesModel.breadcrumbs("World", "a/b")
        assertEquals(short, FilesModel.collapseCrumbs(short))
        assertEquals(FilesModel.breadcrumbs("World", "a/b/c"), FilesModel.collapseCrumbs(FilesModel.breadcrumbs("World", "a/b/c")))
    }

    @Test
    fun `entries get an icon by kind`() {
        assertEquals("folder", FilesModel.iconFor("directory"))
        assertEquals("link", FilesModel.iconFor("symlink"))
        assertEquals("file", FilesModel.iconFor("file"))
        assertEquals("file", FilesModel.iconFor("other"))
    }

    @Test
    fun `a transfer reads as one line with a progress fraction`() {
        val running = FileTransferView("t", "upload", "a.txt", 512, 2048, 256, "running")
        assertEquals("upload: 512 B / 2.0 KiB 256 B/s running", FilesModel.transferSummary(running))
        assertEquals(0.25f, FilesModel.transferProgress(running))
        assertNull(FilesModel.transferProgress(running.copy(totalBytes = 0)))
        assertEquals(1f, FilesModel.transferProgress(running.copy(transferredBytes = 9999)))
    }

    @Test
    fun `local paths resolve against the game folder unless absolute`() {
        val game = Files.createTempDirectory("venus-files-model")
        try {
            Files.writeString(game.resolve("here.txt"), "x")
            assertEquals(game.resolve("here.txt").toAbsolutePath().normalize(), FilesModel.resolveLocal("here.txt", game))
            assertEquals(game.resolve("sub/../x").toAbsolutePath().normalize(), FilesModel.resolveLocal("sub/../x", game))
            val absolute = game.resolve("here.txt").toAbsolutePath().toString()
            assertEquals(absolute, FilesModel.localPreview(absolute, Path.of("/nowhere")))
            assertNull(FilesModel.resolveLocal("   ", game))
            assertEquals("", FilesModel.localPreview("", game))
            assertTrue(FilesModel.localTargetExists("here.txt", game))
            assertFalse(FilesModel.localTargetExists("missing.txt", game))
            assertFalse(FilesModel.localTargetExists("", game))
        } finally {
            game.toFile().deleteRecursively()
        }
    }

    @Test
    fun `the upload name is the last part of the local path`() {
        assertEquals("a.txt", FilesModel.localFileName("some/dir/a.txt"))
        assertEquals("a.txt", FilesModel.localFileName("a.txt"))
        assertNull(FilesModel.localFileName(""))
        assertNull(FilesModel.localFileName("   "))
    }

    @Test
    fun `root modes read plainly`() {
        assertEquals("Folder missing", FilesModel.rootModeLabel(available = false, writable = true))
        assertEquals("Writable", FilesModel.rootModeLabel(available = true, writable = true))
        assertEquals("Read-only", FilesModel.rootModeLabel(available = true, writable = false))
    }
}
