package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_EFFECT
import dev.ilgax.venus.protocol.EVENT_ACTION_GIVE
import dev.ilgax.venus.protocol.EVENT_ACTION_KICK
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_ADD
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_CLEAR
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_REMOVE
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_READ
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_SOUND
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELEPORT
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_TITLE
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_PICK_NUMBER
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventValues
import dev.ilgax.venus.protocol.MAX_EVENT_CALL_DEPTH
import dev.ilgax.venus.protocol.MAX_EVENT_EACH_PLAYERS
import dev.ilgax.venus.protocol.MAX_EVENT_EFFECT_SECONDS
import dev.ilgax.venus.protocol.MAX_EVENT_WAIT_SECONDS
import dev.ilgax.venus.protocol.MAX_PROFILE_SECONDS
import dev.ilgax.venus.protocol.MIN_PROFILE_SECONDS
import dev.ilgax.venus.protocol.PROFILE_STATE_DONE
import dev.ilgax.venus.protocol.isEventVariable
import dev.ilgax.venus.protocol.splitEventScriptArgs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.floor

/** Told that a run changed a variable; [player] is empty for a server-wide one. */
internal fun interface EventVariableListener {
    fun changed(
        run: EventRun,
        name: String,
        player: String,
        old: String,
        new: String,
    )
}

/**
 * Takes a run through its blocks on the server thread, from where it stopped until the next wait (or
 * backup, profile, script or read), its share of steps for this tick, or the end.
 */
internal class EventRunner(
    private val platform: BackendPlatform,
    private val json: Json,
    private val lock: Any,
    private val runs: EventRuns,
    private val variables: () -> EventVariables,
    private val profiler: BackendProfilerHandler?,
    private val backups: BackendBackupsHandler?,
    private val random: () -> Double,
    private val webhooks: EventWebhookSender,
    private val clock: () -> ZonedDateTime,
    private val listener: EventVariableListener,
) {
    fun advance(run: EventRun) {
        run.executingOn = Thread.currentThread()
        try {
            takeSteps(run)
        } finally {
            run.executingOn = null
        }
    }

    private fun takeSteps(run: EventRun) {
        var steps = 0
        while (true) {
            val frame: EventFrame
            val op: EventProgram.Op
            val at: Int
            synchronized(lock) {
                if (run.stopped != null || run.finished) return
                frame = run.frames.lastOrNull() ?: return
                at = frame.pc
                if (at >= frame.program.ops.size) {
                    run.frames.removeLast()
                    if (run.frames.isEmpty()) {
                        runs.finish(run)
                        return
                    }
                    continue
                }
                if (steps >= EVENT_STEPS_PER_TICK) {
                    run.task = platform.scheduler.runLater(1) { advance(run) }
                    return
                }
                steps++
                if (++run.executed > run.limits.steps) {
                    run.fail("Stopped after ${run.limits.steps} blocks: check the repeat blocks.")
                    runs.finish(run)
                    return
                }
                op = frame.program.ops[at]
                frame.pc = at + 1
                run.current = op.number
                run.currentTotal = frame.program.blocks
                run.currentBlock = frame.name
                run.waitingSeconds = 0
            }
            when (op) {
                is EventProgram.Branch -> {
                    val holds = holds(run, frame, op.condition, op.number)
                    synchronized(lock) {
                        run.done++
                        if (!holds) frame.pc = op.elseAt
                    }
                }
                is EventProgram.Jump -> frame.pc = op.to
                is EventProgram.Loop -> startRepeat(run, frame, at, op)
                is EventProgram.Next ->
                    if (--frame.counters[op.loopAt] > 0) frame.pc = op.loopAt + 1
                is EventProgram.EachStart -> startEach(run, frame, at, op)
                is EventProgram.EachNext -> {
                    val loop = frame.players.getValue(op.startAt)
                    if (++loop.index < loop.names.size) {
                        run.placeholders["player"] = loop.names[loop.index]
                        frame.pc = op.startAt + 1
                    } else {
                        run.placeholders["player"] = loop.previous
                        frame.players.remove(op.startAt)
                    }
                }
                is EventProgram.ItemStart -> startItems(run, frame, at, op)
                is EventProgram.ItemNext -> nextItem(run, frame, op)
                is EventProgram.Until -> {
                    // A condition that can't be checked ends the loop, rather than spinning to the cap.
                    val holds = holds(run, frame, op.condition, op.number, onFailure = true)
                    synchronized(lock) {
                        val capped = !holds && frame.counters[at] >= run.limits.repeat
                        if (capped) run.fail("${where(frame, op.number)}: stopped after ${run.limits.repeat} turns")
                        if (holds || capped) {
                            run.done++
                            frame.counters[at] = 0
                            frame.pc = op.endAt
                        }
                    }
                }
                is EventProgram.UntilNext -> {
                    frame.counters[op.checkAt]++
                    frame.pc = op.checkAt
                }
                is EventProgram.Call -> call(run, frame, op)
                is EventProgram.Do -> if (!perform(run, frame, op)) return
            }
        }
    }

    private fun where(
        frame: EventFrame,
        number: Int,
    ): String = frame.name?.let { "\"$it\" block $number" } ?: "Block $number"

    /** Like [where] for blocks that wait for something, which the history calls steps. */
    private fun step(
        frame: EventFrame,
        number: Int,
    ): String = frame.name?.let { "\"$it\" block $number" } ?: "Step $number"

    private fun note(
        run: EventRun,
        message: String,
    ) = synchronized(lock) { run.fail(message) }

    private fun caught(
        run: EventRun,
        frame: EventFrame,
        number: Int,
        e: Exception,
    ) {
        platform.logger.warning("Venus event \"${run.ruleName}\" block $number failed", e)
        note(run, "${where(frame, number)}: ${e.message ?: e.javaClass.simpleName}")
    }

    /** Whether [condition] holds for [run]; [onFailure], after noting why, when it can't be checked. */
    private fun holds(
        run: EventRun,
        frame: EventFrame,
        condition: EventCondition,
        number: Int,
        onFailure: Boolean = false,
    ): Boolean =
        try {
            EventValues.holds(condition, { fill(it, run, frame) }, platform::isOperator, random) { list(run, it) }
        } catch (e: Exception) {
            caught(run, frame, number, e)
            onFailure
        }

    /**
     * The number a box holds: [plain], or what [value] gives when it isn't empty, rounded and kept in [range].
     * Null, after noting why, when that isn't a number.
     */
    private fun number(
        run: EventRun,
        frame: EventFrame,
        number: Int,
        plain: Int,
        value: String,
        range: IntRange,
    ): Int? {
        if (value.isEmpty()) return plain.coerceIn(range)
        val text =
            try {
                fill(value, run, frame).trim()
            } catch (e: Exception) {
                caught(run, frame, number, e)
                return null
            }
        val read = text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
        if (read == null) {
            note(run, "${where(frame, number)}: \"$text\" isn't a number.")
            return null
        }
        return floor(read + 0.5).coerceIn(range.first.toDouble(), range.last.toDouble()).toInt()
    }

    private fun startRepeat(
        run: EventRun,
        frame: EventFrame,
        at: Int,
        op: EventProgram.Loop,
    ) {
        val times = number(run, frame, op.number, op.times, op.timesValue, 1..run.limits.repeat)
        synchronized(lock) {
            run.done++
            frame.counters[at] = times ?: 0
            if (times == null) frame.pc = op.endAt
        }
    }

    /** Takes the online players for the for-each-player at [at] and sets {player} to the first of them. */
    private fun startEach(
        run: EventRun,
        frame: EventFrame,
        at: Int,
        op: EventProgram.EachStart,
    ) {
        val online =
            try {
                platform.onlinePlayerNames().sortedWith(String.CASE_INSENSITIVE_ORDER)
            } catch (e: Exception) {
                caught(run, frame, op.number, e)
                emptyList()
            }
        synchronized(lock) {
            run.done++
            if (online.size > MAX_EVENT_EACH_PLAYERS && run.cappedLoops.add(where(frame, op.number))) {
                run.fail("${where(frame, op.number)}: only the first $MAX_EVENT_EACH_PLAYERS players")
            }
            val names = online.take(MAX_EVENT_EACH_PLAYERS).map { BackendEventsHandler.clean(it) }
            if (names.isEmpty()) {
                frame.pc = op.endAt
            } else {
                frame.players[at] = EachLoop(names, run.placeholders["player"].orEmpty())
                run.placeholders["player"] = names.first()
            }
        }
    }

    private fun startItems(
        run: EventRun,
        frame: EventFrame,
        at: Int,
        op: EventProgram.ItemStart,
    ) {
        val items = list(run, op.list)
        synchronized(lock) {
            run.done++
            if (items.isEmpty()) {
                frame.pc = op.endAt
            } else {
                frame.items[at] = ItemLoop(items, run.placeholders[LOOP_ITEM], run.placeholders[LOOP_INDEX])
                run.placeholders[LOOP_ITEM] = items.first()
                run.placeholders[LOOP_INDEX] = "1"
            }
        }
    }

    private fun nextItem(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.ItemNext,
    ) {
        val loop = frame.items.getValue(op.startAt)
        synchronized(lock) {
            if (++loop.index < loop.items.size) {
                run.placeholders[LOOP_ITEM] = loop.items[loop.index]
                run.placeholders[LOOP_INDEX] = (loop.index + 1).toString()
                frame.pc = op.startAt + 1
            } else {
                restore(run, LOOP_ITEM, loop.previousItem)
                restore(run, LOOP_INDEX, loop.previousIndex)
                frame.items.remove(op.startAt)
            }
        }
    }

    private fun restore(
        run: EventRun,
        name: String,
        value: String?,
    ) {
        if (value == null) run.placeholders.remove(name) else run.placeholders[name] = value
    }

    /** Enters an own block, with its inputs filled in by the caller. */
    private fun call(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.Call,
    ) {
        synchronized(lock) { run.done++ }
        val block = run.blocks[op.action.block]
        if (block == null) {
            note(run, "${where(frame, op.number)}: that block of yours no longer exists.")
            return
        }
        // The rule's own frame doesn't count.
        if (run.frames.size > MAX_EVENT_CALL_DEPTH) {
            note(run, "${where(frame, op.number)}: blocks call each other more than $MAX_EVENT_CALL_DEPTH deep.")
            return
        }
        val inputs =
            try {
                block.inputs.associateWith { name ->
                    op.action.inputs[name]
                        ?.let { fill(it, run, frame) }
                        .orEmpty()
                }
            } catch (e: Exception) {
                caught(run, frame, op.number, e)
                return
            }
        val program = run.programs.getOrPut(block.id) { EventProgram.compile(block.actions) }
        synchronized(lock) { run.frames.addLast(EventFrame(program, inputs, block.name)) }
    }

    /** Does one plain block; returns false when the run now waits (or ended) and [advance] must stop. */
    private fun perform(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.Do,
    ): Boolean {
        val action = op.action
        synchronized(lock) { run.done++ }
        when (action.kind) {
            EVENT_ACTION_WAIT -> {
                val seconds =
                    number(run, frame, op.number, action.seconds, action.secondsValue, 1..MAX_EVENT_WAIT_SECONDS) ?: return true
                synchronized(lock) {
                    if (run.stopped != null) return false
                    run.waitingSeconds = seconds
                    run.task = platform.scheduler.runLater(seconds * TICKS_PER_SECOND) { advance(run) }
                }
                return false
            }
            EVENT_ACTION_STOP -> {
                synchronized(lock) { runs.finish(run) }
                return false
            }
            EVENT_ACTION_PROFILE, EVENT_ACTION_BACKUP, EVENT_ACTION_SCRIPT -> return !startAndWait(run, frame, op)
            EVENT_ACTION_READ -> return !startRead(run, frame, op)
        }
        val problem =
            try {
                performNow(run, frame, op)
            } catch (e: Exception) {
                platform.logger.warning("Venus event \"${run.ruleName}\" block ${op.number} failed", e)
                e.message ?: e.javaClass.simpleName
            }
        if (problem != null) note(run, "${where(frame, op.number)}: $problem")
        return true
    }

    /**
     * Runs a read block's command and returns true when [run] now waits a tick for what it answers. Returns
     * false when the command didn't run, after noting why.
     */
    private fun startRead(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.Do,
    ): Boolean {
        val action = op.action
        val lines = mutableListOf<String>()
        var kept = 0
        val command: String
        try {
            command = fill(action.text, run, frame).trim().removePrefix("/")
            val ran =
                platform.captureServerCommand(command) { line ->
                    synchronized(lines) {
                        if (kept < MAX_READ_COLLECTED) lines += line
                        kept += line.length
                    }
                }
            if (!ran) {
                note(run, "${where(frame, op.number)}: /$command didn't run.")
                return false
            }
        } catch (e: Exception) {
            caught(run, frame, op.number, e)
            return false
        }
        synchronized(lock) {
            if (run.stopped != null) return true
            run.waitingOn = EventRun.READING
            run.task =
                platform.scheduler.runLater(1) {
                    if (run.stopped == null) {
                        run.waitingOn = null
                        keepAnswer(run, frame, op, synchronized(lines) { lines.toList() })
                        advance(run)
                    }
                }
        }
        return true
    }

    private fun keepAnswer(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.Do,
        lines: List<String>,
    ) {
        val answer = BackendEventsHandler.clean(lines.joinToString(" "))
        val value =
            if (op.action.pick == EVENT_PICK_NUMBER) {
                val found = FIRST_NUMBER.find(answer)?.groupValues?.get(1)
                if (found == null) {
                    note(run, "${where(frame, op.number)}: the answer has no number.")
                    return
                }
                EventValues.formatNumber(found.toDouble())
            } else {
                answer.take(MAX_READ_LENGTH)
            }
        val problem =
            try {
                setVariable(run, op.action.variable, value)
            } catch (e: Exception) {
                platform.logger.warning("Venus event \"${run.ruleName}\" block ${op.number} failed", e)
                e.message ?: e.javaClass.simpleName
            }
        if (problem != null) note(run, "${where(frame, op.number)}: $problem")
    }

    private fun setVariable(
        run: EventRun,
        name: String,
        value: String,
    ): String? {
        val store = variables()
        val player = run.placeholders["player"].orEmpty()
        val old = store.get(name, player)
        store.set(name, player, value)?.let { return it }
        val new = store.get(name, player)
        if (new != old) {
            listener.changed(run, name, if (name.startsWith(EventVariables.PLAYER_PREFIX)) player else "", old, new)
        }
        return null
    }

    /**
     * Starts what a "profile", "backup" or "script" action asks for and returns true when [run] now waits for
     * it: it picks up again on the server thread once the result is in, with {link} or {backup} set, or once
     * the script began. Returns false when it couldn't start, after noting why.
     */
    private fun startAndWait(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.Do,
    ): Boolean {
        val action = op.action
        val step = step(frame, op.number)
        val by = "Event \"${run.ruleName}\""
        // Called from any thread when it's over: the change to the run, or why the step failed.
        val resume = { change: (() -> Unit)?, failure: String? ->
            platform.scheduler.runLater(0) {
                synchronized(lock) {
                    run.waitingOn = null
                    change?.invoke()
                    if (failure != null) run.fail("$step: $failure")
                }
                advance(run)
            }
            Unit
        }
        if (action.kind == EVENT_ACTION_SCRIPT) return startScript(run, frame, step, action, resume)
        val seconds =
            if (action.kind == EVENT_ACTION_PROFILE) {
                number(run, frame, op.number, action.seconds, action.secondsValue, MIN_PROFILE_SECONDS..MAX_PROFILE_SECONDS)
                    ?: return false
            } else {
                0
            }
        synchronized(lock) {
            run.waitingOn =
                if (action.kind == EVENT_ACTION_BACKUP) {
                    "Backing up"
                } else {
                    "Profiling for ${BackendEventsHandler.formatSeconds(seconds)}"
                }
        }
        val refused =
            if (action.kind == EVENT_ACTION_BACKUP) {
                val backups = backups ?: return noteRefusal(run, step, "This server's Venus can't make backups.")
                backups.startForEvent(by) { entry, failure ->
                    if (entry != null) {
                        resume({ run.placeholders["backup"] = entry.name }, null)
                    } else {
                        resume(null, failure ?: "The backup failed.")
                    }
                }
            } else {
                val profiler = profiler ?: return noteRefusal(run, step, "This server's Venus can't profile.")
                profiler.startForEvent(seconds, action.onlySpikes, by) { profile ->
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
        return refused == null || noteRefusal(run, step, refused)
    }

    /**
     * Starts a Minekt script and waits until it began (it compiles first, which takes a few seconds). The
     * script keeps running on its own afterwards; if it later ends with an error, the run turns red.
     */
    private fun startScript(
        run: EventRun,
        frame: EventFrame,
        step: String,
        action: EventAction,
        resume: ((() -> Unit)?, String?) -> Unit,
    ): Boolean {
        val minekt =
            runCatching { platform.minekt() }.getOrNull()
                ?: return noteRefusal(run, step, "Minekt isn't installed on this server.")
        val name = action.script
        try {
            // Split before filling, so a placeholder's value stays one argument whatever it contains.
            val args = splitEventScriptArgs(action.text).map { fill(it, run, frame) }
            synchronized(lock) {
                run.waitingOn = "Starting script $name"
                run.script = name
            }
            minekt.run(
                name,
                args,
                { failure -> resume(null, failure?.let { "Script $name didn't start: $it" }) },
                { reason, error ->
                    if (reason == "error") {
                        val why = "Script $name stopped with an error" + (error?.let { ": $it" } ?: "")
                        note(run, "$step: $why")
                        platform.logger.warning("Venus event \"${run.ruleName}\": $why")
                    }
                },
                { job -> synchronized(lock) { run.scriptJob = job } },
            )
        } catch (e: Exception) {
            platform.logger.warning("Venus event \"${run.ruleName}\" couldn't start script $name", e)
            return noteRefusal(run, step, "Script $name didn't start: ${e.message ?: e.javaClass.simpleName}")
        }
        return true
    }

    /** Notes why a step couldn't start; returns false, so the run goes on to the next step. */
    private fun noteRefusal(
        run: EventRun,
        step: String,
        refused: String,
    ): Boolean {
        synchronized(lock) {
            run.waitingOn = null
            run.fail("$step: $refused")
        }
        return false
    }

    /** Does one action that finishes right away; returns what went wrong, or null. */
    private fun performNow(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.Do,
    ): String? {
        val action = op.action
        val player = run.placeholders["player"].orEmpty()
        val text = { fill(action.text, run, frame) }
        return when (action.kind) {
            EVENT_ACTION_TELL -> {
                val message = text()
                val target = fill(action.target, run, frame).trim()
                if (platform.tell(target, message)) null else "${target.ifEmpty { "Nobody" }} isn't online."
            }
            EVENT_ACTION_SET -> setVariable(run, action.variable, BackendEventsHandler.clean(text()))
            EVENT_ACTION_CHANGE -> {
                val written = text()
                val by = written.trim().replace(',', '.').toDoubleOrNull() ?: return "\"$written\" isn't a number."
                val current =
                    variables()
                        .get(action.variable, player)
                        .trim()
                        .replace(',', '.')
                        .toDoubleOrNull() ?: 0.0
                setVariable(run, action.variable, EventValues.formatNumber(current + by))
            }
            EVENT_ACTION_LIST_ADD -> variables().addToList(action.variable, player, BackendEventsHandler.clean(text()))
            EVENT_ACTION_LIST_REMOVE -> {
                val written = fill(action.amount, run, frame).trim()
                val position = written.toIntOrNull() ?: return "\"$written\" isn't a position."
                variables().removeFromList(action.variable, player, position)
            }
            EVENT_ACTION_LIST_CLEAR -> variables().clearList(action.variable, player)
            EVENT_ACTION_COMMAND -> {
                val command = text().trim().removePrefix("/")
                if (platform.runServerCommand(command)) null else "/$command didn't run."
            }
            EVENT_ACTION_BROADCAST -> {
                platform.broadcast(text())
                null
            }
            EVENT_ACTION_WEBHOOK -> sendWebhook(run, action, text())
            EVENT_ACTION_GIVE, EVENT_ACTION_TELEPORT, EVENT_ACTION_TITLE,
            EVENT_ACTION_SOUND, EVENT_ACTION_EFFECT, EVENT_ACTION_KICK,
            -> playerBlock(run, frame, op)
            else -> "Unknown action ${action.kind}."
        }
    }

    private fun playerBlock(
        run: EventRun,
        frame: EventFrame,
        op: EventProgram.Do,
    ): String? {
        val action = op.action
        val seconds =
            if (action.kind == EVENT_ACTION_EFFECT) {
                // A value that isn't a number was noted already, and the block is skipped.
                number(run, frame, op.number, action.seconds, action.secondsValue, 1..MAX_EVENT_EFFECT_SECONDS) ?: return null
            } else {
                0
            }
        val blocks = EventPlayerBlocks({ raw, change -> fill(raw, run, frame, change) }, platform::onlinePlayerNames)
        val result = blocks.commands(action, seconds)
        result.problem?.let { return it }
        result.commands.forEach { if (!platform.runVanillaCommand(it)) return "/$it didn't run." }
        return null
    }

    private fun sendWebhook(
        run: EventRun,
        action: EventAction,
        text: String,
    ): String? {
        val url = platform.config.events.webhooks[action.webhook] ?: return "The server has no webhook named ${action.webhook}."
        synchronized(lock) { run.pendingWebhooks++ }
        webhooks.send(url, webhookBody(url, run, text)) { error ->
            synchronized(lock) {
                run.pendingWebhooks--
                if (error != null) run.fail("Webhook ${action.webhook}: $error")
                runs.settle(run)
            }
            if (error != null) platform.logger.warning("Venus event \"${run.ruleName}\" webhook ${action.webhook} failed: $error")
        }
        return null
    }

    private fun webhookBody(
        url: String,
        run: EventRun,
        text: String,
    ): String {
        val discord = runCatching { URI(url) }.getOrNull()?.let { BackendEventsHandler.isDiscordWebhook(it) } == true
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
        return json.encodeToString(JsonObject.serializer(), body)
    }

    private fun list(
        run: EventRun,
        name: String,
    ): List<String> = if (isEventVariable(name)) variables().list(name, run.placeholders["player"].orEmpty()) else emptyList()

    /**
     * [text] with the run's placeholders, what the game says about {player}, the frame's inputs and the
     * variables filled in; a variable nobody set reads as empty. [change] rewrites each value on its way in.
     */
    private fun fill(
        text: String,
        run: EventRun,
        frame: EventFrame,
        change: (String) -> String = { it },
    ): String =
        EventValues.fill(
            text,
            { name -> value(name, run, frame)?.let(change) },
            ::randomBetween,
        ) { list(run, it) }

    private fun value(
        name: String,
        run: EventRun,
        frame: EventFrame,
    ): String? {
        run.placeholders[name]?.let { return it }
        val player = run.placeholders["player"].orEmpty()
        val key = name.substringAfter('.', "")
        val read =
            when (name.substringBefore('.', "")) {
                "input" -> return frame.inputs[key]
                "who" -> if (player.isNotEmpty() && key in WHO_KEYS) platform.playerValue(player, key) else null
                "world" -> if (key in WORLD_KEYS) platform.worldValue(player, key) else null
                "score" -> if (player.isNotEmpty()) platform.score(player, key) else null
                else -> return if (isEventVariable(name)) variables().get(name, player) else null
            }
        return read?.let { BackendEventsHandler.clean(it) }
    }

    /** A whole number from [from] to [to], both included, drawn from [random]. */
    private fun randomBetween(
        from: Int,
        to: Int,
    ): Int {
        val span = to.toLong() - from + 1
        return (from + (random() / 100.0 * span).toLong()).coerceAtMost(to.toLong()).toInt()
    }

    companion object {
        const val TICKS_PER_SECOND = 20L

        /** Ops a run may do before it goes on in the next tick. */
        const val EVENT_STEPS_PER_TICK = 500
        private const val DISCORD_MAX_CONTENT = 2000
        private const val MAX_READ_LENGTH = 256
        private const val MAX_READ_COLLECTED = 4_096
        private const val LOOP_ITEM = "loop.item"
        private const val LOOP_INDEX = "loop.index"

        /** The first number standing on its own, without an NBT type suffix such as the f of 20.0f. */
        private val FIRST_NUMBER = Regex("(?<![A-Za-z0-9_.])(-?\\d+(?:\\.\\d+)?)(?:[bBsSlLfFdD])?(?![A-Za-z0-9_]|\\.\\d)")
        private val WHO_KEYS =
            setOf("health", "max_health", "food", "level", "x", "y", "z", "world", "gamemode", "item", "item_count")
        private val WORLD_KEYS = setOf("time", "day", "weather", "difficulty")
    }
}
