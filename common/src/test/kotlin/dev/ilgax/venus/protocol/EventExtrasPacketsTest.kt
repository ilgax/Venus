package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventExtrasPacketsTest {
    private val command = EventAction(EVENT_ACTION_COMMAND, "say hi")

    private fun problem(
        vararg actions: EventAction,
        trigger: EventTrigger = EventTrigger(EVENT_TRIGGER_SERVER_START),
        limits: EventLimits = EventLimits(),
    ) = eventRuleProblem(EventRule("", "Rule", true, trigger, actions.toList()), null, limits = limits)

    @Test
    fun `limits default, coerce and keep the legacy values`() {
        assertEquals(EventLimits(32, 4, 3, 100, 2000, 64), EventLimits.LEGACY)
        assertEquals(EventLimits.HARD, EventLimits(999, 999, 999, 999_999, 999_999, 999).coerced())
        assertEquals(EventLimits(1, 1, 1, 1, 1, 1), EventLimits(0, -1, 0, 0, 0, 0).coerced())
        val many = Array(40) { command }
        assertNull(problem(*many))
        assertNotNull(problem(*many, limits = EventLimits.LEGACY))
    }

    @Test
    fun `value fields need a tag`() {
        assertNull(problem(EventAction(EVENT_ACTION_WAIT, secondsValue = "{n}"), command))
        assertNotNull(problem(EventAction(EVENT_ACTION_WAIT, secondsValue = "5"), command))
        assertNull(problem(EventAction(EVENT_ACTION_REPEAT, timesValue = "{n}", body = listOf(command))))
        val chance = EventCondition(EVENT_CONDITION_CHANCE, right = "{n}")
        assertNull(problem(EventAction(EVENT_ACTION_IF, condition = chance, body = listOf(command))))
    }

    @Test
    fun `new triggers are checked`() {
        val check = { trigger: EventTrigger -> problem(command, trigger = trigger) }
        assertNull(check(EventTrigger(EVENT_TRIGGER_AREA_ENTER, area = EventArea("overworld", 0, 0, 0, 1, 1, 1))))
        assertNotNull(check(EventTrigger(EVENT_TRIGGER_AREA_ENTER)))
        assertNull(check(EventTrigger(EVENT_TRIGGER_COMMAND, text = "kit-2")))
        assertNotNull(check(EventTrigger(EVENT_TRIGGER_COMMAND, text = "Kit")))
        assertNotNull(check(EventTrigger(EVENT_TRIGGER_VARIABLE_CHANGE, text = "1x")))
        assertNotNull(check(EventTrigger(EVENT_TRIGGER_WEB_REQUEST, text = "a b")))
    }

    @Test
    fun `extras are recognized and old json reads with defaults`() {
        assertFalse(usesEventExtras(listOf(command, EventAction(EVENT_ACTION_COMMAND, "{player.x} {random(1, 2)}"))))
        assertTrue(usesEventExtras(listOf(EventAction(EVENT_ACTION_COMMAND, "{event.block}"))))
        assertTrue(usesEventExtras(listOf(EventAction(EVENT_ACTION_COMMAND, "{count(rewards)}"))))
        assertTrue(usesEventExtras(listOf(EventAction(EVENT_ACTION_GIVE))))
        assertTrue(usesEventExtras(listOf(command), EventTrigger(EVENT_TRIGGER_PLAYER_DEATH)))
        assertTrue(VenusProtocol.EVENT_EXTRAS in VenusProtocol.CAPABILITIES)
        val old = Json.decodeFromString(EventAction.serializer(), """{"kind":"wait","seconds":2}""")
        assertEquals(EventAction(EVENT_ACTION_WAIT, seconds = 2), old)
    }

    @Test
    fun `list functions give text alone and numbers in maths`() {
        val lists = mapOf("a" to listOf("3", "x"))
        val fill = { text: String -> EventValues.fill(text, { null }, { from, _ -> from }, lists::get) }
        assertEquals("2 3 x 3 3, x", fill("{count(a)} {item(a, 1)} {item(a, count(a))} {pick(a)} {all(a)}"))
        assertEquals("4  0 {count}", fill("{item(a, 1) + 1} {item(b, 1)} {count(b)} {count}"))
        assertEquals("||", fill("{event.x}|{who.x}|{input.y}"))
    }
}
