package dev.ilgax.venus.client.ui.page.events

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Chip
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Dropdown
import dev.ilgax.venus.client.ui.compose.ui.EmptyState
import dev.ilgax.venus.client.ui.compose.ui.LazyColumn
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.MenuItem
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.SegmentedControl
import dev.ilgax.venus.client.ui.compose.ui.Separator
import dev.ilgax.venus.client.ui.compose.ui.SkeletonList
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
import dev.ilgax.venus.client.ui.compose.ui.Title
import dev.ilgax.venus.client.ui.compose.ui.WAIT_REASON
import dev.ilgax.venus.client.ui.compose.ui.clickable
import dev.ilgax.venus.client.ui.compose.ui.clip
import dev.ilgax.venus.client.ui.compose.ui.contextMenu
import dev.ilgax.venus.client.ui.compose.ui.dropdownRoom
import dev.ilgax.venus.client.ui.compose.ui.fillHeight
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.minWidth
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.reveal
import dev.ilgax.venus.client.ui.compose.ui.revealScope
import dev.ilgax.venus.client.ui.compose.ui.saveShortcut
import dev.ilgax.venus.client.ui.compose.ui.shrink
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.EVENT_DAYS
import dev.ilgax.venus.protocol.EVENT_PLACEHOLDERS
import dev.ilgax.venus.protocol.EVENT_SCHEDULES
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_CRON
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_TRIGGER_CHAT
import dev.ilgax.venus.protocol.EVENT_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRunPacket

private const val LEFT_BUTTON = 0
private const val DOT = 6
private const val ROW_PAD = Space.SM
private const val ROW_TEXT_GAP = Space.XS
private const val LOG_PAD_X = Space.MD
private const val LOG_PAD_Y = Space.SM
private const val FIELD_GAP = Space.SM
private const val SECTION_GAP = Space.SM
private const val DELETE_W = 70
private const val SAVE_W = 76
private const val CANCEL_W = 66
private const val BACK_W = 64
private const val ROW_INSET_RIGHT = Space.SM
private const val LIST_INSET_LEFT = Space.XXS

/**
 * The Events page as Compose: the Rules and History tabs with Refresh and New rule, the rules with their
 * on/off switch, Run and Edit, the latest runs with a profile's link and a script's log, and the rule
 * form with its trigger, days and blocks. It looks and behaves like the classic `EventsPage`; every
 * decision comes from [state]. [width] and [height] are the page's size in GUI pixels and [measurer]
 * the font's, which decide what fits.
 */
@Composable
fun EventsContent(
    state: EventsPageState,
    width: Int,
    height: Int,
    measurer: TextMeasurer,
) {
    val pad = VenusDimensions.CONTENT_PADDING
    Column(Mod.fillMaxSize().padding(pad)) {
        when (state.view) {
            EventsView.INACTIVE -> Spacer(Mod.fillMaxSize())
            EventsView.UNSUPPORTED ->
                MessageCard("events", "This server's Venus doesn't have Events", "Update Venus on the server to use rules")
            EventsView.READY ->
                if (state.editing) {
                    RuleForm(state, width - pad * 2, height - pad * 2, measurer)
                } else {
                    Tabs(state, width - pad * 2, height - pad * 2, measurer)
                }
        }
    }
}

@Composable
private fun MessageCard(
    icon: String,
    message: String,
    subtext: String,
) {
    Card(Mod.fillMaxSize()) { EmptyState(message, Mod.fillMaxSize(), icon = icon, subtext = subtext) }
}

/** A button for a server request: disabled while another one runs, a spinner while its own does, then a ✓ or ✗. */
@Composable
private fun ActionButton(
    state: EventsPageState,
    key: String,
    label: String,
    style: ButtonStyle,
    onClick: () -> Unit,
    mod: Mod,
    enabled: Boolean = true,
    shortcut: String? = null,
    reason: String? = null,
) {
    val waiting = state.pendingKey != key && state.pendingRequestId != null
    Button(
        label = label,
        onClick = onClick,
        mod = mod,
        style = style,
        enabled = enabled && !waiting,
        horizontalPadding = 0,
        disabledReason =
            if (!enabled) {
                reason
            } else if (waiting) {
                WAIT_REASON
            } else {
                null
            },
        busy = state.pendingKey == key,
        result = state.lastResult?.forKey(key),
        shortcut = shortcut,
    )
}

// ---- Tabs ----

@Composable
private fun Tabs(
    state: EventsPageState,
    innerWidth: Int,
    innerHeight: Int,
    measurer: TextMeasurer,
) {
    Header(state, innerWidth, measurer)
    Spacer(Mod.height(VenusSpacing.SM))
    val caption = EventsModel.caption(state.rules)
    Row(Mod.fillWidth().height(EventsModel.LINE_HEIGHT), align = Align.Center) {
        Text(caption.text, Mod.weight(1f), caption.color)
    }
    Spacer(Mod.height(VenusSpacing.SM))
    val listHeight = innerHeight - (EventsModel.HEADER_HEIGHT + VenusSpacing.SM + EventsModel.LINE_HEIGHT + VenusSpacing.SM)
    Card(Mod.fillWidth().weight(1f).padding(1)) {
        when (state.tab) {
            EventsTab.RULES -> RuleRows(state, innerWidth, measurer)
            EventsTab.HISTORY -> HistoryOrLog(state, listHeight, measurer)
        }
    }
}

/** The tabs on the left, Refresh and New rule on the right when there is room. */
@Composable
private fun Header(
    state: EventsPageState,
    innerWidth: Int,
    measurer: TextMeasurer,
) {
    val labels = listOf(EventsModel.rulesTabLabel(state.rules.rules.size), EventsTab.HISTORY.label)
    val tabsWidth = SegmentMath.width(labels.map { measurer.width(it) })
    val rules = state.tab == EventsTab.RULES
    val newWidth = measurer.width("New rule") + NEW_RULE_PAD
    val refresh = EventsModel.refreshFits(innerWidth, tabsWidth, if (rules) newWidth else null, VenusSpacing.SM)
    Row(Mod.fillWidth().height(EventsModel.HEADER_HEIGHT), gap = VenusSpacing.SM, align = Align.Center) {
        SegmentedControl(
            labels = labels,
            selected = state.tab.ordinal,
            onSelect = { state.switchTab(EventsTab.entries[it]) },
            mod = Mod.shrink(1f),
        )
        Spacer(Mod.weight(1f))
        if (refresh) {
            Button(
                "Refresh",
                state::refresh,
                Mod.size(EventsModel.REFRESH_W, EventsModel.HEADER_HEIGHT),
                ButtonStyle.Ghost,
                horizontalPadding = 0,
            )
        }
        if (rules) {
            Button(
                "New rule",
                { state.openEditor(null) },
                Mod.size(newWidth, EventsModel.HEADER_HEIGHT),
                ButtonStyle.Primary,
                enabled = state.canChange,
                horizontalPadding = 0,
                disabledReason = state.rules.notice,
            )
        }
    }
}

private const val NEW_RULE_PAD = Space.XL

// ---- Rules ----

@Composable
private fun RuleRows(
    state: EventsPageState,
    innerWidth: Int,
    measurer: TextMeasurer,
) {
    val rules = state.rules.rules
    val empty = EventsModel.rulesEmpty(state.rules, state.waitedOut)
    if (empty != null) {
        val view = state.rules
        when {
            !view.loaded && view.error == null && !state.waitedOut ->
                SkeletonList(
                    EventsModel.ROW_HEIGHT,
                    Mod.fillMaxSize(),
                    leading = false,
                )
            empty == EventsModel.NO_RULES && state.canChange ->
                EmptyState(empty, Mod.fillMaxSize(), action = "New rule", onAction = { state.openEditor(null) })
            else -> EmptyState(empty, Mod.fillMaxSize())
        }
        return
    }
    val rowHeight = EventsModel.ROW_HEIGHT
    val inset = Mod.fillMaxSize().padding(LIST_INSET_LEFT, 0, ROW_INSET_RIGHT, 0)
    // What a row's text has: the row, less its dot, margins and the three buttons.
    val textWidth = innerWidth - LIST_INSET_LEFT - ROW_INSET_RIGHT - 2 - ROW_PAD - DOT - ROW_PAD - ROW_PAD - EventsModel.ROW_BUTTONS_W
    LazyColumn(rules.size, rowHeight, inset, state.rulesList, rowHeight * VenusDimensions.SCROLL_LINES) { index ->
        val rule = rules[index]
        RuleRow(state, rule, state.rules.problems[rule.id], textWidth, measurer)
    }
}

@Composable
private fun RuleRow(
    state: EventsPageState,
    rule: EventRule,
    problem: String?,
    textWidth: Int,
    measurer: TextMeasurer,
) {
    val canChange = state.canChange
    val frame = Mod.fillMaxSize().padding(ROW_PAD, 0, 6, 0)
    // The rest of the row opens the editor too.
    val open = if (canChange) frame.clickable { if (it == LEFT_BUTTON) state.openEditor(rule) } else frame
    val lastRun = state.lastRuns[rule.id]?.let { EventsModel.lastRunLine(it) }
    val stateWord = EventsModel.ruleStateWord(rule.enabled, problem)
    val dotColor = EventsModel.ruleDotColor(rule.enabled, problem)
    // The state word sits after the name and takes its room from the last run beside it.
    val nameRoom = textWidth - measurer.width(stateWord) - ROW_PAD
    val beside = lastRun?.takeIf { EventsModel.lastRunBeside(nameRoom, measurer.width(it.text)) }
    // A narrow row keeps the name whole and moves the last run to the start of the second line.
    val below = if (beside == null) lastRun else null
    val summary = EventsModel.ruleSummary(rule.trigger, rule.actions, problem)
    val copy = LocalCopy.current
    val menu = {
        buildList {
            if (canChange) add(MenuItem("Edit") { state.openEditor(rule) })
            if (state.pendingRequestId == null) {
                if (canChange) add(MenuItem(if (rule.enabled) "Switch off" else "Switch on") { state.toggle(rule) })
                if (problem == null) add(MenuItem("Run now") { state.run(rule) })
            }
            add(MenuItem("Copy name") { copy(rule.name) })
        }
    }
    Canvas(
        mod = open.hoverable().revealScope().contextMenu(menu),
        direction = Direction.Row,
        gap = ROW_PAD,
        align = Align.Center,
        onDraw = { scope ->
            if (scope.hoveredWithin) {
                val b = scope.bounds.inset(0, 1)
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        Dot(dotColor)
        Column(Mod.weight(1f).clip(), gap = ROW_TEXT_GAP) {
            Row(Mod.fillWidth(), gap = ROW_PAD) {
                Text(rule.name, Mod.weight(1f), if (rule.enabled) VenusTheme.TEXT else VenusTheme.TEXT_MUTED)
                Text(stateWord, Mod, if (problem != null) VenusTheme.DANGER else VenusTheme.TEXT_MUTED)
                if (beside != null) Text(beside.text, Mod, beside.color)
            }
            Row(Mod.fillWidth(), gap = ROW_PAD - 2) {
                if (below != null) Text(below.text, Mod, below.color)
                Text(summary.text, Mod.weight(1f), summary.color)
            }
        }
        Row(gap = Space.XS) {
            val small = Mod.size(EventsModel.ROW_BUTTON_W, EventsModel.BUTTON_H)
            RuleSwitch(state, rule)
            ActionButton(
                state,
                "run:${rule.id}",
                "Run",
                ButtonStyle.Secondary,
                { state.run(rule) },
                small.reveal { state.pendingKey == "run:${rule.id}" || state.lastResult?.forKey("run:${rule.id}")?.flash() != null },
                enabled = problem == null,
                reason = problem,
            )
            Button(
                "Edit",
                { state.openEditor(rule) },
                small.reveal(),
                ButtonStyle.Secondary,
                enabled = canChange,
                horizontalPadding = 0,
                disabledReason = state.rules.notice,
            )
        }
    }
}

/** Switches [rule] on or off; it waits for the server like the buttons beside it. */
@Composable
private fun RuleSwitch(
    state: EventsPageState,
    rule: EventRule,
) {
    val key = "toggle:${rule.id}"
    val waiting = state.pendingKey != key && state.pendingRequestId != null
    Switch(
        rule.enabled,
        { state.toggle(rule) },
        Mod.size(EventsModel.TOGGLE_W, EventsModel.BUTTON_H),
        enabled = state.canChange && !waiting,
        disabledReason = if (!state.canChange) state.rules.notice else WAIT_REASON,
        busy = state.pendingKey == key,
        result = state.lastResult?.forKey(key),
    )
}

@Composable
private fun Dot(color: Int) {
    Canvas(
        mod = Mod.size(DOT, DOT),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, DOT, DOT, DOT / 2, color)
        },
    )
}

// ---- History ----

@Composable
private fun HistoryOrLog(
    state: EventsPageState,
    listHeight: Int,
    measurer: TextMeasurer,
) {
    val log = state.logRun
    if (log != null) {
        ScriptLog(state, log, listHeight - 2, measurer)
        return
    }
    val runs = state.history.runs
    val empty = EventsModel.historyEmpty(state.history)
    if (empty != null) {
        val view = state.history
        if (!view.loaded && view.error == null) {
            SkeletonList(EventsModel.ROW_HEIGHT, Mod.fillMaxSize(), leading = false)
        } else {
            EmptyState(empty, Mod.fillMaxSize())
        }
        return
    }
    val rowHeight = EventsModel.ROW_HEIGHT
    val inset = Mod.fillMaxSize().padding(LIST_INSET_LEFT, 0, ROW_INSET_RIGHT, 0)
    LazyColumn(runs.size, rowHeight, inset, state.historyList, rowHeight * VenusDimensions.SCROLL_LINES) { index ->
        HistoryRow(state, runs[index])
    }
}

@Composable
private fun HistoryRow(
    state: EventsPageState,
    run: EventRunPacket,
) {
    val link = run.link
    val copy = LocalCopy.current
    val menu = {
        buildList {
            if (run.log.isNotEmpty()) add(MenuItem("Show log") { state.openLog(run) })
            if (link != null) {
                add(MenuItem("Open profile") { state.openLink(link) })
                add(MenuItem("Copy link") { state.copyLink(link) })
            }
            add(MenuItem("Copy name") { copy(run.ruleName) })
            add(MenuItem("Copy message") { copy(run.message) })
        }
    }
    Canvas(
        mod =
            Mod
                .fillMaxSize()
                .padding(ROW_PAD, 0, 6, 0)
                .hoverable()
                .revealScope()
                .contextMenu(menu),
        direction = Direction.Row,
        gap = ROW_PAD,
        align = Align.Center,
        onDraw = { scope ->
            if (scope.hoveredWithin) {
                val b = scope.bounds.inset(0, 1)
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        Dot(EventsModel.runColor(run.success))
        Column(Mod.weight(1f).clip(), gap = ROW_TEXT_GAP) {
            Row(Mod.fillWidth(), gap = ROW_PAD) {
                Text(run.ruleName, Mod.weight(1f))
                Text(EventsModel.formatWhen(run.at), Mod, VenusTheme.TEXT_DISABLED)
            }
            Text(
                "${run.reason}  ·  ${run.message}",
                Mod.fillWidth(),
                if (run.success == false) VenusTheme.DANGER else VenusTheme.TEXT_DISABLED,
            )
        }
        val small = Mod.size(EventsModel.LINK_W, EventsModel.BUTTON_H)
        Row(Mod.reveal(), gap = Space.XS) {
            // A script action's log: shown in place of the list.
            if (run.log.isNotEmpty()) Button("Log", { state.openLog(run) }, small, horizontalPadding = 0)
            // A profile action's link: open or copy it from here.
            if (link != null) {
                Button("Copy", { state.copyLink(link) }, small, ButtonStyle.Ghost, horizontalPadding = 0)
                Button("Profile", { state.openLink(link) }, small, horizontalPadding = 0)
            }
        }
    }
}

/** The end of the script's log for [run], newest line last, with a way back to the list. */
@Composable
private fun ScriptLog(
    state: EventsPageState,
    run: EventRunPacket,
    cardHeight: Int,
    measurer: TextMeasurer,
) {
    val lineHeight = measurer.lineHeight
    // The newest lines matter most, so a short card drops the oldest.
    val fits = EventsModel.logLinesThatFit(cardHeight, lineHeight)
    val shown = run.log.takeLast(fits)
    Column(Mod.fillMaxSize().padding(LOG_PAD_X, LOG_PAD_Y)) {
        Row(Mod.fillWidth().height(EventsModel.BUTTON_H), gap = LOG_PAD_Y, align = Align.Center) {
            Text(EventsModel.logTitle(run), Mod.weight(1f))
            if (!state.pathShown) {
                Button(
                    "Back",
                    state::closeLog,
                    Mod.size(EventsModel.LINK_W, EventsModel.BUTTON_H),
                    ButtonStyle.Ghost,
                    horizontalPadding = 0,
                )
            }
        }
        Spacer(Mod.height(LOG_PAD_Y))
        Separator(Mod.fillWidth())
        Spacer(Mod.height(Space.SM))
        for (line in shown) Text(line, Mod.fillWidth().padding(0, 0, 0, Space.XS), EventsModel.logLineColor(line))
        if (EventsModel.logFooterFits(cardHeight, lineHeight, shown.size)) {
            Text(EventsModel.LOG_FOOTER, Mod.fillWidth().padding(0, Space.XS, 0, 0), VenusTheme.TEXT_DISABLED)
        }
    }
}

// ---- The rule form ----

@Composable
private fun RuleForm(
    state: EventsPageState,
    innerWidth: Int,
    innerHeight: Int,
    measurer: TextMeasurer,
) {
    val pad = EventsModel.PAD
    val (blocksWidth, wideThen) = EventsModel.blocksArea(innerWidth)
    val valueWidth = innerWidth - pad * 2 - EventsModel.LABEL_W
    Card(Mod.fillMaxSize().padding(pad)) {
        FormTitle(state)
        Spacer(Mod.height(SECTION_GAP))
        NameRow(state)
        Spacer(Mod.height(FIELD_GAP))
        WhenRow(state, valueWidth, measurer)
        Spacer(Mod.height(Space.XS))
        TriggerLine(state, valueWidth, measurer)
        Spacer(Mod.height(FIELD_GAP))
        Separator(Mod.fillWidth().padding(ROW_PAD, 0))
        Spacer(Mod.height(FIELD_GAP))
        val test = state.testLines
        if (test != null) {
            TestResult(state, test, Mod.fillWidth().weight(1f))
        } else {
            Row(Mod.fillWidth().weight(1f)) {
                if (wideThen) Text("Then", Mod.width(EventsModel.LABEL_W).height(EventsModel.FIELD_H), VenusTheme.TEXT_MUTED)
                EventBlocksContent(state.blocks, blocksWidth, measurer, Mod.weight(1f).fillHeight())
            }
        }
        if (EventsModel.showsHint(innerHeight, measurer.lineHeight)) {
            Spacer(Mod.height(Space.XS))
            Text(
                "Placeholders: ${EVENT_PLACEHOLDERS.joinToString(" ")}  ·  variables: {name}, {player.name}  ·  &a colors",
                Mod.fillWidth(),
                VenusTheme.TEXT_DISABLED,
            )
        }
        Spacer(Mod.height(FIELD_GAP))
        Footer(state)
    }
}

/** What the rule would do if it fired now, step by step, with a way back to the blocks. */
@Composable
private fun TestResult(
    state: EventsPageState,
    lines: List<String>,
    mod: Mod,
) {
    Card(mod, fill = VenusTheme.WINDOW) {
        Column(Mod.fillMaxSize().padding(Space.MD, Space.SM).clip(), gap = Space.XS) {
            Row(Mod.fillWidth().height(EventsModel.BUTTON_H), align = Align.Center) {
                Text("Test: nothing ran. Sample values fill the placeholders.", Mod.weight(1f), VenusTheme.TEXT_MUTED)
                Button("Back to blocks", state::closeTest, style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
            }
            lines.forEachIndexed { index, line ->
                Text(if (line.startsWith(" ")) line else "${index + 1}. $line", Mod.fillWidth(), VenusTheme.TEXT)
            }
        }
    }
}

@Composable
private fun FormTitle(state: EventsPageState) {
    Row(Mod.fillWidth().height(EventsModel.BUTTON_H), gap = Space.MD, align = Align.Center) {
        Title(if (state.editingId.isEmpty()) "New rule" else "Edit rule")
        // What the rule does, in one line, beside the title so the form keeps its room.
        Text(state.draftSentence().orEmpty(), Mod.weight(1f), VenusTheme.TEXT_MUTED)
        if (!state.pathShown) {
            Button(
                "Back",
                state::closeEditor,
                Mod.size(BACK_W, EventsModel.BUTTON_H),
                ButtonStyle.Ghost,
                icon = "back",
                horizontalPadding = 0,
            )
        }
    }
}

@Composable
private fun FormLabel(text: String) {
    Text(text, Mod.width(EventsModel.LABEL_W), VenusTheme.TEXT_MUTED)
}

@Composable
private fun NameRow(state: EventsPageState) {
    Row(Mod.fillWidth().height(EventsModel.FIELD_H), gap = FIELD_GAP, align = Align.Center) {
        FormLabel("Name")
        TextField(EventsFields.NAME, state.name, state::updateName, Mod.weight(1f).minWidth(30).height(EventsModel.FIELD_H))
        Text("Cooldown", Mod, VenusTheme.TEXT_MUTED)
        TextField(
            EventsFields.COOLDOWN,
            state.cooldown,
            state::updateCooldown,
            Mod.width(EventsModel.COOLDOWN_W).height(EventsModel.FIELD_H),
            error = state.cooldownProblem != null,
        )
        Text("s", Mod, VenusTheme.TEXT_MUTED)
    }
}

@Composable
private fun WhenRow(
    state: EventsPageState,
    valueWidth: Int,
    measurer: TextMeasurer,
) {
    val kind = state.triggerKind
    val key = state.triggerKey
    Row(Mod.fillWidth().height(EventsModel.FIELD_H), align = Align.Center) {
        FormLabel("When")
        Dropdown(
            EVENT_TRIGGER_KINDS.map(EventsModel.TRIGGER_LABELS::getValue),
            EVENT_TRIGGER_KINDS.indexOf(kind),
            { state.pickTrigger(EVENT_TRIGGER_KINDS[it]) },
            Mod.size(EventsModel.KIND_W, EventsModel.FIELD_H),
        )
        // What follows the kind, with the 8 px gap before each part.
        var left = valueWidth - EventsModel.KIND_W
        if (kind == EVENT_TRIGGER_SCHEDULE) {
            Spacer(Mod.width(SECTION_GAP))
            left -= SECTION_GAP
            val labels = EVENT_SCHEDULES.map { EventsModel.SCHEDULE_LABELS.getValue(it) }
            val segmentsWidth = SegmentMath.width(labels.map { measurer.width(it) })
            if (EventsModel.schedulesSideBySide(left, segmentsWidth)) {
                SegmentedControl(
                    labels,
                    EVENT_SCHEDULES.indexOf(state.schedule).coerceAtLeast(0),
                    { state.pickSchedule(EVENT_SCHEDULES[it]) },
                    Mod.height(EventsModel.FIELD_H),
                )
                left -= segmentsWidth
            } else {
                // A narrow panel puts the schedule kinds in a menu instead of side by side.
                val menuWidth = labels.maxOf { measurer.width(it) } + dropdownRoom()
                Dropdown(
                    labels,
                    EVENT_SCHEDULES.indexOf(state.schedule).coerceAtLeast(0),
                    { state.pickSchedule(EVENT_SCHEDULES[it]) },
                    Mod.size(menuWidth, EventsModel.FIELD_H),
                )
                left -= menuWidth
            }
        }
        if (EventsModel.hasValue(kind)) {
            Spacer(Mod.width(SECTION_GAP))
            left -= SECTION_GAP
            val unit = EventsModel.TRIGGER_UNITS[key]
            val unitWidth = unit?.let { measurer.width(it) + FIELD_GAP } ?: 0
            val wide = key == EVENT_SCHEDULE_CRON || kind == EVENT_TRIGGER_CHAT
            val field =
                if (wide) {
                    Mod.weight(1f).minWidth(30)
                } else {
                    Mod.width(minOf(EventsModel.NUMBER_W, left - unitWidth).coerceAtLeast(30))
                }
            TextField(
                EventsFields.TRIGGER,
                state.triggerText,
                state::updateTrigger,
                field.height(EventsModel.FIELD_H),
                EventsModel.TRIGGER_PLACEHOLDERS[key].orEmpty(),
                error = state.triggerProblem != null,
            )
            if (unit != null) {
                Spacer(Mod.width(FIELD_GAP))
                Text(unit, Mod, VenusTheme.TEXT_MUTED)
            }
        }
    }
}

/** The line under the trigger: what is wrong with it, the days for a daily schedule, or what the trigger means. */
@Composable
private fun TriggerLine(
    state: EventsPageState,
    valueWidth: Int,
    measurer: TextMeasurer,
) {
    Row(Mod.fillWidth().height(EventsModel.DAY_H), gap = Space.XS, align = Align.Center) {
        val problem = state.triggerProblem ?: state.cooldownProblem
        if (problem != null) {
            Spacer(Mod.width(EventsModel.LABEL_W - 4))
            Text(problem, Mod.weight(1f).clip(), VenusTheme.DANGER)
            return@Row
        }
        if (state.triggerKey != EVENT_SCHEDULE_DAILY) {
            Spacer(Mod.width(EventsModel.LABEL_W - 4))
            val hint = EventsModel.triggerHint(state.triggerKey, state.rules.serverTime)
            Text(hint, Mod.weight(1f).clip(), VenusTheme.TEXT_DISABLED)
            return@Row
        }
        // Full names when they fit beside the label column, otherwise two letters, then the label column too.
        val layout = EventsModel.dayLabels(valueWidth) { measurer.width(it) }
        if (!layout.withLabelColumn) Spacer(Mod.width(EventsModel.LABEL_W - 4))
        for (day in EVENT_DAYS) {
            val on = day in state.days
            Chip(
                EventsModel.dayLabel(day, layout.full),
                if (on) VenusTheme.TEXT else VenusTheme.TEXT_DISABLED,
                Mod.clickable { if (it == LEFT_BUTTON) state.toggleDay(day) },
            )
        }
        Text(
            if (state.days.isEmpty()) "Every day" else "Only on these days",
            Mod.weight(1f).clip().padding(Space.XS, 0, 0, 0),
            VenusTheme.TEXT_DISABLED,
        )
    }
}

@Composable
private fun Footer(state: EventsPageState) {
    val footer = Mod.fillWidth().height(EventsModel.BUTTON_H).saveShortcut(state.pendingRequestId == null, state::saveRule)
    Row(footer, gap = Space.XS, align = Align.Center) {
        if (state.editingId.isNotEmpty()) {
            ActionButton(state, "delete", "Delete", ButtonStyle.Danger, state::delete, Mod.size(DELETE_W, EventsModel.BUTTON_H))
        }
        Text(EventsModel.problemsLabel(listOfNotNull(state.triggerProblem, state.cooldownProblem).size), Mod.weight(1f), VenusTheme.DANGER)
        Button("Test", state::test, Mod.size(CANCEL_W, EventsModel.BUTTON_H), ButtonStyle.Ghost, horizontalPadding = 0)
        Button("Cancel", state::closeEditor, Mod.size(CANCEL_W, EventsModel.BUTTON_H), ButtonStyle.Ghost, horizontalPadding = 0)
        ActionButton(
            state,
            "save",
            "Save",
            ButtonStyle.Primary,
            state::saveRule,
            Mod.size(SAVE_W, EventsModel.BUTTON_H),
            shortcut = "Ctrl+S",
        )
    }
}
