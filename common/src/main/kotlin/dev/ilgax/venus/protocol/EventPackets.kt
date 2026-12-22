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
    /**
     * Chat triggers: the text a message has to contain, ignoring case. Kill, block and advancement triggers:
     * an optional filter. Command, variable and web triggers: the command, variable or hook name.
     */
    val text: String = "",
    /** Area triggers: the box a player has to walk into. */
    val area: EventArea? = null,
    /** Command triggers: whether only operators may use the command. */
    @SerialName("ops_only") val opsOnly: Boolean = false,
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
    /** Tell and player blocks: the player it is about; usually {player}. */
    val target: String = "",
    /** Wait, profile and effect blocks: when not empty, text with `{…}` that gives [seconds] as the block runs. */
    @SerialName("seconds_value") val secondsValue: String = "",
    /** Repeat blocks: when not empty, text with `{…}` that gives [times] as the block runs. */
    @SerialName("times_value") val timesValue: String = "",
    /** Give blocks: how many. Effect blocks: the level. List remove blocks: the position, from 1. */
    val amount: String = "",
    /** Title blocks: the subtitle. */
    val extra: String = "",
    /** Read blocks: [EVENT_PICK_ALL] or [EVENT_PICK_NUMBER]. */
    val pick: String = EVENT_PICK_ALL,
    /** Call blocks: the id of the [EventBlockDef] to run. */
    val block: String = "",
    /** Call blocks: what each of the called block's inputs is set to. */
    val inputs: Map<String, String> = emptyMap(),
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
    /** What this server allows, or null from a server that only knows [EventLimits.LEGACY]. */
    val limits: EventLimits? = null,
    /** Whether the web server for web request triggers is listening. */
    val web: Boolean = false,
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
    /** How many successful runs of this rule the entry stands for; more than 1 only for triggers that fire often. */
    val count: Int = 1,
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

/** The triggers every Events server knows; [EVENT_EXTRA_TRIGGER_KINDS] need [VenusProtocol.EVENT_EXTRAS]. */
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
    setOf(EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL, EVENT_ACTION_EACH_ITEM)

/** Blocks only servers with [VenusProtocol.EVENT_LOGIC] understand. */
val EVENT_LOGIC_KINDS: Set<String> = setOf(EVENT_ACTION_EACH_PLAYER, EVENT_ACTION_UNTIL)

/** Blocks only servers with [VenusProtocol.EVENT_BLOCKS] understand. */
val EVENT_BLOCK_KINDS: Set<String> =
    setOf(EVENT_ACTION_TELL, EVENT_ACTION_IF, EVENT_ACTION_REPEAT, EVENT_ACTION_SET, EVENT_ACTION_CHANGE, EVENT_ACTION_STOP)

/** The blocks every Events server knows; [EVENT_EXTRA_ACTION_KINDS] need [VenusProtocol.EVENT_EXTRAS]. */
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
 * Whether a rule with these [actions] and [trigger] uses anything only servers with
 * [VenusProtocol.EVENT_EXTRAS] understand: a new block or trigger, a value in a number box, a list, or one
 * of the dotted tags such as {event.block}.
 */
fun usesEventExtras(
    actions: List<EventAction>,
    trigger: EventTrigger? = null,
): Boolean =
    trigger?.kind in EVENT_EXTRA_TRIGGER_KINDS ||
        flattenEventActions(actions).any { action ->
            val condition = action.condition
            val tests = if (condition == null) emptyList() else listOf(condition) + condition.more
            action.kind in EVENT_EXTRA_ACTION_KINDS ||
                action.secondsValue.isNotEmpty() ||
                action.timesValue.isNotEmpty() ||
                tests.any { it.kind == EVENT_CONDITION_IN_LIST || (it.kind == EVENT_CONDITION_CHANCE && hasEventTag(it.right)) } ||
                (listOf(action.text, action.target) + tests.flatMap { listOf(it.left, it.right) }).any(EventValues::usesExtras)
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
