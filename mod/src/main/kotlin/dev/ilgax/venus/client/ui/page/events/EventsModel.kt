package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_BLOCK_KINDS
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_DAYS
import dev.ilgax.venus.protocol.EVENT_LOGIC_KINDS
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_MSPT_ABOVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYERS_REACH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_LEAVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SERVER_START
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import dev.ilgax.venus.protocol.MAX_EVENT_CRON_LENGTH
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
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
 * The names of the native text boxes the Events page declares: the rule's name, its cooldown and the
 * trigger's value, then a pool for the blocks. The blocks' boxes are handed out in block order (two per
 * block, [EventBlocksModel.FIELDS_PER_BLOCK]), so a box belongs to whichever block is at its position
 * and typing flows into the block by what the box's row says, never by box.
 */
object EventsFields {
    const val NAME = "event.name"
    const val COOLDOWN = "event.cooldown"
    const val TRIGGER = "event.trigger"
    const val BLOCK_POOL = MAX_EVENT_BLOCKS * EventBlocksModel.FIELDS_PER_BLOCK

    fun block(slot: Int): String = "event.block$slot"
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
        )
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
            else -> trigger.kind
        }

    fun actionsSummary(actions: List<EventAction>): String =
        actions.joinToString(", ") { action ->
            when (action.kind) {
                EVENT_ACTION_IF ->
                    "if (${actionsSummary(action.body)})" +
                        if (action.otherwise.isNotEmpty()) " else (${actionsSummary(action.otherwise)})" else ""
                EVENT_ACTION_REPEAT -> "${action.times}× (${actionsSummary(action.body)})"
                EVENT_ACTION_TELL -> "tell ${action.target}"
                EVENT_ACTION_SET -> "set ${action.variable}"
                EVENT_ACTION_CHANGE -> "change ${action.variable}"
                EVENT_ACTION_STOP -> "stop"
                EVENT_ACTION_COMMAND -> "/${action.text.removePrefix("/")}"
                EVENT_ACTION_BROADCAST -> "broadcast"
                EVENT_ACTION_WEBHOOK -> "webhook ${action.webhook}"
                EVENT_ACTION_WAIT -> "wait ${formatSeconds(action.seconds)}"
                EVENT_ACTION_PROFILE ->
                    "profile ${formatSeconds(action.seconds)}" +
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
            else -> ""
        }

    /** What the trigger's text box is keyed by: the schedule kind for a schedule, otherwise the trigger kind. */
    fun triggerKey(
        kind: String,
        schedule: String,
    ): String = if (kind == EVENT_TRIGGER_SCHEDULE) schedule else kind

    /** Whether a trigger of [kind] has a value to type. */
    fun hasValue(kind: String): Boolean =
        kind != EVENT_TRIGGER_PLAYER_JOIN && kind != EVENT_TRIGGER_PLAYER_LEAVE && kind != EVENT_TRIGGER_SERVER_START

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
            EVENT_TRIGGER_CHAT -> values[trigger.kind] = trigger.text
        }
        return values
    }

    /** The trigger the form describes, or what to tell the user when a number doesn't read. */
    fun buildTrigger(
        kind: String,
        schedule: String,
        value: String,
        days: Set<String>,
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
                EVENT_TRIGGER_CHAT -> EventTrigger(kind, text = trimmed)
                else -> EventTrigger(kind)
            }
        return TriggerResult(trigger, null)
    }

    /** The cooldown in [text] (empty is zero), or null when it isn't a whole number. */
    fun parseCooldown(text: String): Int? = text.trim().ifEmpty { "0" }.toIntOrNull()

    /**
     * The block kinds the server can run: "profile" needs a server that drives spark, "backup" one that
     * makes backups, "script" one with Minekt (it lists its scripts only then), and the block kinds
     * need a server that knows blocks.
     */
    fun actionKinds(
        profiler: Boolean,
        backups: Boolean,
        blocks: Boolean,
        minekt: Boolean,
    ): List<String> =
        EVENT_ACTION_KINDS.filter {
            when (it) {
                EVENT_ACTION_PROFILE -> profiler
                EVENT_ACTION_BACKUP -> backups
                EVENT_ACTION_SCRIPT -> minekt
                in EVENT_BLOCK_KINDS, in EVENT_LOGIC_KINDS -> blocks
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
    ): String =
        if (actions.isEmpty()) "${triggerSummary(trigger)}: nothing yet" else "${triggerSummary(trigger)}: ${actionsSummary(actions)}"

    /** Sample values the test puts in place of the placeholders. */
    private val SAMPLES: Map<String, String> =
        mapOf(
            "{player}" to "Steve",
            "{message}" to "hello",
            "{tps}" to "19.8",
            "{mspt}" to "12",
            "{online}" to "3",
            "{time}" to "03:00",
            "{link}" to "https://spark.lucko.me/example",
            "{backup}" to "backup-example.zip",
        )

    private fun fill(
        text: String,
        rule: String,
    ): String = SAMPLES.entries.fold(text.replace("{rule}", rule)) { acc, (key, value) -> acc.replace(key, value) }

    /**
     * What the rule would do if it fired now, one step a line and nested blocks indented, with sample values in
     * the placeholders. Nothing runs; conditions can't be judged, so both branches of an "if" are shown.
     */
    fun dryRun(
        actions: List<EventAction>,
        rule: String,
        depth: Int = 0,
    ): List<String> {
        val pad = "    ".repeat(depth)
        return actions.flatMap { action ->
            val text = fill(action.text, rule)
            when (action.kind) {
                EVENT_ACTION_COMMAND -> listOf("${pad}Run /${text.removePrefix("/")}")
                EVENT_ACTION_BROADCAST -> listOf("${pad}Say to everyone: $text")
                EVENT_ACTION_TELL -> listOf("${pad}Tell ${fill(action.target, rule)}: $text")
                EVENT_ACTION_WEBHOOK -> listOf("${pad}Post to webhook ${action.webhook}: $text")
                EVENT_ACTION_WAIT -> listOf("${pad}Wait ${formatSeconds(action.seconds)}")
                EVENT_ACTION_PROFILE -> listOf("${pad}Profile the server for ${formatSeconds(action.seconds)}")
                EVENT_ACTION_BACKUP -> listOf("${pad}Make a backup")
                EVENT_ACTION_SCRIPT -> listOf("${pad}Run the script ${action.script}")
                EVENT_ACTION_SET -> listOf("${pad}Set {${action.variable}} to $text")
                EVENT_ACTION_CHANGE -> listOf("${pad}Add $text to {${action.variable}}")
                EVENT_ACTION_STOP -> listOf("${pad}Stop here")
                EVENT_ACTION_REPEAT -> listOf("${pad}Do this ${action.times} times:") + dryRun(action.body, rule, depth + 1)
                EVENT_ACTION_IF ->
                    listOf("${pad}If ${conditionText(action.condition, rule)}:") + dryRun(action.body, rule, depth + 1) +
                        if (action.otherwise.isEmpty()) {
                            emptyList()
                        } else {
                            listOf("${pad}Otherwise:") +
                                dryRun(action.otherwise, rule, depth + 1)
                        }
                else -> listOf("$pad${action.kind}")
            }
        }
    }

    private fun conditionText(
        condition: EventCondition?,
        rule: String,
    ): String =
        when (condition?.kind) {
            null -> "always"
            EVENT_CONDITION_OP -> "${fill(condition.left, rule)} is an operator"
            EVENT_CONDITION_CHANCE -> "a ${condition.right}% chance comes up"
            else -> "${fill(condition.left, rule)} ${condition.op} ${fill(condition.right, rule)}"
        }

    /** A rule row's second line: why the server won't run it, or what it does. */
    fun ruleSummary(
        trigger: EventTrigger,
        actions: List<EventAction>,
        problem: String?,
    ): EventsLine =
        if (problem != null) {
            EventsLine("Not running: $problem", VenusTheme.DANGER)
        } else {
            EventsLine("${triggerSummary(trigger)}  ·  ${actionsSummary(actions)}", VenusTheme.TEXT_DISABLED)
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
    ): Boolean = key == EVENT_SCHEDULE_CRON || kind == EVENT_TRIGGER_CHAT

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
