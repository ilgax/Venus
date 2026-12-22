package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_DAYS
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
import dev.ilgax.venus.protocol.EventHistoryGetPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventRulesGetPacket
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.EventValues
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_EVENT_EACH_PLAYERS
import dev.ilgax.venus.protocol.MAX_EVENT_HISTORY
import dev.ilgax.venus.protocol.MAX_EVENT_REPEAT
import dev.ilgax.venus.protocol.MAX_EVENT_RULES
import dev.ilgax.venus.protocol.MAX_EVENT_RUN_STEPS
import dev.ilgax.venus.protocol.MAX_EVENT_SCRIPT_LOG_LINE
import dev.ilgax.venus.protocol.MAX_EVENT_SCRIPT_LOG_LINES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.PROFILE_STATE_DONE
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.protocol.eventRuleProblem
import dev.ilgax.venus.protocol.isEventRuleId
import dev.ilgax.venus.protocol.isEventVariable
import dev.ilgax.venus.protocol.parseEventTime
import dev.ilgax.venus.protocol.splitEventScriptArgs
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/** Posts a webhook body; [done] gets null on success, or what went wrong. It may run on another thread. */
fun interface EventWebhookSender {
    fun send(
        url: String,
        body: String,
        done: (String?) -> Unit,
    )
}

/**
 * The Events page's engine: keeps the rules from events.json, watches the clock, the stats and the
 * game events the platform reports, and runs a rule's actions in order when its trigger fires.
 * Actions always run on the server thread, through the scheduler, wherever the trigger came from.
 */
class BackendEventsHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now() },
    /** Runs the "profile" action; without it that action fails. */
    private val profiler: BackendProfilerHandler? = null,
    /** Runs the "backup" action; without it that action fails. */
    private val backups: BackendBackupsHandler? = null,
    /** For "chance" conditions: a number from 0 up to (not including) 100. */
    private val random: () -> Double = { kotlin.random.Random.nextDouble(100.0) },
    private val webhooks: EventWebhookSender = HttpEventWebhookSender(),
) {
    private val store by lazy { EventStore(platform.dataDirectory.resolve(EventStore.FILE_NAME), platform.logger) }
    private val variablesLazy = lazy { EventVariables(platform.dataDirectory.resolve(EventVariables.FILE_NAME), platform.logger) }
    private val variables by variablesLazy
    private val lock = Any()

    private var rules: List<EventRule> = emptyList()
    private var crons: Map<String, EventCron> = emptyMap()

    /** Rules kept but not run, by id: hand edits the panel would refuse. */
    private var problems: Map<String, String> = emptyMap()
    private val lastFired = mutableMapOf<String, Long>()
    private val running = mutableMapOf<String, Run>()
    private val history = ArrayDeque<Run>()
    private var lastMinute = Long.MIN_VALUE
    private val streaks = mutableMapOf<String, Int>()
    private val disarmed = mutableSetOf<String>()
    private var lastOnline: Int? = null
    private var latestStats: StatsPacket? = null
    private var samples = 0
    private var tickTask: BackendTask? = null

    /** Call once the server is up: loads the rules, starts the clock and fires the "server started" rules. */
    fun start() {
        reload()
        tickTask?.cancel()
        tickTask = platform.scheduler.runRepeating(TICKS_PER_SECOND, TICKS_PER_SECOND) { tick() }
        fireMatching("Server started", emptyMap()) { it.trigger.kind == EVENT_TRIGGER_SERVER_START }
    }

    fun shutdown() {
        tickTask?.cancel()
        tickTask = null
        if (variablesLazy.isInitialized()) variables.flush()
        synchronized(lock) {
            running.values.forEach { it.task?.cancel() }
            running.clear()
        }
    }

    // ---- Triggers ----

    fun onPlayerJoin(name: String) = fireMatching("$name joined", mapOf("player" to name)) { it.trigger.kind == EVENT_TRIGGER_PLAYER_JOIN }

    fun onPlayerLeave(name: String) = fireMatching("$name left", mapOf("player" to name)) { it.trigger.kind == EVENT_TRIGGER_PLAYER_LEAVE }

    /** May be called from a chat thread; the actions still run on the server thread. */
    fun onChat(
        name: String,
        message: String,
    ) = fireMatching("$name said \"${message.take(60)}\"", mapOf("player" to name, "message" to message)) {
        it.trigger.kind == EVENT_TRIGGER_CHAT && it.trigger.text.isNotBlank() && message.contains(it.trigger.text.trim(), ignoreCase = true)
    }

    /** Once a second: picks up edits to events.json, then checks the schedules and the stats. */
    internal fun tick() {
        try {
            if (++samples % RELOAD_EVERY_SECONDS == 0) reload()
            if (variablesLazy.isInitialized()) variables.flush()
            checkSchedules(clock())
            checkThresholds()
        } catch (e: Exception) {
            platform.logger.warning("Venus events tick failed", e)
        }
    }

    private fun checkSchedules(now: ZonedDateTime) {
        val minute = Math.floorDiv(now.toEpochSecond(), 60L)
        val due =
            synchronized(lock) {
                if (minute == lastMinute) return
                // A clock set back doesn't replay minutes, and a lag spike doesn't catch up on skipped ones.
                lastMinute = minute
                val local = now.toLocalDateTime()
                val minuteOfDay = local.hour * 60 + local.minute
                val day = EVENT_DAYS[local.dayOfWeek.value - 1]
                val localMinute = Math.floorDiv(now.toEpochSecond() + now.offset.totalSeconds, 60L)
                rules.filter { rule ->
                    val trigger = rule.trigger
                    trigger.kind == EVENT_TRIGGER_SCHEDULE &&
                        when (trigger.schedule) {
                            EVENT_SCHEDULE_DAILY ->
                                parseEventTime(trigger.time) == minuteOfDay && (trigger.days.isEmpty() || day in trigger.days)
                            // Counted from local midnight, so "every 30 minutes" runs at :00 and :30.
                            EVENT_SCHEDULE_INTERVAL -> trigger.intervalMinutes > 0 && localMinute % trigger.intervalMinutes == 0L
                            EVENT_SCHEDULE_CRON -> crons[rule.id]?.matches(local) == true
                            else -> false
                        }
                }
            }
        due.forEach { fire(it, "Scheduled for ${now.format(CLOCK)}", emptyMap(), manual = false) }
    }

    private fun checkThresholds() {
        val watched =
            synchronized(lock) {
                rules.filter { it.enabled && it.trigger.kind in THRESHOLD_TRIGGERS && it.id !in problems }
            }
        // Sampled even with no threshold rules: {tps}, {mspt} and {online} come from here.
        val stats =
            runCatching {
                json.decodeFromString(StatsPacket.serializer(), platform.buildStatsJson(listOf("tps", "mspt", "players")))
            }.getOrNull() ?: return
        val toFire = mutableListOf<Pair<EventRule, String>>()
        synchronized(lock) {
            latestStats = stats
            val previousOnline = lastOnline
            lastOnline = stats.onlinePlayers
            // TPS is meaningless while the server warms up.
            if (samples < STARTUP_GRACE_SECONDS) return
            watched.forEach { rule ->
                val threshold = rule.trigger.threshold
                when (rule.trigger.kind) {
                    EVENT_TRIGGER_PLAYERS_REACH -> {
                        val online = stats.onlinePlayers ?: return@forEach
                        if (previousOnline != null && previousOnline < threshold && online >= threshold) {
                            toFire += rule to "$online players online"
                        }
                    }
                    else -> {
                        val tps = stats.tps
                        val mspt = stats.mspt
                        val holds =
                            if (rule.trigger.kind == EVENT_TRIGGER_TPS_BELOW) {
                                tps != null && tps < threshold
                            } else {
                                mspt != null && mspt > threshold
                            }
                        if (!holds) {
                            streaks.remove(rule.id)
                            disarmed.remove(rule.id)
                            return@forEach
                        }
                        val streak = (streaks[rule.id] ?: 0) + 1
                        streaks[rule.id] = streak
                        // A dip has to last a few seconds, and fires once until the server recovers.
                        if (streak >= SUSTAIN_SECONDS && disarmed.add(rule.id)) {
                            val reading = if (rule.trigger.kind == EVENT_TRIGGER_TPS_BELOW) "TPS at $tps" else "MSPT at $mspt"
                            toFire += rule to "$reading for ${SUSTAIN_SECONDS}s"
                        }
                    }
                }
            }
        }
        toFire.forEach { (rule, reason) -> fire(rule, reason, emptyMap(), manual = false) }
    }

    private fun fireMatching(
        reason: String,
        values: Map<String, String>,
        matches: (EventRule) -> Boolean,
    ) {
        val matching = synchronized(lock) { rules.filter(matches) }
        matching.forEach { fire(it, reason, values, manual = false) }
    }

    /**
     * Starts [rule] unless it is off, broken, cooling down or still running. Returns why it didn't
     * start, or null. [manual] (Run now) skips the on/off switch and the cooldown.
     */
    private fun fire(
        rule: EventRule,
        reason: String,
        values: Map<String, String>,
        manual: Boolean,
    ): String? {
        val now = System.currentTimeMillis()
        val run =
            synchronized(lock) {
                problems[rule.id]?.let { return "This rule has a problem: $it" }
                if (!manual && !rule.enabled) return "This rule is off."
                if (running.containsKey(rule.id)) return "This rule is still running."
                val last = lastFired[rule.id]
                if (!manual && last != null && now - last < rule.cooldownSeconds * 1000L) return "This rule is cooling down."
                lastFired[rule.id] = now
                val stats = latestStats
                val placeholders =
                    mapOf(
                        "rule" to rule.name,
                        "time" to clock().format(CLOCK),
                        "tps" to (stats?.tps?.toString() ?: ""),
                        "mspt" to (stats?.mspt?.toString() ?: ""),
                        "online" to (stats?.onlinePlayers?.toString() ?: ""),
                        "player" to "",
                        "message" to "",
                        "link" to "",
                        "backup" to "",
                    ) + values.mapValues { clean(it.value) }
                Run(rule.id, rule.name, now, reason, EventProgram.compile(rule.actions), placeholders.toMutableMap()).also {
                    running[rule.id] = it
                    history.addFirst(it)
                    while (history.size > MAX_EVENT_HISTORY) history.removeLast()
                }
            }
        platform.logger.info("Venus event \"${rule.name}\" fired: $reason")
        synchronized(lock) { run.task = platform.scheduler.runLater(0) { advance(run) } }
        return null
    }

    /** Runs [run]'s blocks from where it stopped until the next wait (or backup, profile, script), or to the end. */
    private fun advance(run: Run) {
        while (true) {
            val op: EventProgram.Op
            val at: Int
            synchronized(lock) {
                if (run.stopped != null) return
                at = run.pc
                if (at >= run.program.ops.size) {
                    finish(run)
                    return
                }
                if (++run.executed > MAX_EVENT_RUN_STEPS) {
                    run.failures += "Stopped after $MAX_EVENT_RUN_STEPS blocks: check the repeat blocks."
                    finish(run)
                    return
                }
                op = run.program.ops[at]
                run.pc = at + 1
                run.current = op.number
            }
            when (op) {
                is EventProgram.Branch -> {
                    val holds = holds(run, op.condition, op.number)
                    synchronized(lock) {
                        run.done++
                        if (!holds) run.pc = op.elseAt
                    }
                }
                is EventProgram.Jump -> synchronized(lock) { run.pc = op.to }
                is EventProgram.Loop ->
                    synchronized(lock) {
                        run.done++
                        run.counters[at] = op.times
                        if (op.times <= 0) run.pc = op.endAt
                    }
                is EventProgram.Next ->
                    synchronized(lock) {
                        run.counters[op.loopAt]--
                        if (run.counters[op.loopAt] > 0) run.pc = op.loopAt + 1
                    }
                is EventProgram.EachStart -> startEach(run, at, op)
                is EventProgram.EachNext ->
                    synchronized(lock) {
                        val loop = run.players.getValue(op.startAt)
                        if (++loop.index < loop.names.size) {
                            run.placeholders["player"] = loop.names[loop.index]
                            run.pc = op.startAt + 1
                        } else {
                            run.placeholders["player"] = loop.previous
                            run.players.remove(op.startAt)
                        }
                    }
                is EventProgram.Until -> {
                    // A condition that can't be checked ends the loop, rather than spinning to the cap.
                    val holds = holds(run, op.condition, op.number, onFailure = true)
                    synchronized(lock) {
                        val capped = !holds && run.counters[at] >= MAX_EVENT_REPEAT
                        if (capped) run.failures += "Block ${op.number}: stopped after $MAX_EVENT_REPEAT turns"
                        if (holds || capped) {
                            run.done++
                            run.counters[at] = 0
                            run.pc = op.endAt
                        }
                    }
                }
                is EventProgram.UntilNext ->
                    synchronized(lock) {
                        run.counters[op.checkAt]++
                        run.pc = op.checkAt
                    }
                is EventProgram.Do -> if (!perform(run, op)) return
            }
        }
    }

    /** Whether [condition] holds for [run]; [onFailure], after noting why, when it can't be checked. */
    private fun holds(
        run: Run,
        condition: EventCondition,
        number: Int,
        onFailure: Boolean = false,
    ): Boolean =
        try {
            EventValues.holds(condition, { fill(it, run) }, platform::isOperator, random)
        } catch (e: Exception) {
            platform.logger.warning("Venus event \"${run.ruleName}\" block $number failed", e)
            synchronized(lock) { run.failures += "Block $number: ${e.message ?: e.javaClass.simpleName}" }
            onFailure
        }

    /** Takes the online players for the for-each-player at [at] and sets {player} to the first of them. */
    private fun startEach(
        run: Run,
        at: Int,
        op: EventProgram.EachStart,
    ) {
        val online =
            try {
                platform.onlinePlayerNames().sortedWith(String.CASE_INSENSITIVE_ORDER)
            } catch (e: Exception) {
                platform.logger.warning("Venus event \"${run.ruleName}\" block ${op.number} failed", e)
                synchronized(lock) { run.failures += "Block ${op.number}: ${e.message ?: e.javaClass.simpleName}" }
                emptyList()
            }
        synchronized(lock) {
            run.done++
            if (online.size > MAX_EVENT_EACH_PLAYERS && run.cappedLoops.add(op.number)) {
                run.failures += "Block ${op.number}: only the first $MAX_EVENT_EACH_PLAYERS players"
            }
            val names = online.take(MAX_EVENT_EACH_PLAYERS).map { clean(it) }
            if (names.isEmpty()) {
                run.pc = op.endAt
            } else {
                run.players[at] = EachLoop(names, run.placeholders["player"].orEmpty())
                run.placeholders["player"] = names.first()
            }
        }
    }

    /** Does one plain block; returns false when the run now waits (or ended) and [advance] must stop. */
    private fun perform(
        run: Run,
        op: EventProgram.Do,
    ): Boolean {
        val action = op.action
        val index = op.number - 1
        synchronized(lock) { run.done++ }
        when (action.kind) {
            EVENT_ACTION_WAIT -> {
                synchronized(lock) {
                    if (run.stopped != null) return false
                    run.waitingSeconds = action.seconds
                    run.task = platform.scheduler.runLater(action.seconds * TICKS_PER_SECOND) { advance(run) }
                }
                return false
            }
            EVENT_ACTION_STOP -> {
                synchronized(lock) { finish(run) }
                return false
            }
        }
        synchronized(lock) { run.waitingSeconds = 0 }
        if (action.kind == EVENT_ACTION_PROFILE || action.kind == EVENT_ACTION_BACKUP || action.kind == EVENT_ACTION_SCRIPT) {
            return !startAndWait(run, index, action)
        }
        val problem =
            try {
                performNow(run, action)
            } catch (e: Exception) {
                platform.logger.warning("Venus event \"${run.ruleName}\" block ${op.number} failed", e)
                e.message ?: e.javaClass.simpleName
            }
        if (problem != null) synchronized(lock) { run.failures += "Block ${op.number}: $problem" }
        return true
    }

    /** Ends [run] normally; call with [lock] held. */
    private fun finish(run: Run) {
        run.finished = true
        run.task = null
        if (running[run.ruleId] === run) running.remove(run.ruleId)
    }

    /**
     * Starts what a "profile", "backup" or "script" action asks for and returns true when [run] now waits for
     * it: it picks up again on the server thread once the result is in, with {link} or {backup} set, or once
     * the script began. Returns false when it couldn't start, after noting why.
     */
    private fun startAndWait(
        run: Run,
        index: Int,
        action: EventAction,
    ): Boolean {
        val by = "Event \"${run.ruleName}\""
        // Called from any thread when it's over: the change to the run, or why the step failed.
        val resume = { change: (() -> Unit)?, failure: String? ->
            platform.scheduler.runLater(0) {
                synchronized(lock) {
                    run.waitingOn = null
                    change?.invoke()
                    if (failure != null) run.failures += "Step ${index + 1}: $failure"
                }
                advance(run)
            }
            Unit
        }
        if (action.kind == EVENT_ACTION_SCRIPT) return startScript(run, index, action, resume)
        synchronized(lock) {
            run.waitingOn = if (action.kind == EVENT_ACTION_BACKUP) "Backing up" else "Profiling for ${formatSeconds(action.seconds)}"
        }
        val backups = backups
        val profiler = profiler
        val refused =
            if (action.kind == EVENT_ACTION_BACKUP) {
                if (backups == null) return noteRefusal(run, index, "This server's Venus can't make backups.")
                backups.startForEvent(by) { entry, failure ->
                    if (entry !=
                        null
                    ) {
                        resume({ run.placeholders["backup"] = entry.name }, null)
                    } else {
                        resume(null, failure ?: "The backup failed.")
                    }
                }
            } else {
                if (profiler == null) return noteRefusal(run, index, "This server's Venus can't profile.")
                profiler.startForEvent(action.seconds, action.onlySpikes, by) { profile ->
                    if (profile.state == PROFILE_STATE_DONE) {
                        resume({
                            run.placeholders["link"] = profile.link ?: profile.file.orEmpty()
                            run.link = profile.link
                        }, null)
                    } else {
                        resume(null, profile.message)
                    }
                }
            }
        return refused == null || noteRefusal(run, index, refused)
    }

    /**
     * Starts a Minekt script and waits until it began (it compiles first, which takes a few seconds). The
     * script keeps running on its own afterwards; if it later ends with an error, the run turns red.
     */
    private fun startScript(
        run: Run,
        index: Int,
        action: EventAction,
        resume: ((() -> Unit)?, String?) -> Unit,
    ): Boolean {
        val minekt =
            runCatching { platform.minekt() }.getOrNull()
                ?: return noteRefusal(run, index, "Minekt isn't installed on this server.")
        val name = action.script
        // Split before filling, so a placeholder's value stays one argument whatever it contains.
        val args = splitEventScriptArgs(action.text).map { fill(it, run) }
        synchronized(lock) {
            run.waitingOn = "Starting script $name"
            run.script = name
        }
        try {
            minekt.run(
                name,
                args,
                { failure -> resume(null, failure?.let { "Script $name didn't start: $it" }) },
                { reason, error ->
                    if (reason == "error") {
                        val why = "Script $name stopped with an error" + (error?.let { ": $it" } ?: "")
                        synchronized(lock) { run.failures += "Step ${index + 1}: $why" }
                        platform.logger.warning("Venus event \"${run.ruleName}\": $why")
                    }
                },
                { job -> synchronized(lock) { run.scriptJob = job } },
            )
        } catch (e: Exception) {
            platform.logger.warning("Venus event \"${run.ruleName}\" couldn't start script $name", e)
            return noteRefusal(run, index, "Script $name didn't start: ${e.message ?: e.javaClass.simpleName}")
        }
        return true
    }

    /** Notes why a step couldn't start; returns false, so the run goes on to the next step. */
    private fun noteRefusal(
        run: Run,
        index: Int,
        refused: String,
    ): Boolean {
        synchronized(lock) {
            run.waitingOn = null
            run.failures += "Step ${index + 1}: $refused"
        }
        return false
    }

    /** Does one action that finishes right away; returns what went wrong, or null. */
    private fun performNow(
        run: Run,
        action: EventAction,
    ): String? {
        val text = fill(action.text, run)
        return when (action.kind) {
            EVENT_ACTION_TELL -> {
                val target = fill(action.target, run).trim()
                if (platform.tell(target, text)) null else "${target.ifEmpty { "Nobody" }} isn't online."
            }
            EVENT_ACTION_SET -> variables.set(action.variable, run.placeholders["player"].orEmpty(), clean(text))
            EVENT_ACTION_CHANGE -> {
                val by = text.trim().replace(',', '.').toDoubleOrNull() ?: return "\"$text\" isn't a number."
                val player = run.placeholders["player"].orEmpty()
                val current =
                    variables
                        .get(action.variable, player)
                        .trim()
                        .replace(',', '.')
                        .toDoubleOrNull() ?: 0.0
                variables.set(action.variable, player, EventValues.formatNumber(current + by))
            }
            EVENT_ACTION_COMMAND -> {
                val command = text.trim().removePrefix("/")
                if (platform.runServerCommand(command)) null else "/$command didn't run."
            }
            EVENT_ACTION_BROADCAST -> {
                platform.broadcast(text)
                null
            }
            EVENT_ACTION_WEBHOOK -> {
                val url = platform.config.events.webhooks[action.webhook] ?: return "The server has no webhook named ${action.webhook}."
                synchronized(lock) { run.pendingWebhooks++ }
                webhooks.send(url, webhookBody(url, run, text)) { error ->
                    synchronized(lock) {
                        run.pendingWebhooks--
                        if (error != null) run.failures += "Webhook ${action.webhook}: $error"
                    }
                    if (error != null) platform.logger.warning("Venus event \"${run.ruleName}\" webhook ${action.webhook} failed: $error")
                }
                null
            }
            else -> "Unknown action ${action.kind}."
        }
    }

    private fun webhookBody(
        url: String,
        run: Run,
        text: String,
    ): String {
        val discord = runCatching { URI(url) }.getOrNull()?.let { isDiscordWebhook(it) } == true
        val body =
            if (discord) {
                buildJsonObject {
                    put("content", text.take(DISCORD_MAX_CONTENT))
                    // Chat text can end up in the message; it must not ping @everyone.
                    put("allowed_mentions", buildJsonObject { put("parse", buildJsonArray {}) })
                }
            } else {
                buildJsonObject {
                    put("rule", run.ruleName)
                    put("reason", run.reason)
                    put("message", text)
                    put("time", clock().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                }
            }
        return json.encodeToString(
            kotlinx.serialization.json.JsonObject
                .serializer(),
            body,
        )
    }

    /** [text] with the run's placeholders and the variables filled in; a variable nobody set reads as empty. */
    private fun fill(
        text: String,
        run: Run,
    ): String =
        EventValues.fill(
            text,
            { name ->
                run.placeholders[name] ?: if (isEventVariable(name)) variables.get(name, run.placeholders["player"].orEmpty()) else null
            },
            ::randomBetween,
        )

    /** A whole number from [from] to [to], both included, drawn from [random]. */
    private fun randomBetween(
        from: Int,
        to: Int,
    ): Int {
        val span = to.toLong() - from + 1
        return (from + (random() / 100.0 * span).toLong()).coerceAtMost(to.toLong()).toInt()
    }

    // ---- Panel requests ----

    fun handleRulesGet(
        player: BackendPlayer,
        packet: EventRulesGetPacket,
    ) {
        reload()
        val (all, broken) = synchronized(lock) { rules to problems }
        val names =
            platform.config.events.webhooks.keys
                .sorted()
        val now = clock()
        val serverTime = "${now.format(CLOCK)} ${now.zone.id}"
        val scripts = scriptNames()
        val offset = packet.offset.coerceAtMost(all.size)
        val page =
            fit(all.drop(offset), EventRulesPacket.serializer()) { slice ->
                val next = (offset + slice.size).takeIf { it < all.size && slice.isNotEmpty() }
                EventRulesPacket(
                    "event_rules",
                    packet.requestId,
                    offset,
                    all.size,
                    slice,
                    next,
                    names,
                    serverTime,
                    broken.filterKeys { id -> slice.any { it.id == id } },
                    store.loadError,
                    scripts,
                )
            }
        send(player, page, EventRulesPacket.serializer())
    }

    /** The name of the loaded rule [id], for the activity log. */
    fun ruleName(id: String): String? = synchronized(lock) { rules.firstOrNull { it.id == id }?.name }

    fun handleSave(
        player: BackendPlayer,
        packet: EventRuleSavePacket,
    ) {
        val incoming = packet.rule.copy(name = packet.rule.name.trim())
        val minekt = runCatching { platform.minekt() }.getOrNull() != null
        val problem = eventRuleProblem(incoming, platform.config.events.webhooks.keys, minekt) ?: cronProblem(incoming)
        if (problem != null) {
            result(player, packet.requestId, "save", false, problem)
            return
        }
        reload()
        val saved =
            try {
                synchronized(lock) {
                    val current = rules
                    val rule: EventRule
                    val updated =
                        if (incoming.id.isEmpty()) {
                            if (current.size >= MAX_EVENT_RULES) {
                                result(player, packet.requestId, "save", false, "A server can have at most $MAX_EVENT_RULES rules.")
                                return
                            }
                            rule = incoming.copy(id = EventStore.newId(current.map { it.id }))
                            current + rule
                        } else {
                            if (current.none { it.id == incoming.id }) {
                                result(player, packet.requestId, "save", false, "That rule no longer exists on the server.")
                                return
                            }
                            rule = incoming
                            current.map { if (it.id == incoming.id) incoming else it }
                        }
                    store.save(updated)
                    apply(updated)
                    // A changed trigger starts its thresholds over.
                    streaks.remove(rule.id)
                    disarmed.remove(rule.id)
                    rule
                }
            } catch (e: Exception) {
                platform.logger.warning("Venus could not save events.json", e)
                result(player, packet.requestId, "save", false, "Couldn't save: ${e.message ?: e.javaClass.simpleName}")
                return
            }
        platform.logger.info("${player.name} saved Venus event rule \"${saved.name}\"")
        result(player, packet.requestId, "save", true, "Saved \"${saved.name}\".", saved.id)
    }

    fun handleAction(
        player: BackendPlayer,
        packet: EventRuleActionPacket,
    ) {
        reload()
        val rule = synchronized(lock) { rules.firstOrNull { it.id == packet.ruleId } }
        if (rule == null || !isEventRuleId(packet.ruleId)) {
            result(player, packet.requestId, packet.action, false, "That rule no longer exists on the server.")
            return
        }
        if (packet.action == "run") {
            val refused = fire(rule, "Run now by ${player.name}", mapOf("player" to player.name), manual = true)
            if (refused != null) {
                result(player, packet.requestId, "run", false, refused, rule.id)
            } else {
                result(player, packet.requestId, "run", true, "Started \"${rule.name}\".", rule.id)
            }
            return
        }
        try {
            synchronized(lock) {
                val updated =
                    when (packet.action) {
                        "delete" -> rules.filterNot { it.id == rule.id }
                        else -> rules.map { if (it.id == rule.id) it.copy(enabled = packet.action == "enable") else it }
                    }
                store.save(updated)
                apply(updated)
                if (packet.action !=
                    "enable"
                ) {
                    stop(
                        rule.id,
                        if (packet.action ==
                            "delete"
                        ) {
                            "Stopped: the rule was deleted"
                        } else {
                            "Stopped: the rule was turned off"
                        },
                    )
                }
            }
        } catch (e: Exception) {
            platform.logger.warning("Venus could not save events.json", e)
            result(player, packet.requestId, packet.action, false, "Couldn't save: ${e.message ?: e.javaClass.simpleName}", rule.id)
            return
        }
        val message =
            when (packet.action) {
                "delete" -> "Deleted \"${rule.name}\"."
                "enable" -> "\"${rule.name}\" is on."
                else -> "\"${rule.name}\" is off."
            }
        platform.logger.info("${player.name}: Venus event rule ${packet.action} \"${rule.name}\"")
        result(player, packet.requestId, packet.action, true, message, rule.id)
    }

    fun handleHistoryGet(
        player: BackendPlayer,
        packet: EventHistoryGetPacket,
    ) {
        val runs = withScriptLogs(synchronized(lock) { history.map { it.toPacket() to it.scriptJob } })
        send(
            player,
            fit(runs, EventHistoryPacket.serializer()) {
                EventHistoryPacket("event_history", packet.requestId, it)
            },
            EventHistoryPacket.serializer(),
        )
    }

    /** The scripts Minekt can run, or null without Minekt; capped so the rules packet keeps room for rules. */
    private fun scriptNames(): List<String>? {
        val minekt = runCatching { platform.minekt() }.getOrNull() ?: return null
        return try {
            minekt.scripts().take(MAX_SCRIPT_NAMES)
        } catch (e: Exception) {
            platform.logger.warning("Venus could not list Minekt's scripts", e)
            emptyList()
        }
    }

    /**
     * Adds the end of the script's log to the newest few script runs. Read now, outside the lock, so a
     * script that keeps running can be followed by reopening the history.
     */
    private fun withScriptLogs(runs: List<Pair<EventRunPacket, Int?>>): List<EventRunPacket> {
        val minekt = runCatching { platform.minekt() }.getOrNull() ?: return runs.map { it.first }
        var left = SCRIPT_LOGS_IN_HISTORY
        return runs.map { (run, job) ->
            val script = run.script
            if (script == null || left <= 0) return@map run
            left--
            val lines =
                try {
                    // Read further back when only one run's lines are wanted, since others share the file.
                    minekt.logTail(script, if (job == null) MAX_EVENT_SCRIPT_LOG_LINES else SCRIPT_LOG_SCAN_LINES)
                } catch (e: Exception) {
                    platform.logger.warning("Venus could not read Minekt's log for $script", e)
                    emptyList()
                }
            val own = if (job == null) lines else linesOfJob(lines, job)
            run.copy(log = own.takeLast(MAX_EVENT_SCRIPT_LOG_LINES).map { clean(it).take(MAX_EVENT_SCRIPT_LOG_LINE) })
        }
    }

    /** The lines Minekt tagged `#job`, with the untagged detail lines (stack traces) that follow them. */
    private fun linesOfJob(
        lines: List<String>,
        job: Int,
    ): List<String> {
        var keep = false
        return lines.filter { line ->
            LOG_JOB.find(line)?.let { keep = it.groupValues[1].toIntOrNull() == job }
            keep
        }
    }

    // ---- Rules ----

    /** Re-reads events.json when it changed on disk. */
    private fun reload() {
        val loaded = store.loadIfChanged() ?: return
        synchronized(lock) { apply(loaded) }
    }

    /** Makes [updated] the live rules. Call with [lock] held. */
    private fun apply(updated: List<EventRule>) {
        val parsed = mutableMapOf<String, EventCron>()
        val broken = mutableMapOf<String, String>()
        updated.forEach { rule ->
            val problem = eventRuleProblem(rule, null) ?: cronProblem(rule)
            if (problem != null) {
                broken[rule.id] = problem
            } else if (rule.trigger.kind == EVENT_TRIGGER_SCHEDULE && rule.trigger.schedule == EVENT_SCHEDULE_CRON) {
                parsed[rule.id] = EventCron.parse(rule.trigger.cron)
            }
        }
        val ids = updated.mapTo(mutableSetOf()) { it.id }
        lastFired.keys.retainAll(ids)
        streaks.keys.retainAll(ids)
        disarmed.retainAll(ids)
        rules = updated
        crons = parsed
        problems = broken
    }

    private fun cronProblem(rule: EventRule): String? {
        if (rule.trigger.kind != EVENT_TRIGGER_SCHEDULE || rule.trigger.schedule != EVENT_SCHEDULE_CRON) return null
        return try {
            EventCron.parse(rule.trigger.cron)
            null
        } catch (e: IllegalArgumentException) {
            e.message
        }
    }

    /** Stops a running rule's remaining actions. Call with [lock] held. */
    private fun stop(
        ruleId: String,
        why: String,
    ) {
        val run = running.remove(ruleId) ?: return
        run.task?.cancel()
        run.task = null
        run.stopped = why
        run.finished = true
    }

    // ---- Helpers ----

    private fun result(
        player: BackendPlayer,
        requestId: String,
        action: String,
        success: Boolean,
        message: String,
        ruleId: String? = null,
    ) {
        send(
            player,
            EventResultPacket("event_result", requestId, action, success, message.take(MAX_ACTION_MESSAGE_LENGTH), ruleId),
            EventResultPacket.serializer(),
        )
    }

    private fun <T> send(
        player: BackendPlayer,
        packet: T,
        serializer: KSerializer<T>,
    ) {
        platform.sendData(player, json.encodeToString(serializer, packet))
    }

    /** The longest prefix of [items] whose packet still fits in one Venus payload. */
    private fun <T, P> fit(
        items: List<T>,
        serializer: KSerializer<P>,
        build: (List<T>) -> P,
    ): P {
        var count = items.size
        while (count > 0) {
            val packet = build(items.subList(0, count))
            if (json.encodeToString(serializer, packet).toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE) return packet
            count = (count * 3) / 4
        }
        return build(emptyList())
    }

    /** A for-each-player in progress; [previous] is what {player} was before it. */
    private class EachLoop(
        val names: List<String>,
        val previous: String,
    ) {
        var index = 0
    }

    /** One firing of a rule. Its fields change under [lock]. */
    private class Run(
        val ruleId: String,
        val ruleName: String,
        val at: Long,
        val reason: String,
        val program: EventProgram,
        val placeholders: MutableMap<String, String>,
    ) {
        /** The next op of [program] to run. */
        var pc = 0

        /** The number of the block running now (or last), as the editor counts them. */
        var current = 0

        /** Ops run so far, to stop runaway loops; and blocks done (an if or a loop counts once), for the summary. */
        var executed = 0
        var done = 0

        /** Turns left for each repeat, and turns taken for each repeat-until, by the index of its loop op. */
        val counters = IntArray(program.ops.size)

        /** Where each running for-each-player is, by the index of its start op. */
        val players = mutableMapOf<Int, EachLoop>()

        /** For-each-player blocks already noted for skipping players. */
        val cappedLoops = mutableSetOf<Int>()

        /** What a profile or backup step is waiting for, e.g. "Backing up". */
        var waitingOn: String? = null
        var link: String? = null

        /** The Minekt script a script step started, so the history can show its log. */
        var script: String? = null

        /** Minekt's job number for that script run, which tags its log lines. */
        var scriptJob: Int? = null
        var task: BackendTask? = null
        var waitingSeconds = 0
        var pendingWebhooks = 0
        var finished = false
        var stopped: String? = null
        val failures = mutableListOf<String>()

        fun toPacket(): EventRunPacket {
            val complete = finished && pendingWebhooks == 0
            val message =
                when {
                    stopped != null -> stopped!!
                    !finished && waitingSeconds > 0 -> "Waiting ${formatSeconds(waitingSeconds)} (block $current of ${program.blocks})"
                    !finished && waitingOn != null -> "$waitingOn (block $current of ${program.blocks})"
                    !finished -> "Running block $current of ${program.blocks}"
                    failures.isNotEmpty() -> failures.first() + if (failures.size > 1) " (and ${failures.size - 1} more)" else ""
                    !complete -> "Sending webhook..."
                    else -> if (done == 1) "Done" else "Done, $done blocks run"
                }
            val success =
                when {
                    stopped != null -> false
                    !complete -> null
                    else -> failures.isEmpty()
                }
            return EventRunPacket(ruleId, ruleName, at, reason.take(MAX_REASON_TEXT), success, message.take(MAX_RUN_MESSAGE), link, script)
        }
    }

    companion object {
        private const val TICKS_PER_SECOND = 20L
        private const val RELOAD_EVERY_SECONDS = 5
        private const val SUSTAIN_SECONDS = 5
        private const val STARTUP_GRACE_SECONDS = 30
        private const val DISCORD_MAX_CONTENT = 2000
        private const val MAX_REASON_TEXT = 100
        private const val MAX_RUN_MESSAGE = 200
        private const val MAX_SCRIPT_NAMES = 200
        private const val SCRIPT_LOGS_IN_HISTORY = 3

        /** How far back to look for one run's lines; Minekt caps a tail at 200. */
        private const val SCRIPT_LOG_SCAN_LINES = 200

        /** A Minekt log line: `yyyy-MM-dd HH:mm:ss LEVEL #job text`. */
        private val LOG_JOB = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\s+\S+\s+#(\d+)\b""")
        private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val THRESHOLD_TRIGGERS = setOf(EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE, EVENT_TRIGGER_PLAYERS_REACH)

        /** Player-typed text keeps to one line, so it can't add lines to a command or a message. */
        private fun clean(value: String): String = value.filterNot { it.isISOControl() }

        internal fun isDiscordWebhook(uri: URI): Boolean {
            val host = uri.host?.lowercase() ?: return false
            val discordHost = host == "discord.com" || host == "discordapp.com" || host.endsWith(".discord.com")
            return discordHost && uri.path.orEmpty().startsWith("/api/webhooks/")
        }

        internal fun formatSeconds(seconds: Int): String =
            when {
                seconds >= 3600 && seconds % 3600 == 0 -> "${seconds / 3600}h"
                seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} min"
                else -> "${seconds}s"
            }
    }
}

/** Sends webhooks with the JDK client on a background thread, so a slow endpoint never holds up the server. */
class HttpEventWebhookSender : EventWebhookSender {
    private val client: HttpClient by lazy {
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .executor(
                Executors.newSingleThreadExecutor { runnable ->
                    Thread(runnable, "Venus webhooks").apply { isDaemon = true }
                },
            ).build()
    }

    override fun send(
        url: String,
        body: String,
        done: (String?) -> Unit,
    ) {
        val request =
            HttpRequest
                .newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("User-Agent", "Venus")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        client
            .sendAsync(request, HttpResponse.BodyHandlers.discarding())
            .whenComplete { response, error ->
                done(
                    when {
                        error != null -> "couldn't reach it (${error.cause?.message ?: error.message ?: error.javaClass.simpleName})"
                        response.statusCode() !in 200..299 -> "answered HTTP ${response.statusCode()}"
                        else -> null
                    },
                )
            }
    }
}
