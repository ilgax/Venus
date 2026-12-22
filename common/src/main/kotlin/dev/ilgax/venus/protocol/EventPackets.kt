package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Events page: rules of "when this happens, do that". A rule has one trigger (a time, a game
 * event or a TPS / MSPT / player count threshold) and a list of actions run in order. The server
 * keeps the rules in its events.json and runs them; the client only edits them.
 */

/** What starts a rule. Only the fields its [kind] uses matter; see [EVENT_TRIGGER_KINDS]. */
@Serializable
data class EventTrigger(
    val kind: String,
    /** For [EVENT_TRIGGER_SCHEDULE]: daily, interval or cron. */
    val schedule: String = EVENT_SCHEDULE_DAILY,
    /** Daily schedules: HH:MM on the server's clock. */
    val time: String = "",
    /** Daily schedules: mon..sun, or empty for every day. */
    val days: List<String> = emptyList(),
    @SerialName("interval_minutes") val intervalMinutes: Int = 0,
    /** Cron schedules: minute hour day-of-month month day-of-week. */
    val cron: String = "",
    /** TPS below, MSPT above, or the player count to reach. */
    val threshold: Double = 0.0,
    /** Chat triggers: the text a message has to contain, ignoring case. */
    val text: String = "",
)

/**
 * One block of a rule. [text] is the command, broadcast, webhook or player message, a script's arguments
 * or the value a variable is set to (or changed by); [seconds] is a wait's or a profile's length. "if",
 * "repeat", "for each player" and "repeat until" blocks hold more blocks in [body] (and [otherwise] for an
 * if's else).
 */
@Serializable
data class EventAction(
    val kind: String,
    val text: String = "",
    /** Webhook actions: the name of a webhook in the server's config. */
    val webhook: String = "",
    val seconds: Int = 0,
    /** Profile actions: only record ticks slower than 50 ms. */
    @SerialName("only_spikes") val onlySpikes: Boolean = false,
    /** Script actions: the Minekt script's name, without .kts. */
    val script: String = "",
    /** If blocks: what decides between [body] and [otherwise]. Repeat-until blocks: when to stop. */
    val condition: EventCondition? = null,
    /** If blocks: what runs when [condition] holds. Loop blocks: what repeats. */
    val body: List<EventAction> = emptyList(),
    /** If blocks: what runs when [condition] doesn't hold. */
    @SerialName("else") val otherwise: List<EventAction> = emptyList(),
    /** Repeat blocks: how many times. */
    val times: Int = 0,
    /** Set and change blocks: the variable, e.g. `coins`, or `player.coins` for one per player. */
    val variable: String = "",
    /** Tell blocks: who gets the message; usually {player}. */
    val target: String = "",
)

/**
 * The test of an "if" or "repeat until" block. [EVENT_CONDITION_COMPARE] compares [left] and [right] with [op], as numbers
 * when both are numbers and as text (ignoring case) otherwise; both sides take placeholders.
 * [EVENT_CONDITION_OP] holds when the player named by [left] is an operator; [EVENT_CONDITION_CHANCE]
 * holds [right] percent of the time. [not] inverts the test, and [more] tests are joined to it with [join].
 */
@Serializable
data class EventCondition(
    val kind: String = EVENT_CONDITION_COMPARE,
    val left: String = "",
    val op: String = "=",
    val right: String = "",
    @SerialName("not") val not: Boolean = false,
    /** How [more] combine with this test: [EVENT_JOIN_AND] or [EVENT_JOIN_OR]. */
    @SerialName("join") val join: String = EVENT_JOIN_AND,
    /** Further tests, at most [MAX_EVENT_CONDITIONS] - 1; they have no [join] or [more] of their own. */
    @SerialName("more") val more: List<EventCondition> = emptyList(),
)

@Serializable
data class EventRule(
    /** Empty in a save asks the server to create the rule. */
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val trigger: EventTrigger,
    val actions: List<EventAction>,
    /** How long after firing the rule ignores its trigger. */
    @SerialName("cooldown_seconds") val cooldownSeconds: Int = 0,
)

@Serializable
data class EventRulesGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val offset: Int = 0,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(offset >= 0) { "offset must be non-negative" }
    }
}

/** One page of the rules, with what the editor needs to know about the server. */
@Serializable
data class EventRulesPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val offset: Int,
    val total: Int,
    val rules: List<EventRule>,
    @SerialName("next_offset") val nextOffset: Int? = null,
    /** Names of the webhooks in the server's config; their URLs never leave the server. */
    val webhooks: List<String> = emptyList(),
    /** The server's clock and time zone, e.g. "14:05 Europe/Istanbul", since schedules run on it. */
    @SerialName("server_time") val serverTime: String = "",
    /** Rules the server keeps but doesn't run, by id, with why (only hand-edited rules end up here). */
    val problems: Map<String, String> = emptyMap(),
    /** Set when events.json can't be read, so saving is off until it's fixed. */
    val notice: String? = null,
    /** The Minekt scripts this server can run, or null when Minekt isn't installed (no script action then). */
    val scripts: List<String>? = null,
)

/** Creates (empty id) or replaces a rule. */
@Serializable
data class EventRuleSavePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val rule: EventRule,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** delete, enable, disable, or run (now, ignoring the trigger and cooldown). */
@Serializable
data class EventRuleActionPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    @SerialName("rule_id") val ruleId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(action in EVENT_RULE_ACTIONS) { "action is invalid" }
        require(ruleId.length <= MAX_EVENT_RULE_ID_LENGTH) { "rule_id is too long" }
    }
}

/** Answers a save or a rule action. [ruleId] is the saved rule's id, so a new rule learns it. */
@Serializable
data class EventResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    val success: Boolean,
    val message: String,
    @SerialName("rule_id") val ruleId: String? = null,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

@Serializable
data class EventHistoryGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

/** A rule that fired: when, why, and how its actions went. */
@Serializable
data class EventRunPacket(
    @SerialName("rule_id") val ruleId: String,
    @SerialName("rule_name") val ruleName: String,
    /** Epoch milliseconds. */
    val at: Long,
    /** What fired it, e.g. "Steve joined" or "Run now by Steve". */
    val reason: String,
    /** Null while its actions are still running (a wait, or a webhook on its way). */
    val success: Boolean? = null,
    val message: String = "",
    /** The spark viewer link a profile action produced. */
    val link: String? = null,
    /** Script actions: the script whose log [log] is. */
    val script: String? = null,
    /** Script actions: the last lines of the script's log, oldest first, read when the history was sent. */
    val log: List<String> = emptyList(),
)

/** The newest runs first. */
@Serializable
data class EventHistoryPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val runs: List<EventRunPacket>,
)

const val EVENT_TRIGGER_SCHEDULE = "schedule"
const val EVENT_TRIGGER_PLAYER_JOIN = "player_join"
const val EVENT_TRIGGER_PLAYER_LEAVE = "player_leave"
const val EVENT_TRIGGER_SERVER_START = "server_start"
const val EVENT_TRIGGER_TPS_BELOW = "tps_below"
const val EVENT_TRIGGER_MSPT_ABOVE = "mspt_above"
const val EVENT_TRIGGER_PLAYERS_REACH = "players_reach"
const val EVENT_TRIGGER_CHAT = "chat_contains"

val EVENT_TRIGGER_KINDS: List<String> =
    listOf(
        EVENT_TRIGGER_SCHEDULE,
        EVENT_TRIGGER_PLAYER_JOIN,
        EVENT_TRIGGER_PLAYER_LEAVE,
        EVENT_TRIGGER_SERVER_START,
        EVENT_TRIGGER_TPS_BELOW,
        EVENT_TRIGGER_MSPT_ABOVE,
        EVENT_TRIGGER_PLAYERS_REACH,
        EVENT_TRIGGER_CHAT,
    )

const val EVENT_SCHEDULE_DAILY = "daily"
const val EVENT_SCHEDULE_INTERVAL = "interval"
const val EVENT_SCHEDULE_CRON = "cron"
val EVENT_SCHEDULES: List<String> = listOf(EVENT_SCHEDULE_DAILY, EVENT_SCHEDULE_INTERVAL, EVENT_SCHEDULE_CRON)

val EVENT_DAYS: List<String> = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")

const val EVENT_ACTION_COMMAND = "command"
const val EVENT_ACTION_BROADCAST = "broadcast"
const val EVENT_ACTION_WEBHOOK = "webhook"
const val EVENT_ACTION_WAIT = "wait"

/** Runs a spark CPU profile and waits for it; later actions get its link as {link}. */
const val EVENT_ACTION_PROFILE = "profile"

/** Makes a backup with the Backups page's settings and waits for it; later actions get its file name as {backup}. */
const val EVENT_ACTION_BACKUP = "backup"

/**
 * Starts a Minekt script (Fabric servers with Minekt) and waits until it compiled and began; it keeps
 * running on its own after that. [EventAction.text] holds its arguments, split like a shell: spaces
 * separate them and "double quotes" keep one together. Placeholders are filled in per argument.
 */
const val EVENT_ACTION_SCRIPT = "script"

/** Sends a message to one online player ([EventAction.target]); & color codes like broadcasts. */
const val EVENT_ACTION_TELL = "tell"

/** Runs [EventAction.body] or [EventAction.otherwise] depending on [EventAction.condition]. */
const val EVENT_ACTION_IF = "if"

/** Runs [EventAction.body] [EventAction.times] times. */
const val EVENT_ACTION_REPEAT = "repeat"

/** Sets a variable to [EventAction.text] (placeholders filled in). Variables are kept across restarts. */
const val EVENT_ACTION_SET = "set"

/** Adds the number [EventAction.text] to a variable (a variable that isn't a number counts as 0). */
const val EVENT_ACTION_CHANGE = "change"

/** Ends the run here; the rest of the rule's blocks are skipped. */
const val EVENT_ACTION_STOP = "stop"

/**
 * Runs [EventAction.body] once for every online player, in name order, with {player} set to that player;
 * at most [MAX_EVENT_EACH_PLAYERS] of them.
 */
const val EVENT_ACTION_EACH_PLAYER = "each_player"

/**
 * Runs [EventAction.body] until [EventAction.condition] holds (checked before each turn), for at most
 * [MAX_EVENT_REPEAT] turns.
 */
const val EVENT_ACTION_UNTIL = "until"

/** Blocks that hold other blocks. */
val EVENT_CONTROL_KINDS: Set<String> =
    setOf(EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL)

/** Blocks only servers with [VenusProtocol.EVENT_LOGIC] understand. */
val EVENT_LOGIC_KINDS: Set<String> = setOf(EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL)

/** Blocks only servers with [VenusProtocol.EVENT_BLOCKS] understand. */
val EVENT_BLOCK_KINDS: Set<String> =
    setOf(EVENT_ACTION_TELL, EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_SET, EVENT_ACTION_CHANGE, EVENT_ACTION_STOP)

val EVENT_ACTION_KINDS: List<String> =
    listOf(
        EVENT_ACTION_COMMAND,
        EVENT_ACTION_BROADCAST,
        EVENT_ACTION_WEBHOOK,
        EVENT_ACTION_WAIT,
        EVENT_ACTION_PROFILE,
        EVENT_ACTION_BACKUP,
        EVENT_ACTION_SCRIPT,
        EVENT_ACTION_TELL,
        EVENT_ACTION_IF,
        EVENT_ACTION_REPEAT,
        EVENT_ACTION_SET,
        EVENT_ACTION_CHANGE,
        EVENT_ACTION_STOP,
        EVENT_ACTION_EACH_PLAYER,
        EVENT_ACTION_UNTIL,
    )

const val EVENT_CONDITION_COMPARE = "compare"
const val EVENT_CONDITION_OP = "is_op"
const val EVENT_CONDITION_CHANCE = "chance"
val EVENT_CONDITION_KINDS: List<String> = listOf(EVENT_CONDITION_COMPARE, EVENT_CONDITION_OP, EVENT_CONDITION_CHANCE)
val EVENT_COMPARE_OPS: List<String> = listOf("=", "!=", ">", "<", ">=", "<=", "contains")
const val EVENT_JOIN_AND = "and"
const val EVENT_JOIN_OR = "or"
val EVENT_JOINS: List<String> = listOf(EVENT_JOIN_AND, EVENT_JOIN_OR)

/** Tests one condition can hold: the first and its [EventCondition.more]. */
const val MAX_EVENT_CONDITIONS: Int = 3

val EVENT_RULE_ACTIONS: Set<String> = setOf("delete", "enable", "disable", "run")

/** Placeholders commands and messages can use; which ones have a value depends on the trigger. */
val EVENT_PLACEHOLDERS: List<String> =
    listOf("{player}", "{message}", "{tps}", "{mspt}", "{online}", "{time}", "{rule}", "{link}", "{backup}")

const val MAX_EVENT_RULES: Int = 64

/** Top-level blocks the old list editor showed; the block editor counts every block against [MAX_EVENT_BLOCKS]. */
const val MAX_EVENT_ACTIONS: Int = 8
const val MAX_EVENT_BLOCKS: Int = 32

/** How deep if and loop blocks may nest. */
const val MAX_EVENT_DEPTH: Int = 4
const val MAX_EVENT_REPEAT: Int = 100
const val MAX_EVENT_EACH_PLAYERS: Int = 100

/** Blocks one run may do in total, so loops can't run away. */
const val MAX_EVENT_RUN_STEPS: Int = 2_000
const val MAX_EVENT_VARIABLE_LENGTH: Int = 32
const val MAX_EVENT_RULE_ID_LENGTH: Int = 32
const val MAX_EVENT_RULE_NAME_LENGTH: Int = 64
const val MAX_EVENT_TEXT_LENGTH: Int = 256
const val MAX_EVENT_CRON_LENGTH: Int = 64
const val MAX_EVENT_WAIT_SECONDS: Int = 3_600
const val MAX_EVENT_COOLDOWN_SECONDS: Int = 86_400
const val MAX_EVENT_INTERVAL_MINUTES: Int = 10_080
const val MAX_EVENT_HISTORY: Int = 50
const val MAX_EVENT_SCRIPT_NAME_LENGTH: Int = 64

/** How many log lines a script run carries in the history, and how long each may be. */
const val MAX_EVENT_SCRIPT_LOG_LINES: Int = 8
const val MAX_EVENT_SCRIPT_LOG_LINE: Int = 160

private val RULE_ID = Regex("[a-z0-9]{1,$MAX_EVENT_RULE_ID_LENGTH}")
private val WEBHOOK_NAME = Regex("[A-Za-z0-9_-]{1,32}")

/** What `/mks run` accepts as a script name (Brigadier's unquoted word). */
private val SCRIPT_NAME = Regex("[0-9A-Za-z_.+-]{1,$MAX_EVENT_SCRIPT_NAME_LENGTH}")

/** `coins`, or `player.coins` for a value kept per player; never one of [EVENT_PLACEHOLDERS]' names. */
private val VARIABLE = Regex("(player\\.)?[a-z][a-z0-9_]{0,23}")
private val SCRIPT_ARG = Regex("\"([^\"]*)\"|(\\S+)")
private val TIME_OF_DAY = Regex("([01]?\\d|2[0-3]):[0-5]\\d")

fun isEventRuleId(id: String): Boolean = RULE_ID.matches(id)

fun isEventWebhookName(name: String): Boolean = WEBHOOK_NAME.matches(name)

fun isEventScriptName(name: String): Boolean = SCRIPT_NAME.matches(name)

fun isEventVariable(name: String): Boolean =
    name.length <= MAX_EVENT_VARIABLE_LENGTH && VARIABLE.matches(name) && "{$name}" !in EVENT_PLACEHOLDERS

/** Every block of [actions], depth first, in the order they appear in the editor. */
fun flattenEventActions(actions: List<EventAction>): List<EventAction> =
    actions.flatMap { listOf(it) + flattenEventActions(it.body) + flattenEventActions(it.otherwise) }

/** How many if / loop blocks deep [actions] go. */
private fun eventDepth(actions: List<EventAction>): Int =
    actions.maxOfOrNull { if (it.kind in EVENT_CONTROL_KINDS) 1 + maxOf(eventDepth(it.body), eventDepth(it.otherwise)) else 0 } ?: 0

/**
 * Whether [actions] use anything only servers with [VenusProtocol.EVENT_LOGIC] understand: a loop over
 * players or until a condition, a condition with "not", "or" or more tests, or maths in `{…}`.
 */
fun usesEventLogic(actions: List<EventAction>): Boolean =
    flattenEventActions(actions).any { action ->
        val condition = action.condition
        val tests = if (condition == null) emptyList() else listOf(condition) + condition.more
        action.kind in EVENT_LOGIC_KINDS ||
            (condition != null && (condition.more.isNotEmpty() || condition.join == EVENT_JOIN_OR)) ||
            tests.any { it.not } ||
            (listOf(action.text, action.target) + tests.flatMap { listOf(it.left, it.right) }).any(EventValues::hasExpression)
    }

/**
 * A script action's argument line split into arguments the way Minekt splits `/mks run`: on spaces, with
 * "double quotes" keeping one argument together (the quotes themselves are dropped).
 */
fun splitEventScriptArgs(line: String): List<String> =
    SCRIPT_ARG.findAll(line).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()

/** Parses HH:MM into minutes after midnight, or null when it isn't a time of day. */
fun parseEventTime(time: String): Int? {
    val trimmed = time.trim()
    if (!TIME_OF_DAY.matches(trimmed)) return null
    return trimmed.substringBefore(':').toInt() * 60 + trimmed.substringAfter(':').toInt()
}

/**
 * Why [rule] can't be saved, worded for the panel, or null when it can. Both sides check: the client
 * before it sends, the server before it stores. [webhooks] are the configured webhook names, or null
 * to skip checking them. [minekt] says whether the server has Minekt, for script actions; null skips
 * that check too. The cron syntax itself is checked by the server, which runs it.
 */
fun eventRuleProblem(
    rule: EventRule,
    webhooks: Collection<String>?,
    minekt: Boolean? = null,
): String? {
    if (rule.id.isNotEmpty() && !isEventRuleId(rule.id)) return "The rule id is invalid."
    if (rule.name.isBlank()) return "Give the rule a name."
    if (rule.name.length > MAX_EVENT_RULE_NAME_LENGTH) return "The name is longer than $MAX_EVENT_RULE_NAME_LENGTH characters."
    if (rule.cooldownSeconds !in 0..MAX_EVENT_COOLDOWN_SECONDS) return "The cooldown must be 0 to $MAX_EVENT_COOLDOWN_SECONDS seconds."
    triggerProblem(rule.trigger)?.let { return it }
    if (rule.actions.isEmpty()) return "Add at least one action."
    val blocks = flattenEventActions(rule.actions)
    if (blocks.size > MAX_EVENT_BLOCKS) return "A rule can have at most $MAX_EVENT_BLOCKS blocks."
    if (eventDepth(rule.actions) > MAX_EVENT_DEPTH) return "Blocks can be nested at most $MAX_EVENT_DEPTH deep."
    blocks.forEachIndexed { index, action ->
        actionProblem(action, webhooks, minekt)?.let { return "Block ${index + 1}: $it" }
    }
    if (blocks.all { it.kind == EVENT_ACTION_WAIT || it.kind in EVENT_CONTROL_KINDS }) {
        return "Add an action that does something besides waiting."
    }
    return null
}

private fun triggerProblem(trigger: EventTrigger): String? {
    if (trigger.text.length > MAX_EVENT_TEXT_LENGTH) return "The chat text is too long."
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
        else -> "Unknown trigger."
    }
}

private fun actionProblem(
    action: EventAction,
    webhooks: Collection<String>?,
    minekt: Boolean?,
): String? {
    if (action.text.length > MAX_EVENT_TEXT_LENGTH) return "the text is longer than $MAX_EVENT_TEXT_LENGTH characters."
    if (action.target.length > MAX_EVENT_TEXT_LENGTH) return "the player is longer than $MAX_EVENT_TEXT_LENGTH characters."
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
            if (action.seconds !in 1..MAX_EVENT_WAIT_SECONDS) "a wait must be 1 to $MAX_EVENT_WAIT_SECONDS seconds." else null
        EVENT_ACTION_BACKUP -> null
        EVENT_ACTION_SCRIPT ->
            when {
                minekt == false -> "Minekt isn't installed on this server."
                !isEventScriptName(action.script) -> "pick a script."
                else -> null
            }
        EVENT_ACTION_PROFILE ->
            if (action.seconds !in MIN_PROFILE_SECONDS..MAX_PROFILE_SECONDS) {
                "a profile must run $MIN_PROFILE_SECONDS to $MAX_PROFILE_SECONDS seconds."
            } else {
                null
            }
        EVENT_ACTION_TELL ->
            when {
                action.target.isBlank() -> "say who gets the message, e.g. {player}."
                action.text.isBlank() -> "enter a message."
                else -> null
            }
        EVENT_ACTION_IF, EVENT_ACTION_UNTIL ->
            if (action.condition == null) "pick a condition." else conditionProblem(action.condition)
        EVENT_ACTION_EACH_PLAYER -> null
        EVENT_ACTION_REPEAT -> if (action.times !in 1..MAX_EVENT_REPEAT) "repeat 1 to $MAX_EVENT_REPEAT times." else null
        EVENT_ACTION_SET, EVENT_ACTION_CHANGE ->
            when {
                !isEventVariable(action.variable) -> "name the variable with a-z, 0-9 and _, e.g. coins or player.coins."
                action.kind == EVENT_ACTION_CHANGE && action.text.trim().isEmpty() -> "enter a number to add, e.g. 1 or -1."
                else -> null
            }
        EVENT_ACTION_STOP -> null
        else -> "unknown action."
    }
}

private fun conditionProblem(condition: EventCondition): String? {
    if (condition.join !in EVENT_JOINS) return "pick and or or."
    if (condition.more.size > MAX_EVENT_CONDITIONS - 1) return "a condition can have at most $MAX_EVENT_CONDITIONS tests."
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
            if (percent == null || percent <= 0 || percent > 100) "the chance must be a percent from 1 to 100." else null
        }
        else -> "unknown condition."
    }
}
