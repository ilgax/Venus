package dev.ilgax.venus.backend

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
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_ADD
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_REMOVE
import dev.ilgax.venus.protocol.EVENT_ACTION_READ
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_SOUND
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELEPORT
import dev.ilgax.venus.protocol.EVENT_ACTION_TITLE
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_CONDITION_IN_LIST
import dev.ilgax.venus.protocol.EVENT_PICK_NUMBER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_ADVANCEMENT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_BREAK
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_DEATH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_KILL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SERVER_START
import dev.ilgax.venus.protocol.EVENT_TRIGGER_VARIABLE_CHANGE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventArea
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventBlockDeletePacket
import dev.ilgax.venus.protocol.EventBlockSavePacket
import dev.ilgax.venus.protocol.EventBlocksGetPacket
import dev.ilgax.venus.protocol.EventBlocksPacket
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventHistoryGetPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventRulesGetPacket
import dev.ilgax.venus.protocol.EventRulesPacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.MAX_EVENT_RULE_BYTES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.eventRuleBytes
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventExtrasTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private val commands = mutableListOf<String>()
    private val vanilla = mutableListOf<String>()
    private val logged = mutableListOf<String>()
    private val published = mutableListOf<List<EventCommand>>()
    private val scheduler = TickScheduler()
    private val players = mutableListOf("Steve", "Alex")
    private var positions = listOf<EventPlayerPosition>()
    private var answer = listOf<String>()
    private var config = BackendEventConfig()
    private var scripts: List<String>? = null
    private lateinit var dir: Path
    private lateinit var platform: BackendPlatform
    private lateinit var handler: BackendEventsHandler

    @BeforeTest
    fun setup() {
        dir = createTempDirectory("venus-extras-test")
        platform = mockk(relaxed = true)
        every { platform.dataDirectory } returns dir
        every { platform.scheduler } returns scheduler
        every { platform.config } answers { BackendConfig(events = config) }
        every { platform.sendData(player, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        every { platform.runServerCommand(any()) } answers {
            commands += firstArg<String>()
            true
        }
        every { platform.runVanillaCommand(any()) } answers {
            vanilla += firstArg<String>()
            true
        }
        every { platform.captureServerCommand(any(), any()) } answers {
            val output = secondArg<(String) -> Unit>()
            answer.forEach(output)
            true
        }
        every { platform.minekt() } answers {
            scripts?.let { names -> mockk<BackendMinekt>(relaxed = true).also { every { it.scripts() } returns names } }
        }
        every { platform.isOperator(any()) } answers { firstArg<String>() == "Steve" }
        every { platform.onlinePlayerNames() } answers { players.toList() }
        every { platform.playerPositions() } answers { positions }
        every { platform.setEventCommands(any()) } answers {
            published += firstArg<List<EventCommand>>()
            Unit
        }
        every { platform.commandTaken(any()) } answers { firstArg<String>() == "home" }
        every { platform.playerValue(any(), any()) } answers { if (secondArg<String>() == "health") "17" else null }
        every { platform.worldValue(any(), any()) } returns "rain"
        every { platform.score(any(), any()) } answers { if (secondArg<String>() == "deathCount") "4" else null }
        val logger = mockk<BackendLogger>(relaxed = true)
        every { logger.info(any()) } answers {
            logged += firstArg<String>()
            Unit
        }
        every { logger.warning(any<String>()) } answers {
            logged += firstArg<String>()
            Unit
        }
        every { platform.logger } returns logger
        val now = ZonedDateTime.of(2026, 10, 23, 3, 59, 30, 0, ZoneId.of("UTC"))
        handler = BackendEventsHandler(platform, json, { now }, random = { 0.0 })
        handler.start()
        scheduler.run()
    }

    @AfterTest
    fun teardown() = handler.shutdown()

    private fun rule(
        trigger: EventTrigger,
        vararg actions: EventAction,
        name: String = "Rule",
    ) = EventRule("", name, true, trigger, actions.toList())

    private fun trigger(
        kind: String,
        text: String = "",
    ) = EventTrigger(kind, text = text)

    private inline fun <reified T> last(): T = json.decodeFromString<T>(sent.last())

    private fun save(rule: EventRule): EventResultPacket {
        handler.handleSave(player, EventRuleSavePacket("event_rule_save", "save", rule))
        return last()
    }

    private fun saved(rule: EventRule): String {
        val result = save(rule)
        assertTrue(result.success, result.message)
        return result.ruleId!!
    }

    private fun saveBlock(block: EventBlockDef): EventResultPacket {
        handler.handleBlockSave(player, EventBlockSavePacket("event_block_save", "block", block))
        return last()
    }

    private fun savedBlock(block: EventBlockDef): String {
        val result = saveBlock(block)
        assertTrue(result.success, result.message)
        return result.ruleId!!
    }

    private fun act(
        action: String,
        id: String,
    ): EventResultPacket {
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "act", action, id))
        return last()
    }

    private fun runNow(vararg actions: EventAction) {
        act("run", saved(rule(trigger(EVENT_TRIGGER_SERVER_START), *actions)))
        scheduler.run(50)
    }

    private fun history(): EventHistoryPacket {
        handler.handleHistoryGet(player, EventHistoryGetPacket("event_history_get", "history"))
        return last()
    }

    private fun page(offset: Int = 0): EventRulesPacket {
        handler.handleRulesGet(player, EventRulesGetPacket("event_rules_get", "get", offset))
        assertTrue(sent.last().toByteArray().size <= MAX_PACKET_SIZE)
        return last()
    }

    private fun command(text: String) = EventAction(EVENT_ACTION_COMMAND, text)

    private fun change(
        variable: String,
        by: String,
    ) = EventAction(EVENT_ACTION_CHANGE, by, variable = variable)

    private fun set(
        variable: String,
        value: String,
    ) = EventAction(EVENT_ACTION_SET, value, variable = variable)

    private fun repeatBlock(
        times: Int,
        vararg body: EventAction,
    ) = EventAction(EVENT_ACTION_REPEAT, times = times, body = body.toList())

    private fun call(
        block: String,
        inputs: Map<String, String> = emptyMap(),
    ) = EventAction(EVENT_ACTION_CALL, block = block, inputs = inputs)

    // ---- Limits ----

    @Test
    fun `the configured limits are sent, enforced and applied to stored rules when lowered`() {
        val id = saved(rule(trigger(EVENT_TRIGGER_SERVER_START), *Array(40) { command("x") }))
        assertEquals(EventLimits(), page().limits)

        config = BackendEventConfig(limits = EventLimits(blocks = 8, rules = 1, tests = 0))
        handler.tick()

        val lowered = page()
        assertEquals(EventLimits(blocks = 8, rules = 1, tests = 1), lowered.limits)
        assertEquals("A rule can have at most 8 blocks.", lowered.problems[id])
        assertEquals("A server can have at most 1 rules.", save(rule(trigger(EVENT_TRIGGER_SERVER_START), command("x"))).message)
    }

    @Test
    fun `a long run takes a share of steps each tick`() {
        val id = saved(rule(trigger(EVENT_TRIGGER_SERVER_START), repeatBlock(1_000, command("x"))))
        act("run", id)
        scheduler.run(0)
        val first = commands.size
        assertTrue(first in 1..250, "$first")
        assertNull(history().runs.single().success)

        scheduler.run(1)
        assertTrue(commands.size in first + 1..first + 250)
        scheduler.run(10)
        assertEquals(1_000, commands.size)
        assertEquals(true, history().runs.single().success)
    }

    @Test
    fun `a rule too big for a packet is refused`() {
        val big = rule(trigger(EVENT_TRIGGER_SERVER_START), *Array(60) { command("x".repeat(256)) })
        assertEquals("This rule is too big to save; move some blocks into a block of your own.", save(big).message)
    }

    private fun maximumRule(index: Int): EventRule {
        var filler = 46 * 256
        val actions = mutableListOf<EventAction>()
        while (filler > 0) {
            actions += command("y".repeat(minOf(256, filler)))
            filler -= 256
        }
        var rule = EventRule("r$index", "Big $index", true, trigger(EVENT_TRIGGER_SERVER_START), actions)
        while (eventRuleBytes(rule) > MAX_EVENT_RULE_BYTES) rule = rule.copy(actions = rule.actions.dropLast(1))
        val room = MAX_EVENT_RULE_BYTES - eventRuleBytes(rule) - eventRuleBytes(rule.copy(actions = listOf(command("")))) / 2
        if (room in 1..256) rule = rule.copy(actions = rule.actions + command("z".repeat(room)))
        assertTrue(eventRuleBytes(rule) in MAX_EVENT_RULE_BYTES - 400..MAX_EVENT_RULE_BYTES, "${eventRuleBytes(rule)}")
        return rule
    }

    @Test
    fun `paging reaches every maximum size rule beside long metadata, and skips one that can't fit`() {
        scripts = (1..200).map { "script-$it-".padEnd(64, 'a') }
        config = BackendEventConfig((1..40).associate { "hook$it".padEnd(32, 'h') to "https://example.com" })
        val huge = EventRule("huge", "Huge", true, trigger(EVENT_TRIGGER_SERVER_START), List(100) { command("x".repeat(256)) })
        val rules = listOf(maximumRule(1), huge, maximumRule(2), maximumRule(3))
        EventStore(dir.resolve("events.json"), mockk(relaxed = true)).save(EventData(rules))

        val listed = mutableListOf<String>()
        var packet = page()
        assertTrue("huge" in packet.problems)
        while (true) {
            listed += packet.rules.map { it.id }
            // The client asks on only while a page holds rules.
            val next = packet.nextOffset?.takeIf { packet.rules.isNotEmpty() } ?: break
            packet = page(next)
        }

        assertEquals(listOf("r1", "r2", "r3"), listed)
        assertEquals(40, packet.webhooks.size)
        assertTrue(packet.scripts!!.size > 50)
    }

    // ---- Values in number boxes ----

    @Test
    fun `number boxes take values, clamp them and skip the block when it is no number`() {
        val actions =
            arrayOf(
                set("n", "2.4"),
                EventAction(EVENT_ACTION_REPEAT, timesValue = "{n}", body = listOf(command("a"))),
                EventAction(EVENT_ACTION_REPEAT, timesValue = "{n * 0}", body = listOf(command("b"))),
                EventAction(EVENT_ACTION_REPEAT, timesValue = "{nothing}x", body = listOf(command("never"))),
                EventAction(EVENT_ACTION_WAIT, secondsValue = "{n - 1}"),
                command("end"),
            )
        act("run", saved(rule(trigger(EVENT_TRIGGER_SERVER_START), *actions)))
        scheduler.run()
        assertEquals(listOf("a", "a", "b"), commands)
        scheduler.run(30)

        assertEquals("end", commands.last())
        assertEquals("Block 6: \"x\" isn't a number.", history().runs.single().message)
    }

    // ---- Triggers ----

    @Test
    fun `death, kill, block and advancement triggers fill their tags and filter`() {
        saved(rule(trigger(EVENT_TRIGGER_PLAYER_DEATH), command("{player}|{event.killer}|{event.cause}|{event.none}")))
        saved(rule(trigger(EVENT_TRIGGER_PLAYER_KILL, "zombie, skel*"), command("killed {event.target}")))
        saved(rule(trigger(EVENT_TRIGGER_BLOCK_BREAK, "minecraft:*_ore"), command("{event.block} {event.x} {event.world}")))
        saved(rule(trigger(EVENT_TRIGGER_ADVANCEMENT, "story/"), command("got {event.title}")))

        handler.onPlayerDeath("Steve", null, "Steve fell\nhard")
        handler.onPlayerKill("Steve", "minecraft:skeleton")
        handler.onPlayerKill("Alex", "cow")
        handler.onBlockBreak("Steve", "overworld", "minecraft:iron_ore", 1, 2, 3)
        handler.onBlockBreak("Alex", "overworld", "minecraft:stone", 1, 2, 3)
        handler.onAdvancement("Steve", "minecraft:story/mine_stone", "Stone Age")
        handler.onAdvancement("Steve", "minecraft:recipes/story/x", "Recipe")
        scheduler.run()

        assertEquals(listOf("Steve||Steve fellhard|", "killed skeleton", "iron_ore 1 overworld", "got Stone Age"), commands)
    }

    @Test
    fun `runs are one per player and frequent rules share a history entry without log lines`() {
        saved(rule(trigger(EVENT_TRIGGER_PLAYER_JOIN), EventAction(EVENT_ACTION_WAIT, seconds = 1), command("hi {player}")))
        saved(rule(trigger(EVENT_TRIGGER_BLOCK_BREAK), command("broke"), name = "Miner"))
        handler.onPlayerJoin("Steve")
        scheduler.run()
        // Dropped, as the run is waiting.
        handler.onPlayerJoin("steve")
        handler.onPlayerJoin("Alex")
        scheduler.run(40)
        assertEquals(listOf("hi Steve", "hi Alex"), commands)

        logged.clear()
        repeat(60) {
            handler.onBlockBreak("Steve", "overworld", "stone", 0, 0, 0)
            scheduler.run()
        }

        assertTrue(logged.none { "Miner" in it }, "$logged")
        val runs = history().runs
        assertEquals(3, runs.size)
        assertEquals(60, runs.first().count)
    }

    @Test
    fun `no more than 100 runs go on at once and deleting the rule stops them all`() {
        val id = saved(rule(trigger(EVENT_TRIGGER_PLAYER_JOIN), EventAction(EVENT_ACTION_WAIT, seconds = 1), command("late")))
        (1..150).forEach { handler.onPlayerJoin("p$it") }
        scheduler.run()
        assertFalse(act("run", id).success)

        act("delete", id)
        scheduler.run(40)

        assertTrue(commands.isEmpty())
        assertTrue(history().runs.all { it.message == "Stopped: the rule was deleted" })
    }

    @Test
    fun `turning a rule off in the file stops its runs`() {
        val id = saved(rule(trigger(EVENT_TRIGGER_PLAYER_JOIN), EventAction(EVENT_ACTION_WAIT, seconds = 1), command("late")))
        handler.onPlayerJoin("Steve")
        scheduler.run()
        val file = dir.resolve("events.json")
        Files.writeString(file, Files.readString(file).replace("\"$id\",", "\"$id\", \"enabled\": false,"))
        Files.setLastModifiedTime(
            file,
            java.nio.file.attribute.FileTime
                .fromMillis(1),
        )
        page()
        scheduler.run(40)

        assertTrue(commands.isEmpty())
        assertEquals("Stopped: the rule was turned off", history().runs.single().message)
    }

    @Test
    fun `a player who leaves mid run is reported by the blocks that need them`() {
        saved(
            rule(
                trigger(EVENT_TRIGGER_PLAYER_JOIN),
                EventAction(EVENT_ACTION_WAIT, seconds = 1),
                EventAction(EVENT_ACTION_GIVE, "bread", target = "{player}"),
            ),
        )
        handler.onPlayerJoin("Steve")
        scheduler.run()
        players.remove("Steve")
        handler.onPlayerLeave("Steve")
        scheduler.run(20)

        assertTrue(vanilla.isEmpty())
        assertEquals("Block 2: Steve isn't online.", history().runs.single().message)
    }

    @Test
    fun `area rules fire on walking in, not on the first sight`() {
        val area = EventArea("minecraft:overworld", 10, 70, 10, 0, 60, 0)
        saved(rule(EventTrigger(EVENT_TRIGGER_AREA_ENTER, area = area), command("in {player} {event.x}")))
        val at = { name: String, x: Double -> EventPlayerPosition(name, "overworld", x, 64.0, 5.0) }

        fun look(vararg now: EventPlayerPosition) {
            positions = now.toList()
            handler.checkAreas()
            scheduler.run()
        }

        look(at("Steve", 5.0), at("Alex", 20.0))
        look(at("Steve", 5.0), at("Alex", 10.9))
        look(at("Steve", -0.5), at("Alex", 10.9))
        look(at("Steve", 0.5), at("Alex", 10.9))

        assertEquals(listOf("in Alex 10", "in Steve 0"), commands)
    }

    @Test
    fun `command rules are published, unique and limited to operators when asked`() {
        assertEquals(listOf(emptyList<EventCommand>()), published)
        val trigger = EventTrigger(EVENT_TRIGGER_COMMAND, text = "kit", opsOnly = true)
        val id = saved(rule(trigger, command("{player}:{event.args}:{event.arg2}:{event.arg9}")))
        scheduler.run()

        assertEquals(listOf(EventCommand("kit", true)), published.last())
        assertFalse(save(rule(trigger, command("x"))).success)
        assertEquals(
            "The server already has a /home command.",
            save(rule(trigger(EVENT_TRIGGER_COMMAND, "home"), command("x"))).message,
        )
        assertFalse(save(rule(trigger(EVENT_TRIGGER_COMMAND, "/Bad"), command("x"))).success)

        handler.onCommand("kit", "Alex", "one two")
        handler.onCommand("kit", "Steve", "one two")
        scheduler.run()
        assertEquals(listOf("Steve:one two:two:"), commands)

        act("disable", id)
        scheduler.run()
        assertEquals(emptyList(), published.last())
    }

    @Test
    fun `variable chains fire on real changes and stop after eight links`() {
        saved(rule(trigger(EVENT_TRIGGER_VARIABLE_CHANGE, "n"), command("{event.old}>{event.value}"), change("n", "1")))
        saved(rule(trigger(EVENT_TRIGGER_VARIABLE_CHANGE, "same"), command("never")))
        runNow(set("same", ""), set("n", "1"))

        assertEquals((0..7).map { "$it>${it + 1}" }, commands.map { it.replaceFirst(Regex("^>"), "0>") })
        assertTrue(history().runs.any { "chain of rules" in it.message })
    }

    @Test
    fun `a per player variable change names the player`() {
        saved(rule(trigger(EVENT_TRIGGER_VARIABLE_CHANGE, "player.coins"), command("{player} {event.value}")))
        saved(rule(trigger(EVENT_TRIGGER_PLAYER_JOIN), change("player.coins", "5")))
        handler.onPlayerJoin("Alex")
        scheduler.run()

        assertEquals(listOf("Alex 5"), commands)
    }

    // ---- Queued firings ----

    private fun killRule(
        vararg actions: EventAction,
        cooldown: Int = 0,
    ) = saved(rule(trigger(EVENT_TRIGGER_PLAYER_KILL), *actions).copy(cooldownSeconds = cooldown))

    private fun kill(vararg targets: String) = targets.forEach { handler.onPlayerKill("Steve", it) }

    /** Makes a server command named loop behave as the event command does: it fires at once. */
    private fun commandsFireRules() {
        every { platform.runServerCommand(any()) } answers {
            val words = firstArg<String>().split(" ", limit = 2)
            commands += firstArg<String>()
            handler.onCommand(words[0], "", words.getOrElse(1) { "" })
            true
        }
    }

    @Test
    fun `two kills in one tick give two runs in order with their own values`() {
        killRule(command("say {event.target}"))
        kill("zombie", "pig")
        scheduler.run()
        assertEquals(listOf("say zombie"), commands)
        scheduler.run(1)

        assertEquals(listOf("say zombie", "say pig"), commands)
        val run = history().runs.single()
        assertEquals(2, run.count)
        assertEquals(true, run.success)
    }

    @Test
    fun `at most a hundred firings wait and they start a tick apart`() {
        killRule(command("say {event.target}"))
        kill(*Array(150) { "mob$it" })
        scheduler.run()
        assertEquals(1, commands.size)
        scheduler.run(10)
        assertEquals(11, commands.size)
        scheduler.run(200)

        assertEquals((0..100).map { "say mob$it" }, commands)
    }

    @Test
    fun `a waiting run drops new firings but those queued before still follow`() {
        killRule(EventAction(EVENT_ACTION_WAIT, seconds = 1), command("say {event.target}"))
        kill("zombie", "pig")
        scheduler.run()
        kill("cow")
        scheduler.run(100)

        assertEquals(listOf("say zombie", "say pig"), commands)
    }

    @Test
    fun `a firing during a read step is queued`() {
        answer = listOf("1")
        killRule(EventAction(EVENT_ACTION_READ, "list", variable = "r"), command("say {event.target}"))
        kill("zombie")
        scheduler.run()
        assertTrue(commands.isEmpty())
        kill("pig")
        scheduler.run(10)

        assertEquals(listOf("say zombie", "say pig"), commands)
    }

    @Test
    fun `a run doesn't queue itself, directly or over several ticks`() {
        commandsFireRules()
        saved(rule(trigger(EVENT_TRIGGER_COMMAND, "loop"), command("loop")))
        handler.onCommand("loop", "", "")
        scheduler.run(10)
        assertEquals(listOf("loop"), commands)

        // The change is reported a tick later, while the run that made it is still going.
        saved(
            rule(
                trigger(EVENT_TRIGGER_VARIABLE_CHANGE, "n"),
                change("n", "1"),
                repeatBlock(100, *Array(6) { set("m", "1") }),
                name = "Own",
            ),
        )
        runNow(set("n", "1"))

        assertEquals(1, history().runs.count { it.ruleName == "Own" })
    }

    @Test
    fun `a firing from another thread while a run executes is queued`() {
        saved(rule(trigger(EVENT_TRIGGER_COMMAND, "loop"), command("say hi")))
        var first = true
        every { platform.runServerCommand(any()) } answers {
            commands += firstArg<String>()
            if (first) {
                first = false
                thread { handler.onCommand("loop", "", "") }.join()
            }
            true
        }
        handler.onCommand("loop", "", "")
        scheduler.run(10)

        assertEquals(listOf("say hi", "say hi"), commands)
    }

    @Test
    fun `a cooldown refuses the second firing and run now is refused while firings wait`() {
        val id = killRule(command("say {event.target}"), cooldown = 60)
        kill("zombie", "pig")
        scheduler.run(10)
        assertEquals(listOf("say zombie"), commands)

        commands.clear()
        act("delete", id)
        val free = killRule(command("say {event.target}"))
        // As the player Run now runs for.
        handler.onPlayerKill("Admin", "zombie")
        handler.onPlayerKill("Admin", "pig")
        scheduler.run()
        assertFalse(act("run", free).success)
        scheduler.run(10)
        assertEquals(listOf("say zombie", "say pig"), commands)
    }

    @Test
    fun `turning a rule off, deleting it or stopping the server drops what waits`() {
        fun queued(end: (String) -> Unit) {
            val id = killRule(command("say {event.target}"))
            kill("zombie", "pig", "cow")
            scheduler.run()
            end(id)
            scheduler.run(10)
            assertEquals(listOf("say zombie"), commands)
            commands.clear()
            act("delete", id)
        }
        queued {
            act("disable", it)
            act("enable", it)
        }
        queued { act("delete", it) }
        queued {
            save(rule(trigger(EVENT_TRIGGER_PLAYER_KILL), command("say {event.target}")).copy(id = it, enabled = false))
            act("enable", it)
        }
        queued {
            handler.shutdown()
            handler.start()
        }
    }

    // ---- Web requests ----

    private val token = "0123456789abcdef-secret"

    private fun listen(): Int {
        val port = ServerSocket(0).use { it.localPort }
        config = BackendEventConfig(web = BackendEventWebConfig(port, token = token))
        handler.tick()
        return port
    }

    private fun request(
        port: Int,
        path: String,
        body: String = "",
        method: String = "POST",
        headers: Map<String, String> = mapOf("Authorization" to "Bearer $token"),
    ): Int {
        val connection = URI("http://127.0.0.1:$port$path").toURL().openConnection() as HttpURLConnection
        connection.requestMethod = method
        headers.forEach(connection::setRequestProperty)
        if (method == "POST") {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        return connection.responseCode.also { connection.disconnect() }
    }

    @Test
    fun `web requests need the token and fire the rule named by the path`() {
        saved(rule(trigger(EVENT_TRIGGER_WEB_REQUEST, "shop"), command("{web.item_name}|{web.count}|{web.token}|{event.body}")))
        assertFalse(page().web)
        val port = listen()
        assertTrue(page().web)

        assertEquals(401, request(port, "/hook/shop", headers = emptyMap()))
        assertEquals(401, request(port, "/hook/nope", headers = mapOf("X-Venus-Token" to "wrong")))
        assertEquals(404, request(port, "/hook/nope"))
        assertEquals(405, request(port, "/hook/shop", method = "GET"))
        assertEquals(413, request(port, "/hook/shop", "x".repeat(9_000)))
        assertTrue(commands.isEmpty())
        assertEquals(202, request(port, "/hook/shop?token=$token", """{"Item-Name":"a\nb","count":3,"x":[1]}""", headers = emptyMap()))
        scheduler.run()

        assertEquals("ab|3||{\"Item-Name\":\"a\\nb\",\"count\":3,\"x\":[1]}", commands.single())
        assertFalse(sent.any { token in it })
        assertFalse(logged.any { token in it })
    }

    @Test
    fun `web forms are read, floods are refused and the server follows the config`() {
        saved(rule(trigger(EVENT_TRIGGER_WEB_REQUEST, "shop"), command("{web.who}")))
        val port = listen()
        val form = mapOf("X-Venus-Token" to token, "Content-Type" to "application/x-www-form-urlencoded")
        assertEquals(202, request(port, "/hook/shop", "who=a+b", headers = form))
        scheduler.run()
        assertEquals(listOf("a b"), commands)
        val statuses = (1..40).map { request(port, "/hook/nope") }
        assertTrue(429 in statuses, "$statuses")

        config = BackendEventConfig(web = BackendEventWebConfig(port, token = "short"))
        handler.tick()
        assertFalse(page().web)
    }

    @Test
    fun `a taken port only warns`() {
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { taken ->
            config = BackendEventConfig(web = BackendEventWebConfig(taken.localPort, token = token))
            handler.tick()
            assertFalse(page().web)
        }
        assertTrue(logged.any { "could not listen" in it }, "$logged")
    }

    @Test
    fun `a silent connection is dropped instead of holding a thread`() {
        val port = ServerSocket(0).use { it.localPort }
        val server = EventWebServer(mockk(relaxed = true), { _, _, _ -> true }, timeoutMillis = 300)
        server.update(BackendEventWebConfig(port, token = token))
        try {
            val slow = List(2) { Socket("127.0.0.1", port).also { socket -> socket.getOutputStream().write("POST /ho".toByteArray()) } }
            assertEquals(202, request(port, "/hook/any"))
            slow.forEach {
                it.soTimeout = 5_000
                assertEquals(-1, runCatching { it.getInputStream().read() }.getOrDefault(-1))
                it.close()
            }
        } finally {
            server.stop()
        }
    }

    // ---- Reading the game ----

    @Test
    fun `read blocks keep the answer or its first number`() {
        answer = listOf("Steve has the following", "entity data: 20.0f")
        runNow(
            EventAction(EVENT_ACTION_READ, "data get entity x Health", variable = "all"),
            EventAction(EVENT_ACTION_READ, "data get entity x Health", variable = "hp", pick = EVENT_PICK_NUMBER),
            command("{hp}|{all}"),
        )

        assertEquals(listOf("20|Steve has the following entity data: 20.0f"), commands)
    }

    @Test
    fun `who, world and score tags come from the game`() {
        saved(rule(trigger(EVENT_TRIGGER_PLAYER_JOIN), command("{who.health}/{who.food}/{world.weather}/{score.deathCount + 1}")))
        handler.onPlayerJoin("Steve")
        scheduler.run()

        assertEquals(listOf("17//rain/5"), commands)
    }

    // ---- Player blocks ----

    private fun on(
        kind: String,
        text: String,
        target: String = "{player}",
        amount: String = "",
        extra: String = "",
        seconds: Int = 0,
    ) = EventAction(kind, text, target = target, amount = amount, extra = extra, seconds = seconds)

    @Test
    fun `player blocks run vanilla commands for an exact online name`() {
        saved(
            rule(
                trigger(EVENT_TRIGGER_PLAYER_JOIN),
                on(EVENT_ACTION_GIVE, "diamond_sword[custom_name=\"{message}hi\"]", amount = "2"),
                on(EVENT_ACTION_TELEPORT, "~ 70 -3.5"),
                on(EVENT_ACTION_TELEPORT, "alex"),
                on(EVENT_ACTION_TITLE, "&aHi \"you\"", extra = "sub"),
                on(EVENT_ACTION_SOUND, "entity.player.levelup"),
                on(EVENT_ACTION_EFFECT, "speed", amount = "2", seconds = 30),
                on(EVENT_ACTION_KICK, "bye @a"),
            ),
        )
        handler.onPlayerJoin("steve")
        scheduler.run()

        assertEquals(
            listOf(
                "give Steve diamond_sword[custom_name=\"hi\"] 2",
                "execute as Steve at Steve run tp @s ~ 70 -3.5",
                "execute as Steve at Steve run tp @s Alex",
                "title Steve subtitle {\"text\":\"sub\"}",
                "title Steve title {\"text\":\"\u00A7aHi \\\"you\\\"\"}",
                "execute as Steve at Steve run playsound entity.player.levelup master @s",
                "effect give Steve speed 30 1",
                "kick Steve bye \uFF20a",
            ),
            vanilla,
        )
    }

    @Test
    fun `selectors and values that would add arguments are refused`() {
        runNow(
            set("bad", "bread 64"),
            on(EVENT_ACTION_KICK, "x", target = "@a"),
            on(EVENT_ACTION_GIVE, "{bad}", target = "Steve"),
            on(EVENT_ACTION_GIVE, "stone[a=1] 5", target = "Steve"),
            on(EVENT_ACTION_GIVE, "stone", target = "Steve", amount = "{bad}"),
            on(EVENT_ACTION_TELEPORT, "1 2 3 4", target = "Steve"),
            on(EVENT_ACTION_TELEPORT, "@e", target = "Steve"),
            on(EVENT_ACTION_SOUND, "a b", target = "Steve"),
        )

        assertTrue(vanilla.isEmpty(), "$vanilla")
        assertEquals("Block 2: @a isn't online. (and 6 more)", history().runs.single().message)
    }

    // ---- Own blocks ----

    @Test
    fun `calls fill inputs once, restore the player and name failures`() {
        val inner =
            savedBlock(
                EventBlockDef(
                    "",
                    "Inner",
                    listOf("x"),
                    listOf(
                        EventAction(EVENT_ACTION_EACH_PLAYER, body = listOf(command("{input.x} {player}"))),
                        EventAction(EVENT_ACTION_WAIT, seconds = 1),
                        set("n", "9"),
                        command("{input.x}{input.missing}"),
                        on(EVENT_ACTION_GIVE, "bread", target = "Nobody"),
                    ),
                ),
            )
        set("n", "1")
        runNow(
            set("n", "1"),
            repeatBlock(2, call(inner, mapOf("x" to "v{n}", "extra" to "y"))),
            command("after {player}"),
        )
        scheduler.run(60)

        assertEquals(
            listOf("v1 Alex", "v1 Steve", "v1", "v9 Alex", "v9 Steve", "v9", "after Admin"),
            commands,
        )
        assertEquals("\"Inner\" block 6: Nobody isn't online. (and 1 more)", history().runs.single().message)
    }

    @Test
    fun `recursion is cut off and stop ends the whole rule`() {
        val id = savedBlock(EventBlockDef("", "Deep", actions = listOf(change("n", "1"))))
        assertTrue(saveBlock(EventBlockDef(id, "Deep", actions = listOf(change("n", "1"), call(id)))).success)
        runNow(call(id), command("{n}"))
        assertEquals(listOf("16"), commands)
        assertTrue("more than 16 deep" in history().runs.single().message)

        val stopper = savedBlock(EventBlockDef("", "Halt", actions = listOf(EventAction(EVENT_ACTION_STOP))))
        commands.clear()
        runNow(call(stopper), command("never"))
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `blocks are listed, kept by rule saves, protected while used and missing ones are problems`() {
        val id = savedBlock(EventBlockDef("", "Hello", actions = listOf(command("hello"))))
        assertFalse(saveBlock(EventBlockDef("", "HELLO", actions = listOf(command("x")))).success)
        assertFalse(saveBlock(EventBlockDef("", "Bad", listOf("a", "a"), listOf(command("x")))).success)
        assertFalse(save(rule(trigger(EVENT_TRIGGER_SERVER_START), call("nope"))).success)
        val user = saved(rule(trigger(EVENT_TRIGGER_SERVER_START), call(id), name = "User"))

        val file = dir.resolve("events.json")
        assertTrue("\"blocks\"" in Files.readString(file))
        handler.handleBlocksGet(player, EventBlocksGetPacket("event_blocks_get", "g"))
        assertEquals(listOf("Hello"), last<EventBlocksPacket>().blocks.map { it.name })

        handler.handleBlockDelete(player, EventBlockDeletePacket("event_block_delete", "d", id))
        assertEquals("\"Hello\" is still used by rule \"User\".", last<EventResultPacket>().message)
        act("delete", user)
        handler.handleBlockDelete(player, EventBlockDeletePacket("event_block_delete", "d", id))
        assertTrue(last<EventResultPacket>().success)

        EventStore(file, mockk(relaxed = true))
            .save(EventData(listOf(EventRule("a", "A", true, trigger(EVENT_TRIGGER_SERVER_START), listOf(call(id))))))
        Files.setLastModifiedTime(
            file,
            java.nio.file.attribute.FileTime
                .fromMillis(1),
        )
        assertNotNull(page().problems["a"])
    }

    @Test
    fun `an events file without blocks still loads`() {
        val file = dir.resolve("events.json")
        Files.writeString(
            file,
            """{"version":1,"rules":[{"id":"a","name":"Old","trigger":{"kind":"server_start"},""" +
                """"actions":[{"kind":"command","text":"x"}]}]}""",
        )

        assertEquals(listOf("Old"), page().rules.map { it.name })
    }

    // ---- Lists ----

    private fun add(
        list: String,
        value: String,
    ) = EventAction(EVENT_ACTION_LIST_ADD, value, variable = list)

    @Test
    fun `lists are added to, walked, searched and kept`() {
        val contains = EventCondition(EVENT_CONDITION_IN_LIST, left = "APPLE", right = "rewards")
        val walk = { body: List<EventAction> -> EventAction(EVENT_ACTION_EACH_ITEM, variable = "rewards", body = body) }
        runNow(
            add("rewards", "apple"),
            add("rewards", "bread"),
            add("rewards", "cake"),
            add("player.quests", "dig"),
            EventAction(EVENT_ACTION_LIST_REMOVE, variable = "rewards", amount = "{1 + 1}"),
            walk(
                listOf(
                    add("rewards", "late"),
                    walk(listOf(EventAction(EVENT_ACTION_STOP).copy(kind = EVENT_ACTION_BROADCAST, text = "-"))),
                    command("{loop.index}:{loop.item}"),
                ),
            ),
            EventAction(EVENT_ACTION_IF, condition = contains, body = listOf(command("has"))),
            command("{count(rewards) + 1} {item(rewards, 2)} {pick(rewards)} {all(player.quests)} [{item(none, 1)}] {count(none)}"),
        )

        assertEquals(listOf("1:apple", "2:cake", "has", "5 cake apple dig [] 0"), commands)
        handler.shutdown()
        val kept = EventVariables(dir.resolve("event_variables.json"), mockk(relaxed = true))
        assertEquals(listOf("apple", "cake", "late", "late"), kept.list("rewards", ""))
        assertEquals(listOf("dig"), kept.list("player.quests", "ADMIN"))
    }

    @Test
    fun `lists have limits`() {
        val lists = EventVariables(dir.resolve("limits.json"), mockk(relaxed = true))
        repeat(500) { assertNull(lists.addToList("a", "", "x".repeat(300))) }
        assertNotNull(lists.addToList("a", "", "x"))
        assertEquals(256, lists.list("a", "").first().length)
        repeat(16) { assertNull(lists.addToList("player.l$it", "Steve", "x")) }
        assertNotNull(lists.addToList("player.more", "Steve", "x"))
        repeat(99) { assertNull(lists.addToList("s$it", "", "x")) }
        assertNotNull(lists.addToList("more", "", "x"))
        assertNotNull(lists.removeFromList("a", "", 501))
    }

    /** A scheduler that moves tick by tick. */
    private class TickScheduler : BackendScheduler {
        private var tick = 0L
        private val tasks = mutableListOf<Pair<Long, () -> Unit>>()

        @Synchronized
        override fun runLater(
            delayTicks: Long,
            task: () -> Unit,
        ): BackendTask {
            val entry = (tick + delayTicks) to task
            tasks += entry
            return BackendTask { synchronized(this) { tasks.removeAll { it === entry } } }
        }

        override fun runRepeating(
            delayTicks: Long,
            periodTicks: Long,
            task: () -> Unit,
        ): BackendTask = BackendTask {}

        /** Runs what is due, then moves on [ticks] times. */
        fun run(ticks: Int = 0) {
            drain()
            repeat(ticks) {
                tick++
                drain()
            }
        }

        private fun drain() {
            while (true) {
                val due =
                    synchronized(this) {
                        val index = tasks.indexOfFirst { it.first <= tick }
                        if (index < 0) null else tasks.removeAt(index)
                    } ?: return
                due.second()
            }
        }
    }
}
