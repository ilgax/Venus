package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.render.font.ConsoleFace
import dev.ilgax.venus.client.ui.render.font.FontDownloads
import dev.ilgax.venus.client.ui.render.font.UiFace
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FontSettingsPopupTest : UiTestFixture() {
    @AfterTest
    fun reset() {
        VenusEffects.resetForTest()
        FontDownloads.resetForTest()
    }

    @Test
    fun `every face gets a row and picking one uses it`() {
        val dir = createTempDirectory("venus-font-popup")
        UiRuntime.gameDirectoryProvider = { dir }
        val popup = FontSettingsPopup()
        val (w, h) = popup.size(600, 400)
        popup.layout(Bounds(0, 0, w, h))
        popup.render(graphics, font, -1, -1, 0f)

        val rows = popup.consoleRowsForTest()
        val uiRows = popup.uiRowsForTest()
        assertEquals(ConsoleFace.entries.size, rows.size)
        assertEquals(UiFace.entries.size, uiRows.size)
        assertTrue((rows + uiRows).all { it.bottom <= h }, "rows inside the popup")
        assertTrue(uiRows.first().right < rows.first().x, "interface faces on the left, console faces on the right")
        // Only Neon ships in the jar; the other Monaspace families start out missing.
        assertEquals(FontDownloads.State.Missing, FontDownloads.state(ConsoleFace.ARGON))
        assertEquals(FontDownloads.State.Ready, FontDownloads.state(ConsoleFace.NEON))

        val minecraft = rows[ConsoleFace.MINECRAFT.ordinal]
        assertTrue(popup.mouseClicked(minecraft.centerX, minecraft.centerY))
        assertEquals(ConsoleFace.MINECRAFT, VenusEffects.consoleFont)

        VenusEffects.setFonts(false)
        val mona = uiRows[UiFace.MONA_SANS.ordinal]
        assertTrue(popup.mouseClicked(mona.centerX, mona.centerY))
        assertEquals(UiFace.MONA_SANS, VenusEffects.uiFont)
        assertTrue(VenusEffects.fonts, "picking an interface face turns Venus fonts on")
        assertFalse(popup.mouseClicked(-10, -10))
    }
}
