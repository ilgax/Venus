package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_JOIN_OR
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.MAX_EVENT_REPEAT
import dev.ilgax.venus.protocol.MAX_EVENT_RUN_STEPS
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EventTestRunTest {
    /** A random whose percentages are all [percent]. */
    private class Fixed(
        private val percent: Double,
    ) : Random() {
        override fun nextBits(bitCount: Int): Int = 0

        override fun nextDouble(until: Double): Double = percent

        override fun nextLong(
            from: Long,
            until: Long,
        ): Long = until - 1
    }

    private fun run(
        vararg actions: EventAction,
        samples: EventTestSamples = EventTestSamples(),
        random: Random = Fixed(50.0),
    ) = EventTestRun(samples, "Greeter", "03:00", random).run(actions.toList())

    private fun EventTestResult.texts() = lines.map { "  ".repeat(it.depth) + it.text }

    private fun say(text: String) = EventAction(EVENT_ACTION_BROADCAST, text)

    private fun compare(
        left: String,
        op: String,
        right: String,
        not: Boolean = false,
    ) = EventCondition(EVENT_CONDITION_COMPARE, left, op, right, not)

    private fun given(
        condition: EventCondition,
        vararg body: EventAction,
        otherwise: List<EventAction> = emptyList(),
    ) = EventAction(EVENT_ACTION_IF, condition = condition, body = body.toList(), otherwise = otherwise)

    @Test
    fun `steps are listed with their texts filled in and nothing done`() {
        val result =
            run(
                say("Hi {player} at {time} from {rule}: {message} {Nothing}"),
                EventAction(EVENT_ACTION_COMMAND, "/give {player} {online + 1}"),
                EventAction(EVENT_ACTION_TELL, "{random(1, 6)}", target = "{player}"),
                EventAction(EVENT_ACTION_WAIT, seconds = 60),
                EventAction(EVENT_ACTION_SCRIPT, "\"a {player}\" {tps}", script = "greet"),
                EventAction(EVENT_ACTION_BACKUP),
            )
        assertEquals(
            listOf(
                "Say to everyone: Hi Steve at 03:00 from Greeter: hello {Nothing}",
                "Run /give Steve 4",
                "Tell Steve: 6",
                "Wait ${EventsModel.formatSeconds(60)}, skipped",
                "Run the script greet with a Steve, 19.8",
                "Make a backup",
            ),
            result.texts(),
        )
    }

    @Test
    fun `an if goes one way and only what ran is counted`() {
        val rule = given(compare("{online}", ">", "5"), say("busy"), otherwise = listOf(say("quiet")))
        val no = run(rule)
        assertEquals(listOf("If {online} > 5: no", "  Say to everyone: quiet"), no.texts())
        assertEquals(mapOf(1 to 1, 3 to 1), no.counts)
        val yes = run(rule, samples = EventTestSamples(online = "9"))
        assertEquals(listOf("If {online} > 5: yes", "  Say to everyone: busy"), yes.texts())
        assertEquals(mapOf(1 to 1, 2 to 1), yes.counts)
    }

    @Test
    fun `not, and, or and operators are judged like the server`() {
        val op = EventCondition(EVENT_CONDITION_OP, "{player}")
        val few = compare("{online}", "<", "2", not = true)
        val both = op.copy(more = listOf(few))
        assertEquals("If {player} is an operator and not {online} < 2: no", run(given(both)).texts().single())
        val either = op.copy(join = EVENT_JOIN_OR, more = listOf(few))
        assertEquals("If {player} is an operator or not {online} < 2: yes", run(given(either)).texts().single())
        assertTrue(run(given(both), samples = EventTestSamples(isOp = true)).texts().single().endsWith(": yes"))
    }

    @Test
    fun `a chance says whether it came up`() {
        val rule = given(EventCondition(EVENT_CONDITION_CHANCE, right = "25"), say("lucky"))
        assertEquals("If 25% chance: yes (chance: came up)", run(rule, random = Fixed(10.0)).texts().first())
        assertEquals(listOf("If 25% chance: no (chance: didn't)"), run(rule, random = Fixed(90.0)).texts())
    }

    @Test
    fun `repeat runs its blocks each turn`() {
        val result = run(EventAction(EVENT_ACTION_REPEAT, times = 2, body = listOf(say("x"))))
        assertEquals(
            listOf("Repeat 2 times", "  Turn 1", "    Say to everyone: x", "  Turn 2", "    Say to everyone: x"),
            result.texts(),
        )
        assertEquals(mapOf(1 to 1, 2 to 2), result.counts)
    }

    @Test
    fun `each player sets the player, the sample one first, and puts it back`() {
        val each = EventAction(EVENT_ACTION_EACH_PLAYER, body = listOf(say("{player}")))
        val result = run(each, say("after {player}"))
        assertEquals(
            listOf("Steve", "Alex", "Sam").map { "    Say to everyone: $it" },
            result.texts().filter { it.startsWith("    ") },
        )
        assertEquals("Say to everyone: after Steve", result.texts().last())
        assertEquals(3, result.counts[2])
        assertEquals(10, run(each, samples = EventTestSamples(online = "40")).counts[2])
        assertEquals("For each online player: nobody is online", run(each, samples = EventTestSamples(online = "0")).texts().single())
    }

    @Test
    fun `set and change keep variables, one per player where asked`() {
        val change = EventAction(EVENT_ACTION_CHANGE, "2", variable = "player.coins")
        val result =
            run(
                say("[{coins}]"),
                EventAction(EVENT_ACTION_SET, "5", variable = "coins"),
                EventAction(EVENT_ACTION_CHANGE, "1", variable = "coins"),
                EventAction(EVENT_ACTION_EACH_PLAYER, body = listOf(change, change, say("{player.coins} {coins}"))),
            )
        assertEquals("Say to everyone: []", result.texts().first())
        assertTrue("Add 1 to {coins}: now 6" in result.texts())
        assertEquals(3, result.texts().count { it.trim() == "Say to everyone: 4 6" })
    }

    @Test
    fun `until stops when it holds, or at the turn cap`() {
        val until =
            EventAction(
                EVENT_ACTION_UNTIL,
                condition = compare("{coins}", ">=", "2"),
                body = listOf(EventAction(EVENT_ACTION_CHANGE, "1", variable = "coins")),
            )
        val result = run(until)
        assertEquals("Repeat until {coins} >= 2: yes", result.texts().last())
        assertEquals(mapOf(1 to 1, 2 to 2), result.counts)
        val never = until.copy(condition = compare("1", "=", "2"))
        val capped = run(never)
        assertEquals(MAX_EVENT_REPEAT, capped.counts[2])
        assertEquals("Stopped after $MAX_EVENT_REPEAT turns", capped.texts().last())
    }

    @Test
    fun `stop ends the run from inside blocks`() {
        val inner = EventAction(EVENT_ACTION_REPEAT, times = 3, body = listOf(EventAction(EVENT_ACTION_STOP)))
        val result = run(inner, say("never"))
        assertEquals("Stop here", result.texts().last().trim())
        assertEquals(mapOf(1 to 1, 2 to 1), result.counts)
    }

    @Test
    fun `a run is cut off after the server's step cap`() {
        fun times(body: EventAction) = EventAction(EVENT_ACTION_REPEAT, times = 100, body = listOf(body))
        val result = run(times(times(say("x"))), say("never"))
        assertEquals("Stopped after $MAX_EVENT_RUN_STEPS blocks: check the repeat blocks.", result.lines.last().text)
        assertTrue(result.counts.values.sum() <= MAX_EVENT_RUN_STEPS)
        assertTrue(4 !in result.counts)
    }
}
