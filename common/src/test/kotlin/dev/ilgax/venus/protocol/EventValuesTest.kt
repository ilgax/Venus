package dev.ilgax.venus.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventValuesTest {
    private val values = mapOf("player" to "Steve", "online" to "3", "player.coins" to "007", "rate" to " 1,5 ", "word" to "abc")

    private fun fill(
        text: String,
        random: (Int, Int) -> Int = { _, high -> high },
    ) = EventValues.fill(text, values::get, random)

    @Test
    fun `names are replaced and unknown ones left as typed`() {
        assertEquals("hi Steve {nobody} {Player} {}", fill("hi {player} {nobody} {Player} {}"))
        assertEquals("{Steve}", fill("{{player}}"))
        assertEquals("007", fill("{player.coins}"))
    }

    @Test
    fun `maths is worked out`() {
        assertEquals("7", fill("{1 + 2 * 3}"))
        assertEquals("9", fill("{(1 + 2) * 3}"))
        assertEquals("-2", fill("{-online + 1}"))
        assertEquals("1", fill("{online % 2}"))
        assertEquals("2.5", fill("{1,5 + 1}"))
        assertEquals("4.5", fill("{rate * online}"))
        assertEquals("8", fill("{ player.coins+1 }"))
        assertEquals("1", fill("{word + nobody + 1}"))
        assertEquals("0 0", fill("{online / 0} {online % 0}"))
    }

    @Test
    fun `functions take their arguments`() {
        assertEquals("3 2 3 4", fill("{round(2,5)} {floor(2.7)} {ceil(2.2)} {abs(1 - 5)}"))
        assertEquals("1 10", fill("{min(1,10)} {max(1, 10)}"))
        assertEquals("2.5", fill("{min(abs(2.5), 3)}"))
        assertEquals("10", fill("{random(10, 1)}"))
        assertEquals("1", fill("{random(1,10)}") { low, _ -> low })
        assertEquals("3", fill("{random(0.6, 2.5)}"))
    }

    @Test
    fun `what isn't an expression is left as typed`() {
        val long = "{" + List(33) { "1" }.joinToString("+") + "}"
        for (text in listOf("{1 +}", "{2 3}", "{sqrt(4)}", "{min(1)}", "{Count:1}", "{\"text\":\"a\"}", long)) {
            assertEquals(text, fill(text))
            assertFalse(EventValues.hasExpression(text), text)
        }
        assertEquals("32", fill("{" + List(32) { "1" }.joinToString("+") + "}"))
        assertTrue(EventValues.hasExpression("say {online + 1}"))
        assertFalse(EventValues.hasExpression("say {online}"))
    }

    @Test
    fun `comparisons use numbers when both sides are numbers`() {
        assertTrue(EventValues.compare("10", ">", "9"))
        assertTrue(EventValues.compare("1,0", "=", "1"))
        assertTrue(EventValues.compare("Steve", "=", "steve"))
        assertTrue(EventValues.compare("Steve", "contains", "TEV"))
        assertFalse(EventValues.compare("a", "?", "a"))
    }

    @Test
    fun `conditions can be inverted and joined`() {
        val yes = EventCondition(left = "1", right = "1")
        val no = EventCondition(left = "1", right = "2")

        fun holds(condition: EventCondition) = EventValues.holds(condition, { it }, { false }, { 0.0 })

        assertFalse(holds(yes.copy(not = true)))
        assertTrue(holds(no.copy(not = true)))
        assertTrue(holds(yes.copy(more = listOf(yes, yes))))
        assertFalse(holds(yes.copy(more = listOf(yes, no))))
        assertTrue(holds(no.copy(join = EVENT_JOIN_OR, more = listOf(no, yes))))
        assertFalse(holds(no.copy(join = EVENT_JOIN_OR, more = listOf(no))))
        assertTrue(holds(yes.copy(more = listOf(no.copy(not = true)))))
    }
}
