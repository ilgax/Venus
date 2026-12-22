package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.eventBlockProblem
import dev.ilgax.venus.protocol.eventRuleProblem

/** The rules and own blocks as last loaded or saved, with what is worked out from them. Never changes. */
internal class EventBook private constructor(
    val data: EventData,
    val limits: EventLimits,
    /** Rules kept but not run, by id: hand edits the panel would refuse. */
    val problems: Map<String, String>,
    val blockProblems: Map<String, String>,
    val crons: Map<String, EventCron>,
) {
    val rules: List<EventRule> get() = data.rules

    private val byId = rules.associateBy { it.id }

    /** The rules that can fire, by trigger kind. */
    private val byKind = rules.filter { it.enabled && it.id !in problems }.groupBy { it.trigger.kind }

    /** The own blocks runs may call. */
    val usableBlocks: Map<String, EventBlockDef> = data.blocks.filter { it.id !in blockProblems }.associateBy { it.id }

    /** The commands the enabled rules listen for. */
    val commands: List<EventCommand> =
        enabled(EVENT_TRIGGER_COMMAND).map { EventCommand(it.trigger.text, it.trigger.opsOnly) }

    fun rule(id: String): EventRule? = byId[id]

    /** The enabled, working rules with a [kind] trigger. */
    fun enabled(kind: String): List<EventRule> = byKind[kind].orEmpty()

    companion object {
        fun empty(): EventBook = EventBook(EventData(), EventLimits(), emptyMap(), emptyMap(), emptyMap())

        fun of(
            data: EventData,
            limits: EventLimits,
        ): EventBook {
            val blockProblems = blockProblems(data.blocks, limits)
            val usable = data.blocks.map { it.id }.filterNot { it in blockProblems }
            val problems = mutableMapOf<String, String>()
            val crons = mutableMapOf<String, EventCron>()
            val names = mutableSetOf<String>()
            data.rules.forEach { rule ->
                // Rules already stored keep running however big they are; only the limits can stop them.
                val problem =
                    eventRuleProblem(rule, null, limits = limits, blockIds = usable, checkSize = false)
                        ?: cronProblem(rule)
                        ?: nameProblem(rule, names)
                if (problem != null) {
                    problems[rule.id] = problem
                } else if (rule.trigger.kind == EVENT_TRIGGER_SCHEDULE && rule.trigger.schedule == EVENT_SCHEDULE_CRON) {
                    crons[rule.id] = EventCron.parse(rule.trigger.cron)
                }
            }
            return EventBook(data, limits, problems, blockProblems, crons)
        }

        /** Blocks that are broken themselves, or call one that is broken or missing. */
        private fun blockProblems(
            blocks: List<EventBlockDef>,
            limits: EventLimits,
        ): Map<String, String> {
            val problems = mutableMapOf<String, String>()
            do {
                val usable = blocks.map { it.id }.filterNot { it in problems }
                var found = false
                blocks.filter { it.id !in problems }.forEach { block ->
                    eventBlockProblem(block, null, limits = limits, blockIds = usable, checkSize = false)?.let {
                        problems[block.id] = it
                        found = true
                    }
                }
            } while (found)
            return problems
        }

        fun cronProblem(rule: EventRule): String? {
            if (rule.trigger.kind != EVENT_TRIGGER_SCHEDULE || rule.trigger.schedule != EVENT_SCHEDULE_CRON) return null
            return try {
                EventCron.parse(rule.trigger.cron)
                null
            } catch (e: IllegalArgumentException) {
                e.message
            }
        }

        /** Why [rule] can't have its command or hook name, given the [taken] ones; adds its own to them. */
        fun nameProblem(
            rule: EventRule,
            taken: MutableSet<String>,
        ): String? {
            val name = rule.trigger.text.lowercase()
            return when (rule.trigger.kind) {
                EVENT_TRIGGER_COMMAND -> if (taken.add("/$name")) null else "Another rule already uses /$name."
                EVENT_TRIGGER_WEB_REQUEST -> if (taken.add("hook $name")) null else "Another rule already uses the hook name $name."
                else -> null
            }
        }
    }
}
