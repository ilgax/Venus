package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventPacketsTest {
    private val command = EventAction(EVENT_ACTION_COMMAND, "say hi")
    private val test = EventCondition(left = "{online}", right = "1")

    private fun problem(vararg actions: EventAction) =
        eventRuleProblem(EventRule("", "Rule", true, EventTrigger(EVENT_TRIGGER_SERVER_START), actions.toList()), null)

    private fun ifBlock(condition: EventCondition) = EventAction(EVENT_ACTION_IF, condition = condition, body = listOf(command))

    @Test
    fun `old conditions read with the new fields defaulted`() {
        val read = Json.decodeFromString(EventCondition.serializer(), """{"left":"1","op":"=","right":"1"}""")

        assertFalse(read.not)
        assertEquals(EVENT_JOIN_AND, read.join)
        assertTrue(read.more.isEmpty())
    }

    @Test
    fun `the new loops are validated`() {
        assertNull(problem(EventAction(EVENT_ACTION_EACH_PLAYER, body = listOf(command))))
        assertNull(problem(EventAction(EVENT_ACTION_UNTIL, condition = test, body = listOf(command))))
        assertEquals("Block 1: pick a condition.", problem(EventAction(EVENT_ACTION_UNTIL, body = listOf(command))))
        assertNotNull(problem(EventAction(EVENT_ACTION_EACH_PLAYER)))
    }

    @Test
    fun `joined conditions are validated`() {
        assertNull(problem(ifBlock(test.copy(join = EVENT_JOIN_OR, more = listOf(test, test.copy(not = true))))))
        assertNotNull(problem(ifBlock(test.copy(join = "xor"))))
        assertNotNull(problem(ifBlock(test.copy(more = listOf(test, test, test)))))
        assertNotNull(problem(ifBlock(test.copy(more = listOf(test.copy(more = listOf(test)))))))
        assertNotNull(problem(ifBlock(test.copy(more = listOf(test.copy(join = EVENT_JOIN_OR))))))
        assertNotNull(problem(ifBlock(test.copy(more = listOf(test.copy(left = ""))))))
    }

    @Test
    fun `only the new features count as event logic`() {
        assertFalse(usesEventLogic(listOf(command, ifBlock(test), EventAction(EVENT_ACTION_COMMAND, "data {Count:1} {player}"))))
        assertTrue(usesEventLogic(listOf(EventAction(EVENT_ACTION_EACH_PLAYER))))
        assertTrue(usesEventLogic(listOf(ifBlock(test.copy(not = true)))))
        assertTrue(usesEventLogic(listOf(ifBlock(test.copy(join = EVENT_JOIN_OR)))))
        assertTrue(usesEventLogic(listOf(ifBlock(test.copy(more = listOf(test))))))
        assertTrue(usesEventLogic(listOf(ifBlock(test.copy(right = "{online + 1}")))))
        val nested = EventAction(EVENT_ACTION_REPEAT, times = 1, body = listOf(EventAction(EVENT_ACTION_COMMAND, "say {1+1}")))
        assertTrue(usesEventLogic(listOf(nested)))
    }
}
