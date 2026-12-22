package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_MSPT_ABOVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYERS_REACH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EVENT_TRIGGER_VARIABLE_CHANGE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.state.EventHistoryView
import dev.ilgax.venus.state.EventRulesView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventsModelTest {
    @Test
    fun `triggers are summed up in words`() {
        val daily = EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00")
        assertEquals("Every day at 04:00", EventsModel.triggerSummary(daily))
        assertEquals("Mon, Fri at 04:00", EventsModel.triggerSummary(daily.copy(days = listOf("mon", "fri"))))
        assertEquals(
            "Every 2 h",
            EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, intervalMinutes = 120)),
        )
        assertEquals(
            "Every 45 min",
            EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, intervalMinutes = 45)),
        )
        assertEquals(
            "Cron 0 4 * * *",
            EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_CRON, cron = "0 4 * * *")),
        )
        assertEquals("When TPS < 15", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_TPS_BELOW, threshold = 15.0)))
        assertEquals("When MSPT > 50.5", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_MSPT_ABOVE, threshold = 50.5)))
        assertEquals("When 10 players are online", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_PLAYERS_REACH, threshold = 10.0)))
        assertEquals("When a player joins", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_PLAYER_JOIN)))
        assertEquals("When chat contains \"help\"", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_CHAT, text = "help")))
        assertEquals("When a variable changes", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_VARIABLE_CHANGE)))
        assertEquals("When a command is used", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_COMMAND)))
        assertEquals(
            "When a command is used by an operator",
            EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_COMMAND, opsOnly = true)),
        )
        assertEquals("On a web request", EventsModel.triggerSummary(EventTrigger(EVENT_TRIGGER_WEB_REQUEST)))
    }

    @Test
    fun `actions are summed up in words, nested ones in brackets`() {
        val actions =
            listOf(
                EventAction(EVENT_ACTION_COMMAND, "/stop"),
                EventAction(EVENT_ACTION_WAIT, seconds = 300),
                EventAction(EVENT_ACTION_PROFILE, seconds = 60, onlySpikes = true),
                EventAction(EVENT_ACTION_BACKUP),
                EventAction(EVENT_ACTION_SCRIPT, script = "greet"),
                EventAction(
                    EVENT_ACTION_IF,
                    body = listOf(EventAction(EVENT_ACTION_TELL, "hi", target = "{player}")),
                    otherwise =
                        listOf(
                            EventAction(EVENT_ACTION_REPEAT, times = 3, body = listOf(EventAction(EVENT_ACTION_COMMAND, "list"))),
                        ),
                ),
            )
        assertEquals(
            "/stop, wait 5 min, profile 1 min (spikes > 50 ms), backup, script greet, " +
                "if (tell {player}) else (3× (/list))",
            EventsModel.actionsSummary(actions),
        )
    }

    @Test
    fun `numbers and times read short`() {
        assertEquals("15", EventsModel.formatNumber(15.0))
        assertEquals("0.5", EventsModel.formatNumber(0.5))
        assertEquals("2 h", EventsModel.formatMinutes(120))
        assertEquals("90 min", EventsModel.formatMinutes(90))
        assertEquals(listOf("", "1 field needs fixing", "2 fields need fixing"), (0..2).map(EventsModel::problemsLabel))
    }

    @Test
    fun `the palette depends on what the server can do`() {
        val all = EventsModel.actionKinds(profiler = true, backups = true, blocks = true, logic = true, minekt = true)
        assertTrue(EVENT_ACTION_PROFILE in all && EVENT_ACTION_BACKUP in all && EVENT_ACTION_SCRIPT in all && EVENT_ACTION_IF in all)
        val old = EventsModel.actionKinds(profiler = false, backups = false, blocks = false, logic = false, minekt = false)
        assertFalse(EVENT_ACTION_PROFILE in old)
        assertFalse(EVENT_ACTION_BACKUP in old)
        assertFalse(EVENT_ACTION_SCRIPT in old)
        assertFalse(EVENT_ACTION_IF in old)
        assertFalse(EVENT_ACTION_TELL in old)
        assertTrue(EVENT_ACTION_COMMAND in old && EVENT_ACTION_WAIT in old)
    }

    @Test
    fun `the trigger form is read back into a trigger`() {
        val daily = EventsModel.buildTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, " 04:30 ", setOf("fri", "mon"))
        assertEquals(EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:30", days = listOf("mon", "fri")), daily.trigger)
        val interval = EventsModel.buildTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, "30", emptySet())
        assertEquals(30, interval.trigger?.intervalMinutes)
        assertEquals(
            0,
            EventsModel.buildTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, "soon", emptySet()).trigger?.intervalMinutes,
        )
        val cron = EventsModel.buildTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_CRON, "x".repeat(100), emptySet())
        assertEquals(64, cron.trigger?.cron?.length)
        assertEquals(12.5, EventsModel.buildTrigger(EVENT_TRIGGER_TPS_BELOW, EVENT_SCHEDULE_DAILY, "12,5", emptySet()).trigger?.threshold)
        assertEquals("help", EventsModel.buildTrigger(EVENT_TRIGGER_CHAT, EVENT_SCHEDULE_DAILY, " help ", emptySet()).trigger?.text)
        assertEquals(
            EventTrigger(EVENT_TRIGGER_PLAYER_JOIN),
            EventsModel.buildTrigger(EVENT_TRIGGER_PLAYER_JOIN, EVENT_SCHEDULE_DAILY, "", emptySet()).trigger,
        )
        val bad = EventsModel.buildTrigger(EVENT_TRIGGER_MSPT_ABOVE, EVENT_SCHEDULE_DAILY, "slow", emptySet())
        assertNull(bad.trigger)
        assertEquals("MSPT above needs a number.", bad.problem)
    }

    @Test
    fun `an opened rule fills the trigger box for its own trigger and keeps the defaults for the others`() {
        val values =
            EventsModel.triggerValues(
                EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_INTERVAL, intervalMinutes = 45, cron = "5 * * * *"),
            )
        assertEquals("04:00", values[EVENT_SCHEDULE_DAILY])
        assertEquals("45", values[EVENT_SCHEDULE_INTERVAL])
        assertEquals("5 * * * *", values[EVENT_SCHEDULE_CRON])
        assertEquals("15", values[EVENT_TRIGGER_TPS_BELOW])
        assertEquals("20", EventsModel.triggerValues(EventTrigger(EVENT_TRIGGER_TPS_BELOW, threshold = 20.0))[EVENT_TRIGGER_TPS_BELOW])
        assertEquals("hi", EventsModel.triggerValues(EventTrigger(EVENT_TRIGGER_CHAT, text = "hi"))[EVENT_TRIGGER_CHAT])
        assertEquals("04:00", EventsModel.triggerValues(EventTrigger(EVENT_TRIGGER_SCHEDULE, time = ""))[EVENT_SCHEDULE_DAILY])
    }

    @Test
    fun `the trigger box is keyed by schedule or by trigger`() {
        assertEquals(EVENT_SCHEDULE_CRON, EventsModel.triggerKey(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_CRON))
        assertEquals(EVENT_TRIGGER_CHAT, EventsModel.triggerKey(EVENT_TRIGGER_CHAT, EVENT_SCHEDULE_CRON))
        assertFalse(EventsModel.hasValue(EVENT_TRIGGER_PLAYER_JOIN))
        assertTrue(EventsModel.hasValue(EVENT_TRIGGER_CHAT))
        assertTrue(EventsModel.triggerHint(EVENT_SCHEDULE_CRON, "04:00 UTC").endsWith("server time 04:00 UTC"))
        assertEquals("", EventsModel.triggerHint(EVENT_SCHEDULE_DAILY, ""))
    }

    @Test
    fun `the cooldown is a whole number or empty`() {
        assertEquals(0, EventsModel.parseCooldown(""))
        assertEquals(0, EventsModel.parseCooldown("  "))
        assertEquals(30, EventsModel.parseCooldown(" 30 "))
        assertNull(EventsModel.parseCooldown("1.5"))
        assertNull(EventsModel.parseCooldown("soon"))
    }

    @Test
    fun `a rule's last run is the newest one of its runs`() {
        val runs = listOf(run("a", 300), run("b", 250), run("a", 100))
        val last = EventsModel.lastRunByRule(runs)
        assertEquals(300L, last.getValue("a").at)
        assertEquals(250L, last.getValue("b").at)
    }

    @Test
    fun `status colours follow success`() {
        assertEquals(VenusTheme.SUCCESS, EventsModel.runColor(true))
        assertEquals(VenusTheme.DANGER, EventsModel.runColor(false))
        assertEquals(VenusTheme.ACCENT, EventsModel.runColor(null))
        assertEquals(VenusTheme.DANGER, EventsModel.ruleDotColor(true, "bad"))
        assertEquals(VenusTheme.SUCCESS, EventsModel.ruleDotColor(true, null))
        assertEquals(VenusTheme.TEXT_DISABLED, EventsModel.ruleDotColor(false, null))
        assertTrue(EventsModel.lastRunLine(run("a", 1, success = false)).text.startsWith("failed "))
        assertTrue(EventsModel.lastRunLine(run("a", 1, success = true)).text.startsWith("ran "))
        assertEquals(VenusTheme.ACCENT, EventsModel.lastRunLine(run("a", 1, success = null)).color)
    }

    @Test
    fun `a rule row says why the server won't run it`() {
        val trigger = EventTrigger(EVENT_TRIGGER_PLAYER_JOIN)
        val actions = listOf(EventAction(EVENT_ACTION_BACKUP))
        assertEquals("When a player joins  ·  backup", EventsModel.ruleSummary(trigger, actions, null).text)
        val bad = EventsModel.ruleSummary(trigger, actions, "unknown block")
        assertEquals("Not running: unknown block", bad.text)
        assertEquals(VenusTheme.DANGER, bad.color)
    }

    @Test
    fun `the empty rules list says what is going on`() {
        assertEquals("Loading rules...", EventsModel.rulesEmpty(EventRulesView(), waitedOut = false))
        assertEquals("The server didn't answer; try Refresh", EventsModel.rulesEmpty(EventRulesView(), waitedOut = true))
        assertEquals("boom", EventsModel.rulesEmpty(EventRulesView(error = "boom"), waitedOut = false))
        assertEquals(EventsModel.NO_RULES, EventsModel.rulesEmpty(EventRulesView(loaded = true), waitedOut = false))
        val rule =
            dev.ilgax.venus.protocol.EventRule(
                "a",
                "A",
                true,
                EventTrigger(EVENT_TRIGGER_PLAYER_JOIN),
                listOf(EventAction(EVENT_ACTION_BACKUP)),
            )
        assertNull(EventsModel.rulesEmpty(EventRulesView(rules = listOf(rule), loaded = true), waitedOut = false))
    }

    @Test
    fun `the empty history says what is going on`() {
        assertEquals("Loading history...", EventsModel.historyEmpty(EventHistoryView()))
        assertEquals("boom", EventsModel.historyEmpty(EventHistoryView(error = "boom")))
        assertEquals(EventsModel.NO_RUNS, EventsModel.historyEmpty(EventHistoryView(loaded = true)))
        assertNull(EventsModel.historyEmpty(EventHistoryView(runs = listOf(run("a", 1)), loaded = true)))
    }

    @Test
    fun `the caption shows a notice, else the server's time and webhooks`() {
        val notice = EventsModel.caption(EventRulesView(notice = "events.json can't be read"))
        assertEquals("events.json can't be read", notice.text)
        assertEquals(VenusTheme.WARNING, notice.color)
        assertEquals(VenusTheme.WARNING, EventsModel.caption(EventRulesView(error = "x")).color)
        assertEquals(
            "Server time 14:05 UTC  ·  Webhooks: staff, alerts",
            EventsModel.caption(EventRulesView(serverTime = "14:05 UTC", webhooks = listOf("staff", "alerts"))).text,
        )
        assertEquals("No webhooks yet (events.webhooks in Venus's config.yml)", EventsModel.caption(EventRulesView()).text)
        assertEquals("Rules", EventsModel.rulesTabLabel(0))
        assertEquals("Rules (3)", EventsModel.rulesTabLabel(3))
    }

    @Test
    fun `script log lines are coloured by level and a short card drops the oldest`() {
        assertEquals(VenusTheme.DANGER, EventsModel.logLineColor("[10:00] ERROR boom"))
        assertEquals(VenusTheme.WARNING, EventsModel.logLineColor("[10:00] WARN careful"))
        assertEquals(VenusTheme.TEXT_DISABLED, EventsModel.logLineColor("  at line 3"))
        assertEquals(VenusTheme.TEXT_MUTED, EventsModel.logLineColor("started"))
        // 340 - the page's 28 padding, header, caption and gaps leave the card around 250 px.
        assertEquals(11, EventsModel.logLinesThatFit(200, 9))
        assertEquals(0, EventsModel.logLinesThatFit(30, 9))
        assertTrue(EventsModel.logFooterFits(200, 9, 3))
        assertFalse(EventsModel.logFooterFits(200, 9, 15))
        assertFalse(EventsModel.logFooterFits(200, 9, 0))
        assertTrue(EventsModel.logTitle(run("a", 0, script = "greet")).startsWith("minekt/logs/greet.log  ·  Rule a, "))
    }

    @Test
    fun `refresh and the schedule's three kinds fit only when there is room`() {
        assertTrue(EventsModel.refreshFits(532, 140, 80, 6))
        assertFalse(EventsModel.refreshFits(250, 140, 80, 6))
        assertTrue(EventsModel.refreshFits(300, 140, null, 6))
        assertTrue(EventsModel.schedulesSideBySide(300, 150))
        assertFalse(EventsModel.schedulesSideBySide(200, 150))
        assertTrue(EventsModel.lastRunBeside(200, 60))
        assertFalse(EventsModel.lastRunBeside(120, 60))
    }

    @Test
    fun `the form's pieces move or drop out as the panel narrows`() {
        assertEquals(508, EventsModel.blocksArea(532))
        assertEquals(276, EventsModel.blocksArea(300))
        val widthOf = { text: String -> text.length * 6 }
        val roomy = EventsModel.dayLabels(400, widthOf)
        assertTrue(roomy.full)
        assertFalse(roomy.wraps)
        val tight = EventsModel.dayLabels(120, widthOf)
        assertFalse(tight.full)
        assertTrue(tight.wraps)
        assertEquals("Mon", EventsModel.dayLabel("mon", true))
        assertEquals("Mo", EventsModel.dayLabel("mon", false))
    }

    @Test
    fun `the When hat moves what doesn't fit to a second line`() {
        // Room for everything beside the trigger.
        assertEquals(HatLayout(120, true, false, false), EventsModel.hatLayout(400, 24, 150, 60, 52))
        // The schedule kinds go into a menu first.
        assertEquals(HatLayout(120, false, false, false), EventsModel.hatLayout(290, 24, 150, 60, 52))
        // Then the value moves down.
        assertEquals(HatLayout(120, false, false, true), EventsModel.hatLayout(240, 24, 150, 60, 52))
        // And the schedule with it.
        assertEquals(HatLayout(120, true, true, true), EventsModel.hatLayout(170, 24, 90, 60, 52))
        assertEquals(HatLayout(68, false, true, false), EventsModel.hatLayout(100, 24, 150, 60, null))
    }

    @Test
    fun `the hint line goes first when the form is short`() {
        assertTrue(EventsModel.showsHint(259, 9))
        assertFalse(EventsModel.showsHint(258, 9))
    }

    private fun run(
        id: String,
        at: Long,
        success: Boolean? = true,
        script: String? = null,
    ) = dev.ilgax.venus.protocol
        .EventRunPacket(id, "Rule $id", at, "Steve joined", success, "done", script = script)
}
