package dev.ilgax.venus.client.ui.page.events

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.ActionResult
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_SCHEDULES
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.eventRuleProblem
import dev.ilgax.venus.protocol.usesEventLogic
import dev.ilgax.venus.state.EventHistoryView
import dev.ilgax.venus.state.EventRulesView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/**
 * What the Events page reads from the live session. In the game this is `SessionState` and `EventState`;
 * tests use a fake. Reads must be cheap: [EventsPageState.poll] makes them every frame.
 */
interface EventsSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean

    /** Whether the server's Venus has the Events page. */
    val supported: Boolean

    /** Whether the server drives spark, so a "profile" block can run. */
    val supportsProfiler: Boolean

    /** Whether the server makes backups, so a "backup" block can run. */
    val supportsBackups: Boolean

    /** Whether the server knows the block kinds (if, repeat, variables). */
    val supportsBlocks: Boolean

    /** Whether the server knows not/and/or, maths in braces and the loops over players and until. */
    val supportsLogic: Boolean

    /** The server's rules. */
    val rules: EventRulesView

    /** The server's recent runs. */
    val history: EventHistoryView

    /** The newest answer to a save or a rule action. */
    val result: EventResultPacket?
}

/** The page's two tabs. */
enum class EventsTab(
    val label: String,
) {
    RULES("Rules"),
    HISTORY("History"),
}

/** What the Events page shows right now. */
enum class EventsView {
    /** No live session: asks to authenticate. */
    INACTIVE,

    /** The server's Venus has no Events. */
    UNSUPPORTED,

    /** The tabs, or the rule form while one is being edited. */
    READY,
}

/** A plain copy of the page's state, for tests. */
data class EventsUiSnapshot(
    val view: EventsView,
    val tab: EventsTab,
    val editing: Boolean,
    val editingId: String,
    val triggerKind: String,
    val schedule: String,
    val days: Set<String>,
    val name: String,
    val cooldown: String,
    val triggerText: String,
    val logRun: Pair<String, Long>?,
    val pendingKey: String?,
    val pendingRequestId: String?,
)

/**
 * Everything the Compose Events page knows and does, apart from drawing it: the Rules and History tabs,
 * the rule form with its trigger, days and blocks, Save, Delete, Run and the on/off switch with their
 * confirmations and toasts, a profile run's link and a script run's log. The fields are Compose state,
 * so the composables read them and recompose when they change; the methods are what clicks call.
 *
 * The session is not Compose state, so [poll] copies what the page shows from it each frame. It also does
 * what the classic page did while drawing: asks for the rules and the history, keeps the history fresh
 * while it is open and settles the answer to a request. Requests and callbacks are injected like the
 * classic page's; the state has no Minecraft in it.
 */
class EventsPageState(
    private val session: EventsSession,
    private val requestRules: () -> String,
    private val requestHistory: () -> String,
    private val save: (EventRule) -> String,
    /** action (delete, enable, disable, run), rule id */
    private val action: (String, String) -> String,
    /** Asks before a destructive action (title, message, action, kind). */
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    /** kind, title, message */
    private val toast: (ToastKind, String, String) -> Unit,
    private val copyToClipboard: (String) -> Unit,
    private val openUrl: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** A success toast with Undo (title, message, undo). */
    private val undoToast: (String, String, () -> Unit) -> Unit = { title, message, _ -> toast(ToastKind.SUCCESS, title, message) },
    /** Decides a test's chances and random numbers. */
    private val random: Random = Random.Default,
) {
    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    var supported by mutableStateOf(true)
        private set
    var rules by mutableStateOf(EventRulesView(), referentialEqualityPolicy())
        private set
    var history by mutableStateOf(EventHistoryView(), referentialEqualityPolicy())
        private set

    /** The newest run of each rule, for the rules' "ran 14:05" labels. */
    var lastRuns by mutableStateOf<Map<String, EventRunPacket>>(emptyMap(), referentialEqualityPolicy())
        private set

    /** Whether the rules have been asked for so long that the server is not going to answer. */
    var waitedOut by mutableStateOf(false)
        private set

    // ---- The page itself ----
    var tab by mutableStateOf(EventsTab.RULES)
        private set

    /** The run whose script log History shows instead of the list, by rule id and time. */
    var logKey by mutableStateOf<Pair<String, Long>?>(null)
        private set
    var pendingKey by mutableStateOf<String?>(null)
        private set
    var pendingRequestId by mutableStateOf<String?>(null)
        private set

    /** How the last request ended, so its button can flash a ✓ or ✗. */
    var lastResult by mutableStateOf<ActionResult?>(null)
        private set

    /** Scroll positions of the rules and of the history. */
    val rulesList = LazyListState()
    val historyList = LazyListState()

    // ---- The rule form ----
    var editing by mutableStateOf(false)
        private set
    var editingId by mutableStateOf("")
        private set
    private var editingEnabled = true
    var triggerKind by mutableStateOf(EVENT_TRIGGER_SCHEDULE)
        private set
    var schedule by mutableStateOf(EVENT_SCHEDULE_DAILY)
        private set
    var days by mutableStateOf<Set<String>>(emptySet())
        private set
    var name by mutableStateOf("")
        private set
    var cooldown by mutableStateOf("")
        private set

    /** What the trigger box holds right now. */
    var triggerText by mutableStateOf("")
        private set

    /** What the trigger box held for each trigger (and schedule), so switching back keeps it. */
    private val triggerValues = mutableMapOf<String, String>()

    /** The blocks of the rule being edited. */
    val blocks = EventBlocksState(toast, clock)

    /** What the Test button found the rule would do; null while the form edits the blocks. */
    var testResult by mutableStateOf<EventTestResult?>(null, referentialEqualityPolicy())
        private set

    /** The sample values the test fills in, which the user can change. */
    var testSamples by mutableStateOf(EventTestSamples())
        private set

    private var requested = false
    private var requestedAt = 0L
    private var historyRequestedAt = 0L

    /** What the page shows right now. */
    val view: EventsView
        get() =
            when {
                !sessionActive && !rules.loaded -> EventsView.INACTIVE
                sessionActive && !supported -> EventsView.UNSUPPORTED
                else -> EventsView.READY
            }

    /** Whether rules can be changed: not while the server's events.json can't be read. */
    val canChange: Boolean get() = rules.notice == null

    /** The key of the trigger box's value: the schedule for a schedule, otherwise the trigger. */
    val triggerKey: String get() = EventsModel.triggerKey(triggerKind, schedule)

    /** The run whose log is open, if it is still in the history. */
    val logRun: EventRunPacket?
        get() = logKey?.let { key -> history.runs.firstOrNull { it.ruleId == key.first && it.at == key.second } }

    // ---- Per frame ----

    /** Copies the session into state and does what the page owes the server. Call once per frame while the page shows. */
    fun poll() {
        blocks.beginFrame()
        if (session.active != sessionActive) sessionActive = session.active
        if (session.supported != supported) supported = session.supported
        if (!sessionActive || !supported) {
            requested = false
            return
        }
        requestIfNeeded()
        resolveResult()
        val currentRules = session.rules
        if (currentRules !== rules) rules = currentRules
        val currentHistory = session.history
        if (currentHistory !== history) {
            history = currentHistory
            lastRuns = EventsModel.lastRunByRule(currentHistory.runs)
        }
        val timedOut = !currentRules.loaded && clock() - requestedAt > EventsModel.LOAD_TIMEOUT_MS
        if (timedOut != waitedOut) waitedOut = timedOut
        // A log whose run fell off the history goes back to the list.
        if (logKey != null && logRun == null) logKey = null
        // Runs with waits or webhooks change on their own; keep the list fresh while it's open.
        if (!editing && tab == EventsTab.HISTORY && clock() - historyRequestedAt > EventsModel.HISTORY_REFRESH_MS) refreshHistory()
        blocks.kinds =
            EventsModel.actionKinds(
                session.supportsProfiler,
                session.supportsBackups,
                session.supportsBlocks,
                session.supportsLogic,
                currentRules.scripts != null,
            )
        blocks.logic = session.supportsLogic
        blocks.webhooks = currentRules.webhooks
        blocks.scripts = currentRules.scripts.orEmpty()
    }

    /** The page became active: ask again if the session needs it. */
    fun onEnter() {
        requestIfNeeded()
    }

    /** The page was left: a block being dragged goes back where it was. */
    fun onLeave() {
        blocks.cancelDrag()
    }

    private fun requestIfNeeded() {
        if (!session.active) {
            requested = false
            return
        }
        if (!requested && session.supported) {
            requested = true
            requestedAt = clock()
            requestRules()
            refreshHistory()
        }
    }

    private fun refreshHistory() {
        historyRequestedAt = clock()
        requestHistory()
    }

    /** Asks the server for the rules and the history again. */
    fun refresh() {
        requestRules()
        refreshHistory()
    }

    // ---- Tabs and lists ----

    fun switchTab(next: EventsTab) {
        if (tab == next) return
        tab = next
        logKey = null
        rulesList.scrollTo(0)
        historyList.scrollTo(0)
        if (next == EventsTab.HISTORY) refreshHistory()
    }

    /** Opens the script log of [run] in place of the history list. */
    fun openLog(run: EventRunPacket) {
        logKey = run.ruleId to run.at
    }

    fun closeLog() {
        logKey = null
    }

    /** Puts the viewer link of a profile run on the clipboard. */
    fun copyLink(link: String) {
        copyToClipboard(link)
        toast(ToastKind.SUCCESS, "Link copied", link)
    }

    /** Opens the viewer link of a profile run in the browser. */
    fun openLink(link: String) = openUrl(link)

    // ---- Rule actions ----

    /** Switches [rule] on or off. */
    fun toggle(rule: EventRule) = send("toggle:${rule.id}", if (rule.enabled) "disable" else "enable", rule.id)

    /** Asks, then runs [rule] now. */
    fun run(rule: EventRule) =
        confirm(
            "Run ${rule.name} now?",
            "Its actions run right away, as if it fired: ${EventsModel.actionsSummary(rule.actions)}.",
            { send("run:${rule.id}", "run", rule.id) },
            ModalKind.WARN,
        )

    /** Asks, then deletes the rule being edited. */
    fun delete() {
        val id = editingId
        confirm(
            "Delete ${name.ifBlank { "this rule" }}?",
            EventsModel.DELETE_MESSAGE,
            { send("delete", "delete", id) },
            ModalKind.DANGER,
        )
    }

    private fun send(
        key: String,
        verb: String,
        ruleId: String,
    ) {
        if (pendingRequestId != null) return
        pendingKey = key
        // A blank id means nothing was sent, so there is nothing to wait for.
        pendingRequestId = action(verb, ruleId).ifBlank { null }
        if (pendingRequestId == null) pendingKey = null
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = session.result?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        val key = pendingKey
        key?.let { lastResult = ActionResult(it, result.success) }
        pendingKey = null
        if (!result.success) {
            toast(ToastKind.DANGER, if (result.action == "run") "Couldn't run" else "Couldn't save", result.message)
            return
        }
        when (result.action) {
            "enable", "disable" -> {
                val ruleId = key?.removePrefix("toggle:")
                if (ruleId != null) {
                    val back = if (result.action == "enable") "disable" else "enable"
                    undoToast(
                        if (result.action ==
                            "enable"
                        ) {
                            "Rule on"
                        } else {
                            "Rule off"
                        },
                        result.message,
                    ) { send("toggle:$ruleId", back, ruleId) }
                }
            }
            "run" -> toast(ToastKind.SUCCESS, "Running", result.message)
            "save", "delete" -> {
                toast(ToastKind.SUCCESS, if (result.action == "save") "Rule saved" else "Rule deleted", result.message)
                closeEditor()
            }
        }
        requestRules()
        refreshHistory()
    }

    // ---- The rule form ----

    /** Opens the form on [rule], or on a new one when null. */
    fun openEditor(rule: EventRule?) {
        editing = true
        editingId = rule?.id.orEmpty()
        editingEnabled = rule?.enabled ?: true
        val trigger = rule?.trigger ?: EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = EventsModel.DEFAULT_TIME)
        triggerKind = trigger.kind.takeIf { it in EVENT_TRIGGER_KINDS } ?: EVENT_TRIGGER_SCHEDULE
        schedule = trigger.schedule.takeIf { it in EVENT_SCHEDULES } ?: EVENT_SCHEDULE_DAILY
        days = trigger.days.toSet()
        triggerValues.clear()
        triggerValues.putAll(EventsModel.triggerValues(trigger))
        testResult = null
        blocks.load(rule?.actions ?: listOf(EventAction(EVENT_ACTION_BROADCAST, "&eRestarting in 5 minutes")))
        name = rule?.name.orEmpty()
        cooldown =
            rule
                ?.cooldownSeconds
                ?.takeIf { it > 0 }
                ?.toString()
                .orEmpty()
        syncTrigger()
    }

    /** Whether the panel's top bar shows the way back here, so the page needs no Back button of its own. */
    var pathShown by mutableStateOf(false)

    /** Leaves the form for the rules list. */
    fun closeEditor() {
        blocks.cancelDrag()
        closeTest()
        editing = false
    }

    private fun syncTrigger() {
        triggerText = triggerValues[triggerKey].orEmpty()
    }

    fun updateName(value: String) {
        name = value
    }

    fun updateCooldown(value: String) {
        cooldown = value
    }

    fun updateTrigger(value: String) {
        triggerValues[triggerKey] = value
        triggerText = value
    }

    /** Makes the rule fire on trigger [kind]. */
    fun pickTrigger(kind: String) {
        triggerKind = kind
        syncTrigger()
    }

    /** What is wrong with the cooldown box, or null. */
    val cooldownProblem: String? get() = if (EventsModel.parseCooldown(cooldown) == null) EventsModel.COOLDOWN_PROBLEM else null

    /** What is wrong with the trigger's value, or null. */
    val triggerProblem: String? get() = EventsModel.buildTrigger(triggerKind, schedule, triggerText, days).problem

    fun pickSchedule(value: String) {
        schedule = value
        syncTrigger()
    }

    fun toggleDay(day: String) {
        days = if (day in days) days - day else days + day
    }

    /** Saves the rule the form describes, after checking it as the server will. */
    fun saveRule() {
        if (pendingRequestId != null) return
        val rule = buildRule() ?: return
        if (!session.supportsLogic && usesEventLogic(rule.actions)) {
            toast(
                ToastKind.WARN,
                "Can't save yet",
                "This server's Venus is too old for not, and/or, maths or the new loops; update Venus on the server.",
            )
            return
        }
        val problem = eventRuleProblem(rule, rules.webhooks, rules.scripts != null)
        if (problem != null) {
            toast(ToastKind.WARN, "Can't save yet", problem)
            return
        }
        pendingKey = "save"
        pendingRequestId = save(rule).ifBlank { null }
        if (pendingRequestId == null) pendingKey = null
    }

    /** The form's one line on what the rule does, as it is typed; null while the trigger or a block doesn't read. */
    fun draftSentence(): String? {
        // Reading the revision recomposes the line as blocks change.
        blocks.revision
        val trigger = EventsModel.buildTrigger(triggerKind, schedule, triggerText, days).trigger ?: return null
        val actions = blocks.previewActions() ?: return null
        return EventsModel.sentence(trigger, actions)
    }

    /** Shows what the rule would do if it fired now, without running anything; again, it rolls again. */
    fun test() {
        val actions = blocks.toActions() ?: return
        blocks.cancelDrag()
        val time =
            Instant
                .ofEpochMilli(clock())
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm"))
        val result = EventTestRun(testSamples, name.trim().ifEmpty { "this rule" }, time, random).run(actions)
        testResult = result
        // The simulation numbers blocks as the editor does.
        val numbered = EventBlocksModel.flatten(blocks.roots)
        blocks.testMarks = result.counts.entries.associate { (number, times) -> numbered[number - 1].id to times }
    }

    /** Changes a sample value and runs the test with it. */
    fun updateSamples(samples: EventTestSamples) {
        // A box also reports the text it is given, which is no edit.
        if (samples == testSamples) return
        testSamples = samples
        if (testResult != null) test()
    }

    /** Back from the test to the blocks. */
    fun closeTest() {
        testResult = null
        blocks.testMarks = null
    }

    /** The rule as the form shows it, or null (after a toast) when a number doesn't read. */
    private fun buildRule(): EventRule? {
        val cooldownSeconds = EventsModel.parseCooldown(cooldown)
        if (cooldownSeconds == null) {
            toast(ToastKind.WARN, "Can't save yet", EventsModel.COOLDOWN_PROBLEM)
            return null
        }
        val built = EventsModel.buildTrigger(triggerKind, schedule, triggerValues[triggerKey].orEmpty(), days)
        if (built.trigger == null) {
            toast(ToastKind.WARN, "Can't save yet", built.problem.orEmpty())
            return null
        }
        val actions = blocks.toActions() ?: return null
        return EventRule(editingId, name.trim(), editingEnabled, built.trigger, actions, cooldownSeconds)
    }

    /** A plain copy of the page's state. */
    fun snapshot(): EventsUiSnapshot =
        EventsUiSnapshot(
            view = view,
            tab = tab,
            editing = editing,
            editingId = editingId,
            triggerKind = triggerKind,
            schedule = schedule,
            days = days,
            name = name,
            cooldown = cooldown,
            triggerText = triggerText,
            logRun = logKey,
            pendingKey = pendingKey,
            pendingRequestId = pendingRequestId,
        )
}
