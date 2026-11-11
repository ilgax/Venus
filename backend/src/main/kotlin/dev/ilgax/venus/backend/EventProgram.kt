package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition

/**
 * A rule's blocks turned into a flat list a run steps through, so a run can stop at a wait (or a
 * backup, profile or script) and pick up again at the same place: if blocks become a branch that jumps
 * over the blocks it doesn't run, repeat blocks a loop head and a jump back.
 */
internal class EventProgram private constructor(
    val ops: List<Op>,
    /** Every block, if and repeat blocks included. */
    val blocks: Int,
) {
    sealed interface Op {
        /** The block's number, counted depth first from 1 as the editor shows them. */
        val number: Int
    }

    /** Does one block that isn't an if or a repeat. */
    class Do(
        val action: EventAction,
        override val number: Int,
    ) : Op

    /** Goes on when [condition] holds, otherwise jumps to [elseAt]. */
    class Branch(
        val condition: EventCondition,
        override val number: Int,
    ) : Op {
        var elseAt = 0
    }

    /** Jumps to [to] (from the end of an if's blocks past its else). */
    class Jump(
        override val number: Int,
    ) : Op {
        var to = 0
    }

    /** Starts a repeat: its counter gets [times], and it jumps to [endAt] when there's nothing to repeat. */
    class Loop(
        val times: Int,
        override val number: Int,
    ) : Op {
        var endAt = 0
    }

    /** The end of a repeat's blocks: back to the [Loop] at [loopAt] while it has turns left. */
    class Next(
        val loopAt: Int,
        override val number: Int,
    ) : Op

    companion object {
        fun compile(actions: List<EventAction>): EventProgram {
            val ops = mutableListOf<Op>()
            var number = 0

            fun emit(blocks: List<EventAction>) {
                for (action in blocks) {
                    number++
                    val own = number
                    when (action.kind) {
                        EVENT_ACTION_IF -> {
                            val branch = Branch(action.condition ?: EventCondition(), own)
                            ops += branch
                            emit(action.body)
                            if (action.otherwise.isEmpty()) {
                                branch.elseAt = ops.size
                            } else {
                                val jump = Jump(own)
                                ops += jump
                                branch.elseAt = ops.size
                                emit(action.otherwise)
                                jump.to = ops.size
                            }
                        }
                        EVENT_ACTION_REPEAT -> {
                            val loopAt = ops.size
                            val loop = Loop(action.times, own)
                            ops += loop
                            emit(action.body)
                            ops += Next(loopAt, own)
                            loop.endAt = ops.size
                        }
                        else -> ops += Do(action, own)
                    }
                }
            }
            emit(actions)
            return EventProgram(ops, number)
        }

        /**
         * Whether [condition] holds, with its sides already filled in by [fill]. [isOperator] answers
         * "is this player an operator"; [random] gives a number from 0 (inclusive) to 100 (exclusive).
         */
        fun holds(
            condition: EventCondition,
            fill: (String) -> String,
            isOperator: (String) -> Boolean,
            random: () -> Double,
        ): Boolean =
            when (condition.kind) {
                EVENT_CONDITION_COMPARE -> compare(fill(condition.left).trim(), condition.op, fill(condition.right).trim())
                EVENT_CONDITION_OP -> fill(condition.left).trim().let { it.isNotEmpty() && isOperator(it) }
                EVENT_CONDITION_CHANCE -> random() < (condition.right.trim().toDoubleOrNull() ?: 0.0)
                else -> false
            }

        /** Numbers compare as numbers when both sides are numbers; anything else compares as text, ignoring case. */
        fun compare(
            left: String,
            op: String,
            right: String,
        ): Boolean {
            val a = left.replace(',', '.').toDoubleOrNull()
            val b = right.replace(',', '.').toDoubleOrNull()
            val order =
                if (a != null && b != null) {
                    a.compareTo(b)
                } else {
                    left.compareTo(right, ignoreCase = true)
                }
            return when (op) {
                "=" -> order == 0
                "!=" -> order != 0
                ">" -> order > 0
                "<" -> order < 0
                ">=" -> order >= 0
                "<=" -> order <= 0
                "contains" -> left.contains(right, ignoreCase = true)
                else -> false
            }
        }

        /** A number as a variable holds it: whole numbers without ".0". */
        fun formatNumber(value: Double): String =
            if (value % 1.0 == 0.0 && kotlin.math.abs(value) < 1e15) value.toLong().toString() else value.toString()
    }
}
