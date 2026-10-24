package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.CONFIG_KIND_INTEGER
import dev.ilgax.venus.protocol.ConfigContentPacket
import dev.ilgax.venus.protocol.ConfigValue
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ConfigStateTest {
    @AfterTest
    fun reset() = ConfigState.reset()

    private fun value(n: Int) = ConfigValue(listOf("key-$n"), CONFIG_KIND_INTEGER, "$n")

    private fun page(
        requestId: String,
        offset: Int,
        count: Int,
        next: Int?,
        modifiedAt: Long = 7,
    ) = ConfigContentPacket("config_content", requestId, "a.yml", modifiedAt, (offset until offset + count).map(::value), offset, 5, next)

    @Test
    fun `pages gather into one file`() {
        ConfigState.beginContent("a.yml", "r1", 0)
        ConfigState.updateContent(page("r1", 0, 3, 3))
        assertFalse(ConfigState.content.complete)
        assertEquals(3, ConfigState.content.next)
        ConfigState.beginContent("a.yml", "r2", 3)
        // An old answer is ignored.
        ConfigState.updateContent(page("r1", 0, 3, 3))
        ConfigState.updateContent(page("r2", 3, 2, null))
        assertTrue(ConfigState.content.complete)
        assertEquals((0 until 5).map { "key-$it" }, ConfigState.content.values.map { it.path.single() })
    }

    @Test
    fun `a file that changes between pages asks for a reload`() {
        ConfigState.beginContent("a.yml", "r1", 0)
        ConfigState.updateContent(page("r1", 0, 3, 3))
        ConfigState.beginContent("a.yml", "r2", 3)
        ConfigState.updateContent(page("r2", 3, 2, null, modifiedAt = 8))
        assertTrue(ConfigState.content.complete)
        assertNotNull(ConfigState.content.problem)
    }
}
