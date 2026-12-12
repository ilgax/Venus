package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.events.DropPoint
import dev.ilgax.venus.client.ui.page.events.EventBlock
import dev.ilgax.venus.client.ui.page.events.EventBlocksModel
import dev.ilgax.venus.client.ui.page.events.FieldBinding
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.widget.VenusTextField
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
import dev.ilgax.venus.protocol.EVENT_CONDITION_COMPARE
import dev.ilgax.venus.protocol.EVENT_CONDITION_KINDS
import dev.ilgax.venus.protocol.EVENT_CONDITION_OP
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCKS
import dev.ilgax.venus.protocol.MAX_EVENT_TEXT_LENGTH
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The "Then" part of the Events editor as blocks, in the spirit of Scratch: a palette on the left, and a
 * stack of blocks on the right that blocks are dragged into, between and out of. If and repeat blocks
 * hold blocks of their own. Dragging a block back onto the palette (or anywhere off the stack) removes
 * it; a click on a palette block adds it at the end. Every block's text lives in a pool of text fields
 * that are handed out in block order, so the fields never move between blocks while someone types.
 */
internal class EventBlockEditor(
    private val toast: (ToastKind, String, String) -> Unit,
) {
    /** A gap a dragged block can drop into: [list] at [index], drawn at [x], [y]. */
    private class Slot(
        val list: MutableList<EventBlock>,
        val index: Int,
        override val x: Int,
        override val y: Int,
        val depth: Int,
    ) : DropPoint

    private class Drag(
        val block: EventBlock,
        /** Where it came from, to put it back after a plain click; null for a block off the palette. */
        val origin: Pair<MutableList<EventBlock>, Int>?,
        val startX: Int,
        val startY: Int,
    ) {
        var moved = false
    }

    val roots = mutableListOf<EventBlock>()

    /** The blocks the palette offers, set by the page from what the server supports. */
    var kinds: List<String> = emptyList()
    var webhooks: List<String> = emptyList()
    var scripts: List<String> = emptyList()

    val fields: List<VenusTextField> =
        List(MAX_EVENT_BLOCKS * FIELDS_PER_BLOCK) {
            VenusTextField(UiRuntime.font(), width = 100, placeholder = "").also { it.editBox.setMaxLength(MAX_EVENT_TEXT_LENGTH) }
        }
    private val bindings = arrayOfNulls<FieldBinding>(fields.size)

    /** Where each block's text fields start in the pool; set when the fields are handed out. */
    private val fieldSlots = java.util.IdentityHashMap<EventBlock, Int>()
    private var fieldsDirty = true

    private val hovers = HoverSet()
    private val buttons = mutableListOf<Pair<Bounds, () -> Unit>>()
    private val grips = mutableListOf<Triple<Bounds, EventBlock, MutableList<EventBlock>>>()
    private val paletteItems = mutableListOf<Pair<Bounds, String>>()
    private val slots = mutableListOf<Slot>()
    private var drag: Drag? = null
    private var area = Bounds(0, 0, 0, 0)
    private var canvas = Bounds(0, 0, 0, 0)
    private var palette = Bounds(0, 0, 0, 0)
    private var scroll = 0
    private var paletteScroll = 0
    private var mouseX = 0
    private var mouseY = 0

    init {
        fields.forEachIndexed { index, field ->
            field.editBox.setResponder { value -> bindings[index]?.set?.invoke(value) }
        }
    }

    fun widgets(): List<AbstractWidget> = fields.map { it.editBox }

    fun hideFields() {
        fields.forEach { it.setVisible(false) }
    }

    // ---- Loading and saving ----

    fun load(actions: List<EventAction>) {
        roots.clear()
        roots += EventBlocksModel.toBlocks(actions)
        drag = null
        scroll = 0
        fieldsDirty = true
    }

    /** The blocks as actions, or null (after a toast) when a number doesn't read. */
    fun toActions(): List<EventAction>? {
        val result = EventBlocksModel.toActions(roots)
        result.problem?.let { toast(ToastKind.WARN, "Can't save yet", it) }
        return result.actions
    }

    private fun flatten(blocks: List<EventBlock> = roots): List<EventBlock> = EventBlocksModel.flatten(blocks)

    // ---- Text fields ----

    private fun bindingsOf(block: EventBlock): List<FieldBinding> = EventBlocksModel.bindings(block)

    /** Hands the pool's fields out to the blocks in order, after blocks were added, moved or removed. */
    private fun syncFields() {
        if (!fieldsDirty) return
        fieldsDirty = false
        bindings.fill(null)
        fields.forEach { it.setValue("") }
        fieldSlots.clear()
        flatten().take(MAX_EVENT_BLOCKS).forEachIndexed { index, block ->
            val first = index * FIELDS_PER_BLOCK
            fieldSlots[block] = first
            bindingsOf(block).take(FIELDS_PER_BLOCK).forEachIndexed { offset, binding ->
                val field = fields[first + offset]
                bindings[first + offset] = binding
                field.placeholder = binding.placeholder
                field.setValue(binding.get())
            }
        }
    }

    private fun showField(
        block: EventBlock,
        offset: Int,
        bounds: Bounds,
        g: GuiGraphicsExtractor,
    ) {
        val first = fieldSlots[block] ?: return
        val field = fields.getOrNull(first + offset) ?: return
        // A field must sit wholly inside the stack: the screen draws text fields on top of everything.
        if (!canvas.contains(bounds.x, bounds.y) || !canvas.contains(bounds.right - 1, bounds.bottom - 1)) return
        if (field.bounds != bounds) field.layout(bounds)
        field.setVisible(true)
        field.renderBackground(g, mouseX, mouseY)
    }

    // ---- Drawing ----

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        this.mouseX = mouseX
        this.mouseY = mouseY
        area = bounds
        buttons.clear()
        grips.clear()
        paletteItems.clear()
        slots.clear()
        syncFields()
        hideFields()
        drag?.let { if (kotlin.math.abs(mouseX - it.startX) + kotlin.math.abs(mouseY - it.startY) > DRAG_THRESHOLD) it.moved = true }

        val paletteW = if (bounds.width < NARROW_W) PALETTE_NARROW_W else PALETTE_W
        palette = Bounds(bounds.x, bounds.y, paletteW, bounds.height)
        canvas = Bounds(palette.right + 6, bounds.y, bounds.right - palette.right - 6, bounds.height)
        renderPalette(g, font)

        VenusDraw.roundRect(g, canvas, VenusDraw.withAlpha(VenusTheme.BACKGROUND, 0.45f))
        VenusDraw.roundOutline(g, canvas, VenusTheme.BORDER)
        g.enableScissor(canvas.x + 1, canvas.y + 1, canvas.right - 1, canvas.bottom - 1)
        val top = canvas.y + 6 - scroll
        val end = layoutList(g, font, roots, canvas.x + 6, top, canvas.width - 12, 0)
        val height = end - top + 6
        if (roots.isEmpty()) {
            val long = "Drag blocks here, or click one on the left"
            val hint = if (font.width(long) <= canvas.width - 12) long else "Drag blocks here"
            VenusDraw.text(
                g,
                font,
                hint,
                canvas.centerX - font.width(hint) / 2,
                canvas.centerY - font.lineHeight / 2,
                VenusTheme.TEXT_DISABLED,
            )
        }
        val dragging = drag?.takeIf { it.moved }
        if (dragging != null && canvas.contains(mouseX, mouseY)) {
            bestSlot(mouseX, mouseY)?.let { slot ->
                VenusDraw.roundRect(g, Bounds(slot.x, slot.y - 2, (canvas.right - 8 - slot.x).coerceAtLeast(20), 3), VenusTheme.ACCENT, 1)
            }
        }
        g.disableScissor()
        scroll = scroll.coerceIn(0, (height - canvas.height).coerceAtLeast(0))
        if (height > canvas.height) {
            // A thin bar showing where the stack is scrolled to.
            val barH = (canvas.height * canvas.height / height).coerceAtLeast(12)
            val barY = canvas.y + (canvas.height - barH) * scroll / (height - canvas.height).coerceAtLeast(1)
            VenusDraw.roundRect(g, Bounds(canvas.right - 4, barY, 2, barH), VenusTheme.BORDER_BRIGHT, 1)
        }

        if (dragging != null) renderGhost(g, font, dragging.block, mouseX, mouseY)
    }

    private fun renderPalette(
        g: GuiGraphicsExtractor,
        font: Font,
    ) {
        VenusDraw.roundRect(g, palette, VenusDraw.withAlpha(VenusTheme.BACKGROUND, 0.3f))
        val count = flatten().size
        val full = count >= MAX_EVENT_BLOCKS
        val groups = PALETTE_GROUPS.map { (title, group) -> title to group.filter { it in kinds } }.filter { it.second.isNotEmpty() }
        val total = groups.sumOf { PALETTE_TITLE_H + it.second.size * (PALETTE_ITEM_H + 2) }
        paletteScroll = paletteScroll.coerceIn(0, (total + 8 - palette.height).coerceAtLeast(0))
        g.enableScissor(palette.x, palette.y, palette.right, palette.bottom)
        var y = palette.y + 4 - paletteScroll
        for ((title, group) in groups) {
            VenusDraw.text(g, font, title, palette.x + 6, y + 2, VenusTheme.TEXT_DISABLED)
            y += PALETTE_TITLE_H
            for (kind in group) {
                val item = Bounds(palette.x + 4, y, palette.width - 8, PALETTE_ITEM_H)
                val color = colorOf(kind)
                val hover = hovers.value("palette:$kind", !full && item.contains(mouseX, mouseY) && palette.contains(mouseX, mouseY))
                VenusDraw.roundRect(
                    g,
                    item,
                    VenusDraw.blendColor(fillOf(color), VenusDraw.blendColor(fillOf(color), color, 0.35f), hover),
                    3,
                )
                VenusDraw.roundRect(g, Bounds(item.x, item.y, 3, item.height), color, 1)
                VenusDraw.textTruncated(
                    g,
                    font,
                    LABELS.getValue(kind),
                    item.x + 7,
                    item.y + (item.height - font.lineHeight) / 2 + 1,
                    item.width - 9,
                    if (full) VenusTheme.TEXT_DISABLED else VenusTheme.TEXT,
                )
                if (!full && item.y >= palette.y && item.bottom <= palette.bottom) paletteItems += item to kind
                y += PALETTE_ITEM_H + 2
            }
        }
        g.disableScissor()
        if (full) {
            VenusDraw.textTruncated(
                g,
                font,
                "$MAX_EVENT_BLOCKS blocks max",
                palette.x + 4,
                palette.bottom - 12,
                palette.width - 8,
                VenusTheme.WARNING,
            )
        }
    }

    /** Lays out and draws [list] from [y]; returns the y under it. */
    private fun layoutList(
        g: GuiGraphicsExtractor,
        font: Font,
        list: MutableList<EventBlock>,
        x: Int,
        y: Int,
        width: Int,
        depth: Int,
    ): Int {
        var cy = y
        list.forEachIndexed { index, block ->
            slots += Slot(list, index, x, cy, depth)
            cy = layoutBlock(g, font, block, list, x, cy, width, depth) + GAP
        }
        slots += Slot(list, list.size, x, cy, depth)
        return cy
    }

    private fun layoutBlock(
        g: GuiGraphicsExtractor,
        font: Font,
        block: EventBlock,
        list: MutableList<EventBlock>,
        x: Int,
        y: Int,
        width: Int,
        depth: Int,
    ): Int {
        val color = colorOf(block.kind)
        val header = Bounds(x, y, width, if (twoLines(block, width)) ROW_H + LINE2_H else ROW_H)
        if (!block.control) {
            drawRow(g, font, block, list, header, color)
            return header.bottom
        }
        // An if or a repeat: a C shape around its blocks.
        drawRow(g, font, block, list, header, color)
        var cy = layoutList(g, font, block.body, x + INDENT, header.bottom + GAP, width - INDENT, depth + 1)
        if (block.body.isEmpty()) cy += EMPTY_H
        if (block.kind == EVENT_ACTION_IF && block.hasElse) {
            val elseRow = Bounds(x, cy, width, ELSE_H)
            VenusDraw.roundRect(g, Bounds(x, cy, minOf(width, INDENT + font.width("else") + 10), ELSE_H), fillOf(color), 3)
            VenusDraw.text(g, font, "else", x + INDENT, elseRow.y + (ELSE_H - font.lineHeight) / 2 + 1, VenusTheme.TEXT_MUTED)
            cy = layoutList(g, font, block.otherwise, x + INDENT, elseRow.bottom + GAP, width - INDENT, depth + 1)
            if (block.otherwise.isEmpty()) cy += EMPTY_H
        }
        // The C's spine and foot.
        VenusDraw.rect(g, Bounds(x, header.bottom, INDENT - 4, (cy - header.bottom).coerceAtLeast(0)), fillOf(color))
        VenusDraw.rect(g, Bounds(x, header.bottom, 3, (cy - header.bottom).coerceAtLeast(0)), color)
        val foot = Bounds(x, cy, minOf(width, 60), FOOT_H)
        VenusDraw.roundRect(g, foot, fillOf(color), 3)
        VenusDraw.roundRect(g, Bounds(foot.x, foot.y, 3, foot.height), color, 1)
        return foot.bottom
    }

    /** One block's row: its name (the handle to drag it by), its fields and controls, and a remove button. */
    private fun drawRow(
        g: GuiGraphicsExtractor,
        font: Font,
        block: EventBlock,
        list: MutableList<EventBlock>,
        row: Bounds,
        color: Int,
    ) {
        // Controls draw for any row on screen; each field and chip checks it fits wholly inside the stack.
        val visible = row.bottom > canvas.y && row.y < canvas.bottom
        val hover = hovers.value("block:${System.identityHashCode(block)}", visible && row.contains(mouseX, mouseY) && drag == null)
        VenusDraw.roundRect(g, row, VenusDraw.blendColor(fillOf(color), VenusDraw.blendColor(fillOf(color), color, 0.18f), hover), 4)
        VenusDraw.roundRect(g, Bounds(row.x, row.y, 3, row.height), color, 1)
        val label = LABELS.getValue(block.kind)
        val labelX = row.x + 8
        val split = row.height > ROW_H
        val textY = row.y + (ROW_H - font.lineHeight) / 2 + 1
        VenusDraw.text(g, font, label, labelX, textY, VenusTheme.TEXT)
        if (!visible) return
        if (row.y >= canvas.y &&
            row.y + ROW_H <= canvas.bottom
        ) {
            grips += Triple(Bounds(row.x, row.y, font.width(label) + 14, ROW_H), block, list)
        }

        val remove = Bounds(row.right - SMALL - 3, row.y + (ROW_H - SMALL) / 2, SMALL, SMALL)
        iconButton(g, remove, "close", "remove:${System.identityHashCode(block)}") {
            list.remove(block)
            fieldsDirty = true
        }
        // A narrow block puts its fields on a second line under the name.
        var x = if (split) labelX else labelX + font.width(label) + 8
        val right = if (split) row.right - 4 else remove.x - 4
        val fy = if (split) row.y + ROW_H - 2 else row.y + (ROW_H - FIELD_H) / 2
        val lineY = fy + (FIELD_H - font.lineHeight) / 2 + 1

        fun field(
            offset: Int,
            width: Int,
        ): Int {
            val w = width.coerceAtMost(right - x).coerceAtLeast(24)
            showField(block, offset, Bounds(x, fy, w, FIELD_H), g)
            x += w + 5
            return x
        }

        fun caption(text: String) {
            VenusDraw.textTruncated(g, font, text, x, lineY, (right - x).coerceAtLeast(0), VenusTheme.TEXT_MUTED)
            x += font.width(text) + 5
        }
        val key = System.identityHashCode(block)
        when (block.kind) {
            EVENT_ACTION_COMMAND, EVENT_ACTION_BROADCAST -> field(0, right - x)
            EVENT_ACTION_TELL -> {
                field(0, 64)
                field(1, right - x)
            }
            EVENT_ACTION_WEBHOOK -> {
                val hookW = 64
                field(0, right - x - hookW - 5)
                val name = block.webhook.ifEmpty { if (webhooks.isEmpty()) "no webhook" else "pick" }
                chipButton(g, font, Bounds(x, fy, hookW, FIELD_H), name, "hook:$key", webhooks.isNotEmpty()) {
                    block.webhook = next(webhooks, block.webhook)
                }
            }
            EVENT_ACTION_WAIT -> {
                field(0, NUMBER_W)
                caption("seconds")
            }
            EVENT_ACTION_PROFILE -> {
                field(0, NUMBER_W)
                caption("s, then {link}")
                val spikes = "spikes > $PROFILE_SPIKE_MILLIS ms"
                val w = font.width(spikes) + 12
                if (x + w <= right) {
                    val style = if (block.onlySpikes) VenusControls.Style.SECONDARY else VenusControls.Style.GHOST
                    chipButton(g, font, Bounds(x, fy, w, FIELD_H), spikes, "spikes:$key", true, style) {
                        block.onlySpikes =
                            !block.onlySpikes
                    }
                }
            }
            EVENT_ACTION_BACKUP -> caption("with the Backups page's picks, then {backup}")
            EVENT_ACTION_STOP -> caption("the rest of this rule")
            EVENT_ACTION_SCRIPT -> {
                val name = block.script.ifEmpty { if (scripts.isEmpty()) "no scripts" else "pick a script" }
                val w = minOf(96, font.width(name) + 14)
                chipButton(g, font, Bounds(x, fy, w, FIELD_H), name, "script:$key", scripts.isNotEmpty()) {
                    block.script = next(scripts, block.script)
                }
                x += w + 5
                field(0, right - x)
            }
            EVENT_ACTION_REPEAT -> {
                field(0, NUMBER_W)
                caption("times")
            }
            EVENT_ACTION_SET -> {
                field(0, 76)
                caption("to")
                field(1, right - x)
            }
            EVENT_ACTION_CHANGE -> {
                field(0, 76)
                caption("by")
                field(1, NUMBER_W)
            }
            EVENT_ACTION_IF -> {
                val elseLabel = if (block.hasElse) "- else" else "+ else"
                val elseW = font.width(elseLabel) + 12
                val kindLabel = CONDITION_LABELS.getValue(block.conditionKind.takeIf { it in CONDITION_LABELS } ?: EVENT_CONDITION_COMPARE)
                val kindW = font.width(kindLabel) + 12
                chipButton(g, font, Bounds(x, fy, kindW, FIELD_H), kindLabel, "cond:$key", true) {
                    block.conditionKind = next(EVENT_CONDITION_KINDS, block.conditionKind)
                    fieldsDirty = true
                }
                x += kindW + 5
                val fieldsRight = if (split) right else right - elseW - 5
                when (block.conditionKind) {
                    EVENT_CONDITION_OP -> {
                        field(0, (fieldsRight - x - font.width("is an operator") - 5).coerceAtLeast(40))
                        caption("is an operator")
                    }
                    EVENT_CONDITION_CHANCE -> {
                        field(0, NUMBER_W)
                        caption("% of the time")
                    }
                    else -> {
                        val opW = 30
                        val sideW = ((fieldsRight - x - opW - 10) / 2).coerceAtLeast(24)
                        field(0, sideW)
                        chipButton(g, font, Bounds(x, fy, opW, FIELD_H), OP_LABELS[block.op] ?: block.op, "op:$key", true) {
                            block.op = next(EVENT_COMPARE_OPS, block.op)
                        }
                        x += opW + 5
                        field(1, fieldsRight - x)
                    }
                }
                val elseBounds =
                    if (split) {
                        Bounds(remove.x - 4 - elseW, row.y + (ROW_H - FIELD_H) / 2, elseW, FIELD_H)
                    } else {
                        Bounds(right - elseW, fy, elseW, FIELD_H)
                    }
                chipButton(g, font, elseBounds, elseLabel, "else:$key", true, VenusControls.Style.GHOST) {
                    block.hasElse = !block.hasElse
                    fieldsDirty = true
                }
            }
        }
    }

    /** Whether [block] is too narrow at [width] to keep its fields beside its name. */
    private fun twoLines(
        block: EventBlock,
        width: Int,
    ): Boolean = EventBlocksModel.twoLines(block, width)

    /** The block under the cursor while it's dragged. */
    private fun renderGhost(
        g: GuiGraphicsExtractor,
        font: Font,
        block: EventBlock,
        mouseX: Int,
        mouseY: Int,
    ) {
        val color = colorOf(block.kind)
        val label = LABELS.getValue(block.kind) + if (block.control) "  (${flatten(listOf(block)).size - 1} inside)" else ""
        val ghost = Bounds(mouseX - 10, mouseY - ROW_H / 2, (font.width(label) + 24).coerceAtLeast(70), ROW_H)
        VenusDraw.roundRect(g, ghost, VenusDraw.withAlpha(VenusDraw.blendColor(fillOf(color), color, 0.3f), 0.92f), 4)
        VenusDraw.roundRect(g, Bounds(ghost.x, ghost.y, 3, ghost.height), color, 1)
        VenusDraw.text(g, font, label, ghost.x + 8, ghost.y + (ghost.height - font.lineHeight) / 2 + 1, VenusTheme.TEXT)
        if (!canvas.contains(mouseX, mouseY) && drag?.origin != null) {
            VenusDraw.text(g, font, "Drop to remove", ghost.x + 8, ghost.bottom + 3, VenusTheme.DANGER)
        }
    }

    private fun chipButton(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        enabled: Boolean,
        style: VenusControls.Style = VenusControls.Style.SECONDARY,
        onClick: () -> Unit,
    ) {
        if (!canvas.contains(bounds.x, bounds.y) || !canvas.contains(bounds.right - 1, bounds.bottom - 1)) return
        VenusControls.button(g, font, bounds, label, hovers.value(key, bounds.contains(mouseX, mouseY)), style, enabled)
        if (enabled) buttons += bounds to onClick
    }

    private fun iconButton(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        icon: String,
        key: String,
        onClick: () -> Unit,
    ) {
        if (!canvas.contains(bounds.x, bounds.y) || !canvas.contains(bounds.right - 1, bounds.bottom - 1)) return
        val hover = hovers.value(key, bounds.contains(mouseX, mouseY))
        val color = VenusDraw.blendColor(VenusTheme.TEXT_DISABLED, VenusTheme.DANGER, hover)
        VenusIcons.draw(g, icon, bounds.centerX - VenusIcons.SIZE / 2, bounds.centerY - VenusIcons.SIZE / 2, color)
        buttons += bounds to onClick
    }

    // ---- Input ----

    fun mouseClicked(
        x: Int,
        y: Int,
    ): Boolean {
        // A drag the release never reached ends with the next click.
        if (drag != null) {
            drop(x, y)
            return true
        }
        if (!area.contains(x, y)) return false
        buttons.lastOrNull { it.first.contains(x, y) }?.let {
            it.second()
            return true
        }
        paletteItems.firstOrNull { it.first.contains(x, y) }?.let { (_, kind) ->
            drag = Drag(newBlock(kind), null, x, y)
            return true
        }
        grips.lastOrNull { it.first.contains(x, y) }?.let { (_, block, list) ->
            val index = list.indexOf(block)
            if (index < 0) return false
            list.removeAt(index)
            drag = Drag(block, list to index, x, y)
            fieldsDirty = true
            return true
        }
        return false
    }

    fun mouseReleased(
        x: Int,
        y: Int,
    ): Boolean {
        val current = drag ?: return false
        if (!current.moved && kotlin.math.abs(x - current.startX) + kotlin.math.abs(y - current.startY) <= DRAG_THRESHOLD) {
            drag = null
            val origin = current.origin
            if (origin == null) {
                // A click on the palette adds the block at the end.
                roots += current.block
                scroll = Int.MAX_VALUE
            } else {
                origin.first.add(origin.second.coerceAtMost(origin.first.size), current.block)
            }
            fieldsDirty = true
            return true
        }
        drop(x, y)
        return true
    }

    fun mouseScrolled(
        x: Int,
        y: Int,
        amount: Double,
    ): Boolean {
        val step = if (amount > 0) -SCROLL_STEP else SCROLL_STEP
        when {
            canvas.contains(x, y) -> scroll += step
            palette.contains(x, y) -> paletteScroll += step
            else -> return false
        }
        return true
    }

    private fun drop(
        x: Int,
        y: Int,
    ) {
        val current = drag ?: return
        drag = null
        fieldsDirty = true
        val slot = if (canvas.contains(x, y)) bestSlot(x, y) else null
        if (slot == null) {
            // Off the stack: a block from the stack is removed, one from the palette just isn't added.
            return
        }
        val problem = EventBlocksModel.placementProblem(flatten().size, slot.depth, current.block)
        if (problem != null) {
            toast(ToastKind.WARN, "Can't put it there", problem)
            current.origin?.let { (list, index) -> list.add(index.coerceAtMost(list.size), current.block) }
            return
        }
        // The slot may belong to a list that changed since it was laid out.
        slot.list.add(slot.index.coerceIn(0, slot.list.size), current.block)
    }

    /** The gap nearest the cursor; among gaps at about the same height, the one whose indent fits the cursor. */
    private fun bestSlot(
        x: Int,
        y: Int,
    ): Slot? = EventBlocksModel.bestSlot(slots, x, y)

    private fun newBlock(kind: String): EventBlock = EventBlocksModel.newBlock(kind, webhooks, scripts)

    private fun <T> next(
        values: List<T>,
        current: T,
    ): T = EventBlocksModel.next(values, current)

    companion object {
        const val FIELDS_PER_BLOCK = EventBlocksModel.FIELDS_PER_BLOCK
        const val PALETTE_W = EventBlocksModel.PALETTE_W
        const val PALETTE_NARROW_W = EventBlocksModel.PALETTE_NARROW_W
        const val NARROW_W = EventBlocksModel.NARROW_W
        const val LINE2_H = EventBlocksModel.LINE2_H
        const val PALETTE_ITEM_H = EventBlocksModel.PALETTE_ITEM_H
        const val PALETTE_TITLE_H = EventBlocksModel.PALETTE_TITLE_H
        const val ROW_H = EventBlocksModel.ROW_H
        const val FIELD_H = EventBlocksModel.FIELD_H
        const val ELSE_H = EventBlocksModel.ELSE_H
        const val FOOT_H = EventBlocksModel.FOOT_H
        const val EMPTY_H = EventBlocksModel.EMPTY_H
        const val INDENT = EventBlocksModel.INDENT
        const val GAP = EventBlocksModel.GAP
        const val SMALL = EventBlocksModel.SMALL
        const val NUMBER_W = EventBlocksModel.NUMBER_W
        const val DRAG_THRESHOLD = EventBlocksModel.DRAG_THRESHOLD
        const val SLOT_TOLERANCE = EventBlocksModel.SLOT_TOLERANCE
        const val SCROLL_STEP = EventBlocksModel.SCROLL_STEP

        val LABELS = EventBlocksModel.LABELS.withDefault { it }

        private val CONDITION_LABELS = EventBlocksModel.CONDITION_LABELS
        private val OP_LABELS = EventBlocksModel.OP_LABELS
        private val PALETTE_GROUPS = EventBlocksModel.PALETTE_GROUPS

        fun colorOf(kind: String): Int = EventBlocksModel.colorOf(kind)

        private fun fillOf(color: Int): Int = VenusDraw.blendColor(VenusTheme.RAISED, color, 0.16f)
    }
}
