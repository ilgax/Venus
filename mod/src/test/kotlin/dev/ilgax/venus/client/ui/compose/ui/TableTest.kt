package dev.ilgax.venus.client.ui.compose.ui

import dev.ilgax.venus.client.ui.compose.runtime.Keys
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TableTest {
    private val name = SortColumn("name", "Name")
    private val size = SortColumn("size", "Size", startAscending = false)

    @Test
    fun `a header click flips its own column and starts another its own way`() {
        val byName = TableSort("name", true)
        assertEquals(TableSort("name", false), byName.toggled(name))
        assertEquals(TableSort("size", false), byName.toggled(size))
        assertEquals("Name ▲", byName.label(name))
        assertEquals("Size", byName.label(size))
        assertEquals("Name ▼", byName.toggled(name).label(name))
    }

    @Test
    fun `a plain click is not a pick and clears one`() {
        val pick = RowSelection<String>()
        val rows = listOf("a", "b", "c", "d")
        assertTrue(pick.click("b", Keys.MOD_CONTROL, rows))
        assertFalse(pick.click("c", 0, rows))
        assertTrue(pick.isEmpty)
    }

    @Test
    fun `ctrl toggles a row and shift picks the run from the last one`() {
        val pick = RowSelection<String>()
        val rows = listOf("a", "b", "c", "d", "e")
        pick.click("b", Keys.MOD_CONTROL, rows)
        pick.click("d", Keys.MOD_SHIFT, rows)
        assertEquals(setOf("b", "c", "d"), pick.selected)
        pick.click("c", Keys.MOD_CONTROL, rows)
        assertEquals(setOf("b", "d"), pick.selected)
        // Ctrl+Shift adds the run to what is already picked.
        pick.click("e", Keys.MOD_CONTROL or Keys.MOD_SHIFT, rows)
        assertEquals(setOf("b", "c", "d", "e"), pick.selected)
        pick.retain(listOf("b", "e"))
        assertEquals(setOf("b", "e"), pick.selected)
    }
}
