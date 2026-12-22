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
import dev.ilgax.venus.protocol.EVENT_ACTION_CHANGE
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SCRIPT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_ACTION_WEBHOOK
import dev.ilgax.venus.protocol.EVENT_COMPARE_OPS
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS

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
 * A block's text boxes are native boxes named by [EventBlocksState.fieldKey]; the page declares the pool.
 * A block is dragged by its name or off the palette: the press, the moves and the release arrive through
 * the input system's drag support, so a block lifted off the stack keeps following the pointer.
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
        onDrawOver = { drawGhost(it, state) },
    ) {
        Palette(state, EventBlocksModel.paletteWidth(areaWidth))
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
    val label = EventBlocksModel.label(block.kind) + inside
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

// ---- Palette ----

@Composable
private fun Palette(
    state: EventBlocksState,
    width: Int,
) {
    state.observe()
    val full = state.full
    val groups = EventBlocksModel.paletteGroups(state.kinds)
    Canvas(
        mod = Mod.width(width).fillHeight(),
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, Colors.withAlpha(VenusTheme.BACKGROUND, 0.3f))
        },
    ) {
        ScrollColumn(Mod.fillWidth().weight(1f).padding(Space.XS), gap = Space.XXS) {
            for ((title, kinds) in groups) {
                Text(title, Mod.fillWidth().height(EventBlocksModel.PALETTE_TITLE_H).padding(Space.XXS, 0), VenusTheme.TEXT_DISABLED)
                for (kind in kinds) PaletteItem(state, kind, !full)
            }
        }
        if (full) {
            Text("$MAX_EVENT_BLOCKS blocks max", Mod.fillWidth().padding(Space.XS, 0, Space.XS, Space.XXS), VenusTheme.WARNING)
        }
    }
}

@Composable
private fun PaletteItem(
    state: EventBlocksState,
    kind: String,
    enabled: Boolean,
) {
    val fade = remember { HoverFade() }
    val grab =
        Mod
            .fillWidth()
            .height(EventBlocksModel.PALETTE_ITEM_H)
            .let { mod ->
                if (!enabled) return@let mod
                mod
                    .onMouseDown { x, y, button, _ -> if (button == LEFT_BUTTON) state.beginPaletteDrag(kind, x, y) }
                    .onDrag { x, y -> state.dragTo(x, y) }
                    .pointer(onRelease = { state.release() })
            }.hoverable()
    Canvas(
        mod = grab,
        layoutKey = kind,
        onDraw = { scope ->
            val b = scope.bounds
            val color = EventBlocksModel.colorOf(kind)
            val hover = fade.update(enabled && scope.hovered)
            val base = fillOf(color)
            scope.canvas.box(b.x, b.y, b.width, b.height, 3, Colors.blend(base, Colors.blend(base, color, PALETTE_HOVER), hover))
            scope.canvas.box(b.x, b.y, 3, b.height, 1, color)
            scope.canvas.text(
                EventBlocksModel.label(kind),
                b.x + 7,
                b.y + (b.height - scope.canvas.lineHeight) / 2 + 1,
                if (enabled) VenusTheme.TEXT else VenusTheme.TEXT_DISABLED,
                b.width - 9,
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
    val stackWidth = areaWidth - EventBlocksModel.paletteWidth(areaWidth) - 6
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
            StackButtons(state)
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
    val height = if (list.isEmpty()) EventBlocksModel.EMPTY_H else 0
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
    val width = EventBlocksModel.blockWidth(areaWidth, depth)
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
    val color = EventBlocksModel.colorOf(block.kind)
    val width = EventBlocksModel.blockWidth(areaWidth, depth)
    val twoLines = EventBlocksModel.twoLines(block, width)
    val rowH = EventBlocksModel.ROW_H
    val menu = {
        listOf(
            MenuItem("Duplicate") { state.duplicate(list, block) },
            MenuItem("Copy") { state.copy(block) },
            MenuItem("Paste after", enabled = state.canPaste) { state.paste(list, block) },
            MenuItem("Delete", danger = true) { state.remove(list, block) },
        )
    }
    Canvas(
        mod =
            Mod
                .fillWidth()
                .height(if (twoLines) rowH + EventBlocksModel.LINE2_H else rowH)
                .hoverable()
                .contextMenu(menu),
        onDraw = { scope ->
            val b = scope.bounds
            state.reportSlot(list, index, b.x, b.y, depth)
            val base = fillOf(color)
            val hover = if (scope.hovered && !state.dragging) ROW_HOVER else 0f
            scope.canvas.box(b.x, b.y, b.width, b.height, 4, Colors.blend(base, Colors.blend(base, color, ROW_HOVER), hover))
            scope.canvas.box(b.x, b.y, 3, b.height, 1, color)
            drawDropBar(scope, state, list, index)
        },
    ) {
        Row(Mod.fillWidth().height(rowH).padding(0, 0, REMOVE_RIGHT, 0), gap = CHIP_GAP, align = Align.Center) {
            if (block.control) FoldToggle(state, block)
            Grip(state, block, list, measurer)
            if (twoLines) {
                Spacer(Mod.weight(1f))
                if (block.kind == EVENT_ACTION_IF) ElseChip(state, block)
            } else {
                BlockFields(state, block, width, measurer)
                if (block.kind == EVENT_ACTION_IF) ElseChip(state, block)
            }
            RemoveButton(state, list, block)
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
    }
}

/** The block's name: the press that lifts it off the stack. */
@Composable
private fun Grip(
    state: EventBlocksState,
    block: EventBlock,
    list: MutableList<EventBlock>,
    measurer: TextMeasurer,
) {
    val label = EventBlocksModel.label(block.kind)
    val color = EventBlocksModel.colorOf(block.kind)
    val grab =
        Mod
            .size(measurer.width(label) + GRIP_PAD + GRIP_DOTS + GRIP_TAIL, EventBlocksModel.ROW_H)
            .onMouseDown { x, y, button, _ -> if (button == LEFT_BUTTON) state.beginBlockDrag(block, list, x, y) }
            .onDrag { x, y -> state.dragTo(x, y) }
            .pointer(onRelease = { state.release() })
            .hoverable()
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
            for (row in 0 until 3) {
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
private const val EMPTY_HINT_H = 30
private const val SNAP_FILL = 0.12f
private const val SNAP_BORDER = 0.7f

@Composable
private fun RemoveButton(
    state: EventBlocksState,
    list: MutableList<EventBlock>,
    block: EventBlock,
) {
    val fade = remember { HoverFade() }
    Canvas(
        mod =
            Mod
                .size(EventBlocksModel.SMALL, EventBlocksModel.SMALL)
                .clickable { if (it == LEFT_BUTTON) state.remove(list, block) }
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
) {
    Dropdown(
        values.map(labelOf),
        values.indexOf(current),
        { onPick(values[it]) },
        Mod.size(width, EventBlocksModel.FIELD_H),
        label = label,
        enabled = values.isNotEmpty(),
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
    val binding = EventBlocksModel.bindings(block).getOrNull(offset)
    if (key == null || binding == null) {
        Spacer(mod.height(EventBlocksModel.FIELD_H))
        return
    }
    TextField(
        key,
        binding.get(),
        { state.typed(block, offset, it) },
        // A right-click on a text box is not one on its block, so it opens no menu.
        mod.height(EventBlocksModel.FIELD_H).onContext { _, _ -> },
        binding.placeholder,
    )
}

private fun fill(): Mod = Mod.weight(1f).minWidth(MIN_FIELD_W)

private fun fixed(width: Int): Mod = Mod.width(width)

@Composable
private fun Caption(text: String) {
    Text(text, Mod, VenusTheme.TEXT_MUTED)
}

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
            BlockMenu(name, state.webhooks, block.webhook, { state.pickWebhook(block, it) }, HOOK_W)
        }
        EVENT_ACTION_WAIT -> {
            Field(state, block, 0, fixed(EventBlocksModel.NUMBER_W))
            Caption("seconds")
        }
        EVENT_ACTION_PROFILE -> {
            Field(state, block, 0, fixed(EventBlocksModel.NUMBER_W))
            val caption = "s, then {link}"
            Caption(caption)
            val spikes = "spikes > $PROFILE_SPIKE_MILLIS ms"
            val chipWidth = measurer.width(spikes) + CHIP_PAD * 2
            val used =
                measurer.width(EventBlocksModel.label(block.kind)) + GRIP_PAD + GRIP_TAIL + EventBlocksModel.NUMBER_W +
                    measurer.width(caption) +
                    CHIP_GAP * 3
            if (used + chipWidth + EventBlocksModel.SMALL + REMOVE_RIGHT + BODY_MARGIN <= width) {
                BlockChip(spikes, { state.toggleSpikes(block) }, if (block.onlySpikes) ButtonStyle.Secondary else ButtonStyle.Ghost)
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
            )
            Field(state, block, 0, fill())
        }
        EVENT_ACTION_REPEAT -> {
            Field(state, block, 0, fixed(EventBlocksModel.NUMBER_W))
            Caption("times")
            Spacer(Mod.weight(1f))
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
        EVENT_ACTION_IF -> IfFields(state, block)
    }
}

@Composable
private fun IfFields(
    state: EventBlocksState,
    block: EventBlock,
) {
    state.observe()
    BlockChip(EventBlocksModel.conditionLabel(block), { state.cycleCondition(block) })
    when (block.conditionKind) {
        EVENT_CONDITION_OP -> {
            Field(state, block, 0, fill())
            Caption("is an operator")
        }
        EVENT_CONDITION_CHANCE -> {
            Field(state, block, 0, fixed(EventBlocksModel.NUMBER_W))
            Caption("% of the time")
            Spacer(Mod.weight(1f))
        }
        else -> {
            Field(state, block, 0, fill())
            BlockMenu(
                EventBlocksModel.opLabel(block.op),
                EVENT_COMPARE_OPS,
                block.op,
                { state.pickOp(block, it) },
                OP_W,
                EventBlocksModel::opLabel,
            )
            Field(state, block, 1, fill())
        }
    }
}
