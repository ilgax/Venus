package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Immutable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.Dimension
import dev.ilgax.venus.client.ui.compose.node.Insets
import dev.ilgax.venus.client.ui.compose.node.NodeStyle
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusTheme

/**
 * Everything a [Mod] chain can say about a node, flattened. Later calls overwrite earlier
 * ones for the same property, so `Mod.padding(Space.XS).padding(Space.SM)` pads by 8.
 */
@Immutable
data class ModSpec(
    val width: Dimension = Dimension.Wrap,
    val height: Dimension = Dimension.Wrap,
    val minWidth: Int = 0,
    val minHeight: Int = 0,
    val maxWidth: Int = Int.MAX_VALUE,
    val maxHeight: Int = Int.MAX_VALUE,
    val padding: Insets = Insets.None,
    val weight: Float = 0f,
    val shrink: Float = 0f,
    val alignSelf: Align? = null,
    val clip: Boolean = false,
    val background: Int = 0,
    val backgroundEnd: Int = 0,
    val radius: Int = 0,
    val borderColor: Int = 0,
    val borderWidth: Int = 1,
    val glass: Float = 0f,
    val hoverBackground: Int = 0,
    val focusable: Boolean = false,
    val onClick: ((Int) -> Unit)? = null,
    val onPress: ((Int) -> Unit)? = null,
    val onRelease: ((Int) -> Unit)? = null,
    val onHover: ((Boolean) -> Unit)? = null,
    val onScroll: ((Double) -> Boolean)? = null,
    val onPointer: ((Int, Int, Int) -> Unit)? = null,
    val onKey: ((Int, Int) -> Boolean)? = null,
    val keyGlobal: Boolean = false,
    val onChar: ((Int) -> Boolean)? = null,
    val onMouseDown: ((Int, Int, Int, Int) -> Unit)? = null,
    val onDrag: ((Int, Int) -> Unit)? = null,
    val hoverable: Boolean = false,
    val ownFocusRing: Boolean = false,
    val tooltip: List<String>? = null,
    val onContext: ((Int, Int) -> Unit)? = null,
    val revealScope: Boolean = false,
    val reveal: (() -> Boolean)? = null,
    val fullText: ((TextMeasurer, Bounds) -> String?)? = null,
    val keepClear: Boolean = false,
)

/**
 * Venus's own modifier chain: an immutable bag of layout, look and input settings handed to
 * the composables in place of androidx's `Modifier`. Start from the [Mod] companion itself:
 * `Mod.fillWidth().padding(Space.SM).background(VenusTheme.SURFACE).clickable { ... }`.
 *
 * Sizes are GUI pixels, colours ARGB ints.
 */
@Immutable
interface Mod {
    val spec: ModSpec

    companion object : Mod {
        override val spec: ModSpec = ModSpec()
    }
}

private class ModImpl(
    override val spec: ModSpec,
) : Mod {
    override fun equals(other: Any?): Boolean = other is Mod && other.spec == spec

    override fun hashCode(): Int = spec.hashCode()
}

private inline fun Mod.with(change: (ModSpec) -> ModSpec): Mod = ModImpl(change(spec))

fun Mod.width(px: Int): Mod = with { it.copy(width = Dimension.Fixed(px)) }

fun Mod.height(px: Int): Mod = with { it.copy(height = Dimension.Fixed(px)) }

fun Mod.size(
    width: Int,
    height: Int,
): Mod = width(width).height(height)

/** Fills the parent's width: the whole row on the cross axis, a [weight] share on the main axis. */
fun Mod.fillWidth(weight: Float = 1f): Mod = with { it.copy(width = Dimension.Fill(weight)) }

fun Mod.fillHeight(weight: Float = 1f): Mod = with { it.copy(height = Dimension.Fill(weight)) }

fun Mod.fillMaxSize(): Mod = fillWidth().fillHeight()

/** [fraction] (0..1) of the parent's inner width. */
fun Mod.widthPercent(fraction: Float): Mod = with { it.copy(width = Dimension.Percent(fraction)) }

fun Mod.heightPercent(fraction: Float): Mod = with { it.copy(height = Dimension.Percent(fraction)) }

fun Mod.minWidth(px: Int): Mod = with { it.copy(minWidth = px) }

fun Mod.minHeight(px: Int): Mod = with { it.copy(minHeight = px) }

fun Mod.maxWidth(px: Int): Mod = with { it.copy(maxWidth = px) }

fun Mod.maxHeight(px: Int): Mod = with { it.copy(maxHeight = px) }

fun Mod.padding(all: Int): Mod = with { it.copy(padding = Insets.all(all)) }

fun Mod.padding(
    horizontal: Int = 0,
    vertical: Int = 0,
): Mod = with { it.copy(padding = Insets.symmetric(horizontal, vertical)) }

fun Mod.padding(
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
): Mod = with { it.copy(padding = Insets(left, top, right, bottom)) }

/** Share of the parent's free main-axis space, like Compose's `weight`. */
fun Mod.weight(weight: Float): Mod = with { it.copy(weight = weight) }

/** Lets this node give up main-axis size, proportionally to [factor], when siblings overflow. */
fun Mod.shrink(factor: Float = 1f): Mod = with { it.copy(shrink = factor) }

fun Mod.alignSelf(align: Align): Mod = with { it.copy(alignSelf = align) }

/** Clips children to this node's bounds. */
fun Mod.clip(): Mod = with { it.copy(clip = true) }

/** Rounded background; give [colorEnd] for a top-to-bottom gradient. Only boxes draw it. */
fun Mod.background(
    color: Int,
    radius: Int = VenusTheme.RADIUS,
    colorEnd: Int = 0,
): Mod = with { it.copy(background = color, radius = radius, backgroundEnd = colorEnd) }

fun Mod.border(
    color: Int,
    width: Int = 1,
): Mod = with { it.copy(borderColor = color, borderWidth = width) }

/** Frosted-highlight amount (0..1) on the background. */
fun Mod.glass(amount: Float): Mod = with { it.copy(glass = amount) }

/** Background colour shown while the pointer is over this node. */
fun Mod.hoverBackground(color: Int): Mod = with { it.copy(hoverBackground = color) }

fun Mod.focusable(): Mod = with { it.copy(focusable = true) }

/** Runs [onClick] when a mouse button goes down on this node; the argument is the button. */
fun Mod.clickable(onClick: (button: Int) -> Unit): Mod = with { it.copy(onClick = onClick) }

/** Raw press/release, for drags: [onRelease] arrives wherever the pointer is let go. */
fun Mod.pointer(
    onPress: ((button: Int) -> Unit)? = null,
    onRelease: ((button: Int) -> Unit)? = null,
): Mod = with { it.copy(onPress = onPress, onRelease = onRelease) }

fun Mod.onHover(onHover: (hovered: Boolean) -> Unit): Mod = with { it.copy(onHover = onHover) }

/** Wheel handler (positive = up); return true to consume the event. */
fun Mod.onScroll(onScroll: (dy: Double) -> Boolean): Mod = with { it.copy(onScroll = onScroll) }

/** Like [clickable] but also tells where the pointer was, for controls made of several parts. */
fun Mod.onPointerDown(onPointer: (x: Int, y: Int, button: Int) -> Unit): Mod = with { it.copy(onPointer = onPointer) }

/**
 * Key handler: runs for keys while this node or a descendant has focus and, with [global], also
 * when nothing focused took the key (topmost global handler first). Return true to consume.
 */
fun Mod.onKey(
    global: Boolean = false,
    onKey: (key: Int, modifiers: Int) -> Boolean,
): Mod = with { it.copy(onKey = onKey, keyGlobal = global) }

/**
 * Ctrl+S (Cmd+S) anywhere on the page runs [onSave] while [enabled]; the key is taken either way,
 * so it never reaches Minecraft.
 */
fun Mod.saveShortcut(
    enabled: Boolean,
    onSave: () -> Unit,
): Mod =
    onKey(global = true) { key, modifiers ->
        if (key != Keys.S || modifiers and (Keys.MOD_CONTROL or Keys.MOD_SUPER) == 0) return@onKey false
        if (enabled) onSave()
        true
    }

/** Runs for typed characters (Unicode code points) while this node or a descendant has focus; return true to consume. */
fun Mod.onChar(onChar: (codepoint: Int) -> Boolean): Mod = with { it.copy(onChar = onChar) }

/** Like [onPointerDown] but also gets the modifier bits held (`Keys.MOD_SHIFT`, ...), and drags follow through [onDrag]. */
fun Mod.onMouseDown(onMouseDown: (x: Int, y: Int, button: Int, modifiers: Int) -> Unit): Mod = with { it.copy(onMouseDown = onMouseDown) }

/** The pointer moved (absolute position) while the button pressed on this node is down. */
fun Mod.onDrag(onDrag: (x: Int, y: Int) -> Unit): Mod = with { it.copy(onDrag = onDrag) }

/** The node draws its own focus indication, so the renderer adds no outline when it has focus. */
fun Mod.ownFocusRing(): Mod = with { it.copy(ownFocusRing = true) }

/** Tracks the pointer over this node even without a click or hover handler, so it can draw its own hover look. */
fun Mod.hoverable(): Mod = with { it.copy(hoverable = true) }

/** Lines shown in a tooltip while the pointer rests on the node (it becomes hoverable). */
fun Mod.tooltip(lines: List<String>): Mod = with { it.copy(tooltip = lines, hoverable = true) }

/** Runs on a right-click on this node or anything in it; see [contextMenu] for a menu. */
fun Mod.onContext(onContext: (x: Int, y: Int) -> Unit): Mod = with { it.copy(onContext = onContext) }

/** Marks a list row whose [reveal] parts show only while the pointer or keyboard focus is in it. */
fun Mod.revealScope(): Mod = with { it.copy(revealScope = true) }

/** Shows this node only while its row (see [revealScope]) is in use, or while [keep] says so. Its room stays reserved. */
fun Mod.reveal(keep: () -> Boolean = { false }): Mod = with { it.copy(reveal = keep) }

/** For a canvas that draws its own text: returns the whole text while it is cut off, which a tooltip then shows. */
fun Mod.fullText(fullText: (measurer: TextMeasurer, bounds: Bounds) -> String?): Mod = with { it.copy(fullText = fullText) }

/** Marks a page's bottom action or save bar, which toasts stack above instead of covering. */
fun Mod.keepClear(): Mod = with { it.copy(keepClear = true) }

/** The layout half of a [ModSpec], combined with what the composable itself decides. */
internal fun ModSpec.toStyle(base: NodeStyle): NodeStyle =
    base.copy(
        width = width,
        height = height,
        minWidth = minWidth,
        minHeight = minHeight,
        maxWidth = maxWidth,
        maxHeight = maxHeight,
        padding = padding,
        weight = weight,
        shrink = shrink,
        alignSelf = alignSelf,
        clip = clip,
    )

/** The look and input half of a [ModSpec], written onto a live node. */
internal fun ModSpec.applyTo(node: VNode) {
    node.onClick = onClick
    node.onPress = onPress
    node.onRelease = onRelease
    node.onHoverChange = onHover
    node.onScroll = onScroll
    node.onPointer = onPointer
    node.onKey = onKey
    node.keyGlobal = keyGlobal
    node.onChar = onChar
    node.ownFocusRing = ownFocusRing
    node.onMouseDown = onMouseDown
    node.onDrag = onDrag
    node.hoverable = hoverable
    node.tooltip = tooltip
    node.onContext = onContext
    node.revealScope = revealScope
    node.reveal = reveal
    node.keepClear = keepClear
    if (node is CanvasNode) node.fullText = fullText
    node.hoverColor = hoverBackground
    node.focusable = focusable
    if (node is BoxNode) {
        node.background = background
        node.gradientEnd = backgroundEnd
        node.cornerRadius = radius
        node.borderColor = borderColor
        node.borderWidth = borderWidth
        node.glass = glass
    }
}
