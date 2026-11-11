package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.module.EventServices
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_DAYS
import dev.ilgax.venus.protocol.EVENT_PLACEHOLDERS
import dev.ilgax.venus.protocol.EVENT_SCHEDULES
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_TRIGGER_MSPT_ABOVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYERS_REACH
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_LEAVE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SERVER_START
import dev.ilgax.venus.protocol.EVENT_TRIGGER_TPS_BELOW
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.MAX_EVENT_ACTIONS
import dev.ilgax.venus.protocol.MAX_EVENT_CRON_LENGTH
import dev.ilgax.venus.protocol.MAX_EVENT_RULE_NAME_LENGTH
import dev.ilgax.venus.protocol.MAX_EVENT_TEXT_LENGTH
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.protocol.eventRuleProblem
import dev.ilgax.venus.state.EventState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The Events page: rules of "when this happens, do that". The Rules tab lists them with an on/off
 * switch, Run and Edit; the editor builds one rule (a trigger and up to [MAX_EVENT_ACTIONS] actions);
 * History shows the latest runs. The server stores and runs everything; this page only sends
 * requests and shows what [EventState] holds.
 */
class EventsPage(
    private val services: EventServices,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    private val toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
) : VenusPageContract {
    enum class Tab(
        val label: String,
    ) {
        RULES("Rules"),
        HISTORY("History"),
    }

    /** An action being edited; text fields write straight into it. */
    private class ActionDraft(
        var kind: String,
        var text: String = "",
        var webhook: String = "",
        var seconds: String = "",
        var onlySpikes: Boolean = false,
        var script: String = "",
    ) {
        /** Waits and profiles take a number of seconds; the rest take text. */
        val timed: Boolean get() = kind == EVENT_ACTION_WAIT || kind == EVENT_ACTION_PROFILE
    }

    private var contentBounds = Bounds(0, 0, 0, 0)
    private var tab = Tab.RULES

    /** The run whose script log History shows instead of the list, by rule id and time. */
    private var logKey: Pair<String, Long>? = null
    private val tabThumb = SegmentThumb()
    private val scheduleThumb = SegmentThumb()
    private val hovers = HoverSet()
    private var list: VenusList? = null

    /** Clickable areas drawn this frame, keyed by what they do. */
    private val buttons = mutableListOf<Pair<Bounds, () -> Unit>>()

    private var requested = false
    private var requestedAt = 0L
    private var historyRequestedAt = 0L
    private var pendingRequestId: String? = null
    private var pendingKey: String? = null

    // ---- Editor state ----
    private var editing = false
    private var editingId = ""
    private var editingEnabled = true
    private var triggerKind = EVENT_TRIGGER_SCHEDULE
    private var schedule = EVENT_SCHEDULE_DAILY
    private val days = mutableSetOf<String>()

    /** What the trigger field holds for each trigger (and schedule), so switching back keeps it. */
    private val triggerValues = mutableMapOf<String, String>()
    private val actions = mutableListOf<ActionDraft>()
    private var actionScroll = 0
    private var actionArea = Bounds(0, 0, 0, 0)

    private val nameField = field("Name, e.g. Nightly restart", MAX_EVENT_RULE_NAME_LENGTH)
    private val cooldownField = field("0", 6)
    private val triggerField = field("", MAX_EVENT_TEXT_LENGTH)
    private val actionFields = List(MAX_EVENT_ACTIONS) { field("", MAX_EVENT_TEXT_LENGTH) }

    init {
        triggerField.editBox.setResponder { triggerValues[triggerKey()] = it }
        actionFields.forEachIndexed { index, field ->
            field.editBox.setResponder { value ->
                val draft = actions.getOrNull(index) ?: return@setResponder
                if (draft.timed) draft.seconds = value else draft.text = value
            }
        }
    }

    fun widgets(): List<AbstractWidget> =
        listOf(nameField.editBox, cooldownField.editBox, triggerField.editBox) + actionFields.map { it.editBox }

    private fun field(
        placeholder: String,
        maxLength: Int,
    ): VenusTextField = VenusTextField(UiRuntime.font(), width = 100, placeholder = placeholder).also { it.editBox.setMaxLength(maxLength) }

    private fun inner(): Bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
        val inner = inner()
        val listTop = inner.y + HEADER_HEIGHT + VenusSpacing.SM + LINE_HEIGHT + VenusSpacing.SM
        val saved = list?.scrollOffset ?: 0
        list =
            VenusList(Bounds(inner.x, listTop, inner.width, (inner.bottom - listTop).coerceAtLeast(40)), rowHeight = ROW_HEIGHT).also {
                it.scrollOffset = saved
            }
    }

    override fun onEnter() {
        hideFields()
        requestIfNeeded()
    }

    override fun onLeave() {
        hideFields()
    }

    private fun hideFields() {
        widgets().forEach { it.visible = false }
    }

    private fun requestIfNeeded() {
        if (!SessionState.sessionActive) {
            requested = false
            return
        }
        if (!requested && supported()) {
            requested = true
            requestedAt = System.currentTimeMillis()
            services.requestRules()
            requestHistory()
        }
    }

    private fun requestHistory() {
        historyRequestedAt = System.currentTimeMillis()
        services.requestHistory()
    }

    private fun supported(): Boolean = SessionState.serverProtocol.supports(VenusProtocol.EVENTS)

    /**
     * The "profile" action needs a server that drives spark, "backup" one that makes backups, and "script"
     * one with Minekt (the server lists its scripts only then).
     */
    private fun actionKinds(): List<String> =
        EVENT_ACTION_KINDS.filter {
            when (it) {
                EVENT_ACTION_PROFILE -> SessionState.serverProtocol.supports(VenusProtocol.PROFILER)
                EVENT_ACTION_BACKUP -> SessionState.serverProtocol.supports(VenusProtocol.BACKUPS)
                EVENT_ACTION_SCRIPT -> EventState.rules.scripts != null
                else -> true
            }
        }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        buttons.clear()
        val inner = inner()
        if (!SessionState.sessionActive) {
            hideFields()
            requested = false
            emptyCard(g, font, inner, "access", "Authenticate to manage events", "Your session is not active yet")
            return
        }
        if (!supported()) {
            hideFields()
            emptyCard(g, font, inner, "events", "This server's Venus doesn't have Events", "Update Venus on the server to use rules")
            return
        }
        requestIfNeeded()
        resolveResult()
        if (editing) {
            renderEditor(g, font, inner, mouseX, mouseY)
            return
        }
        hideFields()
        renderHeader(g, font, inner, mouseX, mouseY)
        if (tab == Tab.RULES) {
            renderRules(g, font, mouseX, mouseY)
        } else {
            // Runs with waits or webhooks change on their own; keep the list fresh while it's open.
            if (System.currentTimeMillis() - historyRequestedAt > HISTORY_REFRESH_MS) requestHistory()
            renderHistory(g, font, mouseX, mouseY)
        }
    }

    // ---- Header ----

    private fun renderHeader(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        val view = EventState.rules
        val labels = listOf(if (view.rules.isNotEmpty()) "Rules (${view.rules.size})" else Tab.RULES.label, Tab.HISTORY.label)
        val tabsBounds = Bounds(inner.x, inner.y, VenusControls.segmentedWidth(font, labels), HEADER_HEIGHT)
        VenusControls.segmented(g, font, tabsBounds, labels, tab.ordinal, tabThumb, hovers, mouseX, mouseY).forEachIndexed { i, b ->
            buttons += b to { switchTab(Tab.entries[i]) }
        }
        var right = inner.right
        if (tab == Tab.RULES) {
            val newW = font.width("New rule") + 22
            val newBounds = Bounds(right - newW, inner.y, newW, HEADER_HEIGHT)
            button(g, font, newBounds, "New rule", "new", mouseX, mouseY, VenusControls.Style.PRIMARY, enabled = view.notice == null) {
                openEditor(null)
            }
            right = newBounds.x - VenusSpacing.SM
        }
        val refreshBounds = Bounds(right - 70, inner.y, 70, HEADER_HEIGHT)
        if (refreshBounds.x > tabsBounds.right + VenusSpacing.SM) {
            button(g, font, refreshBounds, "Refresh", "refresh", mouseX, mouseY, VenusControls.Style.GHOST) {
                services.requestRules()
                requestHistory()
            }
        }

        val y = inner.y + HEADER_HEIGHT + VenusSpacing.SM
        val notice = view.notice ?: view.error
        if (notice != null) {
            VenusDraw.textTruncated(g, font, notice, inner.x, y + 1, inner.width, VenusTheme.WARNING)
            return
        }
        val hooks =
            if (view.webhooks.isEmpty()) {
                "No webhooks yet (events.webhooks in Venus's config.yml)"
            } else {
                "Webhooks: ${view.webhooks.joinToString(", ")}"
            }
        val caption =
            listOf(
                view.serverTime.takeIf { it.isNotBlank() }?.let { "Server time $it" },
                hooks,
            ).filterNotNull().joinToString("  ·  ")
        VenusDraw.textTruncated(g, font, caption, inner.x, y + 1, inner.width, VenusTheme.TEXT_DISABLED)
    }

    private fun switchTab(next: Tab) {
        if (tab == next) return
        tab = next
        logKey = null
        list?.scrollOffset = 0
        if (next == Tab.HISTORY) requestHistory()
    }

    // ---- Rules ----

    private fun renderRules(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val list = this.list ?: return
        val view = EventState.rules
        val rules = view.rules
        val lastRuns = lastRunByRule()
        val empty =
            when {
                view.error != null -> view.error
                !view.loaded && System.currentTimeMillis() - requestedAt > LOAD_TIMEOUT_MS -> "The server didn't answer; try Refresh"
                !view.loaded -> "Loading rules..."
                else -> "No rules yet. New rule makes the first one."
            }
        list.render(g, mouseX, mouseY, rules.size, scrollbarForList(list) { rules.size }, empty) { index, row, hovered ->
            renderRuleRow(
                g,
                font,
                row.inset(0, 1),
                rules[index],
                view.problems[rules[index].id],
                lastRuns[rules[index].id],
                hovered,
                mouseX,
                mouseY,
            )
        }
    }

    private fun renderRuleRow(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        rule: EventRule,
        problem: String?,
        lastRun: EventRunPacket?,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        val dot =
            when {
                problem != null -> VenusTheme.DANGER
                rule.enabled -> VenusTheme.SUCCESS
                else -> VenusTheme.TEXT_DISABLED
            }
        VenusDraw.roundRect(g, Bounds(rb.x + 8, rb.centerY - 3, 6, 6), dot, 3)

        val editBounds = Bounds(rb.right - 44 - 6, rb.centerY - BUTTON_H / 2, 44, BUTTON_H)
        val runBounds = Bounds(editBounds.x - 44 - 4, editBounds.y, 44, BUTTON_H)
        val toggleBounds = Bounds(runBounds.x - 40 - 4, editBounds.y, 40, BUTTON_H)
        val textX = rb.x + 22
        val textRight = toggleBounds.x - 8
        val top = rb.y + 5
        var nameRight = textRight
        if (lastRun != null) {
            val label = "${if (lastRun.success == false) "failed" else "ran"} ${formatWhen(lastRun.at)}"
            val color =
                when (lastRun.success) {
                    true -> VenusTheme.TEXT_DISABLED
                    false -> VenusTheme.DANGER
                    null -> VenusTheme.ACCENT
                }
            VenusDraw.textRight(g, font, label, textRight, top, color)
            nameRight = textRight - font.width(label) - 8
        }
        VenusDraw.textTruncated(
            g,
            font,
            rule.name,
            textX,
            top,
            nameRight - textX,
            if (rule.enabled) VenusTheme.TEXT else VenusTheme.TEXT_MUTED,
        )
        val summary = problem?.let { "Not running: $it" } ?: "${triggerSummary(rule.trigger)}  ·  ${actionsSummary(rule.actions)}"
        VenusDraw.textTruncated(
            g,
            font,
            summary,
            textX,
            top + font.lineHeight + 3,
            textRight - textX,
            if (problem != null) VenusTheme.DANGER else VenusTheme.TEXT_DISABLED,
        )

        val list = this.list ?: return
        if (!list.bounds.contains(editBounds.centerX, editBounds.centerY)) return
        val canChange = EventState.rules.notice == null
        actionButton(
            g,
            font,
            toggleBounds,
            if (rule.enabled) "On" else "Off",
            "toggle:${rule.id}",
            mouseX,
            mouseY,
            if (rule.enabled) VenusControls.Style.SECONDARY else VenusControls.Style.GHOST,
            canChange,
        ) {
            sendAction("toggle:${rule.id}", if (rule.enabled) "disable" else "enable", rule.id)
        }
        actionButton(g, font, runBounds, "Run", "run:${rule.id}", mouseX, mouseY, VenusControls.Style.SECONDARY, problem == null) {
            confirm(
                "Run ${rule.name} now?",
                "Its actions run right away, as if it fired: ${actionsSummary(rule.actions)}.",
                { sendAction("run:${rule.id}", "run", rule.id) },
                ModalKind.WARN,
            )
        }
        button(g, font, editBounds, "Edit", "edit:${rule.id}", mouseX, mouseY, enabled = canChange) { openEditor(rule) }
        // The rest of the row opens the editor too.
        if (canChange) buttons.add(0, Bounds(rb.x, rb.y, toggleBounds.x - rb.x - 4, rb.height) to { openEditor(rule) })
    }

    private fun lastRunByRule(): Map<String, EventRunPacket> {
        val latest = mutableMapOf<String, EventRunPacket>()
        EventState.history.runs.forEach { run -> latest.putIfAbsent(run.ruleId, run) }
        return latest
    }

    // ---- History ----

    private fun renderHistory(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val list = this.list ?: return
        val view = EventState.history
        val runs = view.runs
        logKey?.let { key ->
            val run = runs.firstOrNull { it.ruleId == key.first && it.at == key.second }
            if (run != null) {
                renderScriptLog(g, font, list.bounds, run, mouseX, mouseY)
                return
            }
            // That run fell off the history.
            logKey = null
        }
        val empty =
            when {
                view.error != null -> view.error
                !view.loaded -> "Loading history..."
                else -> "Nothing has run since the server started"
            }
        list.render(g, mouseX, mouseY, runs.size, scrollbarForList(list) { runs.size }, empty) { index, row, hovered ->
            val rb = row.inset(0, 1)
            val run = runs[index]
            if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
            // A profile action's link: open or copy it from here.
            var right = rb.right - 8
            val link = run.link
            if (link != null && list.bounds.contains(rb.centerX, rb.centerY)) {
                val open = Bounds(rb.right - 6 - LINK_W, rb.centerY - BUTTON_H / 2, LINK_W, BUTTON_H)
                button(g, font, open, "Profile", "link:${run.ruleId}:${run.at}", mouseX, mouseY) { UiRuntime.openLink(link) }
                val copy = Bounds(open.x - 4 - LINK_W, open.y, LINK_W, BUTTON_H)
                button(g, font, copy, "Copy", "copy:${run.ruleId}:${run.at}", mouseX, mouseY, VenusControls.Style.GHOST) {
                    UiRuntime.copyToClipboard(link)
                    toast(ToastKind.SUCCESS, "Link copied", link)
                }
                right = copy.x - 8
            }
            // A script action's log: shown in place of the list.
            if (run.log.isNotEmpty() && list.bounds.contains(rb.centerX, rb.centerY)) {
                val log = Bounds(right + 2 - LINK_W, rb.centerY - BUTTON_H / 2, LINK_W, BUTTON_H)
                button(g, font, log, "Log", "log:${run.ruleId}:${run.at}", mouseX, mouseY) { logKey = run.ruleId to run.at }
                right = log.x - 8
            }
            val color =
                when (run.success) {
                    true -> VenusTheme.SUCCESS
                    false -> VenusTheme.DANGER
                    null -> VenusTheme.ACCENT
                }
            VenusDraw.roundRect(g, Bounds(rb.x + 8, rb.centerY - 3, 6, 6), color, 3)
            val textX = rb.x + 22
            val top = rb.y + 5
            val time = formatWhen(run.at)
            VenusDraw.textRight(g, font, time, right, top, VenusTheme.TEXT_DISABLED)
            VenusDraw.textTruncated(g, font, run.ruleName, textX, top, right - 8 - font.width(time) - textX, VenusTheme.TEXT)
            VenusDraw.textTruncated(
                g,
                font,
                "${run.reason}  ·  ${run.message}",
                textX,
                top + font.lineHeight + 3,
                right - textX,
                if (run.success == false) VenusTheme.DANGER else VenusTheme.TEXT_DISABLED,
            )
        }
    }

    /** The end of the script's log for [run], newest line last, with a way back to the list. */
    private fun renderScriptLog(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        run: EventRunPacket,
        mouseX: Int,
        mouseY: Int,
    ) {
        VenusDraw.card(g, bounds, VenusTheme.SURFACE, VenusTheme.BORDER)
        val x = bounds.x + 10
        val right = bounds.right - 10
        var y = bounds.y + 8
        val back = Bounds(right - LINK_W, y, LINK_W, BUTTON_H)
        button(g, font, back, "Back", "log-back", mouseX, mouseY, VenusControls.Style.GHOST) { logKey = null }
        val title = "minekt/logs/${run.script.orEmpty()}.log  ·  ${run.ruleName}, ${formatWhen(run.at)}"
        VenusDraw.textTruncated(g, font, title, x, y + (BUTTON_H - font.lineHeight) / 2 + 1, back.x - 8 - x, VenusTheme.TEXT)
        y += BUTTON_H + 8
        VenusDraw.fadedSeparator(g, x, y, right - x)
        y += 6
        val lineHeight = font.lineHeight + 3
        // The newest lines matter most, so a short card drops the oldest.
        val fits = ((bounds.bottom - 8 - y) / lineHeight).coerceAtLeast(0)
        for (line in run.log.takeLast(fits)) {
            val color =
                when {
                    " ERROR " in line -> VenusTheme.DANGER
                    " WARN " in line -> VenusTheme.WARNING
                    line.startsWith(" ") -> VenusTheme.TEXT_DISABLED
                    else -> VenusTheme.TEXT_MUTED
                }
            VenusDraw.textTruncated(g, font, line, x, y, right - x, color)
            y += lineHeight
        }
        if (fits > 0 && y + font.lineHeight <= bounds.bottom - 8) {
            VenusDraw.text(g, font, "Read when the history was loaded; it refreshes on its own", x, y + 4, VenusTheme.TEXT_DISABLED)
        }
    }

    // ---- Editor ----

    private fun openEditor(rule: EventRule?) {
        editing = true
        editingId = rule?.id.orEmpty()
        editingEnabled = rule?.enabled ?: true
        val trigger = rule?.trigger ?: EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00")
        triggerKind = trigger.kind.takeIf { it in EVENT_TRIGGER_KINDS } ?: EVENT_TRIGGER_SCHEDULE
        schedule = trigger.schedule.takeIf { it in EVENT_SCHEDULES } ?: EVENT_SCHEDULE_DAILY
        days.clear()
        days += trigger.days
        triggerValues.clear()
        triggerValues.putAll(DEFAULT_TRIGGER_VALUES)
        when (triggerKind) {
            EVENT_TRIGGER_SCHEDULE -> {
                triggerValues[EVENT_SCHEDULE_DAILY] = trigger.time.ifBlank { "04:00" }
                if (trigger.intervalMinutes > 0) triggerValues[EVENT_SCHEDULE_INTERVAL] = trigger.intervalMinutes.toString()
                if (trigger.cron.isNotBlank()) triggerValues[EVENT_SCHEDULE_CRON] = trigger.cron
            }
            EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE, EVENT_TRIGGER_PLAYERS_REACH ->
                triggerValues[triggerKind] = formatNumber(trigger.threshold)
            EVENT_TRIGGER_CHAT -> triggerValues[triggerKind] = trigger.text
        }
        actions.clear()
        (rule?.actions ?: listOf(EventAction(EVENT_ACTION_BROADCAST, "&eRestarting in 5 minutes"))).take(MAX_EVENT_ACTIONS).forEach {
            actions +=
                ActionDraft(it.kind, it.text, it.webhook, if (it.seconds > 0) it.seconds.toString() else "", it.onlySpikes, it.script)
        }
        actionScroll = 0
        nameField.setValue(rule?.name.orEmpty())
        cooldownField.setValue(
            rule
                ?.cooldownSeconds
                ?.takeIf { it > 0 }
                ?.toString()
                .orEmpty(),
        )
        syncTriggerField()
        syncActionFields()
    }

    private fun closeEditor() {
        editing = false
        hideFields()
    }

    private fun triggerKey(): String = if (triggerKind == EVENT_TRIGGER_SCHEDULE) schedule else triggerKind

    private fun syncTriggerField() {
        triggerField.setValue(triggerValues[triggerKey()].orEmpty())
        triggerField.placeholder = TRIGGER_PLACEHOLDERS[triggerKey()].orEmpty()
    }

    private fun syncActionFields() {
        actionFields.forEachIndexed { index, field ->
            val draft = actions.getOrNull(index)
            field.setValue(
                if (draft == null) {
                    ""
                } else if (draft.timed) {
                    draft.seconds
                } else {
                    draft.text
                },
            )
            field.placeholder = draft?.let { ACTION_PLACEHOLDERS[it.kind] }.orEmpty()
        }
    }

    private fun renderEditor(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        VenusDraw.glassCard(g, inner, VenusTheme.SURFACE, VenusTheme.BORDER)
        val x = inner.x + PAD
        val right = inner.right - PAD
        val fieldX = x + LABEL_W
        var y = inner.y + PAD

        // Title and Back.
        VenusDraw.scaledText(g, font, if (editingId.isEmpty()) "New rule" else "Edit rule", x, y + 2, 1.25f, VenusTheme.TEXT)
        val back = Bounds(right - 64, y, 64, BUTTON_H)
        button(g, font, back, "Back", "back", mouseX, mouseY, VenusControls.Style.GHOST, icon = "back") { closeEditor() }
        y += BUTTON_H + 8

        // Name and cooldown.
        label(g, font, "Name", x, y)
        val cooldownW = 44
        val cooldownLabelW = font.width("Cooldown") + 6
        val secondsW = font.width("s") + 4
        val nameRight = right - cooldownW - cooldownLabelW - secondsW - 10
        showField(nameField, Bounds(fieldX, y, nameRight - fieldX, FIELD_H), g, mouseX, mouseY)
        VenusDraw.text(g, font, "Cooldown", nameRight + 10, textY(font, y), VenusTheme.TEXT_MUTED)
        showField(cooldownField, Bounds(right - cooldownW - secondsW, y, cooldownW, FIELD_H), g, mouseX, mouseY)
        VenusDraw.text(g, font, "s", right - secondsW + 4, textY(font, y), VenusTheme.TEXT_MUTED)
        y += FIELD_H + 6

        // When.
        label(g, font, "When", x, y)
        val kindRight =
            stepper(g, font, fieldX, y, KIND_W, TRIGGER_LABELS.getValue(triggerKind), "trigger", mouseX, mouseY) { step ->
                triggerKind = cycle(EVENT_TRIGGER_KINDS, triggerKind, step)
                syncTriggerField()
            }
        var paramX = kindRight + 8
        if (triggerKind == EVENT_TRIGGER_SCHEDULE) {
            val labels = EVENT_SCHEDULES.map { SCHEDULE_LABELS.getValue(it) }
            val segBounds = Bounds(paramX, y, VenusControls.segmentedWidth(font, labels), FIELD_H)
            val picked = EVENT_SCHEDULES.indexOf(schedule).coerceAtLeast(0)
            VenusControls.segmented(g, font, segBounds, labels, picked, scheduleThumb, hovers, mouseX, mouseY).forEachIndexed { i, b ->
                buttons += b to {
                    schedule = EVENT_SCHEDULES[i]
                    syncTriggerField()
                }
            }
            paramX = segBounds.right + 8
        }
        val unit = TRIGGER_UNITS[triggerKey()]
        when (triggerKind) {
            EVENT_TRIGGER_PLAYER_JOIN, EVENT_TRIGGER_PLAYER_LEAVE, EVENT_TRIGGER_SERVER_START -> triggerField.setVisible(false)
            else -> {
                val wide = triggerKey() == EVENT_SCHEDULE_CRON || triggerKind == EVENT_TRIGGER_CHAT
                val unitW = unit?.let { font.width(it) + 6 } ?: 0
                val width = if (wide) right - paramX else minOf(NUMBER_W, right - paramX - unitW)
                showField(triggerField, Bounds(paramX, y, width.coerceAtLeast(30), FIELD_H), g, mouseX, mouseY)
                if (unit != null) VenusDraw.text(g, font, unit, paramX + width + 6, textY(font, y), VenusTheme.TEXT_MUTED)
            }
        }
        y += FIELD_H + 4

        // The line under the trigger: days for a daily schedule, otherwise what the trigger means.
        if (triggerKey() == EVENT_SCHEDULE_DAILY) {
            var dayX = fieldX
            EVENT_DAYS.forEach { day ->
                val label = day.replaceFirstChar { it.uppercase() }
                val on = day in days
                val bounds = Bounds(dayX, y, font.width(label) + 12, DAY_H)
                val color = if (on) VenusTheme.ACCENT else VenusTheme.TEXT_DISABLED
                VenusDraw.chip(g, font, label, bounds.x, bounds.y, color, DAY_H)
                buttons += bounds to { if (!days.remove(day)) days += day }
                dayX = bounds.right + 4
            }
            val caption = if (days.isEmpty()) "Every day" else "Only on these days"
            VenusDraw.textTruncated(
                g,
                font,
                caption,
                dayX + 4,
                y + (DAY_H - font.lineHeight) / 2 + 1,
                right - dayX - 4,
                VenusTheme.TEXT_DISABLED,
            )
        } else {
            VenusDraw.textTruncated(
                g,
                font,
                triggerHint(),
                fieldX,
                y + (DAY_H - font.lineHeight) / 2 + 1,
                right - fieldX,
                VenusTheme.TEXT_DISABLED,
            )
        }
        y += DAY_H + 6
        VenusDraw.fadedSeparator(g, inner.x + 8, y, inner.width - 16)
        y += 6

        // Then: the actions.
        label(g, font, "Then", x, y)
        val footerY = inner.bottom - PAD - BUTTON_H
        val hintY = footerY - font.lineHeight - 6
        actionArea = Bounds(fieldX, y, right - fieldX, (hintY - 4 - y).coerceAtLeast(ACTION_ROW))
        renderActions(g, font, mouseX, mouseY)

        VenusDraw.textTruncated(
            g,
            font,
            "Placeholders: ${EVENT_PLACEHOLDERS.joinToString(" ")}  ·  &a-style colors in broadcasts",
            x,
            hintY,
            right - x,
            VenusTheme.TEXT_DISABLED,
        )

        // Footer.
        val save = Bounds(right - 76, footerY, 76, BUTTON_H)
        val cancel = Bounds(save.x - 70, footerY, 66, BUTTON_H)
        actionButton(g, font, save, "Save", "save", mouseX, mouseY, VenusControls.Style.PRIMARY) { saveRule() }
        button(g, font, cancel, "Cancel", "cancel", mouseX, mouseY, VenusControls.Style.GHOST) { closeEditor() }
        if (editingId.isNotEmpty()) {
            val delete = Bounds(x, footerY, 70, BUTTON_H)
            actionButton(g, font, delete, "Delete", "delete", mouseX, mouseY, VenusControls.Style.DANGER) {
                val id = editingId
                confirm(
                    "Delete ${nameField.value.ifBlank { "this rule" }}?",
                    "The rule is removed from the server's events.json. A run in progress stops.",
                    { sendAction("delete", "delete", id) },
                    ModalKind.DANGER,
                )
            }
        }
    }

    private fun renderActions(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val area = actionArea
        val rows = actions.size + if (actions.size < MAX_EVENT_ACTIONS) 1 else 0
        val visible = (area.height / ACTION_ROW).coerceAtLeast(1)
        actionScroll = actionScroll.coerceIn(0, (rows - visible).coerceAtLeast(0))
        val webhooks = EventState.rules.webhooks
        val scripts = EventState.rules.scripts.orEmpty()
        actionFields.forEachIndexed { index, field ->
            val slot = index - actionScroll
            val draft = actions.getOrNull(index)
            if (draft == null || slot !in 0 until visible) {
                field.setVisible(false)
                return@forEachIndexed
            }
            val y = area.y + slot * ACTION_ROW
            val number = "${index + 1}."
            VenusDraw.text(g, font, number, area.x - font.width(number) - 4, textY(font, y), VenusTheme.TEXT_DISABLED)
            val kindRight =
                stepper(g, font, area.x, y, ACTION_KIND_W, ACTION_LABELS.getValue(draft.kind), "action$index", mouseX, mouseY) { step ->
                    // The field shows seconds for a wait and text otherwise, so it swaps with the kind.
                    draft.kind = cycle(actionKinds(), draft.kind, step)
                    if (draft.kind == EVENT_ACTION_WEBHOOK && draft.webhook.isEmpty()) draft.webhook = webhooks.firstOrNull().orEmpty()
                    if (draft.kind == EVENT_ACTION_PROFILE && draft.seconds.isBlank()) draft.seconds = "60"
                    if (draft.kind == EVENT_ACTION_SCRIPT && draft.script.isEmpty()) draft.script = scripts.firstOrNull().orEmpty()
                    syncActionFields()
                }
            var controlsRight = area.right
            val remove = Bounds(controlsRight - SMALL_BUTTON, y + 1, SMALL_BUTTON, FIELD_H - 2)
            iconButton(g, remove, "close", "remove$index", mouseX, mouseY) {
                actions.removeAt(index)
                syncActionFields()
            }
            controlsRight = remove.x - 3
            if (index > 0) {
                val up = Bounds(controlsRight - SMALL_BUTTON, y + 1, SMALL_BUTTON, FIELD_H - 2)
                button(g, font, up, "^", "up$index", mouseX, mouseY, VenusControls.Style.GHOST) {
                    actions.add(index - 1, actions.removeAt(index))
                    syncActionFields()
                }
                controlsRight = up.x - 3
            } else {
                controlsRight -= SMALL_BUTTON + 3
            }
            val fieldX = kindRight + 6
            when (draft.kind) {
                EVENT_ACTION_WAIT -> {
                    showField(field, Bounds(fieldX, y, NUMBER_W, FIELD_H), g, mouseX, mouseY)
                    val seconds = draft.seconds.trim().toIntOrNull()
                    val caption = if (seconds != null && seconds >= 60) "seconds (${formatSeconds(seconds)})" else "seconds"
                    VenusDraw.text(g, font, caption, fieldX + NUMBER_W + 6, textY(font, y), VenusTheme.TEXT_MUTED)
                }
                EVENT_ACTION_PROFILE -> {
                    showField(field, Bounds(fieldX, y, NUMBER_W, FIELD_H), g, mouseX, mouseY)
                    val captionX = fieldX + NUMBER_W + 6
                    VenusDraw.text(g, font, "s, then {link}", captionX, textY(font, y), VenusTheme.TEXT_MUTED)
                    val spikes = "Lag spikes only"
                    val chipX = captionX + font.width("s, then {link}") + 8
                    if (chipX + VenusDraw.chipWidth(font, spikes) <= controlsRight) {
                        val color = if (draft.onlySpikes) VenusTheme.ACCENT else VenusTheme.TEXT_DISABLED
                        val width = VenusDraw.chip(g, font, spikes, chipX, y + (FIELD_H - DAY_H) / 2, color, DAY_H)
                        buttons += Bounds(chipX, y + (FIELD_H - DAY_H) / 2, width, DAY_H) to { draft.onlySpikes = !draft.onlySpikes }
                    }
                }
                EVENT_ACTION_BACKUP -> {
                    field.setVisible(false)
                    VenusDraw.text(g, font, "the picks on the Backups page, then {backup}", fieldX, textY(font, y), VenusTheme.TEXT_MUTED)
                }
                EVENT_ACTION_WEBHOOK -> {
                    val hookW = WEBHOOK_W
                    val hookX = controlsRight - hookW - SMALL_BUTTON * 2
                    showField(field, Bounds(fieldX, y, (hookX - 6 - fieldX).coerceAtLeast(30), FIELD_H), g, mouseX, mouseY)
                    val name = draft.webhook.ifEmpty { "no webhook" }
                    stepper(g, font, hookX, y, hookW, name, "hook$index", mouseX, mouseY, enabled = webhooks.isNotEmpty()) { step ->
                        draft.webhook = if (draft.webhook in webhooks) cycle(webhooks, draft.webhook, step) else webhooks.first()
                    }
                }
                EVENT_ACTION_SCRIPT -> {
                    // The script on the left, since the arguments only make sense after it.
                    val name = draft.script.ifEmpty { if (scripts.isEmpty()) "no scripts" else "pick a script" }
                    val scriptRight =
                        stepper(
                            g,
                            font,
                            fieldX,
                            y,
                            SCRIPT_W,
                            name,
                            "script$index",
                            mouseX,
                            mouseY,
                            enabled = scripts.isNotEmpty(),
                        ) { step ->
                            draft.script = if (draft.script in scripts) cycle(scripts, draft.script, step) else scripts.first()
                        }
                    val argsX = scriptRight + 6
                    showField(field, Bounds(argsX, y, (controlsRight - 6 - argsX).coerceAtLeast(30), FIELD_H), g, mouseX, mouseY)
                }
                else -> showField(field, Bounds(fieldX, y, (controlsRight - 6 - fieldX).coerceAtLeast(30), FIELD_H), g, mouseX, mouseY)
            }
        }
        val addSlot = actions.size - actionScroll
        if (actions.size < MAX_EVENT_ACTIONS && addSlot in 0 until visible) {
            val y = area.y + addSlot * ACTION_ROW
            val add = Bounds(area.x, y + 1, font.width("Add action") + 22, FIELD_H - 2)
            button(g, font, add, "Add action", "add", mouseX, mouseY, VenusControls.Style.GHOST) {
                actions += ActionDraft(EVENT_ACTION_COMMAND)
                syncActionFields()
                actionScroll = (actions.size + 1 - visible).coerceAtLeast(0)
            }
        }
        if (rows > visible) {
            val more = "${actionScroll + 1}-${minOf(rows, actionScroll + visible)} of $rows, scroll for more"
            VenusDraw.textRight(g, font, more, area.right, area.y - font.lineHeight - 2, VenusTheme.TEXT_DISABLED)
        }
    }

    private fun saveRule() {
        if (pendingRequestId != null) return
        val rule = buildRule() ?: return
        val problem = eventRuleProblem(rule, EventState.rules.webhooks, EventState.rules.scripts != null)
        if (problem != null) {
            toast(ToastKind.WARN, "Can't save yet", problem)
            return
        }
        pendingKey = "save"
        pendingRequestId = services.save(rule)
    }

    /** The rule as the editor shows it, or null (after a toast) when a number doesn't read. */
    private fun buildRule(): EventRule? {
        val cooldown =
            cooldownField.value
                .trim()
                .ifEmpty { "0" }
                .toIntOrNull()
        if (cooldown == null) {
            toast(ToastKind.WARN, "Can't save yet", "The cooldown has to be a number of seconds.")
            return null
        }
        val value = triggerValues[triggerKey()].orEmpty().trim()
        val number = value.replace(',', '.').toDoubleOrNull()
        val trigger =
            when (triggerKind) {
                EVENT_TRIGGER_SCHEDULE ->
                    when (schedule) {
                        EVENT_SCHEDULE_DAILY -> EventTrigger(triggerKind, schedule, time = value, days = EVENT_DAYS.filter { it in days })
                        EVENT_SCHEDULE_INTERVAL -> EventTrigger(triggerKind, schedule, intervalMinutes = value.toIntOrNull() ?: 0)
                        else -> EventTrigger(triggerKind, schedule, cron = value.take(MAX_EVENT_CRON_LENGTH))
                    }
                EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE, EVENT_TRIGGER_PLAYERS_REACH -> {
                    if (number == null) {
                        toast(ToastKind.WARN, "Can't save yet", "${TRIGGER_LABELS.getValue(triggerKind)} needs a number.")
                        return null
                    }
                    EventTrigger(triggerKind, threshold = number)
                }
                EVENT_TRIGGER_CHAT -> EventTrigger(triggerKind, text = value)
                else -> EventTrigger(triggerKind)
            }
        val built =
            actions.mapIndexed { index, draft ->
                if (draft.timed) {
                    val seconds = draft.seconds.trim().toIntOrNull()
                    if (seconds == null) {
                        val what = if (draft.kind == EVENT_ACTION_WAIT) "a wait" else "a profile"
                        toast(ToastKind.WARN, "Can't save yet", "Action ${index + 1}: $what needs a number of seconds.")
                        return null
                    }
                    EventAction(draft.kind, seconds = seconds, onlySpikes = draft.kind == EVENT_ACTION_PROFILE && draft.onlySpikes)
                } else if (draft.kind == EVENT_ACTION_BACKUP) {
                    EventAction(EVENT_ACTION_BACKUP)
                } else {
                    EventAction(
                        draft.kind,
                        draft.text.trim(),
                        if (draft.kind == EVENT_ACTION_WEBHOOK) draft.webhook else "",
                        script = if (draft.kind == EVENT_ACTION_SCRIPT) draft.script else "",
                    )
                }
            }
        return EventRule(editingId, nameField.value.trim(), editingEnabled, trigger, built, cooldown)
    }

    private fun triggerHint(): String =
        when (triggerKey()) {
            EVENT_SCHEDULE_INTERVAL -> "Counted from midnight, so every 30 minutes runs at :00 and :30"
            EVENT_SCHEDULE_CRON -> "minute hour day month weekday, e.g. 0 4 * * mon-fri  ·  server time ${EventState.rules.serverTime}"
            EVENT_TRIGGER_PLAYER_JOIN -> "{player} is the player who joined"
            EVENT_TRIGGER_PLAYER_LEAVE -> "{player} is the player who left"
            EVENT_TRIGGER_SERVER_START -> "Runs once each time the server starts"
            EVENT_TRIGGER_TPS_BELOW, EVENT_TRIGGER_MSPT_ABOVE -> "Has to last 5 seconds, and fires again only after the server recovers"
            EVENT_TRIGGER_PLAYERS_REACH -> "Fires when the online count climbs to this number"
            EVENT_TRIGGER_CHAT -> "Ignores case  ·  {player} and {message} are the sender and their message"
            else -> ""
        }

    // ---- Requests ----

    private fun sendAction(
        key: String,
        action: String,
        ruleId: String,
    ) {
        if (pendingRequestId != null) return
        pendingKey = key
        pendingRequestId = services.action(action, ruleId)
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = EventState.result?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        pendingKey = null
        if (!result.success) {
            toast(ToastKind.DANGER, if (result.action == "run") "Couldn't run" else "Couldn't save", result.message)
            return
        }
        when (result.action) {
            "run" -> toast(ToastKind.SUCCESS, "Running", result.message)
            "save", "delete" -> {
                toast(ToastKind.SUCCESS, if (result.action == "save") "Rule saved" else "Rule deleted", result.message)
                closeEditor()
            }
        }
        services.requestRules()
        requestHistory()
    }

    // ---- Drawing helpers ----

    private fun showField(
        field: VenusTextField,
        bounds: Bounds,
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (field.bounds != bounds) field.layout(bounds)
        field.setVisible(true)
        field.renderBackground(g, mouseX, mouseY)
    }

    private fun label(
        g: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
    ) {
        VenusDraw.text(g, font, text, x, textY(font, y), VenusTheme.TEXT_MUTED)
    }

    private fun textY(
        font: Font,
        rowY: Int,
    ): Int = rowY + (FIELD_H - font.lineHeight) / 2 + 1

    /** `< value >`: the arrows step back and forward, a click on the value steps forward. Returns its right edge. */
    private fun stepper(
        g: GuiGraphicsExtractor,
        font: Font,
        x: Int,
        y: Int,
        width: Int,
        value: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        enabled: Boolean = true,
        onStep: (Int) -> Unit,
    ): Int {
        val prev = Bounds(x, y, SMALL_BUTTON, FIELD_H)
        val middle = Bounds(prev.right + 2, y, width, FIELD_H)
        val next = Bounds(middle.right + 2, y, SMALL_BUTTON, FIELD_H)
        button(g, font, prev, "<", "$key-prev", mouseX, mouseY, VenusControls.Style.GHOST, enabled) { onStep(-1) }
        button(g, font, middle, value, "$key-value", mouseX, mouseY, VenusControls.Style.SECONDARY, enabled) { onStep(1) }
        button(g, font, next, ">", "$key-next", mouseX, mouseY, VenusControls.Style.GHOST, enabled) { onStep(1) }
        return next.right
    }

    private fun iconButton(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        icon: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        onClick: () -> Unit,
    ) {
        val hover = hovers.value(key, bounds.contains(mouseX, mouseY))
        VenusControls.button(g, UiRuntime.font(), bounds, "", hover, VenusControls.Style.GHOST)
        val color = VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.DANGER, hover)
        VenusIcons.draw(g, icon, bounds.centerX - VenusIcons.SIZE / 2, bounds.centerY - VenusIcons.SIZE / 2, color)
        buttons += bounds to onClick
    }

    private fun emptyCard(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        VenusDraw.card(g, bounds, VenusTheme.SURFACE, VenusTheme.BORDER)
        VenusEmptyState(bounds)
            .apply {
                this.icon = icon
                this.message = message
                this.subtext = subtext
            }.render(g, font)
    }

    private fun button(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style = VenusControls.Style.SECONDARY,
        enabled: Boolean = true,
        icon: String? = null,
        onClick: () -> Unit,
    ) {
        VenusControls.button(g, font, bounds, label, hovers.value(key, bounds.contains(mouseX, mouseY)), style, enabled, icon)
        if (enabled) buttons += bounds to onClick
    }

    /** A button for a server request: disabled while another one runs, "..." while its own does. */
    private fun actionButton(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) {
        val running = pendingKey == key
        button(
            g,
            font,
            bounds,
            if (running) "..." else label,
            key,
            mouseX,
            mouseY,
            style,
            enabled && pendingRequestId == null,
            onClick = onClick,
        )
    }

    // ---- Input ----

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        // Buttons drawn later sit on top (row buttons over the row itself).
        buttons.lastOrNull { it.first.contains(x, y) }?.let {
            it.second()
            return true
        }
        return false
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        if (editing) {
            if (!actionArea.contains(x, y)) return false
            actionScroll += if (scrollY > 0) -1 else 1
            return true
        }
        val list = this.list ?: return false
        if (!list.bounds.contains(x, y)) return false
        val count = if (tab == Tab.RULES) EventState.rules.rules.size else EventState.history.runs.size
        list.scroll(-scrollY.toInt(), count)
        return true
    }

    internal fun isEditing(): Boolean = editing

    internal companion object {
        const val HEADER_HEIGHT = 22
        const val LINE_HEIGHT = 12
        const val ROW_HEIGHT = 32
        const val BUTTON_H = 18
        const val FIELD_H = 18
        const val DAY_H = 14
        const val ACTION_ROW = 22
        const val PAD = 12
        const val LABEL_W = 40
        const val KIND_W = 104
        const val ACTION_KIND_W = 78
        const val NUMBER_W = 52
        const val WEBHOOK_W = 56
        const val SCRIPT_W = 96
        const val SMALL_BUTTON = 14
        const val LINK_W = 44
        const val LOAD_TIMEOUT_MS = 6_000L
        const val HISTORY_REFRESH_MS = 4_000L

        val TRIGGER_LABELS =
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
        val SCHEDULE_LABELS = mapOf(EVENT_SCHEDULE_DAILY to "Daily at", EVENT_SCHEDULE_INTERVAL to "Every", EVENT_SCHEDULE_CRON to "Cron")
        val ACTION_LABELS =
            mapOf(
                EVENT_ACTION_COMMAND to "Command",
                EVENT_ACTION_BROADCAST to "Broadcast",
                EVENT_ACTION_WEBHOOK to "Webhook",
                EVENT_ACTION_WAIT to "Wait",
                EVENT_ACTION_PROFILE to "Profile",
                EVENT_ACTION_BACKUP to "Backup",
                EVENT_ACTION_SCRIPT to "Script",
            )
        val TRIGGER_PLACEHOLDERS =
            mapOf(
                EVENT_SCHEDULE_DAILY to "HH:MM",
                EVENT_SCHEDULE_INTERVAL to "30",
                EVENT_SCHEDULE_CRON to "0 4 * * *",
                EVENT_TRIGGER_TPS_BELOW to "15",
                EVENT_TRIGGER_MSPT_ABOVE to "100",
                EVENT_TRIGGER_PLAYERS_REACH to "10",
                EVENT_TRIGGER_CHAT to "Text, e.g. help",
            )
        val TRIGGER_UNITS =
            mapOf(
                EVENT_SCHEDULE_INTERVAL to "minutes",
                EVENT_TRIGGER_MSPT_ABOVE to "ms",
                EVENT_TRIGGER_PLAYERS_REACH to "online",
            )
        val DEFAULT_TRIGGER_VALUES =
            mapOf(
                EVENT_SCHEDULE_DAILY to "04:00",
                EVENT_SCHEDULE_INTERVAL to "30",
                EVENT_SCHEDULE_CRON to "0 4 * * *",
                EVENT_TRIGGER_TPS_BELOW to "15",
                EVENT_TRIGGER_MSPT_ABOVE to "100",
                EVENT_TRIGGER_PLAYERS_REACH to "10",
            )
        val ACTION_PLACEHOLDERS =
            mapOf(
                EVENT_ACTION_COMMAND to "Command, e.g. say Hi {player}",
                EVENT_ACTION_BROADCAST to "Message, e.g. &eRestarting in 5 minutes",
                EVENT_ACTION_WEBHOOK to "Message, e.g. {player} joined",
                EVENT_ACTION_WAIT to "300",
                EVENT_ACTION_PROFILE to "60",
                EVENT_ACTION_BACKUP to "",
                EVENT_ACTION_SCRIPT to "Arguments, e.g. {player} \"{message}\"",
            )
        private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val DATE_CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d HH:mm")

        fun <T> cycle(
            values: List<T>,
            current: T,
            step: Int,
        ): T {
            if (values.isEmpty()) return current
            val index = values.indexOf(current).coerceAtLeast(0)
            return values[Math.floorMod(index + step, values.size)]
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

        fun formatSeconds(seconds: Int): String =
            when {
                seconds >= 3600 && seconds % 3600 == 0 -> "${seconds / 3600} h"
                seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} min"
                else -> "${seconds}s"
            }

        /** A run's time on this computer's clock, with the date when it wasn't today. */
        fun formatWhen(epochMillis: Long): String {
            val time = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
            return if (time.toLocalDate() == LocalDate.now()) time.format(CLOCK) else time.format(DATE_CLOCK)
        }
    }
}
