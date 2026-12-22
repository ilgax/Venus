package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_CALL
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_ITEM
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition

/**
 * A rule's blocks turned into a flat list a run steps through, so a run can stop at a wait (or a
 * backup, profile or script) and pick up again at the same place: if blocks become a branch that jumps
 * over the blocks it doesn't run, loop blocks a loop head and a jump back. A call runs another program,
 * that of one of the server's own blocks.
 */
internal class EventProgram private constructor(
    val ops: List<Op>,
    /** Every block, if and loop blocks included. */
    val blocks: Int,
) {
    sealed interface Op {
        /** The block's number, counted depth first from 1 as the editor shows them. */
        val number: Int
    }

    /** Does one block that isn't an if or a loop. */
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

    /**
     * Starts a repeat: its counter gets [times], or what [timesValue] gives when it isn't empty, and it jumps
     * to [endAt] when there's nothing to repeat.
     */
    class Loop(
        val times: Int,
        val timesValue: String,
        override val number: Int,
    ) : Op {
        var endAt = 0
    }

    /** The end of a repeat's blocks: back to the [Loop] at [loopAt] while it has turns left. */
    class Next(
        val loopAt: Int,
        override val number: Int,
    ) : Op

    /** Starts a loop over the online players, jumping to [endAt] when there are none. */
    class EachStart(
        override val number: Int,
    ) : Op {
        var endAt = 0
    }

    /** The end of a for-each-player's blocks: on to the next player of the [EachStart] at [startAt]. */
    class EachNext(
        val startAt: Int,
        override val number: Int,
    ) : Op

    /** Runs one of the server's own blocks. */
    class Call(
        val action: EventAction,
        override val number: Int,
    ) : Op

    /** Starts a loop over the items of [list], jumping to [endAt] when it has none. */
    class ItemStart(
        val list: String,
        override val number: Int,
    ) : Op {
        var endAt = 0
    }

    /** The end of a for-each-item's blocks: on to the next item of the [ItemStart] at [startAt]. */
    class ItemNext(
        val startAt: Int,
        override val number: Int,
    ) : Op

    /** The head of a repeat-until: jumps to [endAt] when [condition] holds or it ran out of turns. */
    class Until(
        val condition: EventCondition,
        override val number: Int,
    ) : Op {
        var endAt = 0
    }

    /** The end of a repeat-until's blocks: counts the turn and goes back to the [Until] at [checkAt]. */
    class UntilNext(
        val checkAt: Int,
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
                            val loop = Loop(action.times, action.timesValue, own)
                            ops += loop
                            emit(action.body)
                            ops += Next(loopAt, own)
                            loop.endAt = ops.size
                        }
                        EVENT_ACTION_EACH_PLAYER -> {
                            val startAt = ops.size
                            val start = EachStart(own)
                            ops += start
                            emit(action.body)
                            ops += EachNext(startAt, own)
                            start.endAt = ops.size
                        }
                        EVENT_ACTION_UNTIL -> {
                            val checkAt = ops.size
                            val check = Until(action.condition ?: EventCondition(), own)
                            ops += check
                            emit(action.body)
                            ops += UntilNext(checkAt, own)
                            check.endAt = ops.size
                        }
                        EVENT_ACTION_EACH_ITEM -> {
                            val startAt = ops.size
                            val start = ItemStart(action.variable, own)
                            ops += start
                            emit(action.body)
                            ops += ItemNext(startAt, own)
                            start.endAt = ops.size
                        }
                        EVENT_ACTION_CALL -> ops += Call(action, own)
                        else -> ops += Do(action, own)
                    }
                }
            }
            emit(actions)
            return EventProgram(ops, number)
        }
    }
}
