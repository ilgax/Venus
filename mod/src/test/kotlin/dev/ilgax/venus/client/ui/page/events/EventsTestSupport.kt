package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_EXTRA_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_TRIGGER_PLAYER_JOIN
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRunPacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.state.EventBlocksView
import dev.ilgax.venus.state.EventHistoryView
import dev.ilgax.venus.state.EventRulesView

/** A session whose values the test sets directly. */
class FakeEventsSession : EventsSession {
    override var active = true
    override var supported = true
    override var supportsProfiler = true
    override var supportsBackups = true
    override var supportsBlocks = true
    override var supportsLogic = true
    override var supportsExtras = false
    override var ownBlocks = EventBlocksView()
    override var rules = EventRulesView()
    override var history = EventHistoryView()
    override var result: EventResultPacket? = null
}

fun eventRule(
    id: String,
    name: String = "Rule $id",
    enabled: Boolean = true,
    trigger: EventTrigger = EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = "04:00"),
    actions: List<EventAction> = listOf(EventAction(EVENT_ACTION_COMMAND, "say hi")),
    cooldown: Int = 0,
) = EventRule(id, name, enabled, trigger, actions, cooldown)

fun joinRule(id: String = "join") =
    eventRule(
        id,
        "Welcome",
        trigger = EventTrigger(EVENT_TRIGGER_PLAYER_JOIN),
        actions = listOf(EventAction(EVENT_ACTION_BROADCAST, "&aHi")),
    )

fun eventRun(
    ruleId: String,
    at: Long = 1_700_000_000_000L,
    success: Boolean? = true,
    reason: String = "Steve joined",
    message: String = "Done",
    link: String? = null,
    script: String? = null,
    log: List<String> = emptyList(),
) = EventRunPacket(ruleId, "Rule $ruleId", at, reason, success, message, link, script, log)

/** The server's answer to a save or rule action. */
fun eventResult(
    requestId: String,
    action: String,
    success: Boolean = true,
    message: String = "Done.",
) = EventResultPacket("event_result", requestId, action, success, message)

/** One rule save or action the page sent. */
data class ActionCall(
    val action: String,
    val ruleId: String,
)

data class Confirmation(
    val title: String,
    val message: String,
    val kind: ModalKind,
)

data class ToastCall(
    val kind: ToastKind,
    val title: String,
    val message: String,
)

/**
 * The real Events page content on a [ComposeHost] with a fixed-width font, driven by a fake session.
 * Clicks and drags go through the host's input dispatcher like the game's would; each frame also draws
 * the tree onto a recording canvas, because the block editor learns where its gaps are from drawing.
 * Confirms run at once unless [confirmHook] holds them back.
 */
class EventsHarness(
    val width: Int = 560,
    val height: Int = 340,
    active: Boolean = true,
    supported: Boolean = true,
    load: Boolean = true,
) {
    val session = FakeEventsSession()
    var ruleRequests = 0
    var historyRequests = 0
    val saves = mutableListOf<EventRule>()
    val actions = mutableListOf<ActionCall>()
    val confirms = mutableListOf<Confirmation>()
    val toasts = mutableListOf<ToastCall>()
    val clipboard = mutableListOf<String>()
    val opened = mutableListOf<String>()
    var now = 1_000_000L
    var blockRequests = 0
    val blockSaves = mutableListOf<EventBlockDef>()
    val blockDeletes = mutableListOf<String>()
    var position: PlayerPlace? = null

    /** What the confirm callback does with the action; null runs it at once. */
    var confirmHook: ((() -> Unit) -> Unit)? = null

    /** The id the next save or action answers with; blank means nothing was sent. */
    var requestId: (Int) -> String = { "request-$it" }

    val state =
        EventsPageState(
            session = session,
            requestRules = { "rules-${++ruleRequests}" },
            requestHistory = { "history-${++historyRequests}" },
            save = {
                saves += it
                requestId(saves.size + actions.size)
            },
            action = { action, ruleId ->
                actions += ActionCall(action, ruleId)
                requestId(saves.size + actions.size)
            },
            confirm = { title, message, action, kind ->
                confirms += Confirmation(title, message, kind)
                confirmHook?.invoke(action) ?: action()
            },
            toast = { kind, title, message -> toasts += ToastCall(kind, title, message) },
            copyToClipboard = { clipboard += it },
            openUrl = { opened += it },
            clock = { now },
            requestBlocks = { "blocks-${++blockRequests}" },
            saveBlock = {
                blockSaves += it
                "block-save-${blockSaves.size}"
            },
            deleteBlock = {
                blockDeletes += it
                "block-delete-${blockDeletes.size}"
            },
            position = { position },
        )
    val menu = MenuState()
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        session.active = active
        session.supported = supported
        host.setContent { WithMenu(menu) { EventsContent(state, width, height, FakeMeasurer) } }
        host.setBounds(Bounds(0, 0, width, height))
        host.frame(16_000_000)
        state.onEnter()
        frame()
        if (load && active && supported) answerRules()
    }

    /** One render frame: poll the session, recompose, lay out and draw; a second shows what the poll started. */
    fun frame() {
        repeat(2) {
            state.poll()
            nanos += 16_000_000
            host.frame(nanos)
            draw()
        }
    }

    /** Draws the tree onto a canvas that records what it was asked for (the block editor reports its gaps this way). */
    fun draw(): RecordingCanvas = RecordingCanvas().also { NodeRenderer.draw(host.root, it) }

    /** Moves the clock on and runs a frame. */
    fun advance(ms: Long) {
        now += ms
        frame()
    }

    // ---- The server's answers ----

    /** The server answers the newest rules request. */
    fun answerRules(
        rules: List<EventRule> = emptyList(),
        problems: Map<String, String> = emptyMap(),
        webhooks: List<String> = emptyList(),
        scripts: List<String>? = null,
        notice: String? = null,
        serverTime: String = "14:05 UTC",
        limits: EventLimits = EventLimits.LEGACY,
        web: Boolean = false,
    ) {
        val id = "rules-$ruleRequests"
        session.rules =
            EventRulesView(
                requestId = id,
                rules = rules,
                problems = problems,
                webhooks = webhooks,
                serverTime = serverTime,
                notice = notice,
                scripts = scripts,
                limits = limits,
                web = web,
                loaded = true,
            )
        frame()
    }

    /** A server with event extras, with its own blocks loaded. */
    fun extras(
        vararg own: EventBlockDef,
        limits: EventLimits = EventLimits(),
        web: Boolean = false,
    ) {
        session.supportsExtras = true
        session.ownBlocks = EventBlocksView("blocks", own.toList(), loaded = true)
        answerRules(limits = limits, web = web)
    }

    /** The name of the [slot]th of the blocks' boxes, two to a block in reading order. */
    fun box(slot: Int): String {
        val block = EventBlocksModel.flatten(state.blocks.roots)[slot / 2]
        return state.blocks.fieldKey(block, slot % 2)
    }

    /** The server answers the newest history request. */
    fun answerHistory(runs: List<EventRunPacket>) {
        session.history = EventHistoryView("history-$historyRequests", runs, loaded = true)
        frame()
    }

    /** The server answers the save or action the page is waiting on. */
    fun answer(
        action: String,
        success: Boolean = true,
        message: String = "Done.",
    ) {
        session.result = eventResult(state.pendingRequestId!!, action, success, message)
        frame()
    }

    // ---- The tree ----

    /** Every node in the tree, parents before children. */
    fun all(): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out.asSequence()
    }

    fun below(node: VNode): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(n: VNode) {
            out += n
            n.children.forEach(::walk)
        }
        walk(node)
        return out.asSequence()
    }

    fun texts(): List<String> = all().filterIsInstance<TextNode>().map { it.text }.toList()

    fun hasText(text: String): Boolean = texts().any { it == text }

    /** The headline texts: text drawn larger by a scale. */
    fun headlines(): List<String> =
        all()
            .filterIsInstance<CanvasNode>()
            .mapNotNull {
                (
                    (it.layoutKey as? Pair<*, *>)?.takeIf { k ->
                        k.second is Float
                    }
                )?.first as? String
            }.toList()

    /** Clicks the segment labelled [label] of the segmented control that holds it. */
    fun pickSegment(label: String) {
        val control = all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? List<*>)?.contains(label) == true }
        RecordingCanvas().also { NodeRenderer.draw(host.root, it) }

        @Suppress("UNCHECKED_CAST")
        val labels = control.layoutKey as List<String>
        val segment = SegmentMath.bounds(control.bounds, labels.map(FakeMeasurer::width))[labels.indexOf(label)]
        host.input.mouseClicked(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        host.input.mouseReleased(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        frame()
    }

    /** The visible text nodes that contain [part]. */
    fun textsWith(part: String): List<String> = texts().filter { part in it }

    private fun CanvasNode.isButton(label: String): Boolean {
        val key = layoutKey as? Pair<*, *> ?: return false
        return key.first == label && key.second !is Boolean && key.second !is List<*>
    }

    /** Every button labelled [label], in tree order. */
    fun buttons(label: String): List<CanvasNode> = all().filterIsInstance<CanvasNode>().filter { it.isButton(label) }.toList()

    fun button(label: String): CanvasNode = buttons(label).first()

    fun hasButton(label: String): Boolean = buttons(label).isNotEmpty()

    /** Whether the button reacts to clicks (disabled buttons do not). */
    fun enabled(label: String): Boolean = button(label).onClick != null

    fun field(key: String): TextFieldNode? = all().filterIsInstance<TextFieldNode>().firstOrNull { it.key == key }

    fun fields(): List<TextFieldNode> = all().filterIsInstance<TextFieldNode>().toList()

    /** Types [text] into the native box named [key], as the screen would after the user typed. */
    fun type(
        key: String,
        text: String,
    ) {
        val node = field(key) ?: error("No box named $key; boxes: ${fields().map { it.key }}")
        node.onValueChange!!(text)
        frame()
    }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        host.input.mouseReleased(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    /** Clicks the first button labelled [label]. */
    fun click(label: String): Boolean = click(button(label))

    /** Opens the dropdown saying [label] with a click and picks option [index] of its menu. */
    fun choose(
        label: String,
        index: Int,
    ) {
        click(all().dropdown(label)!!)
        check(menu.isOpen) { "the menu of $label did not open" }
        menu.pick(index)
        frame()
    }

    /** Opens the form on a new rule. */
    fun newRule() {
        click("New rule")
    }

    /** Opens the form on the rule in the list. */
    fun edit(rule: EventRule) {
        state.openEditor(rule)
        frame()
    }

    /** Switches to the History tab like a click on it would. */
    fun history(runs: List<EventRunPacket>? = null) {
        state.switchTab(EventsTab.HISTORY)
        frame()
        if (runs != null) answerHistory(runs)
    }

    // ---- Dragging blocks ----

    /** The names of the blocks on the stack, in the order the editor numbers them. */
    fun gripNodes(): List<CanvasNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .filter { node ->
                val names = EventBlocksModel.LABELS.values + state.ownBlocks.blocks.map { it.name } + "Deleted block"
                node.onMouseDown != null && (node.layoutKey as? String) in names
            }.toList()

    /** The palette's items. */
    fun paletteNodes(): List<CanvasNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .filter { node ->
                val key = node.layoutKey as? String
                node.onMouseDown != null && (key in EVENT_ACTION_KINDS + EVENT_EXTRA_ACTION_KINDS || key?.startsWith("call:") == true)
            }.toList()

    /** The palette's item for [kind], scrolled into view first (a short editor shows only some of the palette). */
    fun palette(kind: String): CanvasNode {
        val view = state.blocks.canvasBounds
        repeat(PALETTE_SCROLLS) {
            val node = paletteNodes().first { it.layoutKey == kind }
            val centre = node.bounds.centerY
            if (centre in view.y..view.y + view.height) return node
            host.input.mouseScrolled(node.bounds.centerX, view.y + view.height / 2, if (centre > view.y) -1.0 else 1.0)
            frame()
        }
        return paletteNodes().first { it.layoutKey == kind }
    }

    /** The grip of the [index]th block of the stack, counting like the editor does. */
    fun grip(index: Int): CanvasNode = gripNodes()[index]

    /** Where the [index]th block's row is. */
    fun row(index: Int): Bounds = grip(index).bounds

    /** The stack's blocks as text: kinds, with what an if or repeat holds in brackets and an else after a bar. */
    fun outline(list: List<EventBlock> = state.blocks.roots): String =
        list.joinToString(",") { block ->
            if (!block.control) {
                block.kind
            } else {
                val inner = outline(block.body) + if (block.hasElse) "|" + outline(block.otherwise) else ""
                "${block.kind}[$inner]"
            }
        }

    /** A press on a node, whose moves and release follow. */
    inner class Drag(
        private val node: VNode,
    ) {
        init {
            host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
            frame()
        }

        /** The pointer moves to [x], [y] with the button down, a step at a time like a real drag. */
        fun moveTo(
            x: Int,
            y: Int,
        ) {
            val fromX = node.bounds.centerX
            val fromY = node.bounds.centerY
            for (step in 1..STEPS) {
                host.input.mouseDragged((fromX + (x - fromX) * step / STEPS).toDouble(), (fromY + (y - fromY) * step / STEPS).toDouble())
                frame()
            }
            host.input.mouseDragged(x.toDouble(), y.toDouble())
            frame()
        }

        fun release(
            x: Int = lastX,
            y: Int = lastY,
        ) {
            host.input.mouseReleased(x.toDouble(), y.toDouble(), 0)
            frame()
        }

        private val lastX get() = state.blocks.ghost()?.x ?: node.bounds.centerX
        private val lastY get() = state.blocks.ghost()?.y ?: node.bounds.centerY
    }

    /** Presses [node] and drags it to [x], [y] without letting go. */
    fun hold(
        node: VNode,
        x: Int,
        y: Int,
    ): Drag = Drag(node).also { it.moveTo(x, y) }

    /** Presses [node], drags it to [x], [y] and lets go. */
    fun drag(
        node: VNode,
        x: Int,
        y: Int,
    ) {
        val drag = hold(node, x, y)
        drag.release(x, y)
    }

    fun dispose() = host.dispose()

    private companion object {
        const val STEPS = 4
        const val PALETTE_SCROLLS = 60
    }
}
