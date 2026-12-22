package dev.ilgax.venus.client.ui.page.events

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Canvas
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Dropdown
import dev.ilgax.venus.client.ui.compose.ui.HoverFade
import dev.ilgax.venus.client.ui.compose.ui.MenuItem
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.ScrollColumn
import dev.ilgax.venus.client.ui.compose.ui.Spacer
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.TextField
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
import dev.ilgax.venus.client.ui.compose.ui.onContext
import dev.ilgax.venus.client.ui.compose.ui.onDrag
import dev.ilgax.venus.client.ui.compose.ui.onKey
import dev.ilgax.venus.client.ui.compose.ui.onMouseDown
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.pointer
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.tooltip
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CALL
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_ITEM
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_READ
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_COMPARE_OPS
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_IN_LIST
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EVENT_EXTRA_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_JOIN_AND
import dev.ilgax.venus.protocol.EVENT_JOIN_OR
import dev.ilgax.venus.protocol.EVENT_PICK_NUMBER
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
import dev.ilgax.venus.protocol.hasEventTag

private const val LEFT_BUTTON = 0
private const val GRIP_PAD = Space.SM
private const val GRIP_TAIL = 3
private const val CHIP_PAD = Space.SM
private const val CHIP_GAP = Space.XS
private const val HOOK_W = 64
private const val OP_W = 42
private const val TELL_TARGET_W = 64
private const val VARIABLE_W = 76
private const val MIN_FIELD_W = 24
private const val SCRIPT_CHIP_MAX = 96
private const val LABEL_TO_FIELDS = 6
private const val REMOVE_RIGHT = 3
private const val FILL_ALPHA = 0.16f
private const val PALETTE_HOVER = 0.35f
private const val ROW_HOVER = 0.18f
private const val BODY_MARGIN = Space.SM
private const val DROP_BAR_H = 3
private const val MIN_DROP_BAR_W = 20

/** The body colour of a block: the editor's raised surface washed with the block's own colour. */
private fun fillOf(color: Int): Int = Colors.blend(VenusTheme.RAISED, color, FILL_ALPHA)

/**
 * The Then part of the Events form as blocks, in the spirit of Scratch: a palette on the left and, on the
 * right, a stack of blocks that blocks are dragged into, between and out of. If and repeat blocks hold
 * blocks of their own, drawn as a C around them with nested columns. It looks and behaves like the
 * classic `EventBlockEditor`; every decision comes from [state]. [areaWidth] is the width this editor
 * has and [measurer] the font's, which decide when a block puts its fields on a second line.
 *
 * A block's text boxes are native boxes named by [EventBlocksState.fieldKey]; the page has a pool that gives the
 * ones on screen a box.
 * A block is dragged by its name or off the palette: the press, the moves and the release arrive through
 * the input system's drag support, so a block lifted off the stack keeps following the pointer.
 *
 * While [EventBlocksState.testMarks] is set the stack is only to look at: no palette, boxes or buttons, and
 * each block shows whether the test ran it.
 *
 * [header], if given, is drawn as a hat block on top of the stack and gets the width inside it. Right-clicking
 * a block's row offers Duplicate, Copy, Paste after and Delete; Ctrl+Z and Ctrl+Y undo and redo.
 */
@Composable
fun EventBlocksContent(
    state: EventBlocksState,
    areaWidth: Int,
    measurer: TextMeasurer,
    mod: Mod = Mod.fillMaxSize(),
    header: (@Composable (width: Int) -> Unit)? = null,
) {
    state.observe()
    Canvas(
        mod = mod.onKey(global = true, state::onKey),
        direction = Direction.Row,
        gap = Space.SM,
        onDraw = {},
        onDrawOver = {
            drawGhost(it, state)
            drawValueGhost(it, state)
        },
    ) {
        if (!state.readOnly) Palette(state, EventBlocksModel.paletteWidth(areaWidth))
        Stack(state, areaWidth, measurer, header)
    }
}

/** The block under the cursor while it is dragged, drawn above everything. */
private fun drawGhost(
    scope: DrawScope,
    state: EventBlocksState,
) {
    val ghost = state.ghost() ?: return
    val canvas = scope.canvas
    val block = ghost.block
    val color = EventBlocksModel.colorOf(block.kind)
    val inside = if (block.control) "  (${EventBlocksModel.flatten(listOf(block)).size - 1} inside)" else ""
    val label = state.labelOf(block) + inside
    val rowH = EventBlocksModel.ROW_H
    val w = (canvas.width(label) + 24).coerceAtLeast(70)
    val x = ghost.x - 10
    val y = ghost.y - rowH / 2
    val fill = Colors.withAlpha(Colors.blend(fillOf(color), color, 0.3f), 0.92f)
    val target = state.dropTarget()
    if (target != null && !ghost.removing) {
        // Where it will snap to: an outline of the block in the gap it would drop into.
        canvas.box(
            target.x,
            target.y - rowH / 2,
            w,
            rowH,
            4,
            Colors.withAlpha(color, SNAP_FILL),
            border = Colors.withAlpha(color, SNAP_BORDER),
        )
    }
    canvas.box(x, y, w, rowH, 4, fill)
    canvas.box(x, y, 3, rowH, 1, color)
    canvas.text(label, x + 8, y + (rowH - canvas.lineHeight) / 2 + 1, VenusTheme.TEXT, w - 10)
    if (ghost.removing) canvas.text("Drop to remove", x + 8, y + rowH + 3, VenusTheme.DANGER, 200)
}

/** The value block under the cursor while it is dragged, as a pill. */
private fun drawValueGhost(
    scope: DrawScope,
    state: EventBlocksState,
) {
    val ghost = state.valueGhost() ?: return
    val canvas = scope.canvas
    val h = EventBlocksModel.PALETTE_ITEM_H
    val w = canvas.width(ghost.item.label) + h
    val x = ghost.x - w / 2
    val y = ghost.y - h / 2
    canvas.box(x, y, w, h, h / 2, fillOf(VenusTheme.SUCCESS), border = VenusTheme.SUCCESS)
    canvas.text(ghost.item.label, x + h / 2, y + (h - canvas.lineHeight) / 2 + 1, VenusTheme.TEXT, w)
}

// ---- Palette ----

@Composable
private fun Palette(
    state: EventBlocksState,
    width: Int,
) {
    state.observe()
    val full = state.full
    val extras = state.extras
    val query = if (extras) state.search.trim() else ""
    val groups = EventBlocksModel.paletteGroups(state.kinds)

    fun matches(label: String) = query.isEmpty() || label.contains(query, ignoreCase = true)

    // A search looks into folded groups too.
    fun open(title: String) = !extras || query.isNotEmpty() || title !in EventPaletteFolds.folded
    Canvas(
        mod = Mod.width(width).fillHeight(),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, Colors.withAlpha(VenusTheme.BACKGROUND, 0.3f))
        },
    ) {
        if (extras) {
            TextField(
                EventsFields.SEARCH,
                state.search,
                { state.search = it },
                Mod.fillWidth().padding(Space.XS, Space.XS, Space.XS, 0).height(EventBlocksModel.FIELD_H + Space.XS),
                "Search",
            )
        }
        ScrollColumn(Mod.fillWidth().weight(1f).padding(Space.XS), gap = Space.XXS) {
            for ((title, kinds) in groups) {
                val shown = kinds.filter { matches(EventBlocksModel.label(it)) }
                if (shown.isEmpty()) continue
                key(title) {
                    GroupTitle(title, extras, open(title))
                    if (open(title)) for (kind in shown) PaletteItem(state, kind, !full)
                }
            }
            val own =
                state.ownBlocks
                    ?.values
                    .orEmpty()
                    .filter { matches(it.name) }
            if (extras && own.isNotEmpty()) {
                val title = EventBlocksModel.MY_BLOCKS
                key(title) {
                    GroupTitle(title, true, open(title))
                    if (open(title)) {
                        for (block in own) key(block.id) { PaletteItem(state, EVENT_ACTION_CALL, !full, block.name, block.id) }
                    }
                }
            }
            if (state.logic) {
                val values =
                    EventBlocksModel.valueGroups(extras, state.trigger, state.triggerText, state.defineInputs, state.roots)
                for (group in values) {
                    val shown = ValueGroup(group.title, group.items.filter { matches(it.label) }, group.tail.filter { matches(it.label) })
                    if (shown.items.isEmpty() && shown.tail.isEmpty()) continue
                    key(shown.title) {
                        GroupTitle(shown.title, extras, open(shown.title))
                        if (open(shown.title)) Values(state, shown)
                    }
                }
            }
        }
        if (full) {
            Text("${state.limits.blocks} blocks max", Mod.fillWidth().padding(Space.XS, 0, Space.XS, Space.XXS), VenusTheme.WARNING)
        }
    }
}

/** A palette group's name; with [folds] a click folds the group away or opens it. */
@Composable
private fun GroupTitle(
    title: String,
    folds: Boolean,
    open: Boolean,
) {
    val frame = Mod.fillWidth().height(EventBlocksModel.PALETTE_TITLE_H).padding(Space.XXS, 0)
    if (!folds) {
        Text(title, frame, VenusTheme.TEXT_DISABLED)
        return
    }
    Text(
        (if (open) "▾ " else "▸ ") + title,
        frame.clickable { if (it == LEFT_BUTTON) EventPaletteFolds.toggle(title) },
        VenusTheme.TEXT_DISABLED,
    )
}

@Composable
private fun PaletteItem(
    state: EventBlocksState,
    kind: String,
    enabled: Boolean,
    label: String = PALETTE_NAMES[kind] ?: EventBlocksModel.label(kind),
    call: String = "",
) {
    val fade = remember { HoverFade() }
    val grab =
        Mod
            .fillWidth()
            .height(EventBlocksModel.PALETTE_ITEM_H)
            .let { mod ->
                if (!enabled) return@let mod
                mod
                    .onMouseDown { x, y, button, _ -> if (button == LEFT_BUTTON) state.beginPaletteDrag(kind, x, y, call) }
                    .onDrag { x, y -> state.dragTo(x, y) }
                    .pointer(onRelease = { state.release() })
            }.hoverable()
    Canvas(
        mod = grab,
        layoutKey = if (call.isEmpty()) kind else "$kind:$call",
        onDraw = { scope ->
            val b = scope.bounds
            val color = EventBlocksModel.colorOf(kind)
            val hover = fade.update(enabled && scope.hovered)
            val base = fillOf(color)
            scope.canvas.box(b.x, b.y, b.width, b.height, 3, Colors.blend(base, Colors.blend(base, color, PALETTE_HOVER), hover))
            scope.canvas.box(b.x, b.y, 3, b.height, 1, color)
            scope.canvas.text(
                label,
                b.x + 7,
                b.y + (b.height - scope.canvas.lineHeight) / 2 + 1,
                if (enabled) VenusTheme.TEXT else VenusTheme.TEXT_DISABLED,
                b.width - 9,
            )
        },
    )
}

/** One group of value blocks: the plain ones, the four sums side by side, the other maths, then the rest. */
@Composable
private fun Values(
    state: EventBlocksState,
    group: ValueGroup,
) {
    state.observe()
    val (sums, rest) = group.items.partition { it.wrap != null && it.label.length == 1 }
    for (item in rest.filter { it.wrap == null }) key(item.label) { ValuePill(state, item, Mod.fillWidth()) }
    if (sums.isNotEmpty()) {
        Row(Mod.fillWidth(), gap = Space.XXS) {
            for (item in sums) ValuePill(state, item, Mod.weight(1f))
        }
    }
    for (item in rest.filter { it.wrap != null }) ValuePill(state, item, Mod.fillWidth())
    for (item in group.tail) key(item.tag) { ValuePill(state, item, Mod.fillWidth()) }
}

@Composable
private fun ValuePill(
    state: EventBlocksState,
    item: ValueItem,
    mod: Mod,
) {
    val fade = remember { HoverFade() }
    Canvas(
        mod =
            mod
                .height(EventBlocksModel.PALETTE_ITEM_H)
                .onMouseDown { x, y, button, _ -> if (button == LEFT_BUTTON) state.beginValueDrag(item, x, y) }
                .onDrag { x, y -> state.dragTo(x, y) }
                .pointer(onRelease = { state.release() })
                .hoverable(),
        layoutKey = item,
        onDraw = { scope ->
            val b = scope.bounds
            val color = VenusTheme.SUCCESS
            val base = fillOf(color)
            val hover = fade.update(scope.hovered)
            val fill = Colors.blend(base, Colors.blend(base, color, PALETTE_HOVER), hover)
            scope.canvas.box(b.x, b.y, b.width, b.height, b.height / 2, fill, border = Colors.withAlpha(color, SNAP_BORDER))
            val textWidth = scope.canvas.width(item.label)
            scope.canvas.text(
                item.label,
                b.x + maxOf(Space.XXS, (b.width - textWidth) / 2),
                b.y + (b.height - scope.canvas.lineHeight) / 2 + 1,
                VenusTheme.TEXT,
                b.width - Space.XXS,
            )
        },
    )
}

// ---- The stack ----

@Composable
private fun Stack(
    state: EventBlocksState,
    areaWidth: Int,
    measurer: TextMeasurer,
    header: (@Composable (width: Int) -> Unit)?,
) {
    state.observe()
    val readOnly = state.readOnly
    val stackWidth = if (readOnly) areaWidth else areaWidth - EventBlocksModel.paletteWidth(areaWidth) - 6
    val long = "Drag blocks here, or click one on the left"
    val hint = if (measurer.width(long) <= stackWidth - 12) long else "Drag blocks here"
    val empty = state.roots.isEmpty()
    Canvas(
        mod = Mod.weight(1f).fillHeight(),
        onDraw = { scope ->
            val b = scope.bounds
            state.reportCanvas(b)
            scope.canvas.box(
                b.x,
                b.y,
                b.width,
                b.height,
                VenusTheme.RADIUS,
                Colors.withAlpha(VenusTheme.BACKGROUND, 0.45f),
                border = VenusTheme.BORDER,
            )
        },
    ) {
        Column(Mod.fillMaxSize()) {
            if (!readOnly) StackButtons(state)
            ScrollColumn(Mod.fillWidth().weight(1f).padding(EventBlocksModel.STACK_PAD), scrollToEnd = state.scrollToEnd) {
                if (header != null) Hat(EventBlocksModel.blockWidth(areaWidth, 0), header)
                BlockList(state, state.roots, 0, areaWidth, measurer, Mod.fillWidth())
                if (empty) EmptyHint(hint)
            }
        }
    }
}

/** Undo, Redo and Paste above the blocks, and Fit at the right when a block can fold. */
@Composable
private fun StackButtons(state: EventBlocksState) {
    state.observe()
    Row(Mod.fillWidth().height(FIT_ROW_H).padding(Space.XS, Space.XXS, Space.XS, 0), gap = CHIP_GAP, align = Align.Center) {
        StackButton("Undo", state::undo, state.canUndo, Mod.tooltip(listOf("Undo (Ctrl+Z)")))
        StackButton("Redo", state::redo, state.canRedo, Mod.tooltip(listOf("Redo (Ctrl+Y)")))
        if (state.canPaste) StackButton("Paste", { state.paste() })
        Spacer(Mod.weight(1f))
        if (state.canFold) StackButton(if (state.allFolded) "Expand all" else "Fit", state::toggleFit)
    }
}

@Composable
private fun StackButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    mod: Mod = Mod,
) {
    Button(label, onClick, mod.height(FIT_BUTTON_H), ButtonStyle.Ghost, enabled, horizontalPadding = Space.SM)
}

/** The block the stack hangs from, with a rounded bump on top. It can't be moved, folded or removed. */
@Composable
private fun Hat(
    width: Int,
    content: @Composable (width: Int) -> Unit,
) {
    val color = VenusTheme.ACCENT_2
    Column(Mod.fillWidth().padding(0, 0, 0, EventBlocksModel.GAP)) {
        Canvas(
            mod = Mod.width(minOf(width, HAT_BUMP_W)).height(EventBlocksModel.HAT_BUMP_H),
            onDraw = { scope ->
                val b = scope.bounds
                // Twice as tall as its room, so only the rounded top shows above the block.
                scope.canvas.box(b.x, b.y, b.width, b.height * 2, b.height, fillOf(color))
                scope.canvas.box(b.x + b.height, b.y, b.width - b.height * 2, 2, 1, color)
            },
        )
        Canvas(
            mod = Mod.fillWidth().padding(EventBlocksModel.HAT_PAD),
            direction = Direction.Column,
            onDraw = { scope ->
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, b.width, b.height, 4, fillOf(color))
                scope.canvas.box(b.x, b.y, 3, b.height, 1, color)
            },
        ) {
            content(width - EventBlocksModel.HAT_PAD * 2)
        }
    }
}

/** What to do with a stack that has no blocks yet. */
@Composable
private fun EmptyHint(hint: String) {
    Canvas(
        mod = Mod.fillWidth().height(EMPTY_HINT_H),
        layoutKey = hint,
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.text(
                hint,
                b.centerX - scope.canvas.width(hint) / 2,
                b.centerY - scope.canvas.lineHeight / 2,
                VenusTheme.TEXT_DISABLED,
                b.width,
            )
        },
    )
}

/** The blocks of [list] one under another, then a marker for the gap at its end. */
@Composable
private fun BlockList(
    state: EventBlocksState,
    list: MutableList<EventBlock>,
    depth: Int,
    areaWidth: Int,
    measurer: TextMeasurer,
    mod: Mod,
) {
    state.observe()
    Column(mod, gap = EventBlocksModel.GAP) {
        list.forEachIndexed { index, block ->
            key(block.id) { BlockView(state, block, list, index, depth, areaWidth, measurer) }
        }
        ListEnd(state, list, depth)
    }
}

/** The gap after a list's last block: it reports itself as a drop slot and shows the indicator when it is the target. */
@Composable
private fun ListEnd(
    state: EventBlocksState,
    list: MutableList<EventBlock>,
    depth: Int,
) {
    val height = if (list.isEmpty() && !state.readOnly) EventBlocksModel.EMPTY_H else 0
    Canvas(
        mod = Mod.fillWidth().height(height),
        onDraw = { scope ->
            val b = scope.bounds
            state.reportSlot(list, list.size, b.x, b.y, depth)
            drawDropBar(scope, state, list, list.size)
        },
    )
}

/** The accent bar of the drop indicator, when a drop would go into [list] at [index]. */
private fun drawDropBar(
    scope: DrawScope,
    state: EventBlocksState,
    list: List<EventBlock>,
    index: Int,
) {
    val target = state.dropTarget() ?: return
    if (target.list !== list || target.index != index) return
    val b = scope.bounds
    val width = (state.canvasBounds.right - 8 - b.x).coerceAtLeast(MIN_DROP_BAR_W)
    scope.canvas.box(b.x, b.y - 2, width, DROP_BAR_H, 1, VenusTheme.ACCENT)
}

@Composable
private fun BlockView(
    state: EventBlocksState,
    block: EventBlock,
    list: MutableList<EventBlock>,
    index: Int,
    depth: Int,
    areaWidth: Int,
    measurer: TextMeasurer,
) {
    state.observe()
    if (!block.control) {
        BlockRow(state, block, list, index, depth, areaWidth, measurer)
        return
    }
    val color = EventBlocksModel.colorOf(block.kind)
    val width = EventBlocksModel.blockWidth(areaWidth, depth, !state.readOnly)
    Column(Mod.fillWidth()) {
        BlockRow(state, block, list, index, depth, areaWidth, measurer)
        if (state.isCollapsed(block)) {
            Folded(state, block, color)
        } else {
            BlockBody(state, block.body, depth + 1, areaWidth, measurer, color)
            if (block.kind == EVENT_ACTION_IF && block.hasElse) {
                ElseTab(color, measurer)
                BlockBody(state, block.otherwise, depth + 1, areaWidth, measurer, color)
            }
        }
        Canvas(
            mod = Mod.width(minOf(width, FOOT_W)).height(EventBlocksModel.FOOT_H),
            onDraw = { scope ->
                val b = scope.bounds
                scope.canvas.box(b.x, b.y, b.width, b.height, 3, fillOf(color))
                scope.canvas.box(b.x, b.y, 3, b.height, 1, color)
            },
        )
    }
}

private const val FOOT_W = 60

/** A folded if or repeat: one line saying how many blocks it holds; a click opens it. */
@Composable
private fun Folded(
    state: EventBlocksState,
    block: EventBlock,
    color: Int,
) {
    val inside = EventBlocksModel.flatten(listOf(block)).size - 1
    val text = if (inside == 1) "1 block inside" else "$inside blocks inside"
    Canvas(
        mod =
            Mod
                .fillWidth()
                .height(EventBlocksModel.ELSE_H)
                .clickable { if (it == LEFT_BUTTON) state.toggleCollapsed(block) }
                .hoverable(),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, EventBlocksModel.INDENT - 4, b.height, 0, fillOf(color))
            scope.canvas.box(b.x, b.y, 3, b.height, 0, color)
            val textColor = if (scope.hovered) VenusTheme.TEXT else VenusTheme.TEXT_MUTED
            scope.canvas.text(text, b.x + EventBlocksModel.INDENT, b.y + (b.height - scope.canvas.lineHeight) / 2 + 1, textColor, b.width)
        },
    )
}

/** The blocks a control block holds, beside the spine of its C. */
@Composable
private fun BlockBody(
    state: EventBlocksState,
    list: MutableList<EventBlock>,
    depth: Int,
    areaWidth: Int,
    measurer: TextMeasurer,
    color: Int,
) {
    Row(Mod.fillWidth(), align = Align.Stretch) {
        Spine(color)
        BlockList(state, list, depth, areaWidth, measurer, Mod.weight(1f).padding(0, EventBlocksModel.GAP, 0, 0))
    }
}

@Composable
private fun Spine(color: Int) {
    Canvas(
        mod = Mod.width(EventBlocksModel.INDENT),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, EventBlocksModel.INDENT - 4, b.height, 0, fillOf(color))
            scope.canvas.box(b.x, b.y, 3, b.height, 0, color)
        },
    )
}

/** The "else" tab between an if's two bodies. */
@Composable
private fun ElseTab(
    color: Int,
    measurer: TextMeasurer,
) {
    val tabWidth = EventBlocksModel.INDENT + measurer.width("else") + 10
    Canvas(
        mod = Mod.fillWidth().height(EventBlocksModel.ELSE_H),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, EventBlocksModel.INDENT - 4, b.height, 0, fillOf(color))
            scope.canvas.box(b.x, b.y, 3, b.height, 0, color)
            scope.canvas.box(b.x, b.y, minOf(b.width, tabWidth), b.height, 3, fillOf(color))
            scope.canvas.text(
                "else",
                b.x + EventBlocksModel.INDENT,
                b.y + (b.height - scope.canvas.lineHeight) / 2 + 1,
                VenusTheme.TEXT_MUTED,
                b.width,
            )
        },
    )
}

// ---- One block ----

/** One block's row: its name (the handle to drag it by), its fields and controls, and a remove button. */
@Composable
private fun BlockRow(
    state: EventBlocksState,
    block: EventBlock,
    list: MutableList<EventBlock>,
    index: Int,
    depth: Int,
    areaWidth: Int,
    measurer: TextMeasurer,
) {
    state.observe()
    val color = EventBlocksModel.colorOf(block.kind)
    val readOnly = state.readOnly
    val width = EventBlocksModel.blockWidth(areaWidth, depth, !readOnly)
    val twoLines = EventBlocksModel.twoLines(block, width)
    val rowH = EventBlocksModel.ROW_H
    val inputNames = state.inputNames(block)
    val lines =
        if (EventBlocksModel.hasLines(block.kind)) {
            EventBlocksModel.fieldLines(EventBlocksModel.bindings(block, inputNames), width)
        } else {
            emptyList()
        }
    val condition = EventBlocksModel.hasCondition(block.kind)
    val tests = if (condition) block.conditions.size else 1
    val wraps = EventBlocksModel.testsWrap(block, width)
    val menu = {
        listOf(
            MenuItem("Duplicate") { state.duplicate(list, block) },
            MenuItem("Copy") { state.copy(block) },
            MenuItem("Paste after", enabled = state.canPaste) { state.paste(list, block) },
            MenuItem("Delete", danger = true) { state.remove(list, block) },
        )
    }
    val frame = Mod.fillWidth().height(EventBlocksModel.rowHeight(block, width, inputNames)).hoverable()
    Canvas(
        mod = if (readOnly) frame else frame.contextMenu(menu),
        onDraw = { scope ->
            val b = scope.bounds
            state.reportSlot(list, index, b.x, b.y, depth)
            val base = fillOf(color)
            val hover = if (scope.hovered && !state.dragging && !readOnly) ROW_HOVER else 0f
            scope.canvas.box(b.x, b.y, b.width, b.height, 4, Colors.blend(base, Colors.blend(base, color, ROW_HOVER), hover))
            scope.canvas.box(b.x, b.y, 3, b.height, 1, color)
            drawDropBar(scope, state, list, index)
        },
        onDrawOver = { scope -> drawTestMark(scope, state, block) },
    ) {
        Row(Mod.fillWidth().height(rowH).padding(0, 0, REMOVE_RIGHT, 0), gap = CHIP_GAP, align = Align.Center) {
            if (block.control && !readOnly) FoldToggle(state, block)
            Grip(state, block, list, measurer)
            if (twoLines) {
                Spacer(Mod.weight(1f))
                // A narrow block has no room for this beside its only test.
                if (condition && tests == 1) AddTest(state, block, measurer)
            } else {
                BlockFields(state, block, width, measurer)
                if (condition && tests == 1) AddTest(state, block, measurer)
            }
            if (block.kind == EVENT_ACTION_IF && !readOnly) ElseChip(state, block)
            if (!readOnly) RemoveButton(state, list, block)
        }
        for (line in lines) FieldLine(state, block, line)
        if (wraps) {
            for (test in 0 until tests) WrappedTest(state, block, test, measurer)
            return@Canvas
        }
        if (twoLines) {
            Row(
                Mod.fillWidth().height(EventBlocksModel.LINE2_H).padding(GRIP_PAD, 0, 4, 0),
                gap = CHIP_GAP,
                align = Align.Start,
            ) {
                BlockFields(state, block, width, measurer)
            }
        }
        for (test in 1 until tests) TestLine(state, block, test, measurer)
    }
}

/** A line of captioned boxes under a block's name. */
@Composable
private fun FieldLine(
    state: EventBlocksState,
    block: EventBlock,
    offsets: List<Int>,
) {
    state.observe()
    Row(
        Mod.fillWidth().height(EventBlocksModel.LINE_H).padding(GRIP_PAD, 0, REMOVE_RIGHT, 0),
        gap = CHIP_GAP,
        align = Align.Start,
    ) {
        for (offset in offsets) {
            val binding = state.binding(block, offset) ?: continue
            Caption(binding.caption)
            // A number box widens to show a value block.
            Field(state, block, offset, if (binding.width > 0 && !hasEventTag(binding.get())) fixed(binding.width) else fill())
        }
    }
}

/** The mark a test leaves on a block: green down its side and how often it ran, or dimmed when it didn't. */
private fun drawTestMark(
    scope: DrawScope,
    state: EventBlocksState,
    block: EventBlock,
) {
    val marks = state.testMarks ?: return
    val b = scope.bounds
    val canvas = scope.canvas
    val times = marks[block.id]
    if (times == null) {
        canvas.box(b.x, b.y, b.width, b.height, 4, Colors.withAlpha(VenusTheme.BACKGROUND, DIM_ALPHA))
        return
    }
    canvas.box(b.x, b.y, 3, b.height, 1, VenusTheme.SUCCESS)
    if (times > 1) {
        val badge = "×$times"
        val w = canvas.width(badge) + CHIP_PAD * 2
        val x = b.right - w - REMOVE_RIGHT
        val h = canvas.lineHeight + 3
        val y = b.y + (EventBlocksModel.ROW_H - h) / 2
        canvas.box(x, y, w, h, h / 2, VenusTheme.SUCCESS)
        canvas.text(badge, x + CHIP_PAD, y + 2, VenusTheme.ON_ACCENT, w)
    }
}

/** A test after the first: the word that joins it, which flips for all of them, the test and a way to remove it. */
@Composable
private fun TestLine(
    state: EventBlocksState,
    block: EventBlock,
    test: Int,
    measurer: TextMeasurer,
) {
    state.observe()
    Row(
        Mod.fillWidth().height(EventBlocksModel.LINE_H).padding(GRIP_PAD, 0, REMOVE_RIGHT, 0),
        gap = CHIP_GAP,
        align = Align.Start,
    ) {
        BlockChip(block.join, { state.toggleJoin(block) }, enabled = !state.readOnly)
        TestFields(state, block, test)
        if (test == block.conditions.lastIndex) AddTest(state, block, measurer)
        if (!state.readOnly) RemoveButton { state.removeTest(block, test) }
    }
}

/** A test on two lines, for a narrow block: what it is above, what it compares below. */
@Composable
private fun WrappedTest(
    state: EventBlocksState,
    block: EventBlock,
    test: Int,
    measurer: TextMeasurer,
) {
    state.observe()
    val line = Mod.fillWidth().height(EventBlocksModel.LINE_H).padding(GRIP_PAD, 0, REMOVE_RIGHT, 0)
    Row(line, gap = CHIP_GAP, align = Align.Start) {
        if (test > 0) BlockChip(block.join, { state.toggleJoin(block) }, enabled = !state.readOnly)
        TestKind(state, block, test)
        NotChip(state, block, test)
        if (test > 0 && !state.readOnly) {
            Spacer(Mod.weight(1f))
            RemoveButton { state.removeTest(block, test) }
        }
    }
    Row(line, gap = CHIP_GAP, align = Align.Start) {
        TestOperands(state, block, test)
        if (test > 0 && test == block.conditions.lastIndex) AddTest(state, block, measurer)
    }
}

/** Adds another test, until the condition is full. The first one asks for "and" or "or"; the rest follow it. */
@Composable
private fun AddTest(
    state: EventBlocksState,
    block: EventBlock,
    measurer: TextMeasurer,
) {
    state.observe()
    if (!state.logic || state.readOnly || block.conditions.size >= state.limits.tests) return
    if (block.conditions.size > 1) {
        BlockChip("+ ${block.join}", { state.addTest(block, block.join) }, ButtonStyle.Ghost)
        return
    }
    BlockMenu(
        "+",
        listOf("and…", "or…"),
        "",
        { state.addTest(block, if (it == "or…") EVENT_JOIN_OR else EVENT_JOIN_AND) },
        measurer.width("+") + dropdownRoom(),
    )
}

/** The block's name: the press that lifts it off the stack. */
@Composable
private fun Grip(
    state: EventBlocksState,
    block: EventBlock,
    list: MutableList<EventBlock>,
    measurer: TextMeasurer,
) {
    val label = state.labelOf(block)
    val color = EventBlocksModel.colorOf(block.kind)
    val grab =
        Mod
            .size(measurer.width(label) + GRIP_PAD + GRIP_DOTS + GRIP_TAIL, EventBlocksModel.ROW_H)
            .let { mod ->
                if (state.readOnly) return@let mod
                mod
                    .onMouseDown { x, y, button, _ -> if (button == LEFT_BUTTON) state.beginBlockDrag(block, list, x, y) }
                    .onDrag { x, y -> state.dragTo(x, y) }
                    .pointer(onRelease = { state.release() })
                    .hoverable()
            }
    Canvas(
        mod = grab,
        layoutKey = label,
        onDraw = { scope ->
            val b = scope.bounds
            val hovered = scope.hovered && !state.dragging
            if (hovered) {
                scope.canvas.box(b.x + 3, b.y + 2, b.width - 3, b.height - 4, 3, Colors.withAlpha(color, 0.25f))
            }
            // Six dots, two columns of three: the handle the block is dragged by.
            val dots = if (hovered) VenusTheme.TEXT else Colors.withAlpha(VenusTheme.TEXT_MUTED, DOT_ALPHA)
            val top = b.y + (b.height - DOT * 5) / 2
            for (row in 0 until if (state.readOnly) 0 else 3) {
                for (column in 0 until 2) {
                    scope.canvas.box(b.x + DOT_LEFT + column * DOT * 2, top + row * DOT * 2, DOT, DOT, 0, dots)
                }
            }
            scope.canvas.text(
                label,
                b.x + GRIP_PAD + GRIP_DOTS,
                b.y + (b.height - scope.canvas.lineHeight) / 2 + 1,
                VenusTheme.TEXT,
                b.width,
            )
        },
    )
}

/** The arrow that folds an if or repeat to one line, or opens it. */
@Composable
private fun FoldToggle(
    state: EventBlocksState,
    block: EventBlock,
) {
    val folded = state.isCollapsed(block)
    Canvas(
        mod =
            Mod
                .size(FOLD_W, EventBlocksModel.ROW_H)
                .clickable { if (it == LEFT_BUTTON) state.toggleCollapsed(block) }
                .hoverable()
                .tooltip(listOf(if (folded) "Show the blocks inside" else "Fold to one line")),
        onDraw = { scope ->
            val b = scope.bounds
            val arrow = if (folded) "▸" else "▾"
            val color = if (scope.hovered) VenusTheme.TEXT else VenusTheme.TEXT_MUTED
            scope.canvas.text(
                arrow,
                b.x + (b.width - scope.canvas.width(arrow)) / 2 + 2,
                b.y + (b.height - scope.canvas.lineHeight) / 2 + 1,
                color,
                b.width,
            )
        },
    )
}

private const val DOT = 2
private const val DOT_LEFT = 4
private const val DOT_ALPHA = 0.7f
private const val GRIP_DOTS = 6
private const val FOLD_W = 10
private const val FIT_ROW_H = 16
private const val FIT_BUTTON_H = 14
private const val HAT_BUMP_W = 72

/** Shorter names for the palette, where the block's own would be cut off. */
private val PALETTE_NAMES = mapOf(EVENT_ACTION_READ to "Read cmd", EVENT_ACTION_EACH_ITEM to "Each item")
private const val EMPTY_HINT_H = 30
private const val SNAP_FILL = 0.12f
private const val SNAP_BORDER = 0.7f
private const val DIM_ALPHA = 0.6f

@Composable
private fun RemoveButton(
    state: EventBlocksState,
    list: MutableList<EventBlock>,
    block: EventBlock,
) = RemoveButton { state.remove(list, block) }

@Composable
private fun RemoveButton(onClick: () -> Unit) {
    val fade = remember { HoverFade() }
    Canvas(
        mod =
            Mod
                .size(EventBlocksModel.SMALL, EventBlocksModel.SMALL)
                .clickable { if (it == LEFT_BUTTON) onClick() }
                .hoverable(),
        layoutKey = "remove",
        onDraw = { scope ->
            val b = scope.bounds
            val color = Colors.blend(VenusTheme.TEXT_DISABLED, VenusTheme.DANGER, fade.update(scope.hovered))
            scope.canvas.icon("close", b.centerX - NodeCanvas.ICON_SIZE / 2, b.centerY - NodeCanvas.ICON_SIZE / 2, color)
        },
    )
}

@Composable
private fun ElseChip(
    state: EventBlocksState,
    block: EventBlock,
) {
    state.observe()
    BlockChip(if (block.hasElse) "- else" else "+ else", { state.toggleElse(block) }, ButtonStyle.Ghost)
}

/** A small button inside a block. */
@Composable
private fun BlockChip(
    label: String,
    onClick: () -> Unit,
    style: ButtonStyle = ButtonStyle.Secondary,
    enabled: Boolean = true,
    mod: Mod = Mod,
) {
    Button(label, onClick, mod.height(EventBlocksModel.FIELD_H), style, enabled, horizontalPadding = CHIP_PAD)
}

/** A small dropdown inside a block, greyed out while there is nothing to pick. */
@Composable
private fun BlockMenu(
    label: String,
    values: List<String>,
    current: String,
    onPick: (String) -> Unit,
    width: Int,
    labelOf: (String) -> String = { it },
    enabled: Boolean = true,
) {
    Dropdown(
        values.map(labelOf),
        values.indexOf(current),
        { onPick(values[it]) },
        Mod.size(width, EventBlocksModel.FIELD_H),
        label = label,
        enabled = enabled && values.isNotEmpty(),
    )
}

/** A pooled text box of [block]; a block past the pool's reach gets an empty space instead. */
@Composable
private fun Field(
    state: EventBlocksState,
    block: EventBlock,
    offset: Int,
    mod: Mod,
) {
    state.observe()
    val key = state.fieldKey(block, offset)
    val binding = state.binding(block, offset)
    if (binding == null) {
        Spacer(mod.height(EventBlocksModel.FIELD_H))
        return
    }
    if (state.readOnly) {
        StillField(binding, mod)
        return
    }
    Canvas(
        mod = mod.height(EventBlocksModel.FIELD_H),
        onDraw = { scope -> state.reportBox(block, offset, scope.bounds) },
        onDrawOver = { scope ->
            val b = scope.bounds
            if (state.takesValue(block, offset, b)) {
                scope.canvas.box(b.x - 1, b.y - 1, b.width + 2, b.height + 2, VenusTheme.RADIUS, 0, border = VenusTheme.ACCENT)
            }
        },
    ) {
        TextField(
            key,
            binding.get(),
            { state.typed(block, offset, it) },
            // A right-click on a text box is not one on its block, so it opens no menu.
            Mod.fillWidth().height(EventBlocksModel.FIELD_H).onContext { _, _ -> },
            binding.placeholder,
        )
    }
}

/** A box as a picture of its text, for the test's stack, where nothing can be typed. */
@Composable
private fun StillField(
    binding: FieldBinding,
    mod: Mod,
) {
    val text = binding.get()
    Canvas(
        mod = mod.height(EventBlocksModel.FIELD_H),
        layoutKey = text,
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, b.width, b.height, 3, Colors.withAlpha(VenusTheme.BACKGROUND, 0.45f))
            scope.canvas.text(
                text,
                b.x + Space.XS,
                b.y + (b.height - scope.canvas.lineHeight) / 2 + 1,
                VenusTheme.TEXT,
                b.width - Space.XS * 2,
            )
        },
    )
}

private fun fill(): Mod = Mod.weight(1f).minWidth(MIN_FIELD_W)

private fun fixed(width: Int): Mod = Mod.width(width)

@Composable
private fun Caption(text: String) {
    Text(text, Mod, VenusTheme.TEXT_MUTED)
}

/** A number's box: narrow for a plain number, the whole line's rest for a value block. */
private fun numberMod(text: String): Mod = if (hasEventTag(text)) fill() else fixed(EventBlocksModel.NUMBER_W)

/** The fields and controls that follow a block's name, as the classic editor lays them out. */
@Composable
private fun BlockFields(
    state: EventBlocksState,
    block: EventBlock,
    width: Int,
    measurer: TextMeasurer,
) {
    state.observe()
    when (block.kind) {
        EVENT_ACTION_COMMAND, EVENT_ACTION_BROADCAST -> Field(state, block, 0, fill())
        EVENT_ACTION_TELL -> {
            Field(state, block, 0, fixed(TELL_TARGET_W))
            Field(state, block, 1, fill())
        }
        EVENT_ACTION_WEBHOOK -> {
            Field(state, block, 0, fill())
            val name = block.webhook.ifEmpty { if (state.webhooks.isEmpty()) "no webhook" else "pick" }
            BlockMenu(name, state.webhooks, block.webhook, { state.pickWebhook(block, it) }, HOOK_W, enabled = !state.readOnly)
        }
        EVENT_ACTION_WAIT -> {
            Field(state, block, 0, numberMod(block.seconds))
            Caption("seconds")
        }
        EVENT_ACTION_PROFILE -> {
            Field(state, block, 0, numberMod(block.seconds))
            val caption = "s, then {link}"
            Caption(caption)
            val spikes = "spikes > $PROFILE_SPIKE_MILLIS ms"
            val chipWidth = measurer.width(spikes) + CHIP_PAD * 2
            val used =
                measurer.width(EventBlocksModel.label(block.kind)) + GRIP_PAD + GRIP_TAIL + EventBlocksModel.NUMBER_W +
                    measurer.width(caption) +
                    CHIP_GAP * 3
            if (used + chipWidth + EventBlocksModel.SMALL + REMOVE_RIGHT + BODY_MARGIN <= width) {
                BlockChip(
                    spikes,
                    { state.toggleSpikes(block) },
                    if (block.onlySpikes) ButtonStyle.Secondary else ButtonStyle.Ghost,
                    enabled = !state.readOnly,
                )
            }
            Spacer(Mod.weight(1f))
        }
        EVENT_ACTION_BACKUP -> {
            Caption("with the Backups page's picks, then {backup}")
            Spacer(Mod.weight(1f))
        }
        EVENT_ACTION_STOP -> {
            Caption("the rest of this rule")
            Spacer(Mod.weight(1f))
        }
        EVENT_ACTION_SCRIPT -> {
            val name = block.script.ifEmpty { if (state.scripts.isEmpty()) "no scripts" else "pick a script" }
            BlockMenu(
                name,
                state.scripts,
                block.script,
                { state.pickScript(block, it) },
                minOf(SCRIPT_CHIP_MAX, measurer.width(name) + dropdownRoom()),
                enabled = !state.readOnly,
            )
            Field(state, block, 0, fill())
        }
        EVENT_ACTION_REPEAT -> {
            Field(state, block, 0, numberMod(block.times))
            Caption("times")
            if (!hasEventTag(block.times)) Spacer(Mod.weight(1f))
        }
        EVENT_ACTION_SET -> {
            Field(state, block, 0, fixed(VARIABLE_W))
            Caption("to")
            Field(state, block, 1, fill())
        }
        EVENT_ACTION_CHANGE -> {
            Field(state, block, 0, fixed(VARIABLE_W))
            Caption("by")
            Field(state, block, 1, fixed(EventBlocksModel.NUMBER_W))
            Spacer(Mod.weight(1f))
        }
        EVENT_ACTION_EACH_PLAYER -> {
            Caption("online player, as {player}")
            Spacer(Mod.weight(1f))
        }
        EVENT_ACTION_IF, EVENT_ACTION_UNTIL -> TestFields(state, block, 0)
        EVENT_ACTION_READ -> {
            val keep = if (block.pick == EVENT_PICK_NUMBER) "number" else "all"
            BlockChip(keep, { state.pickValueKind(block) }, enabled = !state.readOnly)
            Spacer(Mod.weight(1f))
        }
        EVENT_ACTION_CALL -> {
            if (state.missing(block)) {
                Text("remove it", Mod.weight(1f).clip(), VenusTheme.DANGER)
            } else {
                Spacer(Mod.weight(1f))
            }
        }
        in EVENT_EXTRA_ACTION_KINDS -> Spacer(Mod.weight(1f))
    }
}

/** One test of a condition: its kind, what that kind needs and "not". */
@Composable
private fun TestFields(
    state: EventBlocksState,
    block: EventBlock,
    index: Int,
) {
    TestKind(state, block, index)
    TestOperands(state, block, index)
    NotChip(state, block, index)
}

/** The chip that cycles a test's kind. */
@Composable
private fun TestKind(
    state: EventBlocksState,
    block: EventBlock,
    index: Int,
) {
    state.observe()
    if (index > block.conditions.lastIndex) return
    BlockChip(EventBlocksModel.conditionLabel(block, index), { state.cycleCondition(block, index) }, enabled = !state.readOnly)
}

/** What a test's kind needs: its boxes and the comparison between them. */
@Composable
private fun TestOperands(
    state: EventBlocksState,
    block: EventBlock,
    index: Int,
) {
    state.observe()
    val test = block.conditions.getOrNull(index) ?: return
    val first = index * EventBlocksModel.BASE_FIELDS
    when (test.kind) {
        EVENT_CONDITION_OP -> {
            Field(state, block, first, fill())
            Caption("is an operator")
        }
        EVENT_CONDITION_CHANCE -> {
            Field(state, block, first, numberMod(test.right))
            Caption("% of the time")
            Spacer(Mod.weight(1f))
        }
        EVENT_CONDITION_IN_LIST -> {
            Field(state, block, first, fill())
            Caption("in")
            Field(state, block, first + 1, fill())
        }
        else -> {
            Field(state, block, first, fill())
            BlockMenu(
                EventBlocksModel.opLabel(test.op),
                EVENT_COMPARE_OPS,
                test.op,
                { state.pickOp(block, it, index) },
                OP_W,
                EventBlocksModel::opLabel,
                !state.readOnly,
            )
            Field(state, block, first + 1, fill())
        }
    }
}

/** The chip that turns a test around. */
@Composable
private fun NotChip(
    state: EventBlocksState,
    block: EventBlock,
    index: Int,
) {
    state.observe()
    val test = block.conditions.getOrNull(index) ?: return
    // Without event logic it only shows to be switched off.
    if (!state.logic && !test.not) return
    BlockChip(
        "not",
        { state.toggleNot(block, index) },
        if (test.not) ButtonStyle.Secondary else ButtonStyle.Ghost,
        !state.readOnly,
        Mod.tooltip(listOf("Turn this test around")),
    )
}
