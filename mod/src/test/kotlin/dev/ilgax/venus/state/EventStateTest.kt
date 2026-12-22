package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventBlocksPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.EventTrigger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventStateTest {
    @AfterTest
    fun reset() = EventState.reset()

    private fun rule(id: String) =
        EventRule(id, "Rule $id", true, EventTrigger("player_join"), listOf(EventAction(EVENT_ACTION_COMMAND, "say hi")))

    @Test
    fun `rule pages are collected until the last one`() {
        EventState.beginRules("r1")
        val next =
            EventState.updateRules(
                EventRulesPacket(
                    "event_rules",
                    "r1",
                    0,
                    3,
                    listOf(rule("a"), rule("b")),
                    2,
                    problems =
                        mapOf(
                            "a" to "x",
                        ),
                ),
            )
        assertEquals(2, next)
        assertTrue(EventState.rules.rules.isEmpty())
        assertNull(EventState.updateRules(EventRulesPacket("event_rules", "r1", 2, 3, listOf(rule("c")), webhooks = listOf("staff"))))
        assertEquals(listOf("a", "b", "c"), EventState.rules.rules.map { it.id })
        assertEquals(mapOf("a" to "x"), EventState.rules.problems)
        assertEquals(listOf("staff"), EventState.rules.webhooks)
        assertTrue(EventState.rules.loaded)
    }

    @Test
    fun `stale answers and errors go where they belong`() {
        EventState.beginRules("r1")
        EventState.beginRules("r2")
        assertNull(EventState.updateRules(EventRulesPacket("event_rules", "r1", 0, 1, listOf(rule("a")))))
        assertTrue(EventState.rules.rules.isEmpty())
        EventState.beginHistory("h1")
        EventState.updateError("h1", "nope")
        assertEquals("nope", EventState.history.error)
        EventState.updateHistory(EventHistoryPacket("event_history", "h1", emptyList()))
        assertTrue(EventState.history.loaded)
        EventState.updateError("save-1", "bad")
        assertEquals("bad", EventState.result?.message)
    }

    @Test
    fun `limits and the web server come with the rules, and own blocks are paged`() {
        EventState.beginRules("r1")
        EventState.updateRules(EventRulesPacket("event_rules", "r1", 0, 0, emptyList()))
        assertEquals(EventLimits.LEGACY, EventState.rules.limits)
        EventState.updateRules(EventRulesPacket("event_rules", "r1", 0, 0, emptyList(), limits = EventLimits(), web = true))
        assertEquals(EventLimits(), EventState.rules.limits)
        assertTrue(EventState.rules.web)

        fun block(id: String) = EventBlockDef(id, "Block $id")
        EventState.beginBlocks("b1")
        assertEquals(1, EventState.updateBlocks(EventBlocksPacket("event_blocks", "b1", 0, 2, listOf(block("a")), 1)))
        assertNull(EventState.updateBlocks(EventBlocksPacket("event_blocks", "old", 1, 2, listOf(block("x")))))
        assertNull(
            EventState.updateBlocks(EventBlocksPacket("event_blocks", "b1", 1, 2, listOf(block("b")), problems = mapOf("b" to "no"))),
        )
        assertEquals(listOf("a", "b"), EventState.blocks.blocks.map { it.id })
        assertEquals(mapOf("b" to "no"), EventState.blocks.problems)
        EventState.beginBlocks("b2")
        EventState.updateError("b2", "nope")
        assertEquals("nope", EventState.blocks.error)
    }
}
