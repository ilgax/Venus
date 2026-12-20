package dev.ilgax.venus.client.ui.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuickJumpTest {
    private val ran = mutableListOf<String>()

    private fun entry(
        label: String,
        kind: String = "Page",
    ) = QuickJump.Entry(label, kind) { ran += label }

    private val jump =
        QuickJump(
            listOf(
                entry("Dashboard"),
                entry("Players"),
                entry("Backups"),
                entry("Server Settings"),
                entry("Alice", "Player"),
                entry("Back up now", "Action"),
            ),
        )

    @Test
    fun `typing narrows the list and puts the best match first`() {
        jump.type("ba")
        assertEquals(listOf("Backups", "Back up now", "Dashboard"), jump.matches.map { it.label })
        jump.type("ck")
        assertEquals(listOf("Backups", "Back up now"), jump.matches.map { it.label })
        jump.backspace()
        jump.backspace()
        jump.backspace()
        jump.backspace()
        assertEquals(6, jump.matches.size)
    }

    @Test
    fun `a word inside a label beats letters spread through one`() {
        jump.type("set")
        assertEquals("Server Settings", jump.matches.first().label)
        assertTrue(QuickJump.score("Server Settings", "set")!! > QuickJump.score("Players", "pas")!!)
        assertNull(QuickJump.score("Players", "xyz"))
    }

    @Test
    fun `arrows pick a line, round from the end, and typing picks the first again`() {
        jump.move(-1)
        assertEquals("Back up now", jump.chosen()?.label)
        jump.move(1)
        assertEquals("Dashboard", jump.chosen()?.label)
        jump.pick(4)
        assertEquals("Alice", jump.chosen()?.label)
        jump.type("p")
        assertEquals(0, jump.selected)
        jump.chosen()?.run?.invoke()
        assertEquals(listOf("Players"), ran)
    }

    @Test
    fun `nothing is chosen when nothing matches`() {
        jump.type("zzz")
        assertTrue(jump.matches.isEmpty())
        assertNull(jump.chosen())
        jump.move(1)
    }

    @Test
    fun `a dot comes back only for a new problem`() {
        val one = PageAttention.rulesNeed(setOf("a"))!!
        assertEquals("A rule has a problem", one.reason)
        assertEquals("2 rules have problems", PageAttention.rulesNeed(setOf("b", "a"))!!.reason)
        assertTrue(one.key != PageAttention.rulesNeed(setOf("a", "b"))!!.key)
        assertNull(PageAttention.rulesNeed(emptySet()))
        assertEquals("Restart to apply 1 change", PageAttention.restartReason(1))
    }
}
