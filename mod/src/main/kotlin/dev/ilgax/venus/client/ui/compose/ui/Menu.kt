package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme

private const val LEFT_BUTTON = 0

/** Where an open menu goes and how many of its options show at once. */
data class MenuPlacement(
    val bounds: Bounds,
    val rows: Int,
)

/** Works out where a dropdown's menu fits. */
object MenuMath {
    /** Space between the button and its menu. */
    const val GAP = Space.XXS

    /** Space kept free around a menu inside the page. */
    const val MARGIN = Space.XXS

    /** Space above the first option and under the last. */
    const val PAD = Space.XXS

    /** Space at each side of an option's text. */
    const val TEXT_PAD = Space.SM

    /** Room for the scrollbar of a menu with more options than fit. */
    const val SCROLLBAR = 4

    /**
     * Places the menu of a button at [anchor] inside [area]: under it, or over it when that side has more
     * room and the options don't fit below. It is as wide as the button or its [widest] option, and shows
     * as many of its [count] options as there is room for.
     */
    fun place(
        anchor: Bounds,
        area: Bounds,
        widest: Int,
        count: Int,
        rowHeight: Int,
    ): MenuPlacement {
        val below = area.bottom - MARGIN - (anchor.bottom + GAP)
        val above = anchor.y - GAP - (area.y + MARGIN)
        val down = count * rowHeight + PAD * 2 <= below || below >= above
        val rows = (((if (down) below else above) - PAD * 2) / rowHeight).coerceIn(1, count.coerceAtLeast(1))
        val wanted = maxOf(anchor.width, widest + TEXT_PAD * 2 + if (rows < count) SCROLLBAR else 0)
        val width = wanted.coerceAtMost((area.width - MARGIN * 2).coerceAtLeast(1))
        val height = rows * rowHeight + PAD * 2
        val x = anchor.x.coerceAtMost(area.right - MARGIN - width).coerceAtLeast(area.x + MARGIN)
        val y = if (down) anchor.bottom + GAP else anchor.y - GAP - height
        return MenuPlacement(Bounds(x, y, width, height), rows)
    }
}

/**
 * The one dropdown menu a page can have open. The page owns it: it draws the menu last, over everything
 * else, and hands it every click, wheel turn and key while it [isOpen], so nothing underneath reacts.
 * A [Dropdown] finds its page's menu through [LocalMenu].
 */
class MenuState {
    private class Open(
        val owner: Any,
        val anchor: Bounds,
        val options: List<String>,
        val selected: Int,
        val onSelect: (Int) -> Unit,
        val danger: Set<Int> = emptySet(),
        val disabled: Set<Int> = emptySet(),
    )

    private var open: Open? = null
    private var placement = MenuPlacement(Bounds(0, 0, 0, 0), 1)
    private var placed = false
    private var rowHeight = 1

    /** The first option in view. */
    private var first = 0
    private var mouseX = 0
    private var mouseY = 0

    /** The option the pointer or the arrow keys are on, or -1 for none yet. */
    var highlighted = 0
        private set

    val isOpen: Boolean get() = open != null

    /** The open menu's options, or none. */
    val options: List<String> get() = open?.options.orEmpty()

    /** Where the menu was drawn last. */
    val bounds: Bounds get() = placement.bounds

    fun isOpenFor(owner: Any): Boolean = open?.owner === owner

    /** Opens a menu for the button [owner] at [anchor]; [onSelect] gets the index of the option picked. */
    fun open(
        owner: Any,
        anchor: Bounds,
        options: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit,
    ) {
        if (options.isEmpty()) return
        open = Open(owner, anchor, options, selected, onSelect)
        highlighted = selected.coerceIn(0, options.lastIndex)
        first = 0
        placed = false
    }

    /** Opens a right-click menu of [items] at the pointer. */
    fun openItems(
        owner: Any,
        x: Int,
        y: Int,
        items: List<MenuItem>,
    ) {
        if (items.isEmpty()) return
        val danger = items.indices.filterTo(mutableSetOf()) { items[it].danger }
        val disabled = items.indices.filterTo(mutableSetOf()) { !items[it].enabled }
        open = Open(owner, Bounds(x, y, 0, 0), items.map { it.label }, -1, { items[it].onClick() }, danger, disabled)
        highlighted = -1
        first = 0
        placed = false
    }

    fun close() {
        open = null
    }

    /** Closes the menu if it belongs to [owner]. */
    fun close(owner: Any) {
        if (isOpenFor(owner)) close()
    }

    /** Picks option [index] and closes the menu. */
    fun pick(index: Int) {
        val current = open ?: return
        if (index in current.disabled) return
        close()
        if (index in current.options.indices) current.onSelect(index)
    }

    /** A click while the menu is open: on an option it picks it, outside the menu it closes it. */
    fun click(
        x: Int,
        y: Int,
        left: Boolean = true,
    ) {
        if (!bounds.contains(x, y)) {
            close()
        } else if (left) {
            rowAt(x, y)?.let(::pick)
        }
    }

    /** The wheel turned ([dy] positive is up). */
    fun scroll(dy: Double) {
        val count = options.size
        if (dy != 0.0) first = (first + if (dy > 0) -1 else 1).coerceIn(0, (count - placement.rows).coerceAtLeast(0))
        rowAt(mouseX, mouseY)?.let { highlighted = it }
    }

    /** A key (see `Keys`) while the menu is open: the arrows move, Enter and Space pick, Escape and Tab close. */
    fun key(key: Int) {
        val last = options.lastIndex
        when {
            key == Keys.ESCAPE || key == Keys.TAB -> close()
            Keys.isEnter(key) || key == Keys.SPACE -> pick(highlighted)
            key == Keys.UP -> highlight(if (highlighted <= 0) last else highlighted - 1)
            key == Keys.DOWN -> highlight(if (highlighted >= last) 0 else highlighted + 1)
            key == Keys.HOME -> highlight(0)
            key == Keys.END -> highlight(last)
            key == Keys.PAGE_UP -> highlight((highlighted - placement.rows).coerceAtLeast(0))
            key == Keys.PAGE_DOWN -> highlight((highlighted + placement.rows).coerceAtMost(last))
        }
    }

    private fun highlight(index: Int) {
        highlighted = index
        reveal()
    }

    private fun reveal() {
        val rows = placement.rows
        first =
            first
                .coerceIn(highlighted - rows + 1, highlighted)
                .coerceIn(0, (options.size - rows).coerceAtLeast(0))
    }

    private fun rowAt(
        x: Int,
        y: Int,
    ): Int? {
        val b = bounds
        if (!b.contains(x, y) || y < b.y + MenuMath.PAD) return null
        val row = (y - b.y - MenuMath.PAD) / rowHeight
        return (first + row).takeIf { row < placement.rows && it in options.indices }
    }

    /** Draws the open menu inside [area]; the pointer is at [pointerX], [pointerY]. Nothing while closed. */
    fun draw(
        canvas: NodeCanvas,
        area: Bounds,
        pointerX: Int,
        pointerY: Int,
    ) {
        val current = open ?: return
        rowHeight = canvas.lineHeight + ROW_PAD
        placement = MenuMath.place(current.anchor, area, current.options.maxOf(canvas::width), current.options.size, rowHeight)
        if (!placed) {
            placed = true
            mouseX = pointerX
            mouseY = pointerY
            reveal()
        } else if (pointerX != mouseX || pointerY != mouseY) {
            // Only a pointer that moves takes the highlight, so it doesn't fight the arrow keys.
            mouseX = pointerX
            mouseY = pointerY
            rowAt(pointerX, pointerY)?.let { highlighted = it }
        }
        drawFrame(canvas)
        val b = bounds
        val scrolls = placement.rows < current.options.size
        val rowWidth = b.width - 2 - if (scrolls) MenuMath.SCROLLBAR else 0
        for (row in 0 until placement.rows) {
            val index = first + row
            val label = current.options.getOrNull(index) ?: break
            val y = b.y + MenuMath.PAD + row * rowHeight
            if (index == highlighted) canvas.box(b.x + 1, y, rowWidth, rowHeight, VenusTheme.RADIUS - 1, VenusTheme.HOVER)
            if (index == current.selected) canvas.box(b.x + 2, y + 3, 2, rowHeight - 6, 1, VenusTheme.ACCENT)
            val color =
                when {
                    index in current.disabled -> VenusTheme.TEXT_DISABLED
                    index in current.danger -> VenusTheme.DANGER
                    index == highlighted || index == current.selected || current.selected < 0 -> VenusTheme.TEXT
                    else -> VenusTheme.TEXT_MUTED
                }
            val textY = y + (rowHeight - canvas.lineHeight) / 2 + 1
            canvas.text(label, b.x + MenuMath.TEXT_PAD, textY, color, rowWidth - MenuMath.TEXT_PAD - 2)
        }
        if (scrolls) {
            canvas.scrollbar(
                b.x + 1,
                b.y + MenuMath.PAD,
                b.width - 2,
                placement.rows * rowHeight,
                first * rowHeight,
                current.options.size * rowHeight,
            )
        }
    }

    private fun drawFrame(canvas: NodeCanvas) {
        val b = bounds
        canvas.shadow(
            b.x,
            b.y,
            b.width,
            b.height,
            spread = 10,
            strength = 0.5f,
            color = VenusTheme.SHADE,
            radius = VenusTheme.RADIUS,
            offsetY = 3,
        )
        canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.OVERLAY, border = VenusTheme.BORDER_BRIGHT)
    }

    private companion object {
        /** Space an option's row adds to a line of text. */
        const val ROW_PAD = 7
    }
}

/** One line of a right-click menu; [danger] marks one that deletes or bans, and one not [enabled] can't be picked. */
class MenuItem(
    val label: String,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Puts text on the clipboard; `ComposePage` provides the real one. */
val LocalCopy: ProvidableCompositionLocal<(String) -> Unit> = staticCompositionLocalOf { {} }

/** Opens a menu of [items] where this node is right-clicked. [items] is asked at that moment. */
@Composable
fun Mod.contextMenu(items: () -> List<MenuItem>): Mod {
    val menu = LocalMenu.current
    val owner = remember { Any() }
    return onContext { x, y -> menu.openItems(owner, x, y, items()) }
}

/** The menu of the page being composed; `ComposePage` provides one per page. */
val LocalMenu: ProvidableCompositionLocal<MenuState> = staticCompositionLocalOf { MenuState() }

/** Names a [Dropdown] in the node tree, for layout and for tests to find it by. */
data class DropdownKey(
    val label: String,
    val icon: String? = null,
)

/** Remembers where a dropdown's button was drawn and stands for it as the menu's owner. */
private class DropdownAnchor {
    var bounds = Bounds(0, 0, 0, 0)
}

/**
 * A button showing the current choice with a chevron; a click (or Enter) opens a menu of all [options].
 * [label] is what the button says when that is not just the chosen option ("Sort: Newest"). Use it for
 * five choices or more, or where segments don't fit.
 */
@Composable
fun Dropdown(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    mod: Mod = Mod,
    label: String = options.getOrElse(selected) { "" },
    icon: String? = null,
    enabled: Boolean = true,
) {
    val menu = LocalMenu.current
    val anchor = remember { DropdownAnchor() }
    val fade = remember { HoverFade() }
    DisposableEffect(menu, anchor) { onDispose { menu.close(anchor) } }
    val clickable =
        if (enabled) {
            mod
                .clickable { if (it == LEFT_BUTTON) menu.open(anchor, anchor.bounds, options, selected, onSelect) }
                .focusable()
                .ownFocusRing()
        } else {
            mod
        }
    Canvas(
        mod = clickable.hoverable(),
        layoutKey = DropdownKey(label, icon),
        measureWidth = { it.width(label) + dropdownRoom(icon) },
        measureHeight = { VenusDimensions.BUTTON_HEIGHT },
        onDraw = { scope ->
            anchor.bounds = scope.bounds
            val open = menu.isOpenFor(anchor)
            drawDropdown(scope.canvas, scope.bounds, label, icon, fade.update((scope.hovered && enabled) || open), open, enabled)
            if (scope.focused) {
                val b = scope.bounds
                scope.canvas.box(b.x - 1, b.y - 1, b.width + 2, b.height + 2, VenusTheme.RADIUS + 1, 0, 0, VenusTheme.ACCENT)
            }
        },
    )
}

/** What a dropdown's button needs beside its label: the padding, the chevron and an [icon] if it has one. */
fun dropdownRoom(icon: String? = null): Int = DROPDOWN_PAD * 2 + CHEVRON_GAP + CHEVRON_W + if (icon != null) NodeCanvas.ICON_SIZE + 4 else 0

/** Draws a dropdown's button: the label at the left, the chevron at the right, pointing up while [open]. */
internal fun drawDropdown(
    canvas: NodeCanvas,
    b: Bounds,
    label: String,
    icon: String?,
    hover: Float,
    open: Boolean,
    enabled: Boolean = true,
) {
    canvas.box(
        b.x,
        b.y,
        b.width,
        b.height,
        VenusTheme.RADIUS,
        Colors.blend(VenusTheme.RAISED, VenusTheme.HOVER, hover),
        border = Colors.blend(VenusTheme.BORDER, VenusTheme.BORDER_BRIGHT, hover),
    )
    val color = if (enabled) VenusTheme.TEXT else VenusTheme.TEXT_DISABLED
    var x = b.x + DROPDOWN_PAD
    if (icon != null) {
        canvas.icon(icon, x, b.centerY - NodeCanvas.ICON_SIZE / 2, VenusTheme.TEXT_MUTED)
        x += NodeCanvas.ICON_SIZE + 4
    }
    val chevronX = b.right - DROPDOWN_PAD - CHEVRON_W
    canvas.text(label, x, b.y + (b.height - canvas.lineHeight) / 2 + 1, color, (chevronX - CHEVRON_GAP - x).coerceAtLeast(0))
    if (!enabled) return
    val chevron = if (open) VenusTheme.TEXT else Colors.blend(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, hover)
    for (i in 0 until CHEVRON_H) {
        val inset = if (open) CHEVRON_H - 1 - i else i
        canvas.box(chevronX + inset, b.centerY - 1 + i, CHEVRON_W - inset * 2, 1, 0, chevron)
    }
}

private const val DROPDOWN_PAD = 6
private const val CHEVRON_GAP = Space.XS
private const val CHEVRON_W = 5
private const val CHEVRON_H = 3
