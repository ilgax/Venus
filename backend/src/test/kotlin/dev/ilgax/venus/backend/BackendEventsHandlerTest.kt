package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_JOIN_OR
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYERS_REACH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SERVER_START
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EventAction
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
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendEventsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private val commands = mutableListOf<String>()
    private val broadcasts = mutableListOf<String>()
    private val hooks = mutableListOf<Pair<String, String>>()
    private val scheduler = ManualScheduler()
    private var hookResult: String? = null
    private val told = mutableListOf<Pair<String, String>>()
    private val operators = mutableSetOf<String>()
    private val players = mutableListOf<String>()
    private var roll = 50.0
    private var tps = 20.0
    private var online = 0
    private var now = ZonedDateTime.of(2026, 10, 23, 3, 59, 30, 0, ZoneId.of("Europe/Istanbul"))
    private lateinit var dir: Path
    private lateinit var platform: BackendPlatform
    private lateinit var handler: BackendEventsHandler

    @BeforeTest
    fun setup() {
        dir = createTempDirectory("venus-events-test")
        platform = mockk(relaxed = true)
        every { platform.dataDirectory } returns dir
        every { platform.scheduler } returns scheduler
        every { platform.config } returns
            BackendConfig(
                events =
                    BackendEventConfig(
                        mapOf(
                            "staff" to "https://discord.com/api/webhooks/1/abc",
                            "log" to "https://example.com/hook",
                        ),
                        // The numbers these tests count against; EventExtrasTest covers the higher defaults.
                        EventLimits.LEGACY,
                    ),
            )
        every { platform.sendData(player, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        every { platform.runServerCommand(any()) } answers {
            commands += firstArg<String>()
            true
        }
        every { platform.broadcast(any()) } answers {
            broadcasts += firstArg<String>()
            Unit
        }
        every { platform.minekt() } returns null
        every { platform.tell(any(), any()) } answers {
            told += firstArg<String>() to secondArg<String>()
            firstArg<String>() != "Nobody"
        }
        every { platform.isOperator(any()) } answers { firstArg<String>() in operators }
        every { platform.onlinePlayerNames() } answers { players.toList() }
        every { platform.buildStatsJson(any()) } answers { """{"type":"stats","tps":$tps,"mspt":50.0,"online_players":$online}""" }
        handler =
            BackendEventsHandler(platform, json, { now }, random = { roll }) { url, body, done ->
                hooks += url to body
                done(hookResult)
            }
        handler.start()
    }

    private fun rule(
        trigger: EventTrigger,
        vararg actions: EventAction,
        name: String = "Rule",
        cooldown: Int = 0,
    ) = EventRule("", name, true, trigger, actions.toList(), cooldown)

    private fun save(rule: EventRule): EventResultPacket {
        handler.handleSave(player, EventRuleSavePacket("event_rule_save", "save-${sent.size}", rule))
        return last()
    }

    private inline fun <reified T> last(): T = json.decodeFromString<T>(sent.last())

    private fun rules(): EventRulesPacket {
        handler.handleRulesGet(player, EventRulesGetPacket("event_rules_get", "get"))
        return last()
    }

    private fun history(): EventHistoryPacket {
        handler.handleHistoryGet(player, EventHistoryGetPacket("event_history_get", "history"))
        return last()
    }

    private fun command(text: String) = EventAction(EVENT_ACTION_COMMAND, text)

    @Test
    fun `saving creates a rule in events json and lists it with the webhook names`() {
        val result = save(rule(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN), command("say hi"), name = "  Greeter "))

        assertTrue(result.success, result.message)
        val id = assertNotNull(result.ruleId)
        assertTrue(Files.readString(dir.resolve("events.json")).contains("\"Greeter\""))
        val listed = rules()
        assertEquals(listOf(id), listed.rules.map { it.id })
        assertEquals("Greeter", listed.rules.single().name)
        assertEquals(listOf("log", "staff"), listed.webhooks)
        assertTrue(listed.serverTime.endsWith("Europe/Istanbul"))
        assertNull(listed.notice)
    }

    @Test
    fun `invalid rules and unknown webhooks are refused`() {
        assertFalse(save(rule(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN))).success)
        val webhook = save(rule(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN), EventAction(EVENT_ACTION_WEBHOOK, "hi", "nope")))
        assertFalse(webhook.success)
        assertTrue(webhook.message.contains("nope"))
        val cron = save(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_CRON, cron = "61 * * * *"), command("say x")))
        assertFalse(cron.success)
        assertTrue(rules().rules.isEmpty())
        assertFalse(Files.exists(dir.resolve("events.json")))
    }

    @Test
    fun `a join runs its actions in order with placeholders on the next tick`() {
        save(
            rule(
                EventTrigger(EVENT_TRIGGER_PLAYER_JOIN),
                command("/give {player} bread"),
                EventAction(EVENT_ACTION_BROADCAST, "&aWelcome {player}, {online} online"),
            ),
        )
        online = 3
        handler.tick()
        handler.onPlayerJoin("Steve")
        assertTrue(commands.isEmpty())
        scheduler.advance(0)

        assertEquals(listOf("give Steve bread"), commands)
        assertEquals(listOf("&aWelcome Steve, 3 online"), broadcasts)
        val run = history().runs.single()
        assertEquals(true, run.success)
        assertEquals("Steve joined", run.reason)
    }

    @Test
    fun `waits pause the run and turning the rule off stops it`() {
        val id =
            save(
                rule(
                    EventTrigger(EVENT_TRIGGER_SERVER_START),
                    EventAction(EVENT_ACTION_BROADCAST, "Restart in 1 min"),
                    EventAction(EVENT_ACTION_WAIT, seconds = 60),
                    command("stop"),
                ),
            ).ruleId!!
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        assertTrue(last<EventResultPacket>().success)
        scheduler.advance(0)
        assertEquals(listOf("Restart in 1 min"), broadcasts)
        assertNull(history().runs.single().success)
        assertTrue(
            history()
                .runs
                .single()
                .message
                .startsWith("Waiting 1 min"),
        )

        // Still running, so a second start is refused.
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "again", "run", id))
        assertFalse(last<EventResultPacket>().success)

        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "off", "disable", id))
        scheduler.advance(60 * 20)
        assertTrue(commands.isEmpty())
        assertEquals(false, history().runs.single().success)
        assertFalse(rules().rules.single().enabled)
    }

    @Test
    fun `a finished wait carries on to the next action`() {
        val id = save(rule(EventTrigger(EVENT_TRIGGER_SERVER_START), EventAction(EVENT_ACTION_WAIT, seconds = 5), command("stop"))).ruleId!!
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        scheduler.advance(0)
        scheduler.advance(5 * 20)
        assertEquals(listOf("stop"), commands)
        assertEquals(true, history().runs.single().success)
    }

    @Test
    fun `daily schedules fire once in their minute and only on their days`() {
        save(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00", days = listOf("fri")), command("save-all")))
        save(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00", days = listOf("sat")), command("never")))
        handler.tick()
        now = now.plusSeconds(30)
        handler.tick()
        now = now.plusSeconds(20)
        handler.tick()
        scheduler.advance(0)
        assertEquals(listOf("save-all"), commands)
    }

    @Test
    fun `interval schedules line up with local midnight`() {
        save(rule(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, intervalMinutes = 30), command("tick")))
        now = now.withHour(4).withMinute(29)
        handler.tick()
        now = now.withMinute(30)
        handler.tick()
        scheduler.advance(0)
        assertEquals(listOf("tick"), commands)
    }

    @Test
    fun `cooldown keeps a chat rule from firing twice`() {
        save(rule(EventTrigger(EVENT_TRIGGER_CHAT, text = "help"), command("say {player}: {message}"), cooldown = 60))
        handler.onChat("Alex", "I need HELP\nnow")
        scheduler.advance(0)
        handler.onChat("Alex", "help again")
        handler.onChat("Alex", "hello")
        scheduler.advance(0)
        assertEquals(listOf("say Alex: I need HELPnow"), commands)
    }

    @Test
    fun `tps rules wait out the startup and a sustained dip`() {
        save(rule(EventTrigger(EVENT_TRIGGER_TPS_BELOW, threshold = 15.0), EventAction(EVENT_ACTION_BROADCAST, "Lag: {tps}")))
        tps = 10.0
        repeat(29) { handler.tick() }
        scheduler.advance(0)
        assertTrue(broadcasts.isEmpty())
        repeat(10) { handler.tick() }
        scheduler.advance(0)
        assertEquals(listOf("Lag: 10.0"), broadcasts)
        // Fires again only after the server recovers.
        tps = 20.0
        handler.tick()
        tps = 10.0
        repeat(5) { handler.tick() }
        scheduler.advance(0)
        assertEquals(2, broadcasts.size)
    }

    @Test
    fun `player count rules fire when the count crosses the threshold`() {
        save(rule(EventTrigger(EVENT_TRIGGER_PLAYERS_REACH, threshold = 2.0), EventAction(EVENT_ACTION_BROADCAST, "Party")))
        repeat(30) { handler.tick() }
        online = 2
        handler.tick()
        handler.tick()
        scheduler.advance(0)
        assertEquals(listOf("Party"), broadcasts)
    }

    @Test
    fun `discord webhooks get a content body without pings and failures show in the history`() {
        val id =
            save(
                rule(
                    EventTrigger(EVENT_TRIGGER_CHAT, text = "x"),
                    EventAction(EVENT_ACTION_WEBHOOK, "@everyone {message}", "staff"),
                    EventAction(EVENT_ACTION_WEBHOOK, "plain", "log"),
                ),
            ).ruleId!!
        hookResult = "answered HTTP 404"
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        scheduler.advance(0)

        val discord = json.parseToJsonElement(hooks[0].second).jsonObject
        assertEquals("\"@everyone \"", discord["content"].toString())
        assertNotNull(discord["allowed_mentions"])
        assertTrue(json.parseToJsonElement(hooks[1].second).jsonObject.containsKey("rule"))
        val run = history().runs.single()
        assertEquals(false, run.success)
        assertTrue(run.message.contains("HTTP 404"))
    }

    @Test
    fun `an unreadable events json is reported and never overwritten`() {
        Files.writeString(dir.resolve("events.json"), "{ not json")
        val listed = rules()
        assertNotNull(listed.notice)
        assertFalse(save(rule(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN), command("say hi"))).success)
        assertEquals("{ not json", Files.readString(dir.resolve("events.json")))
    }

    @Test
    fun `hand edits are picked up, with broken rules kept but not run`() {
        Files.writeString(
            dir.resolve("events.json"),
            """
            {"rules": [
              {"id": "", "name": "No actions", "trigger": {"kind": "player_join"}, "actions": []},
              {"id": "ok", "name": "Greeter", "trigger": {"kind": "player_join"}, "actions": [{"kind": "command", "text": "say hi"}]}
            ]}
            """.trimIndent(),
        )
        val listed = rules()
        assertEquals(2, listed.rules.size)
        val broken = listed.rules.first { it.name == "No actions" }
        assertTrue(broken.id.isNotEmpty())
        assertEquals(setOf(broken.id), listed.problems.keys)
        handler.onPlayerJoin("Steve")
        scheduler.advance(0)
        assertEquals(listOf("say hi"), commands)
    }

    @Test
    fun `rule pages fit in a packet`() {
        val long = "x".repeat(250)
        repeat(20) {
            assertTrue(save(rule(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN), *Array(8) { command(long) }, name = "Rule $it")).success)
        }
        val first = rules()
        assertTrue(sent.last().toByteArray().size <= MAX_PACKET_SIZE)
        assertEquals(20, first.total)
        assertNotNull(first.nextOffset)
        handler.handleRulesGet(player, EventRulesGetPacket("event_rules_get", "next", first.nextOffset!!))
        assertEquals(first.nextOffset, last<EventRulesPacket>().offset)
    }

    /** Minekt's host as the platform hands it over: every run waits until the test says how it began. */
    private class FakeMinekt : BackendMinekt {
        val runs = mutableListOf<Pair<String, List<String>>>()
        val began = mutableListOf<(String?) -> Unit>()
        val ended = mutableListOf<(String, String?) -> Unit>()
        val jobs = mutableListOf<(Int) -> Unit>()
        var log = listOf("2026-11-11 19:00:00 INFO  #1 Started", "2026-11-11 19:00:01 INFO  #1 hi")

        override fun scripts() = listOf("greet", "reset-end")

        override fun run(
            name: String,
            args: List<String>,
            began: (String?) -> Unit,
            ended: (reason: String, error: String?) -> Unit,
            job: (Int) -> Unit,
        ) {
            runs += name to args
            this.began += began
            this.ended += ended
            this.jobs += job
        }

        override fun logTail(
            name: String,
            lines: Int,
        ) = log.takeLast(lines)
    }

    private fun script(
        name: String,
        args: String = "",
    ) = EventAction(EVENT_ACTION_SCRIPT, args, script = name)

    @Test
    fun `without minekt there are no scripts and script actions are refused`() {
        assertNull(rules().scripts)
        val result = save(rule(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN), script("greet")))
        assertFalse(result.success)
        assertTrue(result.message.contains("Minekt"), result.message)
    }

    @Test
    fun `a script action starts the script with split, filled arguments and waits until it began`() {
        val minekt = FakeMinekt()
        every { platform.minekt() } returns minekt
        assertEquals(listOf("greet", "reset-end"), rules().scripts)
        assertTrue(
            save(
                rule(
                    EventTrigger(EVENT_TRIGGER_CHAT, text = "hello"),
                    script("greet", "{player} \"{message}\" 3"),
                    command("say after"),
                ),
            ).success,
        )

        handler.onChat("Steve", "hello \"there\" friend")
        scheduler.advance(0)
        // The message stays one argument, quotes and all, because the line is split before it's filled in.
        assertEquals(listOf("greet" to listOf("Steve", "hello \"there\" friend", "3")), minekt.runs)
        assertTrue(commands.isEmpty())
        val starting = history().runs.single()
        assertNull(starting.success)
        assertTrue(starting.message.startsWith("Starting script greet"), starting.message)

        // Another run of the same script shares the log file; only this run's lines (job 2) are shown.
        minekt.log =
            listOf(
                "2026-11-11 19:00:00 INFO  #1 Started",
                "2026-11-11 19:00:05 INFO  #2 Started",
                "2026-11-11 19:00:06 ERROR #2 boom",
                "    at greet(greet.kts:3)",
                "2026-11-11 19:00:07 INFO  #1 hi",
            )
        minekt.jobs.single()(2)
        minekt.began.single()(null)
        scheduler.advance(0)
        assertEquals(listOf("say after"), commands)
        val done = history().runs.single()
        assertEquals(true, done.success)
        assertEquals("greet", done.script)
        assertEquals(minekt.log.subList(1, 4), done.log)

        // It keeps running on its own; an error later turns the run red.
        minekt.ended.single()("error", "[greet:3] boom")
        val failed = history().runs.single()
        assertEquals(false, failed.success)
        assertTrue(failed.message.contains("boom"), failed.message)
    }

    @Test
    fun `a script that doesn't start fails its step and the rule goes on`() {
        val minekt = FakeMinekt()
        every { platform.minekt() } returns minekt
        save(rule(EventTrigger(EVENT_TRIGGER_SERVER_START), script("missing"), command("say next")))
        val id = rules().rules.single().id
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        scheduler.advance(0)
        minekt.began.single()("No script named 'missing'")
        scheduler.advance(0)

        assertEquals(listOf("say next"), commands)
        val run = history().runs.single()
        assertEquals(false, run.success)
        assertTrue(run.message.contains("No script named 'missing'"), run.message)
    }

    private fun cond(
        left: String,
        op: String,
        right: String,
    ) = EventCondition(EVENT_CONDITION_COMPARE, left, op, right)

    private fun ifBlock(
        condition: EventCondition,
        body: List<EventAction>,
        otherwise: List<EventAction> = emptyList(),
    ) = EventAction(EVENT_ACTION_IF, condition = condition, body = body, otherwise = otherwise)

    private fun set(
        variable: String,
        value: String,
    ) = EventAction(EVENT_ACTION_SET, value, variable = variable)

    private fun change(
        variable: String,
        by: String,
    ) = EventAction(EVENT_ACTION_CHANGE, by, variable = variable)

    @Test
    fun `if blocks pick their branch and per-player variables remember first joins`() {
        save(
            rule(
                EventTrigger(EVENT_TRIGGER_PLAYER_JOIN),
                ifBlock(
                    cond("{player.joins}", "=", ""),
                    listOf(EventAction(EVENT_ACTION_TELL, "Welcome, new player!", target = "{player}"), command("give {player} bread")),
                    listOf(EventAction(EVENT_ACTION_TELL, "Welcome back, visit {player.joins}", target = "{player}")),
                ),
                change("player.joins", "1"),
                change("joins", "1"),
                command("say {joins} joins so far"),
            ),
        )
        handler.onPlayerJoin("Steve")
        scheduler.advance(0)
        handler.onPlayerJoin("Steve")
        scheduler.advance(0)
        handler.onPlayerJoin("Alex")
        scheduler.advance(0)

        assertEquals(
            listOf(
                "Steve" to "Welcome, new player!",
                "Steve" to "Welcome back, visit 1",
                "Alex" to "Welcome, new player!",
            ),
            told,
        )
        assertEquals(
            listOf("give Steve bread", "say 1 joins so far", "say 2 joins so far", "give Alex bread", "say 3 joins so far"),
            commands,
        )
        assertTrue(history().runs.all { it.success == true })

        // Kept across restarts.
        handler.shutdown()
        val variables = Files.readString(dir.resolve("event_variables.json"))
        assertTrue(variables.contains("\"joins\": \"3\""), variables)
        assertTrue(variables.contains("\"steve\""), variables)
    }

    @Test
    fun `repeat blocks loop with waits inside and stop ends the run`() {
        val id =
            save(
                rule(
                    EventTrigger(EVENT_TRIGGER_SERVER_START),
                    set("count", "3"),
                    EventAction(
                        EVENT_ACTION_REPEAT,
                        times = 3,
                        body =
                            listOf(
                                EventAction(EVENT_ACTION_BROADCAST, "Restart in {count}"),
                                change("count", "-1"),
                                EventAction(EVENT_ACTION_WAIT, seconds = 1),
                            ),
                    ),
                    ifBlock(cond("{count}", "<=", "0"), listOf(EventAction(EVENT_ACTION_STOP))),
                    command("never"),
                ),
            ).ruleId!!
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        scheduler.advance(0)
        assertEquals(listOf("Restart in 3"), broadcasts)
        assertTrue(
            history()
                .runs
                .single()
                .message
                .startsWith("Waiting 1s (block 5 of 8)"),
            history().runs.single().message,
        )
        scheduler.advance(20)
        scheduler.advance(20)
        scheduler.advance(20)

        assertEquals(listOf("Restart in 3", "Restart in 2", "Restart in 1"), broadcasts)
        assertTrue(commands.isEmpty())
        val run = history().runs.single()
        assertEquals(true, run.success)
    }

    @Test
    fun `runaway loops are cut off`() {
        val inner = EventAction(EVENT_ACTION_REPEAT, times = 100, body = listOf(change("n", "1")))
        val id =
            save(
                rule(EventTrigger(EVENT_TRIGGER_SERVER_START), EventAction(EVENT_ACTION_REPEAT, times = 100, body = listOf(inner))),
            ).ruleId!!
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        // A long run goes on over several ticks.
        repeat(20) { scheduler.advance(1) }
        val run = history().runs.single()
        assertEquals(false, run.success)
        assertTrue(run.message.contains("Stopped after"), run.message)
    }

    @Test
    fun `operator and chance conditions`() {
        operators += "Steve"
        save(
            rule(
                EventTrigger(EVENT_TRIGGER_PLAYER_JOIN),
                ifBlock(EventCondition(EVENT_CONDITION_OP, "{player}"), listOf(command("say op {player}"))),
                ifBlock(EventCondition(EVENT_CONDITION_CHANCE, right = "25"), listOf(command("say lucky {player}"))),
            ),
        )
        roll = 10.0
        handler.onPlayerJoin("Steve")
        scheduler.advance(0)
        roll = 90.0
        handler.onPlayerJoin("Alex")
        scheduler.advance(0)
        assertEquals(listOf("say op Steve", "say lucky Steve"), commands)
    }

    @Test
    fun `tell reports a player who isn't online and bad blocks are refused`() {
        val id = save(rule(EventTrigger(EVENT_TRIGGER_SERVER_START), EventAction(EVENT_ACTION_TELL, "hi", target = "Nobody"))).ruleId!!
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        scheduler.advance(0)
        assertTrue(
            history()
                .runs
                .single()
                .message
                .contains("Nobody isn't online"),
        )

        assertFalse(save(rule(EventTrigger(EVENT_TRIGGER_SERVER_START), set("tps", "1"))).success)
        assertFalse(
            save(
                rule(EventTrigger(EVENT_TRIGGER_SERVER_START), EventAction(EVENT_ACTION_REPEAT, times = 0, body = listOf(command("x")))),
            ).success,
        )
        assertFalse(save(rule(EventTrigger(EVENT_TRIGGER_SERVER_START), ifBlock(cond("", "=", "1"), listOf(command("x"))))).success)
        assertFalse(
            save(
                rule(EventTrigger(EVENT_TRIGGER_SERVER_START), EventAction(EVENT_ACTION_BROADCAST, "x", body = listOf(command("x")))),
            ).success,
        )
        var deep = listOf(command("x"))
        repeat(5) { deep = listOf(EventAction(EVENT_ACTION_REPEAT, times = 1, body = deep)) }
        assertFalse(save(rule(EventTrigger(EVENT_TRIGGER_SERVER_START), *deep.toTypedArray())).success)
    }

    private fun eachPlayer(vararg body: EventAction) = EventAction(EVENT_ACTION_EACH_PLAYER, body = body.toList())

    private fun until(
        condition: EventCondition,
        vararg body: EventAction,
    ) = EventAction(EVENT_ACTION_UNTIL, condition = condition, body = body.toList())

    private fun runNow(vararg actions: EventAction) {
        val id = save(rule(EventTrigger(EVENT_TRIGGER_SERVER_START), *actions)).ruleId!!
        handler.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        // Long runs go on over several ticks.
        repeat(20) { scheduler.advance(1) }
    }

    @Test
    fun `for each player sets the player in name order and restores it`() {
        players += listOf("steve", "Alex", "Zed")
        save(
            rule(
                EventTrigger(EVENT_TRIGGER_PLAYER_JOIN),
                eachPlayer(command("say hi {player}"), change("player.seen", "1")),
                command("say done {player} {player.seen}"),
            ),
        )
        handler.onPlayerJoin("Herobrine")
        scheduler.advance(0)

        assertEquals(listOf("say hi Alex", "say hi steve", "say hi Zed", "say done Herobrine"), commands)
        assertEquals(true, history().runs.single().success)
    }

    @Test
    fun `nested for each player loops go back to the outer player`() {
        players += listOf("A", "B")
        runNow(
            eachPlayer(eachPlayer(command("say {player}")), command("say outer {player}")),
            command("say after{player}"),
        )

        assertEquals(listOf("say A", "say B", "say outer A", "say A", "say B", "say outer B", "say afterAdmin"), commands)
    }

    @Test
    fun `for each player with nobody online skips its blocks and many players are capped`() {
        runNow(eachPlayer(command("say {player}")), command("say end"))
        assertEquals(listOf("say end"), commands)

        commands.clear()
        players += (1..101).map { "p$it" }
        runNow(eachPlayer(command("say {player}")))
        assertEquals(100, commands.size)
        assertTrue(
            history()
                .runs
                .first()
                .message
                .contains("only the first 100 players"),
        )
    }

    @Test
    fun `repeat until stops when its condition holds and may not run at all`() {
        val count = until(cond("{n}", ">=", "3"), change("n", "1"), command("say {n}"))
        runNow(count, count, command("say end"))

        assertEquals(listOf("say 1", "say 2", "say 3", "say end"), commands)
        assertEquals(true, history().runs.single().success)
    }

    @Test
    fun `repeat until gives up after 100 turns, each time it is entered`() {
        runNow(
            EventAction(EVENT_ACTION_REPEAT, times = 2, body = listOf(until(cond("1", "=", "2"), change("n", "1")))),
            command("say {n}"),
        )

        assertEquals(listOf("say 200"), commands)
        val run = history().runs.single()
        assertEquals(false, run.success)
        assertEquals("Block 2: stopped after 100 turns (and 1 more)", run.message)
    }

    @Test
    fun `conditions with or and not, and maths in a command`() {
        online = 3
        handler.tick()
        roll = 50.0
        runNow(
            ifBlock(
                cond("{online}", "=", "0").copy(join = EVENT_JOIN_OR, more = listOf(cond("{online}", ">", "2"))),
                listOf(command("say or")),
            ),
            ifBlock(cond("{online}", "=", "3").copy(not = true), listOf(command("say no")), listOf(command("say not"))),
            command("say {online + 1} {random(1, 10)}"),
        )

        assertEquals(listOf("say or", "say not", "say 4 6"), commands)
    }

    @Test
    fun `discord hosts are recognized`() {
        assertTrue(BackendEventsHandler.isDiscordWebhook(URI("https://discord.com/api/webhooks/1/a")))
        assertTrue(BackendEventsHandler.isDiscordWebhook(URI("https://canary.discord.com/api/webhooks/1/a")))
        assertFalse(BackendEventsHandler.isDiscordWebhook(URI("https://evil-discord.com/api/webhooks/1/a")))
        assertFalse(BackendEventsHandler.isDiscordWebhook(URI("https://discord.com/other")))
    }

    /** A scheduler driven by hand: [advance] moves time on and runs what came due. */
    private class ManualScheduler : BackendScheduler {
        private var tick = 0L
        private val tasks = mutableListOf<Task>()

        private inner class Task(
            var due: Long,
            val period: Long?,
            val run: () -> Unit,
        ) : BackendTask {
            var cancelled = false

            override fun cancel() {
                cancelled = true
            }
        }

        override fun runLater(
            delayTicks: Long,
            task: () -> Unit,
        ): BackendTask = Task(tick + delayTicks, null, task).also { tasks += it }

        // The handler's own once-a-second tick is driven by the tests instead.
        override fun runRepeating(
            delayTicks: Long,
            periodTicks: Long,
            task: () -> Unit,
        ): BackendTask = Task(Long.MAX_VALUE, periodTicks, task)

        fun advance(ticks: Long) {
            tick += ticks
            while (true) {
                val due = tasks.firstOrNull { !it.cancelled && it.due <= tick } ?: break
                tasks.remove(due)
                due.run()
            }
            tasks.removeAll { it.cancelled }
        }
    }
}
