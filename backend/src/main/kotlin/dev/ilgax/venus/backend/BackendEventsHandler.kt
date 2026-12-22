package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_CALL
import dev.ilgax.venus.protocol.EVENT_DAYS
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_ADVANCEMENT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_BREAK
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_PLACE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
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
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventBlockDeletePacket
import dev.ilgax.venus.protocol.EventBlockSavePacket
import dev.ilgax.venus.protocol.EventBlocksGetPacket
import dev.ilgax.venus.protocol.EventBlocksPacket
import dev.ilgax.venus.protocol.EventHistoryGetPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventRulesGetPacket
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCK_DEFS
import dev.ilgax.venus.protocol.StatsPacket
import dev.ilgax.venus.protocol.eventBlockProblem
import dev.ilgax.venus.protocol.eventRuleProblem
import dev.ilgax.venus.protocol.flattenEventActions
import dev.ilgax.venus.protocol.isEventRuleId
import dev.ilgax.venus.protocol.parseEventTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.net.URI
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * The Events page's engine: keeps the rules from events.json, watches the clock, the stats and the
 * game events the platform reports, and runs a rule's actions in order when its trigger fires.
 * Actions always run on the server thread, through the scheduler, wherever the trigger came from; an
 * [EventRunner] takes each run through its blocks.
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

    /** The rules and own blocks in force; replaced as a whole under [lock]. */
    @Volatile
    private var book = EventBook.empty()
    private val runs = EventRuns { key -> startNextLater(key) }
    private val runner =
        EventRunner(platform, json, lock, runs, { variables }, profiler, backups, random, webhooks, clock, ::onVariableChange)
    private val pages = EventPages(json, platform.logger)
    private val scriptLogs = EventScriptLogs(platform)
    private val areas = EventAreas()
    private val web = EventWebServer(platform.logger, ::onWebRequest)
    private val lastFired = mutableMapOf<String, Long>()
    private var lastMinute = Long.MIN_VALUE
    private val streaks = mutableMapOf<String, Int>()
    private val disarmed = mutableSetOf<String>()
    private var lastOnline: Int? = null

    @Volatile
    private var latestStats: StatsPacket? = null
    private var samples = 0
    private var tickTask: BackendTask? = null
    private var areaTask: BackendTask? = null

    /** The commands last handed to the platform, or null before the first time. */
    private var publishedCommands: List<EventCommand>? = null
    private var started = false

    private val limits get() =
        platform.config.events.limits
            .coerced()

    /** Call once the server is up: loads the rules, starts the clock and fires the "server started" rules. */
    fun start() {
        reload()
        started = true
        publishedCommands = null
        publishCommands()
        updateWeb()
        tickTask?.cancel()
        tickTask = platform.scheduler.runRepeating(TICKS_PER_SECOND, TICKS_PER_SECOND) { tick() }
        areaTask?.cancel()
        areaTask = platform.scheduler.runRepeating(AREA_CHECK_TICKS, AREA_CHECK_TICKS) { checkAreas() }
        fireMatching(EVENT_TRIGGER_SERVER_START, { "Server started" })
    }

    fun shutdown() {
        started = false
        tickTask?.cancel()
        tickTask = null
        areaTask?.cancel()
        areaTask = null
        web.stop()
        areas.clear()
        if (variablesLazy.isInitialized()) variables.flush()
        synchronized(lock) { runs.clear() }
    }

    // ---- Triggers ----

    fun onPlayerJoin(name: String) = fireMatching(EVENT_TRIGGER_PLAYER_JOIN, { "$name joined" }, { mapOf("player" to name) })

    fun onPlayerLeave(name: String) {
        areas.forget(name)
        fireMatching(EVENT_TRIGGER_PLAYER_LEAVE, { "$name left" }, { mapOf("player" to name) })
    }

    /** May be called from a chat thread; the actions still run on the server thread. */
    fun onChat(
        name: String,
        message: String,
    ) = fireMatching(
        EVENT_TRIGGER_CHAT,
        { "$name said \"${message.take(60)}\"" },
        { mapOf("player" to name, "message" to message) },
    ) {
        it.trigger.text.isNotBlank() && message.contains(it.trigger.text.trim(), ignoreCase = true)
    }

    /** [player] died; [killer] is who or what did it, if anything, and [cause] the death message as plain text. */
    fun onPlayerDeath(
        player: String,
        killer: String?,
        cause: String,
    ) = fireMatching(
        EVENT_TRIGGER_PLAYER_DEATH,
        { "$player died" },
        { mapOf("player" to player, "event.killer" to killer.orEmpty(), "event.cause" to cause) },
    )

    /** [player] killed [target]: a player's name, or an entity id such as zombie. */
    fun onPlayerKill(
        player: String,
        target: String,
    ) {
        val name = target.removePrefix("minecraft:")
        fireMatching(
            EVENT_TRIGGER_PLAYER_KILL,
            { "$player killed $name" },
            { mapOf("player" to player, "event.target" to name) },
        ) { eventFilterMatches(it.trigger.text, name) }
    }

    fun onBlockBreak(
        player: String,
        world: String,
        block: String,
        x: Int,
        y: Int,
        z: Int,
    ) = onBlock(EVENT_TRIGGER_BLOCK_BREAK, "broke", player, world, block, x, y, z)

    fun onBlockPlace(
        player: String,
        world: String,
        block: String,
        x: Int,
        y: Int,
        z: Int,
    ) = onBlock(EVENT_TRIGGER_BLOCK_PLACE, "placed", player, world, block, x, y, z)

    private fun onBlock(
        kind: String,
        did: String,
        player: String,
        world: String,
        block: String,
        x: Int,
        y: Int,
        z: Int,
    ) {
        // Called for every block in the game, so nothing is built unless a rule listens.
        if (book.enabled(kind).isEmpty()) return
        val id = block.removePrefix("minecraft:")
        fireMatching(
            kind,
            { "$player $did $id" },
            { mapOf("player" to player, "event.block" to id) + place(world, x, y, z) },
        ) { eventFilterMatches(it.trigger.text, id) }
    }

    private fun place(
        world: String,
        x: Int,
        y: Int,
        z: Int,
    ) = mapOf("event.world" to world, "event.x" to x.toString(), "event.y" to y.toString(), "event.z" to z.toString())

    /** [player] made [advancement] (its id), shown as [title]. Recipe unlocks are left out. */
    fun onAdvancement(
        player: String,
        advancement: String,
        title: String,
    ) {
        if (advancement.substringAfter(':').startsWith("recipes/")) return
        fireMatching(
            EVENT_TRIGGER_ADVANCEMENT,
            { "$player got $title" },
            { mapOf("player" to player, "event.advancement" to advancement, "event.title" to title) },
        ) { it.trigger.text.isBlank() || advancement.contains(it.trigger.text.trim(), ignoreCase = true) }
    }

    /**
     * An event command was run; [player] is empty when the console ran it, and [args] is everything typed
     * after the name. Call on the server thread.
     */
    fun onCommand(
        name: String,
        player: String,
        args: String,
    ) = fireMatching(
        EVENT_TRIGGER_COMMAND,
        { "${player.ifEmpty { "The console" }} ran /$name" },
        {
            val words = args.trim().split(SPACES).filter { it.isNotEmpty() }
            mapOf("player" to player, "event.args" to args.trim()) +
                (1..COMMAND_ARGS).associate { "event.arg$it" to words.getOrElse(it - 1) { "" } }
        },
    ) {
        it.trigger.text.equals(name, ignoreCase = true) && (!it.trigger.opsOnly || player.isEmpty() || platform.isOperator(player))
    }

    /** Every few ticks: who walked into an area a rule watches. */
    internal fun checkAreas() {
        try {
            val rules = book.enabled(EVENT_TRIGGER_AREA_ENTER)
            if (rules.isEmpty()) {
                areas.clear()
                return
            }
            areas.update(rules, platform.playerPositions()).forEach { (rule, position) ->
                val values =
                    mapOf("player" to position.name) +
                        place(position.world, floor(position.x), floor(position.y), floor(position.z))
                fire(rule, "${position.name} entered the area", values, manual = false)
            }
        } catch (e: Exception) {
            platform.logger.warning("Venus events area check failed", e)
        }
    }

    private fun floor(value: Double): Int = kotlin.math.floor(value).toInt()

    /** A rule of [run] changed a variable: fires the rules watching it, unless the chain got too long. */
    private fun onVariableChange(
        run: EventRun,
        name: String,
        player: String,
        old: String,
        new: String,
    ) {
        val watching = book.enabled(EVENT_TRIGGER_VARIABLE_CHANGE).filter { it.trigger.text == name }
        if (watching.isEmpty()) return
        if (run.chain >= MAX_CHAIN) {
            synchronized(lock) {
                run.fail("Stopped a chain of rules after $MAX_CHAIN links: they keep setting each other off.")
            }
            return
        }
        val values = mapOf("player" to player, "event.value" to new, "event.old" to old)
        // A tick later at the earliest, so the run that made the change can end first.
        platform.scheduler.runLater(0) {
            watching.forEach { fire(it, "$name changed", values, manual = false, chain = run.chain + 1, cause = run) }
        }
    }

    /** A web request for [hook]; false when no rule listens to it. Called from the web server's threads. */
    private fun onWebRequest(
        hook: String,
        body: String,
        fields: Map<String, String>,
    ): Boolean {
        val rules = book.enabled(EVENT_TRIGGER_WEB_REQUEST).filter { it.trigger.text == hook }
        val values = mapOf("event.body" to body) + fields.mapKeys { "web.${it.key}" }
        rules.forEach { fire(it, "Web request to $hook", values, manual = false) }
        return rules.isNotEmpty()
    }

    /** Once a second: picks up edits to events.json, then checks the schedules and the stats. */
    internal fun tick() {
        try {
            if (++samples % RELOAD_EVERY_SECONDS == 0) reload()
            if (variablesLazy.isInitialized()) variables.flush()
            // A config reload may have changed what is allowed or where to listen.
            val limits = limits
            if (limits != book.limits) synchronized(lock) { apply(book.data) }
            updateWeb()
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
                book.enabled(EVENT_TRIGGER_SCHEDULE).filter { rule ->
                    val trigger = rule.trigger
                    when (trigger.schedule) {
                        EVENT_SCHEDULE_DAILY ->
                            parseEventTime(trigger.time) == minuteOfDay && (trigger.days.isEmpty() || day in trigger.days)
                        // Counted from local midnight, so "every 30 minutes" runs at :00 and :30.
                        EVENT_SCHEDULE_INTERVAL -> trigger.intervalMinutes > 0 && localMinute % trigger.intervalMinutes == 0L
                        EVENT_SCHEDULE_CRON -> book.crons[rule.id]?.matches(local) == true
                        else -> false
                    }
                }
            }
        due.forEach { fire(it, "Scheduled for ${now.format(CLOCK)}", emptyMap(), manual = false) }
    }

    private fun checkThresholds() {
        val watched = THRESHOLD_TRIGGERS.flatMap { book.enabled(it) }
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

    /** Fires the rules with a [kind] trigger that [matches]; nothing is built when there are none. */
    private fun fireMatching(
        kind: String,
        reason: () -> String,
        values: () -> Map<String, String> = { emptyMap() },
        matches: (EventRule) -> Boolean = { true },
    ) {
        val listening = book.enabled(kind)
        if (listening.isEmpty()) return
        val matching = listening.filter(matches)
        if (matching.isEmpty()) return
        val why = clean(reason())
        val tags = values()
        matching.forEach { fire(it, why, tags, manual = false) }
    }

    /**
     * Starts [rule] unless it is off, broken, cooling down or still running for the same player. Returns why
     * it didn't start, or null. [manual] (Run now) skips the on/off switch and the cooldown.
     *
     * An automatic firing that finds the run before it busy but not waiting is queued and starts after it.
     * It is dropped instead when that run caused it: [cause] made the change, or the run is executing its
     * blocks on this very thread. [fromQueue] starts a firing whose turn has come.
     */
    private fun fire(
        rule: EventRule,
        reason: String,
        values: Map<String, String>,
        manual: Boolean,
        chain: Int = 0,
        cause: EventRun? = null,
        fromQueue: Boolean = false,
    ): String? {
        val now = System.currentTimeMillis()
        val frequent = rule.trigger.kind in FREQUENT_TRIGGERS
        val run =
            synchronized(lock) {
                val book = book
                // The rule may have been changed or deleted since the trigger matched it.
                val current = book.rule(rule.id) ?: return "That rule no longer exists on the server."
                book.problems[current.id]?.let { return "This rule has a problem: $it" }
                if (!manual && !current.enabled) return "This rule is off."
                val key = "${current.id} ${values["player"].orEmpty().lowercase()}"
                val busy = runs.running(key)
                val behind = !fromQueue && (busy != null || runs.hasQueued(key))
                if (behind) {
                    val selfMade = busy != null && (busy === cause || busy.executingOn === Thread.currentThread())
                    if (manual || selfMade || busy?.waiting == true) return "This rule is still running."
                }
                val last = lastFired[current.id]
                if (!manual && last != null && now - last < current.cooldownSeconds * 1000L) return "This rule is cooling down."
                if (behind) {
                    runs.queue(key, EventFiring(current, reason, values, chain))
                    return "This rule is still running."
                }
                if (runs.full) return "Too many rules are running."
                lastFired[current.id] = now
                val stats = latestStats
                val placeholders =
                    mapOf(
                        "rule" to current.name,
                        "time" to clock().format(CLOCK),
                        "tps" to (stats?.tps?.toString() ?: ""),
                        "mspt" to (stats?.mspt?.toString() ?: ""),
                        "online" to (stats?.onlinePlayers?.toString() ?: ""),
                        "player" to "",
                        "message" to "",
                        "link" to "",
                        "backup" to "",
                    ) + values.mapValues { clean(it.value) }
                EventRun(
                    current.id,
                    current.name,
                    key,
                    now,
                    reason,
                    EventFrame(EventProgram.compile(current.actions)),
                    placeholders.toMutableMap(),
                    book.usableBlocks,
                    book.limits,
                    frequent,
                    chain,
                ).also(runs::add)
            }
        if (!frequent) platform.logger.info("Venus event \"${rule.name}\" fired: $reason")
        synchronized(lock) { run.task = platform.scheduler.runLater(0) { runner.advance(run) } }
        return null
    }

    /** A tick apart, so a long line of firings doesn't run all at once or on top of itself. */
    private fun startNextLater(key: String) {
        platform.scheduler.runLater(1) { startNext(key) }
    }

    /** Starts the firing that waited longest for [key], passing over those that may no longer run. */
    private fun startNext(key: String) {
        synchronized(lock) {
            while (!runs.isRunning(key) && runs.hasQueued(key)) {
                if (runs.full) return startNextLater(key)
                val firing = runs.next(key) ?: return
                fire(firing.rule, firing.reason, firing.values, manual = false, chain = firing.chain, fromQueue = true)
            }
        }
    }

    // ---- Panel requests ----

    fun handleRulesGet(
        player: BackendPlayer,
        packet: EventRulesGetPacket,
    ) {
        reload()
        val book = book
        val names =
            platform.config.events.webhooks.keys
                .sorted()
                .take(MAX_WEBHOOK_NAMES)
        val now = clock()
        val serverTime = "${now.format(CLOCK)} ${now.zone.id}"
        val scripts = scriptLogs.names()
        val info = EventRulesInfo(names, serverTime, scripts, store.loadError, web.listening)
        send(player, pages.rules(book, packet.requestId, packet.offset, info), EventRulesPacket.serializer())
    }

    /** The name of the loaded rule [id], for the activity log. */
    fun ruleName(id: String): String? = book.rule(id)?.name

    /** The name of the loaded own block [id], for the activity log. */
    fun blockName(id: String): String? =
        book.data.blocks
            .firstOrNull { it.id == id }
            ?.name

    fun handleSave(
        player: BackendPlayer,
        packet: EventRuleSavePacket,
    ) {
        val incoming = packet.rule.copy(name = packet.rule.name.trim())
        reload()
        val refuse = { why: String -> result(player, packet.requestId, "save", false, why) }
        val problem =
            eventRuleProblem(
                incoming,
                platform.config.events.webhooks.keys,
                hasMinekt(),
                limits,
                book.data.blocks.map { it.id },
            ) ?: EventBook.cronProblem(incoming) ?: takenProblem(incoming)
        if (problem != null) return refuse(problem)
        val saved =
            try {
                synchronized(lock) {
                    val current = book.rules
                    val rule: EventRule
                    val updated =
                        if (incoming.id.isEmpty()) {
                            if (current.size >= limits.rules) return refuse("A server can have at most ${limits.rules} rules.")
                            rule = incoming.copy(id = EventStore.newId(current.map { it.id }))
                            current + rule
                        } else {
                            if (current.none { it.id == incoming.id }) return refuse("That rule no longer exists on the server.")
                            rule = incoming
                            current.map { if (it.id == incoming.id) incoming else it }
                        }
                    save(book.data.copy(rules = updated))
                    // A changed trigger starts its thresholds over.
                    streaks.remove(rule.id)
                    disarmed.remove(rule.id)
                    rule
                }
            } catch (e: Exception) {
                platform.logger.warning("Venus could not save events.json", e)
                return refuse("Couldn't save: ${e.message ?: e.javaClass.simpleName}")
            }
        platform.logger.info("${player.name} saved Venus event rule \"${saved.name}\"")
        result(player, packet.requestId, "save", true, "Saved \"${saved.name}\".", saved.id)
    }

    /** Why [rule]'s command or hook name is already in use, or null. */
    private fun takenProblem(rule: EventRule): String? {
        val taken = mutableSetOf<String>()
        book.rules.filter { it.id != rule.id }.forEach { EventBook.nameProblem(it, taken) }
        EventBook.nameProblem(rule, taken)?.let { return it }
        val name = rule.trigger.text
        return if (rule.trigger.kind == EVENT_TRIGGER_COMMAND && platform.commandTaken(name)) {
            "The server already has a /$name command."
        } else {
            null
        }
    }

    private fun hasMinekt(): Boolean = runCatching { platform.minekt() }.getOrNull() != null

    fun handleAction(
        player: BackendPlayer,
        packet: EventRuleActionPacket,
    ) {
        reload()
        val rule = book.rule(packet.ruleId)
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
                val rules = book.rules
                val updated =
                    when (packet.action) {
                        "delete" -> rules.filterNot { it.id == rule.id }
                        else -> rules.map { if (it.id == rule.id) it.copy(enabled = packet.action == "enable") else it }
                    }
                save(book.data.copy(rules = updated))
                // Also ends a Run now of a rule that was already off.
                if (packet.action == "disable") runs.stop(rule.id, STOPPED_OFF)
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

    fun handleBlocksGet(
        player: BackendPlayer,
        packet: EventBlocksGetPacket,
    ) {
        reload()
        send(player, pages.blocks(book, packet.requestId, packet.offset), EventBlocksPacket.serializer())
    }

    fun handleBlockSave(
        player: BackendPlayer,
        packet: EventBlockSavePacket,
    ) {
        val incoming = packet.block.copy(name = packet.block.name.trim())
        reload()
        val refuse = { why: String -> result(player, packet.requestId, "save_block", false, why) }
        val problem =
            eventBlockProblem(
                incoming,
                platform.config.events.webhooks.keys,
                hasMinekt(),
                limits,
                book.data.blocks.map { it.id },
            )
        if (problem != null) return refuse(problem)
        val saved =
            try {
                synchronized(lock) {
                    val current = book.data.blocks
                    if (current.any { it.id != incoming.id && it.name.equals(incoming.name, ignoreCase = true) }) {
                        return refuse("Another block of yours is already called \"${incoming.name}\".")
                    }
                    val block: EventBlockDef
                    val updated =
                        if (incoming.id.isEmpty()) {
                            if (current.size >= MAX_EVENT_BLOCK_DEFS) {
                                return refuse("A server can have at most $MAX_EVENT_BLOCK_DEFS blocks of your own.")
                            }
                            block = incoming.copy(id = EventStore.newId(current.map { it.id }))
                            current + block
                        } else {
                            if (current.none { it.id == incoming.id }) return refuse("That block no longer exists on the server.")
                            block = incoming
                            current.map { if (it.id == incoming.id) incoming else it }
                        }
                    save(book.data.copy(blocks = updated))
                    block
                }
            } catch (e: Exception) {
                platform.logger.warning("Venus could not save events.json", e)
                return refuse("Couldn't save: ${e.message ?: e.javaClass.simpleName}")
            }
        platform.logger.info("${player.name} saved Venus event block \"${saved.name}\"")
        result(player, packet.requestId, "save_block", true, "Saved \"${saved.name}\".", saved.id)
    }

    fun handleBlockDelete(
        player: BackendPlayer,
        packet: EventBlockDeletePacket,
    ) {
        reload()
        val refuse = { why: String -> result(player, packet.requestId, "delete_block", false, why) }
        val name: String
        try {
            synchronized(lock) {
                val data = book.data
                val block =
                    data.blocks.firstOrNull { it.id == packet.blockId } ?: return refuse("That block no longer exists on the server.")
                name = block.name
                val users =
                    data.rules.filter { uses(it.actions, block.id) }.map { "rule \"${it.name}\"" } +
                        data.blocks.filter { it.id != block.id && uses(it.actions, block.id) }.map { "block \"${it.name}\"" }
                if (users.isNotEmpty()) {
                    val more = users.size - MAX_NAMED_USERS
                    val listed = users.take(MAX_NAMED_USERS).joinToString() + if (more > 0) " and $more more" else ""
                    return refuse("\"$name\" is still used by $listed.")
                }
                save(data.copy(blocks = data.blocks - block))
            }
        } catch (e: Exception) {
            platform.logger.warning("Venus could not save events.json", e)
            return refuse("Couldn't save: ${e.message ?: e.javaClass.simpleName}")
        }
        platform.logger.info("${player.name} deleted Venus event block \"$name\"")
        result(player, packet.requestId, "delete_block", true, "Deleted \"$name\".", packet.blockId)
    }

    private fun uses(
        actions: List<EventAction>,
        blockId: String,
    ): Boolean = flattenEventActions(actions).any { it.kind == EVENT_ACTION_CALL && it.block == blockId }

    fun handleHistoryGet(
        player: BackendPlayer,
        packet: EventHistoryGetPacket,
    ) {
        val listed = scriptLogs.withLogs(synchronized(lock) { runs.history.map { it.toPacket() to it.scriptJob } })
        val serializer = EventHistoryPacket.serializer()
        val build = { slice: List<EventRunPacket> -> EventHistoryPacket("event_history", packet.requestId, slice) }
        send(player, build(listed.take(pages.count(listed, serializer, build))), serializer)
    }

    // ---- Rules ----

    /** Re-reads events.json when it changed on disk. */
    private fun reload() {
        val loaded = store.loadIfChanged() ?: return
        synchronized(lock) { apply(loaded) }
    }

    /** Writes [data] and makes it live. Call with [lock] held. */
    private fun save(data: EventData) {
        store.save(data)
        apply(data)
    }

    /** Makes [data] what runs, ending the runs of rules that were deleted or turned off. Call with [lock] held. */
    private fun apply(data: EventData) {
        val previous = book
        val updated = EventBook.of(data, limits)
        book = updated
        previous.rules.forEach { old ->
            val new = updated.rule(old.id)
            if (new == null) {
                runs.stop(old.id, "Stopped: the rule was deleted")
            } else if (old.enabled && !new.enabled) {
                runs.stop(old.id, STOPPED_OFF)
            }
        }
        val ids = data.rules.mapTo(mutableSetOf()) { it.id }
        lastFired.keys.retainAll(ids)
        streaks.keys.retainAll(ids)
        disarmed.retainAll(ids)
        publishCommands()
    }

    /** Hands the platform the enabled commands on the server thread when they changed. */
    private fun publishCommands() {
        if (!started || book.commands == publishedCommands) return
        platform.scheduler.runLater(0) {
            val wanted = book.commands
            if (started && wanted != publishedCommands) {
                publishedCommands = wanted
                platform.setEventCommands(wanted)
            }
        }
    }

    private fun updateWeb() = web.update(platform.config.events.web)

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

    companion object {
        private const val TICKS_PER_SECOND = EventRunner.TICKS_PER_SECOND
        private const val RELOAD_EVERY_SECONDS = 5
        private const val SUSTAIN_SECONDS = 5
        private const val STARTUP_GRACE_SECONDS = 30
        private const val AREA_CHECK_TICKS = 5L
        private const val MAX_CHAIN = 8
        private const val COMMAND_ARGS = 9
        private const val MAX_WEBHOOK_NAMES = 100
        private const val MAX_NAMED_USERS = 3
        private const val STOPPED_OFF = "Stopped: the rule was turned off"
        private val SPACES = Regex("\\s+")
        private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val THRESHOLD_TRIGGERS = listOf(EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE, EVENT_TRIGGER_PLAYERS_REACH)

        /** Triggers that fire so often that they aren't logged and share history entries. */
        private val FREQUENT_TRIGGERS =
            setOf(
                EVENT_TRIGGER_BLOCK_BREAK,
                EVENT_TRIGGER_BLOCK_PLACE,
                EVENT_TRIGGER_PLAYER_KILL,
                EVENT_TRIGGER_AREA_ENTER,
                EVENT_TRIGGER_VARIABLE_CHANGE,
            )

        /** Player-typed text keeps to one line, so it can't add lines to a command or a message. */
        internal fun clean(value: String): String = value.filterNot { it.isISOControl() }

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
