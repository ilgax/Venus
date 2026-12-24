package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CALL
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_ITEM
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_EFFECT
import dev.ilgax.venus.protocol.EVENT_ACTION_GIVE
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KICK
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_ADD
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_CLEAR
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_REMOVE
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_READ
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_SOUND
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELEPORT
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_TITLE
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_BLOCK_KINDS
import dev.ilgax.venus.protocol.EVENT_DAYS
import dev.ilgax.venus.protocol.EVENT_EXTRA_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_LOGIC_KINDS
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_ADVANCEMENT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_BREAK
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_PLACE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_TRIGGER_MSPT_ABOVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYERS_REACH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_DEATH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_KILL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_LEAVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SERVER_START
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EVENT_TRIGGER_VARIABLE_CHANGE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventArea
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.MAX_EVENT_CRON_LENGTH
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
import dev.ilgax.venus.state.EventBlocksView
import dev.ilgax.venus.state.EventHistoryView
import dev.ilgax.venus.state.EventRulesView

/** A line of text with the colour the page draws it in. */
data class EventsLine(
    val text: String,
    val color: Int,
)

/** What building a rule's trigger from the form came to: the trigger, or what to tell the user. */
class TriggerResult(
    val trigger: EventTrigger?,
    val problem: String?,
)

/**
 * The names of the native text boxes of the Events page: the rule's name, its cooldown and the trigger's
 * value, an area's corners, an own block's inputs, the test's sample values and the palette's search, then
 * the blocks' boxes, which are named after their block and share a pool.
 */
object EventsFields {
    const val NAME = "event.name"
    const val COOLDOWN = "event.cooldown"
    const val TRIGGER = "event.trigger"
    const val TEST_PLAYER = "event.test.player"
    const val TEST_ONLINE = "event.test.online"
    const val TEST_TPS = "event.test.tps"
    const val TEST_MESSAGE = "event.test.message"
    const val SEARCH = "event.search"
    const val AREA_WORLD = "event.area.world"
    const val AREA_FROM = "event.area.from"
    const val AREA_TO = "event.area.to"

    /** What the blocks' boxes are keyed under; they come from a pool as they scroll into view. */
    const val BLOCK = "event.block"

    /** Sample values of a test beyond the first four, by their place in the list. */
    const val TEST_EXTRA_BOXES = 4

    fun testExtra(index: Int): String = "event.test.extra$index"

    fun input(index: Int): String = "event.input$index"

    fun block(
        id: Int,
        offset: Int,
    ): String = "$BLOCK.$id.$offset"

    /** The block id and offset [key] names, or null for another field. */
    fun blockBox(key: String): Pair<Int, Int>? {
        if (!key.startsWith("$BLOCK.")) return null
        val parts = key.removePrefix("$BLOCK.").split('.')
        return (parts[0].toIntOrNull() ?: return null) to (parts.getOrNull(1)?.toIntOrNull() ?: return null)
    }
}

/**
 * The Events page's decisions that need no screen: wording, which blocks the server offers, how the
 * trigger form reads and builds a rule's trigger, the page's sizes and when its pieces fit. Both the
 * classic and the Compose Events page use it, so they stay in step.
 */
object EventsModel {
    const val HEADER_HEIGHT = 22
    const val MIN_NAME_W = 80
    const val MIN_BLOCKS_H = 90
    const val MIN_TRIGGER_FIELD_W = 60
    const val LINE_HEIGHT = 12
    val ROW_HEIGHT: Int get() = 32 + VenusDimensions.GROW
    val BUTTON_H: Int get() = 18 + VenusDimensions.GROW
    val FIELD_H: Int get() = 18 + VenusDimensions.GROW
    const val DAY_H = 14
    const val PAD = Space.MD
    const val LABEL_W = 40
    const val KIND_W = 120
    const val NUMBER_W = 52
    const val LINK_W = 44
    const val REFRESH_W = 70
    const val TOGGLE_W = 26
    const val ROW_BUTTON_W = 44
    const val COOLDOWN_W = 44

    /** How long the page waits for the rules before it says the server didn't answer. */
    const val LOAD_TIMEOUT_MS = 6_000L

    /** How often the History tab asks for the runs again while it is open. */
    const val HISTORY_REFRESH_MS = 4_000L

    const val DEFAULT_TIME = "04:00"
    const val NO_RULES = "No rules yet. New rule makes the first one."
    const val COOLDOWN_PROBLEM = "The cooldown has to be a number of seconds."
    const val NO_RUNS = "Nothing has run since the server started"
    const val DELETE_MESSAGE = "The rule is removed from the server's events.json. A run in progress stops."
    const val DELETE_BLOCK_MESSAGE = "The block is removed from the server. One that is still used can't be deleted."
    const val NO_BLOCKS = "No blocks of your own yet. New block makes the first one."
    const val LOG_FOOTER = "Read when the history was loaded; it refreshes on its own"

    val TRIGGER_LABELS: Map<String, String> =
        mapOf(
            EVENT_TRIGGER_SCHEDULE to "On a schedule",
            EVENT_TRIGGER_PLAYER_JOIN to "Player joins",
            EVENT_TRIGGER_PLAYER_LEAVE to "Player leaves",
            EVENT_TRIGGER_SERVER_START to "Server starts",
            EVENT_TRIGGER_TPS_BELOW to "TPS below",
            EVENT_TRIGGER_MSPT_ABOVE to "MSPT above",
            EVENT_TRIGGER_PLAYERS_REACH to "Players reach",
            EVENT_TRIGGER_CHAT to "Chat contains",
            EVENT_TRIGGER_PLAYER_DEATH to "Player dies",
            EVENT_TRIGGER_PLAYER_KILL to "Player kills",
            EVENT_TRIGGER_BLOCK_BREAK to "Block broken",
            EVENT_TRIGGER_BLOCK_PLACE to "Block placed",
            EVENT_TRIGGER_AREA_ENTER to "Enters an area",
            EVENT_TRIGGER_ADVANCEMENT to "Advancement",
            EVENT_TRIGGER_COMMAND to "Command used",
            EVENT_TRIGGER_VARIABLE_CHANGE to "Variable changes",
            EVENT_TRIGGER_WEB_REQUEST to "Web request",
        )

    /** The triggers in the order the menu offers them with event extras: time, players, the world, the rest. */
    private val EXTRA_TRIGGER_ORDER =
        listOf(
            EVENT_TRIGGER_SCHEDULE,
            EVENT_TRIGGER_SERVER_START,
            EVENT_TRIGGER_PLAYER_JOIN,
            EVENT_TRIGGER_PLAYER_LEAVE,
            EVENT_TRIGGER_CHAT,
            EVENT_TRIGGER_COMMAND,
            EVENT_TRIGGER_PLAYER_DEATH,
            EVENT_TRIGGER_PLAYER_KILL,
            EVENT_TRIGGER_ADVANCEMENT,
            EVENT_TRIGGER_BLOCK_BREAK,
            EVENT_TRIGGER_BLOCK_PLACE,
            EVENT_TRIGGER_AREA_ENTER,
            EVENT_TRIGGER_VARIABLE_CHANGE,
            EVENT_TRIGGER_WEB_REQUEST,
            EVENT_TRIGGER_TPS_BELOW,
            EVENT_TRIGGER_MSPT_ABOVE,
            EVENT_TRIGGER_PLAYERS_REACH,
        )

    /** The triggers to offer; only servers with event [extras] know the newer ones. */
    fun triggerKinds(extras: Boolean): List<String> = if (extras) EXTRA_TRIGGER_ORDER else EVENT_TRIGGER_KINDS

    /** The triggers whose box holds a filter, a name or other text. */
    private val TEXT_TRIGGERS =
        setOf(
            EVENT_TRIGGER_CHAT,
            EVENT_TRIGGER_PLAYER_KILL,
            EVENT_TRIGGER_BLOCK_BREAK,
            EVENT_TRIGGER_BLOCK_PLACE,
            EVENT_TRIGGER_ADVANCEMENT,
            EVENT_TRIGGER_COMMAND,
            EVENT_TRIGGER_VARIABLE_CHANGE,
            EVENT_TRIGGER_WEB_REQUEST,
        )

    /** A corner written as `x y z` (commas work too), or null when it isn't three whole numbers. */
    fun parseCorner(text: String): List<Int>? {
        val parts = text.split(CORNER_GAP).filter { it.isNotEmpty() }
        if (parts.size != 3) return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    private val CORNER_GAP = Regex("[\\s,]+")
    const val CORNER_PROBLEM = "Enter a corner as x y z, e.g. 10 64 -20."
    val SCHEDULE_LABELS: Map<String, String> =
        mapOf(EVENT_SCHEDULE_DAILY to "Daily at", EVENT_SCHEDULE_INTERVAL to "Every", EVENT_SCHEDULE_CRON to "Cron")
    val TRIGGER_PLACEHOLDERS: Map<String, String> =
        mapOf(
            EVENT_SCHEDULE_DAILY to "HH:MM",
            EVENT_SCHEDULE_INTERVAL to "30",
            EVENT_SCHEDULE_CRON to "0 4 * * *",
            EVENT_TRIGGER_TPS_BELOW to "15",
            EVENT_TRIGGER_MSPT_ABOVE to "100",
            EVENT_TRIGGER_PLAYERS_REACH to "10",
            EVENT_TRIGGER_CHAT to "Text, e.g. help",
            EVENT_TRIGGER_PLAYER_KILL to "Any, or zombie, Steve",
            EVENT_TRIGGER_BLOCK_BREAK to "Any, or stone, *_ore",
            EVENT_TRIGGER_BLOCK_PLACE to "Any, or tnt, *_bed",
            EVENT_TRIGGER_ADVANCEMENT to "Any, or story/",
            EVENT_TRIGGER_COMMAND to "home",
            EVENT_TRIGGER_VARIABLE_CHANGE to "coins",
            EVENT_TRIGGER_WEB_REQUEST to "vote",
        )
    val TRIGGER_UNITS: Map<String, String> =
        mapOf(
            EVENT_SCHEDULE_INTERVAL to "minutes",
            EVENT_TRIGGER_MSPT_ABOVE to "ms",
            EVENT_TRIGGER_PLAYERS_REACH to "online",
        )
    val DEFAULT_TRIGGER_VALUES: Map<String, String> =
        mapOf(
            EVENT_SCHEDULE_DAILY to DEFAULT_TIME,
            EVENT_SCHEDULE_INTERVAL to "30",
            EVENT_SCHEDULE_CRON to "0 4 * * *",
            EVENT_TRIGGER_TPS_BELOW to "15",
            EVENT_TRIGGER_MSPT_ABOVE to "100",
            EVENT_TRIGGER_PLAYERS_REACH to "10",
        )

    /** What the form's footer says while [count] of its boxes can't be saved. */
    fun problemsLabel(count: Int): String =
        when (count) {
            0 -> ""
            1 -> "1 field needs fixing"
            else -> "$count fields need fixing"
        }

    fun triggerSummary(trigger: EventTrigger): String =
        when (trigger.kind) {
            EVENT_TRIGGER_SCHEDULE ->
                when (trigger.schedule) {
                    EVENT_SCHEDULE_DAILY -> {
                        val on =
                            if (trigger.days.isEmpty() || trigger.days.size == EVENT_DAYS.size) {
                                "Every day"
                            } else {
                                trigger.days.joinToString(", ") { it.replaceFirstChar(Char::uppercase) }
                            }
                        "$on at ${trigger.time}"
                    }
                    EVENT_SCHEDULE_INTERVAL -> "Every ${formatMinutes(trigger.intervalMinutes)}"
                    else -> "Cron ${trigger.cron}"
                }
            EVENT_TRIGGER_PLAYER_JOIN -> "When a player joins"
            EVENT_TRIGGER_PLAYER_LEAVE -> "When a player leaves"
            EVENT_TRIGGER_SERVER_START -> "When the server starts"
            EVENT_TRIGGER_TPS_BELOW -> "When TPS < ${formatNumber(trigger.threshold)}"
            EVENT_TRIGGER_MSPT_ABOVE -> "When MSPT > ${formatNumber(trigger.threshold)}"
            EVENT_TRIGGER_PLAYERS_REACH -> "When ${formatNumber(trigger.threshold)} players are online"
            EVENT_TRIGGER_CHAT -> "When chat contains \"${trigger.text}\""
            EVENT_TRIGGER_PLAYER_DEATH -> "When a player dies"
            EVENT_TRIGGER_PLAYER_KILL -> "When a player kills" + filterNote(trigger.text)
            EVENT_TRIGGER_BLOCK_BREAK -> "When a block is broken" + filterNote(trigger.text)
            EVENT_TRIGGER_BLOCK_PLACE -> "When a block is placed" + filterNote(trigger.text)
            EVENT_TRIGGER_AREA_ENTER -> "When a player enters an area" + trigger.area?.let { " in ${it.world}" }.orEmpty()
            EVENT_TRIGGER_ADVANCEMENT -> "When a player gets an advancement" + filterNote(trigger.text)
            EVENT_TRIGGER_COMMAND -> {
                val command = if (trigger.text.isBlank()) "a command" else "/${trigger.text}"
                "When $command is used" + if (trigger.opsOnly) " by an operator" else ""
            }
            EVENT_TRIGGER_VARIABLE_CHANGE -> "When ${trigger.text.ifBlank { "a variable" }} changes"
            EVENT_TRIGGER_WEB_REQUEST -> if (trigger.text.isBlank()) "On a web request" else "On web request ${trigger.text}"
            else -> trigger.kind
        }

    private fun filterNote(filter: String): String = if (filter.isBlank()) "" else " ($filter)"

    /** What [actions] do, in a line; [blockNames] are the server's own blocks' names by id. */
    fun actionsSummary(
        actions: List<EventAction>,
        blockNames: Map<String, String> = emptyMap(),
    ): String =
        actions.joinToString(", ") { action ->
            fun inner(list: List<EventAction>) = actionsSummary(list, blockNames)
            when (action.kind) {
                EVENT_ACTION_IF ->
                    "if (${inner(action.body)})" +
                        if (action.otherwise.isNotEmpty()) " else (${inner(action.otherwise)})" else ""
                EVENT_ACTION_REPEAT -> "${action.timesValue.ifEmpty { action.times.toString() }}× (${inner(action.body)})"
                EVENT_ACTION_EACH_PLAYER -> "each player (${inner(action.body)})"
                EVENT_ACTION_UNTIL -> "until (${inner(action.body)})"
                EVENT_ACTION_EACH_ITEM -> "each of ${action.variable} (${inner(action.body)})"
                EVENT_ACTION_CALL -> blockNames[action.block] ?: "my block"
                EVENT_ACTION_READ -> "read into ${action.variable}"
                EVENT_ACTION_LIST_ADD -> "add to ${action.variable}"
                EVENT_ACTION_LIST_REMOVE -> "remove from ${action.variable}"
                EVENT_ACTION_LIST_CLEAR -> "clear ${action.variable}"
                EVENT_ACTION_GIVE -> "give ${action.target} ${action.text}"
                EVENT_ACTION_TELEPORT -> "teleport ${action.target}"
                EVENT_ACTION_TITLE -> "title to ${action.target}"
                EVENT_ACTION_SOUND -> "sound ${action.text}"
                EVENT_ACTION_EFFECT -> "effect ${action.text}"
                EVENT_ACTION_KICK -> "kick ${action.target}"
                EVENT_ACTION_TELL -> "tell ${action.target}"
                EVENT_ACTION_SET -> "set ${action.variable}"
                EVENT_ACTION_CHANGE -> "change ${action.variable}"
                EVENT_ACTION_STOP -> "stop"
                EVENT_ACTION_COMMAND -> "/${action.text.removePrefix("/")}"
                EVENT_ACTION_BROADCAST -> "broadcast"
                EVENT_ACTION_WEBHOOK -> "webhook ${action.webhook}"
                EVENT_ACTION_WAIT -> "wait ${action.secondsValue.ifEmpty { formatSeconds(action.seconds) }}"
                EVENT_ACTION_PROFILE ->
                    "profile ${action.secondsValue.ifEmpty { formatSeconds(action.seconds) }}" +
                        if (action.onlySpikes) " (spikes > $PROFILE_SPIKE_MILLIS ms)" else ""
                EVENT_ACTION_BACKUP -> "backup"
                EVENT_ACTION_SCRIPT -> "script ${action.script}"
                else -> action.kind
            }
        }

    fun formatNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

    fun formatMinutes(minutes: Int): String = if (minutes >= 60 && minutes % 60 == 0) "${minutes / 60} h" else "$minutes min"

    fun formatSeconds(seconds: Int): String = RunTimes.formatSeconds(seconds)

    /** A run's time on this computer's clock, with the date when it wasn't today. */
    fun formatWhen(epochMillis: Long): String = RunTimes.formatWhen(epochMillis)

    /** What a hint line under the trigger says; empty for a daily schedule, which shows the days instead. */
    fun triggerHint(
        key: String,
        serverTime: String,
    ): String =
        when (key) {
            EVENT_SCHEDULE_INTERVAL -> "Counted from midnight, so every 30 minutes runs at :00 and :30"
            EVENT_SCHEDULE_CRON -> "minute hour day month weekday, e.g. 0 4 * * mon-fri  ·  server time $serverTime"
            EVENT_TRIGGER_PLAYER_JOIN -> "{player} is the player who joined"
            EVENT_TRIGGER_PLAYER_LEAVE -> "{player} is the player who left"
            EVENT_TRIGGER_SERVER_START -> "Runs once each time the server starts"
            EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE -> "Has to last 5 seconds, and fires again only after the server recovers"
            EVENT_TRIGGER_PLAYERS_REACH -> "Fires when the online count climbs to this number"
            EVENT_TRIGGER_CHAT -> "Ignores case  ·  {player} and {message} are the sender and their message"
            EVENT_TRIGGER_PLAYER_DEATH -> "{player} died; {event.killer} may be empty"
            EVENT_TRIGGER_PLAYER_KILL -> "{player} killed {event.target}; the filter is optional"
            EVENT_TRIGGER_BLOCK_BREAK, EVENT_TRIGGER_BLOCK_PLACE -> "{event.block}; optional filter, * matches anything"
            EVENT_TRIGGER_AREA_ENTER -> "Fires when a player walks in, both corners included"
            EVENT_TRIGGER_ADVANCEMENT -> "{event.title}; the filter is optional"
            EVENT_TRIGGER_COMMAND -> "Careful: {event.args} is text other people typed"
            EVENT_TRIGGER_VARIABLE_CHANGE -> "When a rule changes it: {event.value}, {event.old}"
            EVENT_TRIGGER_WEB_REQUEST -> "Careful: {web.…} is text other people typed"
            else -> ""
        }

    /** The line that says where a web request trigger listens, or that the server's web server is off. */
    fun webLine(
        listening: Boolean,
        name: String,
    ): String = if (listening) "POST /hook/${name.ifBlank { "<name>" }}" else "Off: set events.web in the server's config.yml"

    /** [text] broken at spaces into lines [width] wide as far as its words allow. */
    fun wrap(
        text: String,
        width: Int,
        widthOf: (String) -> Int,
    ): List<String> {
        val lines = mutableListOf<String>()
        for (word in text.split(' ')) {
            val joined = lines.lastOrNull()?.let { "$it $word" }
            if (joined != null && widthOf(joined) <= width) lines[lines.lastIndex] = joined else lines += word
        }
        return lines
    }

    /** What the trigger's text box is keyed by: the schedule kind for a schedule, otherwise the trigger kind. */
    fun triggerKey(
        kind: String,
        schedule: String,
    ): String = if (kind == EVENT_TRIGGER_SCHEDULE) schedule else kind

    /** Whether a trigger of [kind] has a value to type. */
    fun hasValue(kind: String): Boolean =
        kind != EVENT_TRIGGER_PLAYER_JOIN &&
            kind != EVENT_TRIGGER_PLAYER_LEAVE &&
            kind != EVENT_TRIGGER_SERVER_START &&
            kind != EVENT_TRIGGER_PLAYER_DEATH &&
            kind != EVENT_TRIGGER_AREA_ENTER

    /**
     * What the trigger box holds for each trigger (and schedule) when a rule is opened: the defaults, with the
     * rule's own value in its place. A new rule starts as a daily 04:00 schedule.
     */
    fun triggerValues(trigger: EventTrigger): Map<String, String> {
        val values = DEFAULT_TRIGGER_VALUES.toMutableMap()
        when (trigger.kind) {
            EVENT_TRIGGER_SCHEDULE -> {
                values[EVENT_SCHEDULE_DAILY] = trigger.time.ifBlank { DEFAULT_TIME }
                if (trigger.intervalMinutes > 0) values[EVENT_SCHEDULE_INTERVAL] = trigger.intervalMinutes.toString()
                if (trigger.cron.isNotBlank()) values[EVENT_SCHEDULE_CRON] = trigger.cron
            }
            EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE, EVENT_TRIGGER_PLAYERS_REACH ->
                values[trigger.kind] = formatNumber(trigger.threshold)
            in TEXT_TRIGGERS -> values[trigger.kind] = trigger.text
        }
        return values
    }

    /** The trigger the form describes, or what to tell the user when a number doesn't read. */
    fun buildTrigger(
        kind: String,
        schedule: String,
        value: String,
        days: Set<String>,
        opsOnly: Boolean = false,
        /** An area trigger's world and its two corners as `x y z`. */
        area: AreaDraft = AreaDraft(),
    ): TriggerResult {
        val trimmed = value.trim()
        val number = trimmed.replace(',', '.').toDoubleOrNull()
        val trigger =
            when (kind) {
                EVENT_TRIGGER_SCHEDULE ->
                    when (schedule) {
                        EVENT_SCHEDULE_DAILY -> EventTrigger(kind, schedule, time = trimmed, days = EVENT_DAYS.filter { it in days })
                        EVENT_SCHEDULE_INTERVAL -> EventTrigger(kind, schedule, intervalMinutes = trimmed.toIntOrNull() ?: 0)
                        else -> EventTrigger(kind, schedule, cron = trimmed.take(MAX_EVENT_CRON_LENGTH))
                    }
                EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE, EVENT_TRIGGER_PLAYERS_REACH -> {
                    if (number == null) return TriggerResult(null, "${TRIGGER_LABELS.getValue(kind)} needs a number.")
                    EventTrigger(kind, threshold = number)
                }
                EVENT_TRIGGER_COMMAND -> EventTrigger(kind, text = trimmed.removePrefix("/"), opsOnly = opsOnly)
                in TEXT_TRIGGERS -> EventTrigger(kind, text = trimmed)
                EVENT_TRIGGER_AREA_ENTER -> {
                    val corners = listOf(area.from, area.to)
                    if (corners.any { it.isNotBlank() && parseCorner(it) == null }) return TriggerResult(null, CORNER_PROBLEM)
                    val from = parseCorner(area.from)
                    val to = parseCorner(area.to)
                    // Left incomplete, the check before saving asks for the area.
                    val box =
                        if (from == null || to == null || area.world.isBlank()) {
                            null
                        } else {
                            EventArea(area.world.trim(), from[0], from[1], from[2], to[0], to[1], to[2])
                        }
                    EventTrigger(kind, area = box)
                }
                else -> EventTrigger(kind)
            }
        return TriggerResult(trigger, null)
    }

    /** The cooldown in [text] (empty is zero), or null when it isn't a whole number. */
    fun parseCooldown(text: String): Int? = text.trim().ifEmpty { "0" }.toIntOrNull()

    /**
     * The block kinds the server can run: "profile" needs a server that drives spark, "backup" one that
     * makes backups, "script" one with Minekt (it lists its scripts only then), the block kinds
     * need a server that knows blocks and the newer loops one that knows event logic.
     */
    fun actionKinds(
        profiler: Boolean,
        backups: Boolean,
        blocks: Boolean,
        logic: Boolean,
        minekt: Boolean,
        extras: Boolean = false,
    ): List<String> =
        (EVENT_ACTION_KINDS + if (extras) EVENT_EXTRA_ACTION_KINDS else emptyList()).filter {
            when (it) {
                EVENT_ACTION_PROFILE -> profiler
                EVENT_ACTION_BACKUP -> backups
                EVENT_ACTION_SCRIPT -> minekt
                in EVENT_BLOCK_KINDS -> blocks
                in EVENT_LOGIC_KINDS -> logic
                else -> true
            }
        }

    /** The newest run of each rule, by rule id (the history lists newest first). */
    fun lastRunByRule(runs: List<EventRunPacket>): Map<String, EventRunPacket> {
        val latest = mutableMapOf<String, EventRunPacket>()
        runs.forEach { run -> latest.putIfAbsent(run.ruleId, run) }
        return latest
    }

    /** The colour of a run's status dot: green when it worked, red when it failed, accent while it is running. */
    fun runColor(success: Boolean?): Int =
        when (success) {
            true -> VenusTheme.SUCCESS
            false -> VenusTheme.DANGER
            null -> VenusTheme.ACCENT
        }

    /** What a rule's last run says beside its name: "ran 14:05" or "failed Dec 10 03:00", and its colour. */
    fun lastRunLine(run: EventRunPacket): EventsLine {
        val text = "${if (run.success == false) "failed" else "ran"} ${formatWhen(run.at)}"
        val color =
            when (run.success) {
                true -> VenusTheme.TEXT_DISABLED
                false -> VenusTheme.DANGER
                null -> VenusTheme.ACCENT
            }
        return EventsLine(text, color)
    }

    /** The colour of a rule's dot: red when the server won't run it, green while it is on, grey while it is off. */
    fun ruleDotColor(
        enabled: Boolean,
        problem: String?,
    ): Int =
        when {
            problem != null -> VenusTheme.DANGER
            enabled -> VenusTheme.SUCCESS
            else -> VenusTheme.TEXT_DISABLED
        }

    /** The word beside a rule's dot, so its state reads without colour: Broken, On or Off. */
    fun ruleStateWord(
        enabled: Boolean,
        problem: String?,
    ): String =
        when {
            problem != null -> "Broken"
            enabled -> "On"
            else -> "Off"
        }

    /** The form's one line on what the rule does: "Every day at 03:00: backup". */
    fun sentence(
        trigger: EventTrigger,
        actions: List<EventAction>,
        blockNames: Map<String, String> = emptyMap(),
    ): String {
        val does = if (actions.isEmpty()) "nothing yet" else actionsSummary(actions, blockNames)
        return "${triggerSummary(trigger)}: $does"
    }

    /** A rule row's second line: why the server won't run it, or what it does. */
    fun ruleSummary(
        trigger: EventTrigger,
        actions: List<EventAction>,
        problem: String?,
        blockNames: Map<String, String> = emptyMap(),
    ): EventsLine =
        if (problem != null) {
            EventsLine("Not running: $problem", VenusTheme.DANGER)
        } else {
            EventsLine("${triggerSummary(trigger)}  ·  ${actionsSummary(actions, blockNames)}", VenusTheme.TEXT_DISABLED)
        }

    /** What the rules list says when it has nothing to list; null when it has rules. */
    fun rulesEmpty(
        view: EventRulesView,
        waitedOut: Boolean,
    ): String? =
        when {
            view.rules.isNotEmpty() -> null
            view.error != null -> view.error
            !view.loaded && waitedOut -> "The server didn't answer; try Refresh"
            !view.loaded -> "Loading rules..."
            else -> NO_RULES
        }

    /** What the My blocks list says when it has nothing to list; null when it has blocks. */
    fun blocksEmpty(view: EventBlocksView): String? =
        when {
            view.blocks.isNotEmpty() -> null
            view.error != null -> view.error
            !view.loaded -> "Loading blocks..."
            else -> NO_BLOCKS
        }

    /** An own block's second line: why it can't run, or its inputs. */
    fun blockLine(
        block: EventBlockDef,
        problem: String?,
    ): EventsLine =
        if (problem != null) {
            EventsLine("Not running: $problem", VenusTheme.DANGER)
        } else {
            val inputs = if (block.inputs.isEmpty()) "No inputs" else "Inputs: ${block.inputs.joinToString(", ")}"
            EventsLine(inputs, VenusTheme.TEXT_DISABLED)
        }

    /** What the history list says when it has nothing to list; null when it has runs. */
    fun historyEmpty(view: EventHistoryView): String? =
        when {
            view.runs.isNotEmpty() -> null
            view.error != null -> view.error
            !view.loaded -> "Loading history..."
            else -> NO_RUNS
        }

    /** The line under the header: a notice or error in warning colour, otherwise the server's time and webhooks. */
    fun caption(view: EventRulesView): EventsLine {
        val notice = view.notice ?: view.error
        if (notice != null) return EventsLine(notice, VenusTheme.WARNING)
        val hooks =
            if (view.webhooks.isEmpty()) {
                "No webhooks yet (events.webhooks in Venus's config.yml)"
            } else {
                "Webhooks: ${view.webhooks.joinToString(", ")}"
            }
        val text =
            listOf(
                view.serverTime.takeIf { it.isNotBlank() }?.let { "Server time $it" },
                hooks,
            ).filterNotNull().joinToString("  ·  ")
        return EventsLine(text, VenusTheme.TEXT_DISABLED)
    }

    /** The label of the Rules tab, with how many rules there are. */
    fun rulesTabLabel(count: Int): String = if (count > 0) "Rules ($count)" else "Rules"

    /** The colour of a line of a script's log. */
    fun logLineColor(line: String): Int =
        when {
            " ERROR " in line -> VenusTheme.DANGER
            " WARN " in line -> VenusTheme.WARNING
            line.startsWith(" ") -> VenusTheme.TEXT_DISABLED
            else -> VenusTheme.TEXT_MUTED
        }

    /** The title over a script's log. */
    fun logTitle(run: EventRunPacket): String = "minekt/logs/${run.script.orEmpty()}.log  ·  ${run.ruleName}, ${formatWhen(run.at)}"

    /** How many of a script's log lines fit a card [cardHeight] tall; the oldest lines are the ones dropped. */
    fun logLinesThatFit(
        cardHeight: Int,
        lineHeight: Int,
    ): Int {
        val top = LOG_TOP + BUTTON_H + LOG_GAP + LOG_SEPARATOR
        return ((cardHeight - LOG_BOTTOM - top) / (lineHeight + LOG_LINE_GAP)).coerceAtLeast(0)
    }

    /** Height of a log line: the text and the gap under it. */
    fun logLineHeight(lineHeight: Int): Int = lineHeight + LOG_LINE_GAP

    /** Whether the log's footer note fits under [shown] lines in a card [cardHeight] tall. */
    fun logFooterFits(
        cardHeight: Int,
        lineHeight: Int,
        shown: Int,
    ): Boolean {
        if (shown <= 0) return false
        val top = LOG_TOP + BUTTON_H + LOG_GAP + LOG_SEPARATOR
        return top + shown * (lineHeight + LOG_LINE_GAP) + lineHeight <= cardHeight - LOG_BOTTOM
    }

    private const val LOG_TOP = 8
    private const val LOG_GAP = Space.SM
    private const val LOG_SEPARATOR = 6
    private const val LOG_BOTTOM = 8
    private const val LOG_LINE_GAP = Space.XS

    // ---- Fit decisions ----

    /** Whether Refresh has room beside the tabs (and New rule, on the Rules tab). */
    fun refreshFits(
        innerWidth: Int,
        tabsWidth: Int,
        newWidth: Int?,
        gap: Int,
    ): Boolean {
        val right = innerWidth - if (newWidth != null) newWidth + gap else 0
        return right - REFRESH_W > tabsWidth + gap
    }

    /** Whether a rule row keeps its last-run label beside the name, given the width its text has. */
    fun lastRunBeside(
        textWidth: Int,
        labelWidth: Int,
    ): Boolean = textWidth - labelWidth - 8 >= MIN_NAME_W

    /** Whether the schedule's three kinds fit side by side, given the width of the trigger row after the kind. */
    fun schedulesSideBySide(
        available: Int,
        segmentsWidth: Int,
    ): Boolean = segmentsWidth + 8 + MIN_TRIGGER_FIELD_W <= available

    /** Whether the trigger's value is free text, which takes the room that is left. */
    fun wideValue(
        kind: String,
        key: String,
    ): Boolean = key == EVENT_SCHEDULE_CRON || kind in TEXT_TRIGGERS

    /** The least room the value box of trigger [kind] wants. */
    fun valueWidth(
        kind: String,
        key: String,
    ): Int = if (wideValue(kind, key)) MIN_TRIGGER_FIELD_W else NUMBER_W

    /**
     * How the "When" hat block fits [width]: what doesn't fit beside the trigger moves to a second line.
     * [segmentsWidth] and [menuWidth] are the schedule kinds side by side and as a menu ([segmentsWidth] null when
     * the trigger is no schedule), [valueWidth] the value box with its unit (null without one).
     */
    fun hatLayout(
        width: Int,
        whenWidth: Int,
        segmentsWidth: Int?,
        menuWidth: Int,
        valueWidth: Int?,
    ): HatLayout {
        val kindWidth = minOf(KIND_W, width - whenWidth - Space.SM)
        var left = width - whenWidth - Space.SM - kindWidth
        var segments = segmentsWidth != null && schedulesSideBySide(left - Space.SM, segmentsWidth)
        var scheduleBelow = false
        if (segmentsWidth != null) {
            val scheduleWidth = if (segments) segmentsWidth else menuWidth
            scheduleBelow = scheduleWidth + Space.SM > left
            if (scheduleBelow) {
                segments = schedulesSideBySide(width, segmentsWidth)
            } else {
                left -= scheduleWidth + Space.SM
            }
        }
        val valueBelow = valueWidth != null && (scheduleBelow || valueWidth + Space.SM > left)
        return HatLayout(kindWidth, segments, scheduleBelow, valueBelow)
    }

    /** Whether the days of a daily schedule fit [width] as full names, as two letters, or only on two lines. */
    fun dayLabels(
        width: Int,
        widthOf: (String) -> Int,
    ): DayLayout {
        val full = EVENT_DAYS.sumOf { widthOf(it.replaceFirstChar { c -> c.uppercase() }) + 16 } <= width
        val short = EVENT_DAYS.sumOf { widthOf(it.take(2).replaceFirstChar { c -> c.uppercase() }) + 12 }
        return DayLayout(full, wraps = !full && short > width)
    }

    /** The text of one day chip. */
    fun dayLabel(
        day: String,
        full: Boolean,
    ): String = (if (full) day else day.take(2)).replaceFirstChar { it.uppercase() }

    /** Under this page height the rule editor packs its form so the blocks keep room. */
    private const val SHORT_PAGE_H = 220

    fun isShort(height: Int): Boolean = height < SHORT_PAGE_H

    /**
     * Whether the hint under the blocks has room: the blocks keep at least [MIN_BLOCKS_H] above it. [height] is the
     * form's height and [lineHeight] the font's.
     */
    fun showsHint(
        height: Int,
        lineHeight: Int,
    ): Boolean {
        // The "When" hat block on top of the stack is not room for blocks.
        val hat = EventBlocksModel.HAT_BUMP_H + EventBlocksModel.HAT_PAD * 2 + FIELD_H + 4 + DAY_H
        val blocksTop = PAD + BUTTON_H + 8 + FIELD_H + 6 + hat
        val footerY = height - PAD - BUTTON_H
        val hintY = footerY - lineHeight - 6
        return hintY - 4 - blocksTop >= MIN_BLOCKS_H
    }

    /** The width the block editor has inside a rule form [innerWidth] wide. */
    fun blocksArea(innerWidth: Int): Int = innerWidth - PAD * 2

    /** The row buttons' share of a rule row: toggle, Run and Edit with their gaps and the margin. */
    const val ROW_BUTTONS_W = TOGGLE_W + 4 + ROW_BUTTON_W + 4 + ROW_BUTTON_W + 6
}

/** An area trigger as the form holds it: the world and two corners written as `x y z`. */
data class AreaDraft(
    val world: String = "",
    val from: String = "",
    val to: String = "",
)

/** How the days of a daily schedule are drawn: full names or two letters, on one line or two. */
data class DayLayout(
    val full: Boolean,
    val wraps: Boolean,
)

/** How the "When" hat block is laid out; see [EventsModel.hatLayout]. */
data class HatLayout(
    val kindWidth: Int,
    /** Whether the schedule kinds show side by side rather than in a menu. */
    val segments: Boolean,
    val scheduleBelow: Boolean,
    val valueBelow: Boolean,
)
