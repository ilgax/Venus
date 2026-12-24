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
import dev.ilgax.venus.client.ui.compose.ui.fillMaxSize
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.hoverable
import dev.ilgax.venus.client.ui.compose.ui.keepClear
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
import dev.ilgax.venus.protocol.EVENT_ACTION_READ
import dev.ilgax.venus.protocol.EVENT_DAYS
import dev.ilgax.venus.protocol.EVENT_EXTRA_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_PLACEHOLDERS
import dev.ilgax.venus.protocol.EVENT_SCHEDULES
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCK_INPUTS
import dev.ilgax.venus.protocol.isEventInputName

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
private const val NARROW_FOOTER = 300
private const val NARROW_BUTTON_W = 48
private const val NARROW_SAVE_W = 60

/** Room the hat's wrapped hints leave at their right edge. */
private const val HINT_SLACK = 8

/** A "Define" hat narrower than this numbers its inputs without the word. */
private const val NARROW_HAT = 200
private const val BACK_W = 64
private const val DAYS_PER_LINE = 4
private const val AREA_LONG_LABEL_W = 220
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
    // A short rule editor gives its margins to the blocks.
    val compact = state.view == EventsView.READY && state.editing && EventsModel.isShort(height)
    val pad = if (compact) Space.XS else VenusDimensions.CONTENT_PADDING
    Column(Mod.fillMaxSize().padding(pad)) {
        when (state.view) {
            EventsView.INACTIVE -> Spacer(Mod.fillMaxSize())
            EventsView.UNSUPPORTED ->
                MessageCard("events", "This server's Venus doesn't have Events", "Update Venus on the server to use rules")
            EventsView.READY ->
                if (state.editing) {
                    RuleForm(state, width - pad * 2, height - pad * 2, compact, measurer)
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
            EventsTab.BLOCKS -> BlockRows(state)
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
    val mine = if (state.extras) listOf(EventsTab.BLOCKS.label) else emptyList()
    val labels = listOf(EventsModel.rulesTabLabel(state.rules.rules.size), EventsTab.HISTORY.label) + mine
    val tabsWidth = SegmentMath.width(labels.map { measurer.width(it) })
    val rules = state.tab == EventsTab.RULES
    val own = state.tab == EventsTab.BLOCKS
    val newLabel = if (own) "New block" else "New rule"
    val newWidth = measurer.width(newLabel) + NEW_RULE_PAD
    val refresh = EventsModel.refreshFits(innerWidth, tabsWidth, if (rules || own) newWidth else null, VenusSpacing.SM)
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
        if (rules || own) {
            Button(
                newLabel,
                { if (own) state.openBlockEditor(null) else state.openEditor(null) },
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

// ---- My blocks ----

@Composable
private fun BlockRows(state: EventsPageState) {
    val view = state.ownBlocks
    val empty = EventsModel.blocksEmpty(view)
    if (empty != null) {
        when {
            !view.loaded && view.error == null -> SkeletonList(EventsModel.ROW_HEIGHT, Mod.fillMaxSize(), leading = false)
            empty == EventsModel.NO_BLOCKS && state.canChange ->
                EmptyState(empty, Mod.fillMaxSize(), action = "New block", onAction = { state.openBlockEditor(null) })
            else -> EmptyState(empty, Mod.fillMaxSize())
        }
        return
    }
    val rowHeight = EventsModel.ROW_HEIGHT
    val inset = Mod.fillMaxSize().padding(LIST_INSET_LEFT, 0, ROW_INSET_RIGHT, 0)
    LazyColumn(view.blocks.size, rowHeight, inset, state.blocksList, rowHeight * VenusDimensions.SCROLL_LINES) { index ->
        val block = view.blocks[index]
        BlockDefRow(state, block, view.problems[block.id])
    }
}

@Composable
private fun BlockDefRow(
    state: EventsPageState,
    block: EventBlockDef,
    problem: String?,
) {
    val canChange = state.canChange
    val line = EventsModel.blockLine(block, problem)
    val small = Mod.size(EventsModel.ROW_BUTTON_W, EventsModel.BUTTON_H)
    Row(Mod.fillMaxSize().padding(ROW_PAD, 0, 6, 0).clip(), gap = ROW_PAD, align = Align.Center) {
        Column(Mod.weight(1f).clip(), gap = ROW_TEXT_GAP) {
            Text(block.name, Mod.fillWidth())
            Text(line.text, Mod.fillWidth(), line.color)
        }
        Row(gap = Space.XS) {
            val key = "delete_block:${block.id}"
            ActionButton(
                state,
                key,
                "Delete",
                ButtonStyle.Ghost,
                { state.removeBlock(block.id, block.name) },
                small,
                enabled = canChange,
                reason = state.rules.notice,
            )
            Button(
                "Edit",
                { state.openBlockEditor(block) },
                small,
                ButtonStyle.Secondary,
                enabled = canChange,
                horizontalPadding = 0,
                disabledReason = state.rules.notice,
            )
        }
    }
}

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
    // The state word sits beside the switch and takes its room from the last run.
    val nameRoom = textWidth - measurer.width(stateWord) - ROW_PAD
    val beside = lastRun?.takeIf { EventsModel.lastRunBeside(nameRoom, measurer.width(it.text)) }
    // A narrow row keeps the name whole and moves the last run to the start of the second line.
    val below = if (beside == null) lastRun else null
    val summary = EventsModel.ruleSummary(rule.trigger, rule.actions, problem, state.blockNames)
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
                if (beside != null) Text(beside.text, Mod, beside.color)
            }
            Row(Mod.fillWidth(), gap = ROW_PAD - 2) {
                if (below != null) Text(below.text, Mod, below.color)
                Text(summary.text, Mod.weight(1f), summary.color)
            }
        }
        // Beside the switch it names.
        Text(stateWord, Mod, if (problem != null) VenusTheme.DANGER else VenusTheme.TEXT_MUTED)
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
                if (run.count > 1) Text("×${run.count}", Mod, VenusTheme.TEXT_MUTED)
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
    compact: Boolean,
    measurer: TextMeasurer,
) {
    val pad = if (compact) Space.XS else EventsModel.PAD
    val gap = if (compact) Space.XS else FIELD_GAP
    Card(Mod.fillMaxSize().padding(pad)) {
        // A short form drops its title: the name takes that row, with Back beside it.
        if (compact && !state.defining) {
            NameRow(state, back = !state.pathShown)
            Spacer(Mod.height(gap))
        } else {
            FormTitle(state)
            Spacer(Mod.height(if (compact) Space.XS else SECTION_GAP))
            // An own block's name is in its Define hat.
            if (!state.defining) {
                NameRow(state)
                Spacer(Mod.height(gap))
            }
        }
        val test = state.testResult
        if (test != null) {
            TestView(state, test, EventsModel.blocksArea(innerWidth), measurer, Mod.fillWidth().weight(1f))
        } else {
            val blocksWidth = EventsModel.blocksArea(innerWidth)
            EventBlocksContent(state.blocks, blocksWidth, measurer, Mod.fillWidth().weight(1f)) { width ->
                if (state.defining) DefineHat(state, width) else WhenHat(state, width, measurer)
            }
        }
        if (test == null && EventsModel.showsHint(innerHeight, measurer.lineHeight)) {
            Spacer(Mod.height(Space.XS))
            Text(
                if (state.blocks.logic) {
                    "Drag values into a text box  ·  maths: {online + 1}  ·  variables: {coins}, {player.coins}  ·  &a colors"
                } else {
                    "Placeholders: ${EVENT_PLACEHOLDERS.joinToString(" ")}  ·  variables: {name}, {player.name}  ·  &a colors"
                },
                Mod.fillWidth(),
                VenusTheme.TEXT_DISABLED,
            )
        }
        Spacer(Mod.height(gap))
        Footer(state, innerWidth)
    }
}

/**
 * What the rule would do if it fired now: the sample values, then the blocks marked with what ran beside the
 * list of steps, or above it where there is no room for both side by side.
 */
@Composable
private fun TestView(
    state: EventsPageState,
    result: EventTestResult,
    width: Int,
    measurer: TextMeasurer,
    mod: Mod,
) {
    Column(mod, gap = Space.XS) {
        Row(Mod.fillWidth().height(EventsModel.BUTTON_H), gap = Space.XS, align = Align.Center) {
            Text("Test: nothing runs", Mod.weight(1f).clip(), VenusTheme.TEXT_MUTED)
            Button("Run again", state::test, style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
            Button("Back to blocks", state::closeTest, style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
        }
        TestSamples(state, width, measurer)
        TestExtras(state)
        if (width >= TEST_SIDE_BY_SIDE_W) {
            val stepsWidth = width * 2 / 5
            Row(Mod.fillWidth().weight(1f), gap = Space.SM, align = Align.Stretch) {
                EventBlocksContent(state.blocks, width - stepsWidth - Space.SM, measurer, Mod.weight(1f))
                TestSteps(result, measurer, Mod.width(stepsWidth))
            }
        } else {
            EventBlocksContent(state.blocks, width, measurer, Mod.fillWidth().weight(1f))
            TestSteps(result, measurer, Mod.fillWidth().weight(1f))
        }
    }
}

private const val TEST_SIDE_BY_SIDE_W = 420
private const val TEST_ONE_ROW_W = 440
private const val TEST_NAME_W = 56
private const val TEST_NUMBER_W = 34
private const val TEST_INDENT = 8

/** The sample values, on one row or two. */
@Composable
private fun TestSamples(
    state: EventsPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val samples = state.testSamples
    val first: @Composable () -> Unit = {
        SampleBox("Player", EventsFields.TEST_PLAYER, samples.player, Mod.width(TEST_NAME_W)) {
            state.updateSamples(state.testSamples.copy(player = it))
        }
        SampleBox("Online", EventsFields.TEST_ONLINE, samples.online, Mod.width(TEST_NUMBER_W)) {
            state.updateSamples(state.testSamples.copy(online = it))
        }
        SampleBox("TPS", EventsFields.TEST_TPS, samples.tps, Mod.width(TEST_NUMBER_W)) {
            state.updateSamples(state.testSamples.copy(tps = it))
        }
    }
    val second: @Composable () -> Unit = {
        SampleBox("Message", EventsFields.TEST_MESSAGE, samples.message, Mod.weight(1f).minWidth(30)) {
            state.updateSamples(state.testSamples.copy(message = it))
        }
        val label = "Player is op"
        Button(
            label,
            { state.updateSamples(state.testSamples.copy(isOp = !state.testSamples.isOp)) },
            Mod.size(measurer.width(label) + Space.SM * 2, EventsModel.FIELD_H),
            if (samples.isOp) ButtonStyle.Secondary else ButtonStyle.Ghost,
            horizontalPadding = 0,
        )
    }
    val row = Mod.fillWidth().height(EventsModel.FIELD_H)
    if (width >= TEST_ONE_ROW_W) {
        Row(row, gap = Space.XS, align = Align.Center) {
            first()
            second()
        }
    } else {
        Row(row, gap = Space.XS, align = Align.Center) { first() }
        Row(row, gap = Space.XS, align = Align.Center) { second() }
    }
}

/** The samples of the trigger's own values, and of what a read block's command answers, two to a row. */
@Composable
private fun TestExtras(state: EventsPageState) {
    val reads = EventBlocksModel.everything(state.blocks.roots).any { it.kind == EVENT_ACTION_READ }
    val fields = EventTestSamples.editable(state.triggerKind, reads)
    fields.chunked(2).forEachIndexed { line, pair ->
        Row(Mod.fillWidth().height(EventsModel.FIELD_H), gap = Space.XS, align = Align.Center) {
            pair.forEachIndexed { column, (tag, label) ->
                SampleBox(label, EventsFields.testExtra(line * 2 + column), state.testSamples.value(tag), Mod.weight(1f).minWidth(30)) {
                    if (it != state.testSamples.value(tag)) {
                        state.updateSamples(state.testSamples.copy(values = state.testSamples.values + (tag to it)))
                    }
                }
            }
        }
    }
}

@Composable
private fun SampleBox(
    label: String,
    key: String,
    value: String,
    mod: Mod,
    onChange: (String) -> Unit,
) {
    Text(label, Mod, VenusTheme.TEXT_MUTED)
    TextField(key, value, onChange, mod.height(EventsModel.FIELD_H))
}

/** Only what ran, in order, indented by how deep it was. */
@Composable
private fun TestSteps(
    result: EventTestResult,
    measurer: TextMeasurer,
    mod: Mod,
) {
    Card(mod, fill = VenusTheme.WINDOW) {
        val lines = result.lines
        val rowHeight = measurer.lineHeight + Space.XS
        LazyColumn(lines.size, rowHeight, Mod.fillMaxSize().padding(Space.SM, Space.XS), scrollStep = rowHeight * 3) { index ->
            val line = lines[index]
            Text(line.text, Mod.fillWidth().padding(line.depth * TEST_INDENT, 0, 0, 0), VenusTheme.TEXT)
        }
    }
}

@Composable
private fun FormTitle(state: EventsPageState) {
    Row(Mod.fillWidth().height(EventsModel.BUTTON_H), gap = Space.MD, align = Align.Center) {
        val what = if (state.defining) "block" else "rule"
        Title(if (state.editingId.isEmpty()) "New $what" else "Edit $what")
        // What the rule does, in one line, beside the title so the form keeps its room.
        Text(state.draftSentence().orEmpty(), Mod.weight(1f), VenusTheme.TEXT_MUTED)
        if (!state.pathShown) BackButton(state)
    }
}

@Composable
private fun BackButton(state: EventsPageState) {
    Button(
        "Back",
        state::requestCloseEditor,
        Mod.size(BACK_W, EventsModel.BUTTON_H),
        ButtonStyle.Ghost,
        icon = "back",
        horizontalPadding = 0,
    )
}

@Composable
private fun FormLabel(text: String) {
    Text(text, Mod.width(EventsModel.LABEL_W), VenusTheme.TEXT_MUTED)
}

@Composable
private fun NameRow(
    state: EventsPageState,
    back: Boolean = false,
) {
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
        if (back) BackButton(state)
    }
}

/** What the "Define" hat of an own block holds: its name and its inputs' names. */
@Composable
private fun DefineHat(
    state: EventsPageState,
    width: Int,
) {
    val row = Mod.fillWidth().height(EventsModel.FIELD_H)
    Column(Mod.fillWidth(), gap = Space.XS) {
        Row(row, gap = SECTION_GAP, align = Align.Center) {
            Text("Define", Mod, VenusTheme.TEXT)
            TextField(
                EventsFields.NAME,
                state.name,
                state::updateName,
                Mod.weight(1f).minWidth(30).height(EventsModel.FIELD_H),
                "Name, e.g. Reward player",
            )
        }
        state.inputs.forEachIndexed { index, input ->
            Row(row, gap = SECTION_GAP, align = Align.Center) {
                val caption = if (width < NARROW_HAT) "${index + 1}" else "Input ${index + 1}"
                Text(caption, Mod, VenusTheme.TEXT_MUTED)
                TextField(
                    EventsFields.input(index),
                    input,
                    { state.updateInput(index, it) },
                    Mod.weight(1f).minWidth(30).height(EventsModel.FIELD_H),
                    "e.g. amount",
                    error = input.isNotEmpty() && !isEventInputName(input.trim()),
                )
                Button("Remove", { state.removeInput(index) }, style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
            }
        }
        if (state.inputs.size < MAX_EVENT_BLOCK_INPUTS) {
            Button("Add input", state::addInput, style = ButtonStyle.Ghost, horizontalPadding = Space.SM)
        }
    }
}

/** What the "When" hat block holds: the trigger and its value, then the line about them. */
@Composable
private fun WhenHat(
    state: EventsPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val kind = state.triggerKind
    val unit = EventsModel.TRIGGER_UNITS[state.triggerKey]
    val unitWidth = unit?.let { measurer.width(it) + FIELD_GAP } ?: 0
    val labels = EVENT_SCHEDULES.map { EventsModel.SCHEDULE_LABELS.getValue(it) }
    val layout =
        EventsModel.hatLayout(
            width = width,
            whenWidth = measurer.width("When"),
            segmentsWidth = if (kind == EVENT_TRIGGER_SCHEDULE) SegmentMath.width(labels.map { measurer.width(it) }) else null,
            menuWidth = labels.maxOf { measurer.width(it) } + dropdownRoom(),
            valueWidth = if (EventsModel.hasValue(kind)) EventsModel.valueWidth(kind, state.triggerKey) + unitWidth else null,
        )
    val kinds = EventsModel.triggerKinds(state.extras)
    Column(Mod.fillWidth(), gap = Space.XS) {
        Row(Mod.fillWidth().height(EventsModel.FIELD_H), gap = SECTION_GAP, align = Align.Center) {
            Text("When", Mod, VenusTheme.TEXT)
            Dropdown(
                kinds.map(EventsModel.TRIGGER_LABELS::getValue),
                kinds.indexOf(kind),
                { state.pickTrigger(kinds[it]) },
                Mod.size(layout.kindWidth, EventsModel.FIELD_H),
            )
            if (kind == EVENT_TRIGGER_SCHEDULE && !layout.scheduleBelow) ScheduleKinds(state, labels, layout, measurer)
            if (EventsModel.hasValue(kind) && !layout.valueBelow) TriggerValue(state, unit)
        }
        if (layout.scheduleBelow || layout.valueBelow) {
            Row(Mod.fillWidth().height(EventsModel.FIELD_H), gap = SECTION_GAP, align = Align.Center) {
                if (layout.scheduleBelow) ScheduleKinds(state, labels, layout, measurer)
                if (layout.valueBelow) TriggerValue(state, unit)
            }
        }
        if (kind == EVENT_TRIGGER_COMMAND) OpsOnly(state)
        if (kind == EVENT_TRIGGER_AREA_ENTER) AreaRows(state, width, measurer)
        TriggerLine(state, width, measurer)
    }
}

@Composable
private fun OpsOnly(state: EventsPageState) {
    Row(Mod.fillWidth().height(EventsModel.BUTTON_H), gap = SECTION_GAP, align = Align.Center) {
        Switch(state.opsOnly, { state.toggleOpsOnly() }, Mod.size(EventsModel.TOGGLE_W, EventsModel.BUTTON_H))
        Text("Operators only", Mod.weight(1f).clip(), VenusTheme.TEXT_MUTED)
    }
}

/** An area's world and two corners, each corner with a button that fills in where the player stands. */
@Composable
private fun AreaRows(
    state: EventsPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val area = state.area
    val row = Mod.fillWidth().height(EventsModel.FIELD_H)
    val box = Mod.weight(1f).minWidth(30).height(EventsModel.FIELD_H)
    val label = Mod.width(maxOf(measurer.width("World"), measurer.width("From")))
    val here = if (width >= AREA_LONG_LABEL_W) "Use my position" else "Here"
    val button = Mod.size(measurer.width(here) + Space.SM * 2, EventsModel.FIELD_H)
    Row(row, gap = SECTION_GAP, align = Align.Center) {
        Text("World", label, VenusTheme.TEXT_MUTED)
        TextField(EventsFields.AREA_WORLD, area.world, { state.updateArea(state.area.copy(world = it)) }, box, "overworld")
    }
    Row(row, gap = SECTION_GAP, align = Align.Center) {
        Text("From", label, VenusTheme.TEXT_MUTED)
        TextField(EventsFields.AREA_FROM, area.from, { state.updateArea(state.area.copy(from = it)) }, box, "x y z")
        Button(here, { state.usePosition(false) }, button, ButtonStyle.Ghost, horizontalPadding = 0)
    }
    Row(row, gap = SECTION_GAP, align = Align.Center) {
        Text("To", label, VenusTheme.TEXT_MUTED)
        TextField(EventsFields.AREA_TO, area.to, { state.updateArea(state.area.copy(to = it)) }, box, "x y z")
        Button(here, { state.usePosition(true) }, button, ButtonStyle.Ghost, horizontalPadding = 0)
    }
}

/** The schedule's kinds, side by side or, where that doesn't fit, in a menu. */
@Composable
private fun ScheduleKinds(
    state: EventsPageState,
    labels: List<String>,
    layout: HatLayout,
    measurer: TextMeasurer,
) {
    val selected = EVENT_SCHEDULES.indexOf(state.schedule).coerceAtLeast(0)
    val pick = { index: Int -> state.pickSchedule(EVENT_SCHEDULES[index]) }
    if (layout.segments) {
        SegmentedControl(labels, selected, pick, Mod.height(EventsModel.FIELD_H))
    } else {
        val menuWidth = labels.maxOf { measurer.width(it) } + dropdownRoom()
        Dropdown(labels, selected, pick, Mod.size(menuWidth, EventsModel.FIELD_H))
    }
}

/** The trigger's value box and its [unit]. */
@Composable
private fun TriggerValue(
    state: EventsPageState,
    unit: String?,
) {
    val kind = state.triggerKind
    val key = state.triggerKey
    val wide = EventsModel.wideValue(kind, key)
    Row(if (wide) Mod.weight(1f) else Mod, gap = FIELD_GAP, align = Align.Center) {
        if (kind == EVENT_TRIGGER_COMMAND) Text("/", Mod, VenusTheme.TEXT_MUTED)
        TextField(
            EventsFields.TRIGGER,
            state.triggerText,
            state::updateTrigger,
            (if (wide) Mod.weight(1f).minWidth(30) else Mod.width(EventsModel.NUMBER_W)).height(EventsModel.FIELD_H),
            EventsModel.TRIGGER_PLACEHOLDERS[key].orEmpty(),
            error = state.triggerProblem != null,
        )
        if (unit != null) Text(unit, Mod, VenusTheme.TEXT_MUTED)
    }
}

/** The line under the trigger: what is wrong with it, the days for a daily schedule, or what the trigger means. */
@Composable
private fun TriggerLine(
    state: EventsPageState,
    width: Int,
    measurer: TextMeasurer,
) {
    val problem = state.triggerProblem ?: state.cooldownProblem
    if (problem != null || state.triggerKey != EVENT_SCHEDULE_DAILY) {
        val lines =
            if (problem == null && state.triggerKind in EVENT_EXTRA_TRIGGER_KINDS) {
                hintLines(state, width, measurer).size
            } else {
                1
            }
        Row(Mod.fillWidth().height(EventsModel.DAY_H * lines), align = Align.Center) {
            val line = problem ?: EventsModel.triggerHint(state.triggerKey, state.rules.serverTime)
            val color = if (problem != null) VenusTheme.DANGER else VenusTheme.TEXT_MUTED
            // The newer triggers' lines wrap rather than cut off.
            if (problem == null && state.triggerKind in EVENT_EXTRA_TRIGGER_KINDS) {
                WrappedHint(state, line, width, measurer)
            } else {
                Text(line, Mod.weight(1f).clip(), color)
            }
        }
        return
    }
    val layout = EventsModel.dayLabels(width) { measurer.width(it) }
    // A very narrow hat puts the days on two lines.
    val lines = if (layout.wraps) EVENT_DAYS.chunked(DAYS_PER_LINE) else listOf(EVENT_DAYS)
    lines.forEachIndexed { index, days ->
        Row(Mod.fillWidth().height(EventsModel.DAY_H), gap = Space.XS, align = Align.Center) {
            for (day in days) {
                val on = day in state.days
                Chip(
                    EventsModel.dayLabel(day, layout.full),
                    if (on) VenusTheme.TEXT else VenusTheme.TEXT_DISABLED,
                    Mod.clickable { if (it == LEFT_BUTTON) state.toggleDay(day) },
                )
            }
            if (index == lines.lastIndex) {
                Text(
                    if (state.days.isEmpty()) "Every day" else "Only on these days",
                    Mod.weight(1f).clip().padding(Space.XS, 0, 0, 0),
                    VenusTheme.TEXT_MUTED,
                )
            }
        }
    }
}

/** What the newer triggers say under their boxes, broken to fit [width]. */
private fun hintLines(
    state: EventsPageState,
    width: Int,
    measurer: TextMeasurer,
): List<String> {
    val web =
        if (state.triggerKind == EVENT_TRIGGER_WEB_REQUEST) {
            EventsModel.webLine(state.rules.web, state.triggerText.trim())
        } else {
            null
        }
    return listOfNotNull(web, EventsModel.triggerHint(state.triggerKey, state.rules.serverTime))
        .flatMap { EventsModel.wrap(it, width - HINT_SLACK, measurer::width) }
}

@Composable
private fun WrappedHint(
    state: EventsPageState,
    hint: String,
    width: Int,
    measurer: TextMeasurer,
) {
    Column(Mod.weight(1f).clip()) {
        for (line in hintLines(state, width, measurer).ifEmpty { listOf(hint) }) {
            Text(line, Mod.fillWidth().height(EventsModel.DAY_H), VenusTheme.TEXT_MUTED)
        }
    }
}

@Composable
private fun Footer(
    state: EventsPageState,
    width: Int,
) {
    // The buttons close up where their usual sizes would run past the edge.
    val narrow = width < NARROW_FOOTER
    val deleteWidth = if (narrow) NARROW_BUTTON_W else DELETE_W
    val cancelWidth = if (narrow) NARROW_BUTTON_W else CANCEL_W
    val saveWidth = if (narrow) NARROW_SAVE_W else SAVE_W
    val footer =
        Mod
            .fillWidth()
            .height(EventsModel.BUTTON_H)
            .saveShortcut(state.pendingRequestId == null, state::save)
            .keepClear()
    Row(footer, gap = Space.XS, align = Align.Center) {
        if (state.editingId.isNotEmpty()) {
            val id = state.editingId
            val delete = { if (state.defining) state.removeBlock(id, state.name) else state.delete() }
            val key = if (state.defining) "delete_block:$id" else "delete"
            ActionButton(state, key, "Delete", ButtonStyle.Danger, delete, Mod.size(deleteWidth, EventsModel.BUTTON_H))
        }
        Text(EventsModel.problemsLabel(state.formProblems.size), Mod.weight(1f), VenusTheme.DANGER)
        if (!state.defining) {
            Button("Test", state::test, Mod.size(cancelWidth, EventsModel.BUTTON_H), ButtonStyle.Ghost, horizontalPadding = 0)
        }
        Button("Cancel", state::requestCloseEditor, Mod.size(cancelWidth, EventsModel.BUTTON_H), ButtonStyle.Ghost, horizontalPadding = 0)
        ActionButton(
            state,
            "save",
            "Save",
            ButtonStyle.Primary,
            state::save,
            Mod.size(saveWidth, EventsModel.BUTTON_H),
            shortcut = "Ctrl+S",
        )
    }
}
