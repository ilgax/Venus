package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.isOn
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.switches
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYERS_REACH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.state.EventRulesView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventsPageTest {
    private val made = mutableListOf<EventsHarness>()

    private fun harness(
        width: Int = 560,
        height: Int = 340,
        active: Boolean = true,
        supported: Boolean = true,
        load: Boolean = true,
    ) = EventsHarness(width, height, active, supported, load).also { made += it }

    @AfterTest
    fun tearDown() = made.forEach(EventsHarness::dispose)

    private val nightly =
        eventRule(
            "nightly",
            "Nightly restart",
            trigger = EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00", days = listOf("mon", "fri")),
            actions = listOf(EventAction(EVENT_ACTION_COMMAND, "/stop")),
            cooldown = 60,
        )

    // ---- Requests and states ----

    @Test
    fun `an active session asks for the rules and the history once`() {
        val h = harness(load = false)
        assertEquals(1, h.ruleRequests)
        assertEquals(1, h.historyRequests)
        h.advance(30_000)
        assertEquals(1, h.ruleRequests)
        assertEquals(1, h.historyRequests)
    }

    @Test
    fun `without a session nothing is requested and it asks to authenticate`() {
        val h = harness(active = false)
        assertEquals(EventsView.INACTIVE, h.state.view)
        assertEquals(0, h.ruleRequests)
        assertEquals(0, h.historyRequests)
        assertFalse(h.hasButton("New rule"))
        assertTrue(h.draw().calls.none { "New rule" in it })
    }

    @Test
    fun `a server without events says so and asks nothing`() {
        val h = harness(supported = false)
        assertEquals(EventsView.UNSUPPORTED, h.state.view)
        assertEquals(0, h.ruleRequests)
        assertFalse(h.hasButton("Refresh"))
    }

    @Test
    fun `losing the session asks again when it returns`() {
        val h = harness()
        h.session.active = false
        h.frame()
        assertEquals(EventsView.READY, h.state.view)
        h.session.active = true
        h.frame()
        assertEquals(2, h.ruleRequests)
        assertEquals(2, h.historyRequests)
    }

    @Test
    fun `leaving the page and coming back doesn't ask again`() {
        val h = harness()
        h.state.onLeave()
        h.state.onEnter()
        assertEquals(1, h.ruleRequests)
    }

    // ---- The rules list ----

    @Test
    fun `before the first answer the list says it is loading, then that the server is silent`() {
        val h = harness(load = false)
        assertEquals("Loading rules...", h.state.rules.let { EventsModel.rulesEmpty(it, h.state.waitedOut) })
        assertFalse(h.state.waitedOut)
        h.advance(7_000)
        assertTrue(h.state.waitedOut)
        assertEquals("The server didn't answer; try Refresh", EventsModel.rulesEmpty(h.state.rules, h.state.waitedOut))
        h.answerRules(listOf(nightly))
        assertFalse(h.state.waitedOut)
    }

    @Test
    fun `an error and an empty list each say so`() {
        val h = harness(load = false)
        h.session.rules = EventRulesView(error = "events.json is broken")
        h.frame()
        assertEquals("events.json is broken", EventsModel.rulesEmpty(h.state.rules, false))
        h.answerRules(emptyList())
        assertEquals(EventsModel.NO_RULES, EventsModel.rulesEmpty(h.state.rules, false))
        assertTrue(h.enabled("New rule"))
    }

    @Test
    fun `rules are listed with their trigger, actions and last run`() {
        val h = harness()
        h.answerRules(listOf(nightly, joinRule()), problems = mapOf("join" to "unknown block"))
        h.answerHistory(listOf(eventRun("nightly", success = false)))
        assertTrue(h.hasText("Nightly restart"))
        assertTrue(h.hasText("Welcome"))
        assertTrue(h.hasText("Mon, Fri at 04:00  ·  /stop"))
        assertTrue(h.hasText("Not running: unknown block"))
        assertTrue(h.texts().any { it.startsWith("failed ") })
        assertTrue(h.hasButton("Edit"))
        assertEquals(2, h.buttons("Edit").size)
        assertEquals(listOf(true, true), h.all().switches().map { it.isOn })
    }

    @Test
    fun `the tab counts the rules`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        assertEquals("Rules (1)", EventsModel.rulesTabLabel(h.state.rules.rules.size))
        val tabs = h.all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? List<*>)?.contains("History") == true }
        assertEquals(listOf("Rules (1)", "History"), tabs.layoutKey)
    }

    @Test
    fun `the caption shows the server's time and webhooks`() {
        val h = harness()
        h.answerRules(webhooks = listOf("staff"))
        assertTrue(h.hasText("Server time 14:05 UTC  ·  Webhooks: staff"))
        h.answerRules(notice = "events.json can't be read")
        assertTrue(h.hasText("events.json can't be read"))
    }

    @Test
    fun `a notice turns editing off`() {
        val h = harness()
        h.answerRules(listOf(nightly), notice = "events.json can't be read")
        assertFalse(h.enabled("New rule"))
        assertFalse(h.enabled("Edit"))
        assertNull(
            h
                .all()
                .switches()
                .single()
                .onClick,
        )
        // The row doesn't open the editor either.
        h.click(h.all().filterIsInstance<CanvasNode>().first { it.layoutKey == null && it.bounds.height == 32 })
        assertFalse(h.state.editing)
    }

    @Test
    fun `the switch sends enable or disable and waits for the answer`() {
        val h = harness()
        h.answerRules(listOf(nightly, nightly.copy(id = "off", name = "Off one", enabled = false)))
        h.click(h.all().switches()[0])
        assertEquals(listOf(ActionCall("disable", "nightly")), h.actions)
        assertEquals("toggle:nightly", h.state.pendingKey)
        assertTrue(h.all().switches().all { it.onClick == null })
        // Others wait while one request runs.
        assertFalse(h.enabled("Run"))
        h.answer("disable")
        assertNull(h.state.pendingRequestId)
        assertEquals(2, h.ruleRequests)
        assertEquals(2, h.historyRequests)
        h.answerRules(listOf(nightly, nightly.copy(id = "off", name = "Off one", enabled = false)))
        h.click(h.all().switches()[1])
        assertEquals(ActionCall("enable", "off"), h.actions.last())
    }

    @Test
    fun `a failed switch says so`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        h.click(h.all().switches().single())
        h.answer("disable", success = false, message = "events.json is read-only")
        assertEquals(ToastCall(ToastKind.DANGER, "Couldn't save", "events.json is read-only"), h.toasts.last())
        assertEquals(1, h.ruleRequests)
    }

    @Test
    fun `run asks first and runs the rule now`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        h.confirmHook = { }
        h.click("Run")
        assertEquals(
            Confirmation("Run Nightly restart now?", "Its actions run right away, as if it fired: /stop.", ModalKind.WARN),
            h.confirms.last(),
        )
        assertTrue(h.actions.isEmpty())
        h.confirmHook = null
        h.click("Run")
        assertEquals(listOf(ActionCall("run", "nightly")), h.actions)
        h.answer("run", message = "Started.")
        assertEquals(ToastCall(ToastKind.SUCCESS, "Running", "Started."), h.toasts.last())
    }

    @Test
    fun `a run that fails says it couldn't run`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        h.click("Run")
        h.answer("run", success = false, message = "Cooldown")
        assertEquals(ToastCall(ToastKind.DANGER, "Couldn't run", "Cooldown"), h.toasts.last())
    }

    @Test
    fun `a rule the server won't run can't be run`() {
        val h = harness()
        h.answerRules(listOf(nightly), problems = mapOf("nightly" to "unknown block"))
        assertFalse(h.enabled("Run"))
    }

    @Test
    fun `a blank request id means nothing was sent and nothing is waited for`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        h.requestId = { "" }
        h.click(h.all().switches().single())
        assertNull(h.state.pendingRequestId)
        assertNull(h.state.pendingKey)
        assertNotNull(
            h
                .all()
                .switches()
                .single()
                .onClick,
        )
    }

    // ---- Refresh and tabs ----

    @Test
    fun `refresh asks for the rules and the history again`() {
        val h = harness()
        h.click("Refresh")
        assertEquals(2, h.ruleRequests)
        assertEquals(2, h.historyRequests)
    }

    @Test
    fun `a narrow panel drops the refresh button`() {
        val h = harness(width = 240)
        assertFalse(h.hasButton("Refresh"))
        assertTrue(h.hasButton("New rule"))
    }

    @Test
    fun `the history tab asks again every few seconds while it is open`() {
        val h = harness()
        h.history()
        assertEquals(2, h.historyRequests)
        h.advance(3_000)
        assertEquals(2, h.historyRequests)
        h.advance(2_000)
        assertEquals(3, h.historyRequests)
        h.state.switchTab(EventsTab.RULES)
        h.advance(10_000)
        assertEquals(3, h.historyRequests)
    }

    @Test
    fun `new rule is only on the rules tab`() {
        val h = harness()
        assertTrue(h.hasButton("New rule"))
        h.history()
        assertFalse(h.hasButton("New rule"))
        assertTrue(h.hasButton("Refresh"))
    }

    // ---- History ----

    @Test
    fun `the history lists runs with why and how they went`() {
        val h = harness()
        h.history(
            listOf(
                eventRun("a", reason = "Steve joined", message = "ok"),
                eventRun("b", success = false, reason = "Cron", message = "boom"),
            ),
        )
        assertTrue(h.hasText("Rule a"))
        assertTrue(h.hasText("Steve joined  ·  ok"))
        assertTrue(h.hasText("Cron  ·  boom"))
    }

    @Test
    fun `an empty, loading or failed history says so`() {
        val h = harness()
        h.history()
        assertEquals("Loading history...", EventsModel.historyEmpty(h.state.history))
        h.answerHistory(emptyList())
        assertEquals(EventsModel.NO_RUNS, EventsModel.historyEmpty(h.state.history))
        h.session.history = h.session.history.copy(error = "no history")
        h.frame()
        assertEquals("no history", EventsModel.historyEmpty(h.state.history.copy(runs = emptyList())))
    }

    @Test
    fun `a profile run's link opens or copies from the history`() {
        val h = harness()
        h.history(listOf(eventRun("a", link = "https://spark.lucko.me/abc")))
        h.click("Profile")
        assertEquals(listOf("https://spark.lucko.me/abc"), h.opened)
        h.click("Copy")
        assertEquals(listOf("https://spark.lucko.me/abc"), h.clipboard)
        assertEquals(ToastCall(ToastKind.SUCCESS, "Link copied", "https://spark.lucko.me/abc"), h.toasts.last())
        assertFalse(h.hasButton("Log"))
    }

    @Test
    fun `a run without a link or a log has no buttons`() {
        val h = harness()
        h.history(listOf(eventRun("a")))
        assertFalse(h.hasButton("Profile"))
        assertFalse(h.hasButton("Copy"))
        assertFalse(h.hasButton("Log"))
    }

    @Test
    fun `a script run's log opens in place of the list and goes back`() {
        val h = harness()
        val log = listOf("[10:00] started", "[10:01] ERROR boom", "[10:02] WARN careful", "  at line 3")
        h.history(listOf(eventRun("a", script = "greet", log = log), eventRun("b")))
        h.click("Log")
        assertEquals("a" to 1_700_000_000_000L, h.state.logKey)
        assertTrue(h.textsWith("minekt/logs/greet.log").isNotEmpty())
        assertEquals(log, h.texts().filter { it in log })
        assertTrue(h.hasText(EventsModel.LOG_FOOTER))
        assertFalse(h.hasText("Rule b"))
        h.click("Back")
        assertNull(h.state.logKey)
        assertTrue(h.hasText("Rule b"))
    }

    @Test
    fun `a log whose run left the history goes back to the list`() {
        val h = harness()
        h.history(listOf(eventRun("a", script = "greet", log = listOf("x"))))
        h.click("Log")
        assertNotNull(h.state.logRun)
        h.answerHistory(listOf(eventRun("b")))
        assertNull(h.state.logKey)
        assertTrue(h.hasText("Rule b"))
    }

    @Test
    fun `leaving the history tab closes the log`() {
        val h = harness()
        h.history(listOf(eventRun("a", script = "greet", log = listOf("x"))))
        h.click("Log")
        h.state.switchTab(EventsTab.RULES)
        assertNull(h.state.logKey)
    }

    @Test
    fun `a short card drops the oldest log lines`() {
        val h = harness(height = 170)
        val log = (1..8).map { "line $it" }
        h.history(listOf(eventRun("a", script = "greet", log = log)))
        h.click("Log")
        val shown = h.texts().filter { it.startsWith("line ") }
        assertTrue(shown.size < 8)
        assertEquals("line 8", shown.last())
    }

    // ---- The rule form ----

    @Test
    fun `new rule opens the form with a daily restart message`() {
        val h = harness()
        h.newRule()
        val snapshot = h.state.snapshot()
        assertTrue(snapshot.editing)
        assertEquals("", snapshot.editingId)
        assertEquals(EVENT_TRIGGER_SCHEDULE, snapshot.triggerKind)
        assertEquals(EVENT_SCHEDULE_DAILY, snapshot.schedule)
        assertEquals("04:00", snapshot.triggerText)
        assertEquals("", snapshot.name)
        assertEquals("broadcast", h.outline())
        assertTrue("New rule" in h.headlines())
        assertEquals(
            "&eRestarting in 5 minutes",
            h.state.blocks.roots[0]
                .text,
        )
        assertEquals(
            listOf(EventsFields.NAME, EventsFields.COOLDOWN, EventsFields.TRIGGER, h.box(0)),
            h.fields().map { it.key },
        )
        assertEquals("&eRestarting in 5 minutes", h.field(h.box(0))!!.value)
        assertEquals("04:00", h.field(EventsFields.TRIGGER)!!.value)
        assertEquals("HH:MM", h.field(EventsFields.TRIGGER)!!.placeholder)
    }

    @Test
    fun `a rule is created by naming it and saving`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Nightly")
        h.type(EventsFields.COOLDOWN, "120")
        h.click("Save")
        assertEquals(
            listOf(
                EventRule(
                    "",
                    "Nightly",
                    true,
                    EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00"),
                    listOf(EventAction(EVENT_ACTION_BROADCAST, "&eRestarting in 5 minutes")),
                    120,
                ),
            ),
            h.saves,
        )
        assertEquals("save", h.state.pendingKey)
        assertFalse(h.enabled("..."))
        // The form stays until the server answers.
        assertTrue(h.state.editing)
        h.answer("save", message = "Saved.")
        assertFalse(h.state.editing)
        assertEquals(ToastCall(ToastKind.SUCCESS, "Rule saved", "Saved."), h.toasts.last())
        assertEquals(2, h.ruleRequests)
        assertTrue(h.hasButton("New rule"))
    }

    @Test
    fun `saving without a name says so and sends nothing`() {
        val h = harness()
        h.newRule()
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals(ToastCall(ToastKind.WARN, "Can't save yet", "Give the rule a name."), h.toasts.last())
        assertNull(h.state.pendingRequestId)
    }

    @Test
    fun `a bad cooldown stops the save`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "x")
        h.type(EventsFields.COOLDOWN, "soon")
        assertTrue(h.field(EventsFields.COOLDOWN)!!.error)
        assertTrue(h.hasText(EventsModel.COOLDOWN_PROBLEM))
        assertTrue(h.hasText("1 field needs fixing"))
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals("The cooldown has to be a number of seconds.", h.toasts.last().message)
    }

    @Test
    fun `a failed save keeps the form open`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "x")
        h.click("Save")
        h.answer("save", success = false, message = "Too many rules")
        assertTrue(h.state.editing)
        assertEquals(ToastCall(ToastKind.DANGER, "Couldn't save", "Too many rules"), h.toasts.last())
        assertTrue(h.enabled("Save"))
    }

    @Test
    fun `cancel and back return to the rules list without saving`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        h.newRule()
        h.type(EventsFields.NAME, "x")
        h.click("Cancel")
        assertFalse(h.state.editing)
        assertEquals(EventsTab.RULES, h.state.tab)
        assertTrue(h.saves.isEmpty())
        assertTrue(h.hasText("Nightly restart"))
        h.newRule()
        assertEquals("", h.state.name)
        h.click("Back")
        assertFalse(h.state.editing)
        assertTrue(h.hasButton("New rule"))
    }

    @Test
    fun `edit opens a rule with its own values`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        h.click("Edit")
        val snapshot = h.state.snapshot()
        assertEquals("nightly", snapshot.editingId)
        assertEquals("Nightly restart", snapshot.name)
        assertEquals("60", snapshot.cooldown)
        assertEquals(setOf("mon", "fri"), snapshot.days)
        assertEquals("command", h.outline())
        assertTrue("Edit rule" in h.headlines())
        assertEquals("Nightly restart", h.field(EventsFields.NAME)!!.value)
        assertEquals("60", h.field(EventsFields.COOLDOWN)!!.value)
        assertEquals("/stop", h.field(h.box(0))!!.value)
        assertTrue(h.hasButton("Delete"))
    }

    @Test
    fun `clicking a rule's row opens it`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        val rowCanvas = h.all().filterIsInstance<CanvasNode>().first { it.bounds.height == 32 && it.onClick != null }
        h.host.input.mouseClicked(rowCanvas.bounds.x + 30.0, rowCanvas.bounds.centerY.toDouble(), 0)
        h.frame()
        assertTrue(h.state.editing)
        assertEquals("nightly", h.state.editingId)
    }

    @Test
    fun `an edited rule keeps its id and on-off state when saved`() {
        val h = harness()
        h.answerRules(listOf(nightly.copy(enabled = false)))
        h.click("Edit")
        h.type(EventsFields.NAME, "Renamed")
        h.type(EventsFields.COOLDOWN, "")
        h.click("Save")
        val saved = h.saves.single()
        assertEquals("nightly", saved.id)
        assertEquals("Renamed", saved.name)
        assertFalse(saved.enabled)
        assertEquals(0, saved.cooldownSeconds)
        assertEquals(listOf("mon", "fri"), saved.trigger.days)
    }

    @Test
    fun `delete asks first and closes the form when the rule is gone`() {
        val h = harness()
        h.answerRules(listOf(nightly))
        h.click("Edit")
        h.confirmHook = { }
        h.click("Delete")
        assertEquals(Confirmation("Delete Nightly restart?", EventsModel.DELETE_MESSAGE, ModalKind.DANGER), h.confirms.last())
        assertTrue(h.actions.isEmpty())
        h.confirmHook = null
        h.click("Delete")
        assertEquals(listOf(ActionCall("delete", "nightly")), h.actions)
        assertEquals("delete", h.state.pendingKey)
        h.answer("delete", message = "Deleted.")
        assertFalse(h.state.editing)
        assertEquals(ToastCall(ToastKind.SUCCESS, "Rule deleted", "Deleted."), h.toasts.last())
        assertEquals(2, h.ruleRequests)
    }

    @Test
    fun `a new rule has no delete button`() {
        val h = harness()
        h.newRule()
        assertFalse(h.hasButton("Delete"))
    }

    @Test
    fun `losing the session keeps the form and its draft on screen`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Keep me")
        h.session.active = false
        h.frame()
        assertEquals(EventsView.READY, h.state.view)
        assertTrue(h.state.editing)
        assertEquals("Keep me", h.field(EventsFields.NAME)!!.value)
        h.session.active = true
        h.frame()
        assertTrue(h.state.editing)
        assertEquals("Keep me", h.field(EventsFields.NAME)!!.value)
    }

    // ---- The trigger ----

    @Test
    fun `the trigger kind is picked from a menu of every kind`() {
        val h = harness()
        h.newRule()
        h.choose("On a schedule", EVENT_TRIGGER_KINDS.indexOf(EVENT_TRIGGER_PLAYER_JOIN))
        assertEquals(EVENT_TRIGGER_PLAYER_JOIN, h.state.triggerKind)
        // Kinds without a value hide the box and say what {player} is.
        assertNull(h.field(EventsFields.TRIGGER))
        assertTrue(h.hasText("{player} is the player who joined"))
        h.choose("Player joins", EVENT_TRIGGER_KINDS.indexOf(EVENT_TRIGGER_CHAT))
        assertEquals(EVENT_TRIGGER_CHAT, h.state.triggerKind)
        assertEquals("Text, e.g. help", h.field(EventsFields.TRIGGER)!!.placeholder)
        assertEquals("", h.field(EventsFields.TRIGGER)!!.value)
    }

    @Test
    fun `each trigger keeps what was typed for it`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.TRIGGER, "05:15")
        h.state.pickTrigger(EVENT_TRIGGER_TPS_BELOW)
        h.frame()
        assertEquals(EVENT_TRIGGER_TPS_BELOW, h.state.triggerKind)
        assertEquals("15", h.field(EventsFields.TRIGGER)!!.value)
        h.type(EventsFields.TRIGGER, "12")
        h.state.pickTrigger(EVENT_TRIGGER_SCHEDULE)
        h.frame()
        assertEquals("05:15", h.field(EventsFields.TRIGGER)!!.value)
        h.state.pickTrigger(EVENT_TRIGGER_TPS_BELOW)
        h.frame()
        assertEquals("12", h.field(EventsFields.TRIGGER)!!.value)
    }

    @Test
    fun `the schedule kinds switch with their own values`() {
        val h = harness()
        h.newRule()
        h.pickSegment("Every")
        assertEquals(EVENT_SCHEDULE_INTERVAL, h.state.schedule)
        assertEquals("30", h.field(EventsFields.TRIGGER)!!.value)
        assertEquals("30", h.field(EventsFields.TRIGGER)!!.placeholder)
        assertTrue(h.hasText("minutes"))
        assertTrue(h.hasText("Counted from midnight, so every 30 minutes runs at :00 and :30"))
        h.state.pickSchedule(EVENT_SCHEDULE_CRON)
        h.frame()
        assertEquals("0 4 * * *", h.field(EventsFields.TRIGGER)!!.value)
        assertTrue(h.textsWith("server time 14:05 UTC").isNotEmpty())
    }

    @Test
    fun `a narrow form picks the schedule kind from a menu`() {
        val h = harness(width = 330)
        h.newRule()
        h.choose("Daily at", 1)
        assertEquals(EVENT_SCHEDULE_INTERVAL, h.state.schedule)
        h.choose("Every", 0)
        assertEquals(EVENT_SCHEDULE_DAILY, h.state.schedule)
    }

    @Test
    fun `days are picked on the chips and saved in week order`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Weekdays")
        assertTrue(h.hasText("Every day"))
        val chips =
            h
                .all()
                .filterIsInstance<CanvasNode>()
                .filter { (it.layoutKey as? String) in listOf("Fri", "Mon") }
                .toList()
        h.click(chips.first { it.layoutKey == "Fri" })
        h.click(chips.first { it.layoutKey == "Mon" })
        assertEquals(setOf("fri", "mon"), h.state.days)
        assertTrue(h.hasText("Only on these days"))
        h.click("Save")
        assertEquals(
            listOf("mon", "fri"),
            h.saves
                .single()
                .trigger.days,
        )
        h.click(chips.first { it.layoutKey == "Mon" })
    }

    @Test
    fun `a threshold trigger saves its number`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Lag")
        h.state.pickTrigger(EVENT_TRIGGER_TPS_BELOW)
        h.frame()
        h.type(EventsFields.TRIGGER, "17,5")
        h.click("Save")
        assertEquals(EventTrigger(EVENT_TRIGGER_TPS_BELOW, threshold = 17.5), h.saves.single().trigger)
    }

    @Test
    fun `a trigger number that doesn't read stops the save`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Lag")
        h.state.pickTrigger(EVENT_TRIGGER_PLAYERS_REACH)
        h.frame()
        assertEquals(EVENT_TRIGGER_PLAYERS_REACH, h.state.triggerKind)
        assertTrue(h.hasText("online"))
        h.type(EventsFields.TRIGGER, "many")
        assertTrue(h.field(EventsFields.TRIGGER)!!.error)
        assertTrue(h.hasText("Players reach needs a number."))
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals("Players reach needs a number.", h.toasts.last().message)
    }

    @Test
    fun `a chat trigger saves its text`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Help")
        h.state.pickTrigger(EVENT_TRIGGER_CHAT)
        h.frame()
        h.type(EventsFields.TRIGGER, "help")
        h.click("Save")
        assertEquals(EventTrigger(EVENT_TRIGGER_CHAT, text = "help"), h.saves.single().trigger)
    }

    @Test
    fun `the server's own checks come back as a toast`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Late")
        h.type(EventsFields.TRIGGER, "25:99")
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals(ToastCall(ToastKind.WARN, "Can't save yet", "Enter the time as HH:MM, e.g. 04:00."), h.toasts.last())
    }

    // ---- Webhooks and scripts ----

    @Test
    fun `a webhook block picks from the server's webhooks`() {
        val h = harness()
        h.answerRules(webhooks = listOf("staff", "alerts"))
        h.newRule()
        h.type(EventsFields.NAME, "Notify")
        h.state.blocks.roots
            .clear()
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_WEBHOOK, "joined", "staff")))
        h.frame()
        h.choose("staff", 1)
        assertNotNull(h.all().dropdown("alerts"))
        h.click("Save")
        assertEquals(
            EventAction(EVENT_ACTION_WEBHOOK, "joined", "alerts"),
            h.saves
                .single()
                .actions
                .single(),
        )
    }

    @Test
    fun `without webhooks the block says so and saving asks for one`() {
        val h = harness()
        h.newRule()
        h.type(EventsFields.NAME, "Notify")
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_WEBHOOK, "joined")))
        h.frame()
        assertNull(h.all().dropdown("no webhook")!!.onClick)
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals("Block 1: pick a webhook.", h.toasts.last().message)
    }

    @Test
    fun `the script block exists only with Minekt and picks its script`() {
        val h = harness()
        h.answerRules(scripts = null)
        h.newRule()
        assertFalse(EVENT_ACTION_SCRIPT in h.state.blocks.kinds)
        h.click("Cancel")
        h.answerRules(scripts = listOf("greet", "cleanup"))
        h.newRule()
        assertTrue(EVENT_ACTION_SCRIPT in h.state.blocks.kinds)
        h.type(EventsFields.NAME, "Scripted")
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_SCRIPT, "{player} \"two words\"", script = "greet")))
        h.frame()
        h.choose("greet", 1)
        h.type(h.box(0), "{player} later")
        h.click("Save")
        assertEquals(
            EventAction(EVENT_ACTION_SCRIPT, "{player} later", script = "cleanup"),
            h.saves
                .single()
                .actions
                .single(),
        )
    }

    @Test
    fun `a script block on a server without Minekt can't be saved`() {
        val h = harness()
        h.answerRules(scripts = null)
        h.newRule()
        h.type(EventsFields.NAME, "Scripted")
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_SCRIPT, script = "greet")))
        h.frame()
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals("Block 1: Minekt isn't installed on this server.", h.toasts.last().message)
    }

    @Test
    fun `the profile block needs a server that drives spark`() {
        val h = harness()
        h.session.supportsProfiler = false
        h.frame()
        assertFalse(EVENT_ACTION_PROFILE in h.state.blocks.kinds)
        h.session.supportsProfiler = true
        h.frame()
        assertTrue(EVENT_ACTION_PROFILE in h.state.blocks.kinds)
    }

    // ---- Sizes ----

    @Test
    fun `the form works in a narrow window`() {
        val h = harness(width = 300, height = 300)
        h.answerRules(listOf(nightly))
        h.click("Edit")
        assertTrue(h.state.editing)
        assertNotNull(h.field(EventsFields.NAME))
        h.click("Save")
        assertEquals("nightly", h.saves.single().id)
    }

    @Test
    fun `the placeholder line is left out of a short form`() {
        val tall = harness(height = 340)
        tall.newRule()
        assertTrue(tall.textsWith("&a colors").isNotEmpty())
        val short = harness(height = 240)
        short.newRule()
        assertTrue(short.textsWith("&a colors").isEmpty())
    }

    @Test
    fun `the rule list scrolls`() {
        val h = harness()
        val rules = (1..20).map { eventRule("r$it", "Rule number $it") }
        h.answerRules(rules)
        assertTrue(h.hasText("Rule number 1"))
        assertFalse(h.hasText("Rule number 20"))
        h.host.input.mouseScrolled(100, 150, -20.0)
        h.frame()
        assertTrue(h.hasText("Rule number 20"))
        // Another tab starts from the top again.
        h.history()
        assertEquals(0, h.state.rulesList.position)
        assertEquals(0, h.state.historyList.position)
    }

    @Test
    fun `a short rule editor gives the blocks most of the page`() {
        // The page at 1280x800 and at 1920x1080, both at GUI scale 3.
        for ((width, height, room) in listOf(Triple(411, 186, 100), Triple(572, 303, 150))) {
            val short = EventsHarness(width = width, height = height)
            short.edit(joinRule())
            val blocks = short.all().first { it.style.scrollable }
            assertTrue(blocks.bounds.height >= room, "blocks ${blocks.bounds} at ${width}x$height")
            assertTrue(short.button("Save").bounds.bottom <= height)
            assertTrue(short.field(EventsFields.NAME) != null)
            short.dispose()
        }
    }
}
