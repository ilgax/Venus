package dev.ilgax.venus.client.ui.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AccessNeedTest {
    @Test
    fun `waiting access requests light the Access dot`() {
        assertNull(PageAttention.accessNeed(emptyList()))
        assertEquals("Someone asks to use Venus", PageAttention.accessNeed(listOf("a"))?.reason)
        assertEquals("2 people ask to use Venus", PageAttention.accessNeed(listOf("a", "b"))?.reason)
    }
}
