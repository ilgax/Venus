package dev.ilgax.venus.client.ui.page.files

import kotlin.test.Test
import kotlin.test.assertEquals

class FilesDropTest {
    @Test
    fun `a file the editor can't open says why`() {
        assertEquals(
            "world.zip is ${FilesModel.formatBytes(
                3L shl 20,
            )}, and the editor opens files up to 1 MiB. Download it to open it on this computer.",
            FilesModel.cannotOpenReason("world.zip", 3L shl 20),
        )
        assertEquals(
            "icon.png isn't a text file, so the editor can't show it. Download it to open it on this computer.",
            FilesModel.cannotOpenReason("icon.png", 2048),
        )
    }

    @Test
    fun `dropped files say how many go where`() {
        assertEquals("1 file to plugins", FilesModel.dropSummary(1, "plugins"))
        assertEquals("3 files to the top folder", FilesModel.dropSummary(3, ""))
    }
}
