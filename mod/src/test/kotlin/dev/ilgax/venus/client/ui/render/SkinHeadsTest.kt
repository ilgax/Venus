package dev.ilgax.venus.client.ui.render

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkinHeadsTest {
    @Test
    fun `only real ids are players and only Mojang accounts are looked up`() {
        val id = UUID.randomUUID()
        assertEquals(id, SkinHeads.parse(id.toString()))
        assertNull(SkinHeads.parse("sodium"))
        assertTrue(SkinHeads.lookedUp(id))
        assertFalse(SkinHeads.lookedUp(UUID.nameUUIDFromBytes("OfflinePlayer:Steve".toByteArray())))
    }
}
