package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json

private val COMMAND_NAME = Regex("[a-z][a-z0-9_-]{0,31}")
private val INPUT_NAME = Regex("[a-z][a-z0-9_]{0,15}")
private val TAG = Regex("\\{[^{}]+\\}")

fun isEventCommandName(name: String): Boolean = COMMAND_NAME.matches(name)

fun isEventInputName(name: String): Boolean = INPUT_NAME.matches(name)

/** Whether [text] holds a `{…}` that is filled in when the block runs. */
fun hasEventTag(text: String): Boolean = TAG.containsMatchIn(text)

/** How many if / loop blocks deep [actions] go. */
private fun eventDepth(actions: List<EventAction>): Int =
    actions.maxOfOrNull { if (it.kind in EVENT_CONTROL_KINDS) 1 + maxOf(eventDepth(it.body), eventDepth(it.otherwise)) else 0 } ?: 0

/**
 * Why [rule] can't be saved, worded for the panel, or null when it can. Both sides check: the client
 * before it sends, the server before it stores. [webhooks] are the configured webhook names, or null
 * to skip checking them. [minekt] says whether the server has Minekt, for script actions; null skips
 * that check too. [limits] are what the server allows and [blockIds] the ids of its own blocks, or null
 * to skip checking calls. [checkSize] is off for rules already stored, which keep running. The cron
 * syntax itself is checked by the server, which runs it.
 */
fun eventRuleProblem(
    rule: EventRule,
    webhooks: Collection<String>?,
    minekt: Boolean? = null,
    limits: EventLimits = EventLimits.LEGACY,
    blockIds: Collection<String>? = null,
    checkSize: Boolean = true,
): String? {
    if (rule.id.isNotEmpty() && !isEventRuleId(rule.id)) return "The rule id is invalid."
    if (rule.name.isBlank()) return "Give the rule a name."
    if (rule.name.length > MAX_EVENT_RULE_NAME_LENGTH) return "The name is longer than $MAX_EVENT_RULE_NAME_LENGTH characters."
    if (rule.cooldownSeconds !in 0..MAX_EVENT_COOLDOWN_SECONDS) return "The cooldown must be 0 to $MAX_EVENT_COOLDOWN_SECONDS seconds."
    triggerProblem(rule.trigger)?.let { return it }
    val context = BlockContext(webhooks, minekt, limits, blockIds)
    actionsProblem(rule.actions, "A rule", context)?.let { return it }
    if (flattenEventActions(rule.actions).all { it.kind == EVENT_ACTION_WAIT || it.kind in EVENT_CONTROL_KINDS }) {
        return "Add an action that does something besides waiting."
    }
    if (checkSize && eventRuleBytes(rule) > MAX_EVENT_RULE_BYTES) {
        return "This rule is too big to save; move some blocks into a block of your own."
    }
    return null
}

/** Like [eventRuleProblem] for one of the server's own blocks. */
fun eventBlockProblem(
    block: EventBlockDef,
    webhooks: Collection<String>?,
    minekt: Boolean? = null,
    limits: EventLimits = EventLimits.LEGACY,
    blockIds: Collection<String>? = null,
    checkSize: Boolean = true,
): String? {
    if (block.id.isNotEmpty() && !isEventRuleId(block.id)) return "The block id is invalid."
    if (block.name.isBlank()) return "Give the block a name."
    if (block.name.length > MAX_EVENT_RULE_NAME_LENGTH) return "The name is longer than $MAX_EVENT_RULE_NAME_LENGTH characters."
    if (block.inputs.size > MAX_EVENT_BLOCK_INPUTS) return "A block can have at most $MAX_EVENT_BLOCK_INPUTS inputs."
    if (!block.inputs.all(::isEventInputName)) return "Name the inputs with a-z, 0-9 and _."
    if (block.inputs.distinct().size != block.inputs.size) return "Two inputs have the same name."
    actionsProblem(block.actions, "A block of your own", BlockContext(webhooks, minekt, limits, blockIds))?.let { return it }
    if (checkSize && eventBlockBytes(block) > MAX_EVENT_RULE_BYTES) {
        return "This block is too big to save; move some blocks into another block of your own."
    }
    return null
}

/** How many bytes [rule] takes in a packet. */
fun eventRuleBytes(rule: EventRule): Int = Json.encodeToString(EventRule.serializer(), rule).toByteArray(Charsets.UTF_8).size

/** How many bytes [block] takes in a packet. */
fun eventBlockBytes(block: EventBlockDef): Int = Json.encodeToString(EventBlockDef.serializer(), block).toByteArray(Charsets.UTF_8).size

private class BlockContext(
    val webhooks: Collection<String>?,
    val minekt: Boolean?,
    val limits: EventLimits,
    val blockIds: Collection<String>?,
)

private fun actionsProblem(
    actions: List<EventAction>,
    what: String,
    context: BlockContext,
): String? {
    val limits = context.limits
    if (actions.isEmpty()) return "Add at least one action."
    val blocks = flattenEventActions(actions)
    if (blocks.size > limits.blocks) return "$what can have at most ${limits.blocks} blocks."
    if (eventDepth(actions) > limits.depth) return "Blocks can be nested at most ${limits.depth} deep."
    blocks.forEachIndexed { index, action ->
        actionProblem(action, context)?.let { return "Block ${index + 1}: $it" }
    }
    return null
}

private fun triggerProblem(trigger: EventTrigger): String? {
    if (trigger.text.length > MAX_EVENT_TEXT_LENGTH) return "The trigger's text is too long."
    if (trigger.cron.length > MAX_EVENT_CRON_LENGTH) return "The cron line is too long."
    if (trigger.days.size > EVENT_DAYS.size || trigger.days.any { it !in EVENT_DAYS }) return "The days are invalid."
    return when (trigger.kind) {
        EVENT_TRIGGER_SCHEDULE ->
            when (trigger.schedule) {
                EVENT_SCHEDULE_DAILY -> if (parseEventTime(trigger.time) == null) "Enter the time as HH:MM, e.g. 04:00." else null
                EVENT_SCHEDULE_INTERVAL ->
                    if (trigger.intervalMinutes !in 1..MAX_EVENT_INTERVAL_MINUTES) {
                        "The interval must be 1 to $MAX_EVENT_INTERVAL_MINUTES minutes."
                    } else {
                        null
                    }
                EVENT_SCHEDULE_CRON -> if (trigger.cron.isBlank()) "Enter a cron line, e.g. 0 4 * * *." else null
                else -> "Unknown schedule."
            }
        EVENT_TRIGGER_TPS_BELOW -> if (trigger.threshold !in 0.1..20.0) "The TPS must be between 0.1 and 20." else null
        EVENT_TRIGGER_MSPT_ABOVE -> if (trigger.threshold !in 1.0..10_000.0) "The MSPT must be between 1 and 10000." else null
        EVENT_TRIGGER_PLAYERS_REACH ->
            if (trigger.threshold < 1 || trigger.threshold > 100_000 || trigger.threshold % 1.0 != 0.0) {
                "The player count must be a whole number from 1."
            } else {
                null
            }
        EVENT_TRIGGER_CHAT -> if (trigger.text.isBlank()) "Enter the text a chat message has to contain." else null
        EVENT_TRIGGER_PLAYER_JOIN, EVENT_TRIGGER_PLAYER_LEAVE, EVENT_TRIGGER_SERVER_START -> null
        EVENT_TRIGGER_PLAYER_DEATH, EVENT_TRIGGER_PLAYER_KILL, EVENT_TRIGGER_BLOCK_BREAK,
        EVENT_TRIGGER_BLOCK_PLACE, EVENT_TRIGGER_ADVANCEMENT,
        -> null
        EVENT_TRIGGER_AREA_ENTER -> {
            val area = trigger.area
            if (area == null || area.world.isBlank() || area.world.length > MAX_EVENT_TEXT_LENGTH) "Pick the area and its world." else null
        }
        EVENT_TRIGGER_COMMAND ->
            if (!isEventCommandName(trigger.text)) "Name the command with a-z, 0-9, _ and -, without the slash." else null
        EVENT_TRIGGER_VARIABLE_CHANGE -> if (!isEventVariable(trigger.text)) "Enter the variable to watch, e.g. coins." else null
        EVENT_TRIGGER_WEB_REQUEST -> if (!isEventWebhookName(trigger.text)) "Name the hook with a-z, 0-9, _ and -." else null
        else -> "Unknown trigger."
    }
}

private fun actionProblem(
    action: EventAction,
    context: BlockContext,
): String? {
    val webhooks = context.webhooks
    if (action.text.length > MAX_EVENT_TEXT_LENGTH) return "the text is longer than $MAX_EVENT_TEXT_LENGTH characters."
    if (action.target.length > MAX_EVENT_TEXT_LENGTH) return "the player is longer than $MAX_EVENT_TEXT_LENGTH characters."
    val others = listOf(action.secondsValue, action.timesValue, action.amount, action.extra) + action.inputs.values
    if (others.any { it.length > MAX_EVENT_TEXT_LENGTH }) return "a box is longer than $MAX_EVENT_TEXT_LENGTH characters."
    if (action.kind !in EVENT_CONTROL_KINDS && (action.body.isNotEmpty() || action.otherwise.isNotEmpty())) {
        return "only if and repeat blocks can hold blocks."
    }
    if (action.kind != EVENT_ACTION_IF && action.otherwise.isNotEmpty()) return "only if blocks have an else."
    return when (action.kind) {
        EVENT_ACTION_COMMAND -> if (action.text.isBlank()) "enter a command." else null
        EVENT_ACTION_BROADCAST -> if (action.text.isBlank()) "enter a message." else null
        EVENT_ACTION_WEBHOOK ->
            when {
                action.text.isBlank() -> "enter a message."
                !isEventWebhookName(action.webhook) -> "pick a webhook."
                webhooks != null && action.webhook !in webhooks -> "the server has no webhook named ${action.webhook}."
                else -> null
            }
        EVENT_ACTION_WAIT ->
            numberProblem(action.secondsValue, action.seconds, 1..MAX_EVENT_WAIT_SECONDS) {
                "a wait must be 1 to $MAX_EVENT_WAIT_SECONDS seconds."
            }
        EVENT_ACTION_BACKUP -> null
        EVENT_ACTION_SCRIPT ->
            when {
                context.minekt == false -> "Minekt isn't installed on this server."
                !isEventScriptName(action.script) -> "pick a script."
                else -> null
            }
        EVENT_ACTION_PROFILE ->
            numberProblem(action.secondsValue, action.seconds, MIN_PROFILE_SECONDS..MAX_PROFILE_SECONDS) {
                "a profile must run $MIN_PROFILE_SECONDS to $MAX_PROFILE_SECONDS seconds."
            }
        EVENT_ACTION_TELL ->
            when {
                action.target.isBlank() -> "say who gets the message, e.g. {player}."
                action.text.isBlank() -> "enter a message."
                else -> null
            }
        EVENT_ACTION_IF, EVENT_ACTION_UNTIL ->
            if (action.condition == null) "pick a condition." else conditionProblem(action.condition, context.limits)
        EVENT_ACTION_EACH_PLAYER -> null
        EVENT_ACTION_REPEAT ->
            numberProblem(action.timesValue, action.times, 1..context.limits.repeat) { "repeat 1 to ${context.limits.repeat} times." }
        EVENT_ACTION_SET, EVENT_ACTION_CHANGE ->
            when {
                !isEventVariable(action.variable) -> "name the variable with a-z, 0-9 and _, e.g. coins or player.coins."
                action.kind == EVENT_ACTION_CHANGE && action.text.trim().isEmpty() -> "enter a number to add, e.g. 1 or -1."
                else -> null
            }
        EVENT_ACTION_STOP -> null
        EVENT_ACTION_CALL ->
            when {
                action.block.isEmpty() -> "pick one of your blocks."
                context.blockIds != null && action.block !in context.blockIds -> "that block of yours is missing or has a problem."
                else -> null
            }
        EVENT_ACTION_READ ->
            when {
                action.text.isBlank() -> "enter a command."
                !isEventVariable(action.variable) -> "name the variable to put the answer in."
                action.pick !in EVENT_PICKS -> "pick what to keep of the answer."
                else -> null
            }
        EVENT_ACTION_LIST_ADD, EVENT_ACTION_LIST_REMOVE, EVENT_ACTION_LIST_CLEAR, EVENT_ACTION_EACH_ITEM -> listProblem(action)
        EVENT_ACTION_GIVE, EVENT_ACTION_TELEPORT, EVENT_ACTION_TITLE, EVENT_ACTION_SOUND, EVENT_ACTION_EFFECT, EVENT_ACTION_KICK ->
            playerBlockProblem(action)
        else -> "unknown action."
    }
}

private fun numberProblem(
    value: String,
    number: Int,
    range: IntRange,
    message: () -> String,
): String? =
    when {
        value.isEmpty() -> if (number !in range) message() else null
        !hasEventTag(value) -> "put a {…} value in the number box, or a plain number."
        else -> null
    }

private fun listProblem(action: EventAction): String? =
    when {
        !isEventVariable(action.variable) -> "name the list with a-z, 0-9 and _, e.g. rewards or player.quests."
        action.kind == EVENT_ACTION_LIST_ADD && action.text.isBlank() -> "enter what to add."
        action.kind == EVENT_ACTION_LIST_REMOVE && !isAmount(action.amount, Int.MAX_VALUE) -> "say which position to remove, from 1."
        else -> null
    }

private fun isAmount(
    amount: String,
    max: Int,
): Boolean = hasEventTag(amount) || amount.trim().toIntOrNull()?.let { it in 1..max } == true

private fun playerBlockProblem(action: EventAction): String? {
    if (action.target.isBlank()) return "say which player, e.g. {player}."
    return when (action.kind) {
        EVENT_ACTION_GIVE ->
            when {
                action.text.isBlank() -> "enter an item, e.g. bread."
                action.amount.isNotBlank() && !isAmount(action.amount, MAX_EVENT_GIVE_COUNT) ->
                    "give 1 to $MAX_EVENT_GIVE_COUNT of them."
                else -> null
            }
        EVENT_ACTION_TELEPORT -> if (action.text.isBlank()) "enter x y z or a player's name." else null
        EVENT_ACTION_TITLE -> if (action.text.isBlank()) "enter a title." else null
        EVENT_ACTION_SOUND -> if (action.text.isBlank()) "enter a sound." else null
        EVENT_ACTION_EFFECT ->
            when {
                action.text.isBlank() -> "enter an effect, e.g. speed."
                action.amount.isNotBlank() && !isAmount(action.amount, MAX_EVENT_EFFECT_LEVEL) ->
                    "the level must be 1 to $MAX_EVENT_EFFECT_LEVEL."
                else ->
                    numberProblem(action.secondsValue, action.seconds, 1..MAX_EVENT_EFFECT_SECONDS) {
                        "an effect must last 1 to $MAX_EVENT_EFFECT_SECONDS seconds."
                    }
            }
        else -> null
    }
}

private fun conditionProblem(
    condition: EventCondition,
    limits: EventLimits,
): String? {
    if (condition.join !in EVENT_JOINS) return "pick and or or."
    if (condition.more.size > limits.tests - 1) return "a condition can have at most ${limits.tests} tests."
    if (condition.more.any { it.more.isNotEmpty() || it.join != EVENT_JOIN_AND }) return "conditions can't be nested."
    return testProblem(condition) ?: condition.more.firstNotNullOfOrNull(::testProblem)
}

private fun testProblem(condition: EventCondition): String? {
    if (condition.left.length > MAX_EVENT_TEXT_LENGTH || condition.right.length > MAX_EVENT_TEXT_LENGTH) return "the condition is too long."
    return when (condition.kind) {
        EVENT_CONDITION_COMPARE ->
            when {
                condition.op !in EVENT_COMPARE_OPS -> "pick a comparison."
                condition.left.isBlank() -> "fill in what to compare, e.g. {online}."
                else -> null
            }
        EVENT_CONDITION_OP -> if (condition.left.isBlank()) "say which player, e.g. {player}." else null
        EVENT_CONDITION_CHANCE -> {
            val percent = condition.right.trim().toDoubleOrNull()
            when {
                hasEventTag(condition.right) -> null
                percent == null || percent <= 0 || percent > 100 -> "the chance must be a percent from 1 to 100."
                else -> null
            }
        }
        EVENT_CONDITION_IN_LIST ->
            when {
                condition.left.isBlank() -> "fill in what to look for."
                !hasEventTag(condition.right) && !isEventVariable(condition.right.trim()) -> "name the list to look in."
                else -> null
            }
        else -> "unknown condition."
    }
}
