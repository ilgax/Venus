package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.Direction
import dev.ilgax.venus.client.ui.compose.node.DrawScope
import dev.ilgax.venus.client.ui.compose.node.ImageFit
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.node.NodeCanvas
import dev.ilgax.venus.client.ui.compose.node.TextAlign
import dev.ilgax.venus.client.ui.compose.node.eyebrowWidth
import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.Spring
import dev.ilgax.venus.client.ui.core.TypeScale
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The left mouse button, the only one controls react to. */
private const val LEFT_BUTTON = 0

/** Height of a segmented control, as on the classic pages. */
private val SEGMENT_HEIGHT: Int get() = 22 + VenusDimensions.GROW

/** The accent bar under a segmented control's chosen label: its height and how far it stays from the thumb's sides. */
private const val THUMB_BAR_H = 2
private const val THUMB_BAR_INSET = 6

/** Eases a 0..1 hover amount toward the pointer, like `HoverSet` does for the classic pages. */
internal class HoverFade {
    private val animation = Animation(VenusDimensions.ANIM_HOVER_MS)

    /** Moves one frame toward hovered (1) or not (0) and returns the eased amount. */
    fun update(hovered: Boolean): Float {
        animation.target = if (hovered) 1f else 0f
        animation.tickFrame()
        return animation.eased()
    }
}

/**
 * A Venus button in one of the [ButtonStyle] looks. Disabled buttons draw dimmed and ignore
 * clicks. Its natural size is the label plus [horizontalPadding] each side; set a size in `mod` to
 * override it. [hoverEffect] turns the hover glow off without dimming the button; [outline], when
 * not zero, draws a border of that colour over it (a toggle that is switched on).
 *
 * While [busy] (its request is waiting for the server) it shows a spinner in place of its label
 * and ignores clicks; then a [result] for it flashes a ✓ or ✗ for a moment. Its size never changes.
 * A [shortcut] ("Ctrl+S") is shown in a tooltip while the pointer rests on it.
 */
@Composable
fun Button(
    label: String,
    onClick: () -> Unit,
    mod: Mod = Mod,
    style: ButtonStyle = ButtonStyle.Secondary,
    enabled: Boolean = true,
    icon: String? = null,
    horizontalPadding: Int = 14,
    hoverEffect: Boolean = enabled,
    outline: Int = 0,
    busy: Boolean = false,
    result: ActionResult? = null,
    shortcut: String? = null,
    disabledReason: String? = null,
) {
    val fade = remember { HoverFade() }
    val live = enabled && !busy
    val clickable = if (live) mod.clickable { if (it == LEFT_BUTTON) onClick() }.focusable().ownFocusRing() else mod
    // A greyed-out button says why it can't be used; a live one names its shortcut.
    val tip =
        when {
            !enabled && disabledReason != null -> disabledReason
            live && shortcut != null -> "$label · $shortcut"
            else -> null
        }
    val withTip = if (tip != null) clickable.tooltip(listOf(tip)) else clickable
    Canvas(
        mod = withTip.hoverable(),
        // A busy button keys its layout as "...", the label it showed before spinners, so it reads the same to tests.
        layoutKey = (if (busy) "..." else label) to icon,
        measureWidth = { it.width(label) + (if (icon != null) NodeCanvas.ICON_SIZE + 5 else 0) + horizontalPadding * 2 },
        measureHeight = { VenusDimensions.BUTTON_HEIGHT },
        onDraw = { scope ->
            val b = scope.bounds
            val hover = fade.update(scope.hovered && hoverEffect && live)
            val flash = if (busy) null else result?.flash()
            when {
                busy -> scope.canvas.busyButton(b.x, b.y, b.width, b.height, style)
                result != null && flash != null -> scope.canvas.resultButton(b.x, b.y, b.width, b.height, label, result.ok, flash, style)
                else -> scope.canvas.button(b.x, b.y, b.width, b.height, label, hover, style, enabled, icon)
            }
            if (outline != 0) scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, 0, 0, outline)
            if (scope.focused) scope.canvas.box(b.x - 1, b.y - 1, b.width + 2, b.height + 2, VenusTheme.RADIUS + 1, 0, 0, VenusTheme.ACCENT)
        },
    )
}

/** Slide, hover and hit state of one segmented control. */
internal class SegmentedState {
    /** Where the segments were drawn last, for hit testing clicks. */
    var segments: List<Bounds> = emptyList()
        private set

    /** The segment held down while the control previews its choices, or -1. */
    var held = -1

    private val thumbX = Spring(stiffness = 380f, damping = 30f)
    private val thumbWidth = Spring(stiffness = 380f, damping = 30f)
    private var hovers: List<Animation> = emptyList()

    fun draw(
        scope: DrawScope,
        labels: List<String>,
        selected: Int,
    ) {
        val canvas = scope.canvas
        val b = scope.bounds
        val segs = SegmentMath.bounds(b, labels.map { canvas.width(it) })
        segments = segs
        if (hovers.size != labels.size) hovers = labels.map { Animation(VenusDimensions.ANIM_HOVER_MS) }
        canvas.box(
            b.x,
            b.y,
            b.width,
            b.height,
            VenusTheme.RADIUS,
            Colors.withAlpha(VenusTheme.BACKGROUND, 0.55f),
            border = VenusTheme.BORDER,
        )
        val target = segs.getOrNull(selected)
        if (target != null) {
            thumbX.target = target.x.toFloat()
            thumbWidth.target = target.width.toFloat()
            val w = thumbWidth.tick()
            // Kept inside the track while the spring overshoots.
            val x = thumbX.tick().coerceIn(b.x + 2f, (b.right - 2f - w).coerceAtLeast(b.x + 2f))
            canvas.box(
                x.roundToInt(),
                target.y,
                w.roundToInt(),
                target.height,
                VenusTheme.RADIUS - 1,
                VenusTheme.ACTIVE,
                border = VenusTheme.BORDER_BRIGHT,
            )
            // The one touch of accent: a thin bar under the chosen label.
            val barInset = minOf(THUMB_BAR_INSET, w.roundToInt() / 4)
            canvas.box(
                x.roundToInt() + barInset,
                target.bottom - THUMB_BAR_H,
                w.roundToInt() - barInset * 2,
                THUMB_BAR_H,
                1,
                VenusTheme.ACCENT,
            )
        }
        labels.forEachIndexed { i, label ->
            val seg = segs[i]
            val anim = hovers[i]
            anim.target = if (scope.hovered && i != selected && seg.contains(scope.pointerX, scope.pointerY)) 1f else 0f
            anim.tickFrame()
            val color = if (i == selected) VenusTheme.TEXT else Colors.blend(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, anim.eased())
            val shown = minOf(canvas.width(label), seg.width)
            canvas.text(label, seg.x + (seg.width - shown) / 2, seg.y + (seg.height - canvas.lineHeight) / 2 + 1, color, seg.width)
        }
    }
}

/**
 * A row of labelled options with a thumb that glides to the chosen one. Its natural width fits the
 * labels; give it less (a [shrink]able child of a row, say) and the segments tighten.
 */
@Composable
fun SegmentedControl(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    mod: Mod = Mod,
    /**
     * Makes the control preview: pressing and dragging calls this with the option under the pointer,
     * and only letting go selects it. Null means nothing is previewed: let go, or dragged off the control.
     */
    onPreview: ((Int?) -> Unit)? = null,
) {
    val state = remember { SegmentedState() }
    val pointer =
        if (onPreview == null) {
            mod
                .onPointerDown { x, y, button ->
                    if (button == LEFT_BUTTON) {
                        val index = state.segments.indexOfFirst { it.contains(x, y) }
                        if (index >= 0) onSelect(index)
                    }
                }.hoverable()
        } else {
            val hold = { x: Int, y: Int ->
                state.held = state.segments.indexOfFirst { x in it.x until it.right && y in it.y - DRAG_SLACK until it.bottom + DRAG_SLACK }
                onPreview(state.held.takeIf { it >= 0 })
            }
            mod
                .onMouseDown { x, y, button, _ -> if (button == LEFT_BUTTON) hold(x, y) }
                .onDrag { x, y -> hold(x, y) }
                .pointer(
                    onRelease = {
                        val index = state.held
                        state.held = -1
                        onPreview(null)
                        if (index >= 0) onSelect(index)
                    },
                ).hoverable()
        }
    Canvas(
        mod = pointer,
        layoutKey = labels,
        measureWidth = { measurer -> SegmentMath.width(labels.map { measurer.width(it) }) },
        measureHeight = { SEGMENT_HEIGHT },
        onDraw = { state.draw(it, labels, if (state.held >= 0) state.held else selected) },
    )
}

/** How far above or below a previewing control the pointer may stray before the preview is called off. */
private const val DRAG_SLACK = 24

/**
 * A rounded frame with [content] inside. Cards on a page are flat with a border; a [floating] one
 * (a dialog or popup over the page) casts a shadow and gets the glass top edge.
 */
@Composable
fun Card(
    mod: Mod = Mod,
    fill: Int = VenusTheme.SURFACE,
    border: Int = VenusTheme.BORDER,
    floating: Boolean = false,
    gap: Int = 0,
    justify: Justify = Justify.Start,
    align: Align = Align.Start,
    content: @Composable () -> Unit,
) {
    Canvas(
        mod = mod,
        gap = gap,
        justify = justify,
        align = align,
        onDraw = { scope ->
            val b = scope.bounds
            if (floating) {
                scope.canvas.shadow(
                    b.x,
                    b.y,
                    b.width,
                    b.height,
                    spread = 14,
                    strength = 0.6f,
                    color = VenusTheme.SHADE,
                    radius = VenusTheme.RADIUS,
                    offsetY = 4,
                )
                scope.canvas.glassCard(b.x, b.y, b.width, b.height, fill, border, VenusTheme.RADIUS)
            } else {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, fill, fill, border)
            }
        },
        content = content,
    )
}

/**
 * A small label-and-value box, as on a player's profile. A [meter] (0..1) draws a thin bar along
 * the bottom in [meterColor].
 */
@Composable
fun Tile(
    label: String,
    value: String,
    mod: Mod = Mod,
    meter: Float? = null,
    meterColor: Int = VenusTheme.ACCENT,
) {
    Canvas(
        mod = mod.padding(left = TILE_PAD_X, top = TILE_PAD_TOP, right = TILE_PAD_X, bottom = TILE_PAD_BOTTOM),
        gap = Space.XXS,
        onDraw = { scope ->
            val b = scope.bounds
            val fill = Colors.withAlpha(VenusTheme.RAISED, 0.6f)
            scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, fill, fill, VenusTheme.BORDER)
            if (meter != null) scope.canvas.progress(b.x + TILE_PAD_X, b.bottom - 4, b.width - TILE_PAD_X * 2, 2, meter, meterColor)
        },
    ) {
        Eyebrow(label, VenusTheme.TEXT_DISABLED)
        Text(value)
    }
}

private const val TILE_PAD_X = Space.SM
private const val TILE_PAD_TOP = Space.SM
private const val TILE_PAD_BOTTOM = Space.SM

/** Small spaced-out uppercase label, for section and tile headings. */
@Composable
fun Eyebrow(
    text: String,
    color: Int = VenusTheme.TEXT_MUTED,
    mod: Mod = Mod,
) {
    Canvas(
        mod = mod,
        layoutKey = text,
        measureWidth = { it.eyebrowWidth(text) },
        measureHeight = { it.lineHeight },
        onDraw = { scope -> scope.canvas.eyebrow(text, scope.inner.x, scope.inner.y, color) },
    )
}

/** A title: page and card headings, names and headline numbers, at [TypeScale.TITLE]. */
@Composable
fun Title(
    text: String,
    color: Int = VenusTheme.TEXT,
    mod: Mod = Mod,
) = ScaledText(text, TypeScale.TITLE, color, mod)

/** Text drawn larger by [scale]; prefer [Title], which keeps to the type scale. */
@Composable
fun ScaledText(
    text: String,
    scale: Float,
    color: Int = VenusTheme.TEXT,
    mod: Mod = Mod,
) {
    Canvas(
        mod = mod,
        layoutKey = text to scale,
        measureWidth = { ceil(it.width(text) * scale).toInt() },
        measureHeight = { ceil(it.lineHeight * scale).toInt() },
        onDraw = { scope -> scope.canvas.scaledText(text, scope.inner.x, scope.inner.y, scale, color) },
    )
}

/**
 * A status shown in a button's place ("Installed" where others rows have "Install"): the same
 * size and corners as a [Button], tinted with [color], and not clickable. Set its size in `mod`
 * to match the buttons around it.
 */
@Composable
fun StatusButton(
    label: String,
    color: Int,
    mod: Mod = Mod,
    horizontalPadding: Int = 14,
) {
    Canvas(
        mod = mod,
        layoutKey = label,
        measureWidth = { it.width(label) + horizontalPadding * 2 },
        measureHeight = { VenusDimensions.BUTTON_HEIGHT },
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            canvas.box(
                b.x,
                b.y,
                b.width,
                b.height,
                VenusTheme.RADIUS,
                Colors.withAlpha(color, 0.16f),
                border = Colors.withAlpha(color, 0.55f),
            )
            val textWidth = canvas.width(label)
            val textX = b.x + (b.width - textWidth) / 2
            val textY = b.y + (b.height - canvas.lineHeight) / 2 + 1
            canvas.text(label, textX, textY, color, b.width)
        },
    )
}

/** A pill-shaped tag tinted with [color]. */
@Composable
fun Chip(
    label: String,
    color: Int,
    mod: Mod = Mod,
) {
    Canvas(
        mod = mod,
        layoutKey = label,
        measureWidth = { it.width(label) + CHIP_PAD * 2 },
        measureHeight = { it.lineHeight + 5 },
        onDraw = { scope -> scope.canvas.chip(label, scope.bounds.x, scope.bounds.y, color) },
    )
}

private const val CHIP_PAD = Space.SM

/** A one pixel line that fades out at both ends, inside the padding in `mod`; give it a width. */
@Composable
fun Separator(mod: Mod = Mod) {
    Canvas(
        mod = mod,
        measureHeight = { 1 },
        onDraw = { scope -> scope.canvas.separator(scope.inner.x, scope.inner.y, scope.inner.width) },
    )
}

/** A player's avatar: their skin's face (a colour tile until it loads or without one), or a plain square when [showHeads] is off; [shadow] lifts it off the card. */
@Composable
fun PlayerHead(
    uuid: String,
    showHeads: Boolean,
    size: Int = VenusDimensions.PLAYER_HEAD_SIZE,
    shadow: Boolean = false,
    mod: Mod = Mod,
) {
    Canvas(
        mod = mod.size(size, size),
        onDraw = { scope ->
            val b = scope.bounds
            if (shadow) {
                scope.canvas.shadow(
                    b.x,
                    b.y,
                    size,
                    size,
                    spread = 5,
                    strength = 0.4f,
                    color = VenusTheme.SHADE,
                    radius = 8,
                    offsetY = 2,
                )
            }
            scope.canvas.playerHead(b.x, b.y, size, uuid, showHeads)
        },
    )
}

/**
 * One line of the player list; clicking it runs [onClick]. [onPick] sees the click's modifier keys
 * first and returns true when it took the click as a selection gesture (Ctrl/Shift-click).
 */
@Composable
fun PlayerRow(
    name: String,
    uuid: String,
    online: Boolean,
    operator: Boolean,
    showHeads: Boolean,
    onClick: () -> Unit,
    mod: Mod = Mod,
    selected: Boolean = false,
    /** What the right of the row says, with the exact time in [statusTip] on hover. */
    status: String = if (online) "Online" else "Offline",
    statusTip: String? = null,
    onPick: (modifiers: Int) -> Boolean = { false },
) {
    Canvas(
        mod =
            mod
                .padding(Space.SM, 0, Space.SM, 0)
                .onMouseDown { _, _, button, modifiers -> if (button == LEFT_BUTTON && !onPick(modifiers)) onClick() }
                .hoverable(),
        direction = Direction.Row,
        gap = Space.SM,
        align = Align.Center,
        onDraw = { scope ->
            val b = scope.bounds.inset(0, 1)
            if (selected) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.ACTIVE)
                scope.canvas.box(b.x + 1, b.y + 4, 2, b.height - 8, 1, VenusTheme.ACCENT)
            } else if (scope.hoveredWithin) {
                scope.canvas.box(b.x, b.y, b.width, b.height, VenusTheme.RADIUS, VenusTheme.HOVER)
            }
        },
    ) {
        PlayerHead(uuid, showHeads)
        Text(name, Mod.weight(1f), if (online) VenusTheme.TEXT else VenusTheme.TEXT_MUTED)
        if (operator) Chip("OP", VenusTheme.TEXT_MUTED)
        // A shared width keeps the OP chips of most rows in one column.
        val base = Mod.minWidth(PLAYER_STATUS_W)
        Text(
            status,
            if (statusTip != null) base.tooltip(listOf(statusTip)) else base,
            if (online) VenusTheme.SUCCESS else VenusTheme.TEXT_DISABLED,
            TextAlign.End,
        )
    }
}

/** The least room a player row's status takes. */
private const val PLAYER_STATUS_W = 84

/**
 * An image from a URL (an addon's icon or gallery picture) filling its box, which `mod` must size.
 * It loads in the background; until it is ready, and when there is no [url], [placeholder] draws
 * in its place.
 */
@Composable
fun RemoteImage(
    url: String?,
    mod: Mod = Mod,
    radius: Int = 0,
    fit: ImageFit = ImageFit.Cover,
    placeholder: (DrawScope) -> Unit = {},
) {
    Canvas(
        mod = mod,
        onDraw = { scope ->
            val b = scope.bounds
            if (!scope.canvas.remoteImage(url, b.x, b.y, b.width, b.height, radius, fit)) placeholder(scope)
        },
    )
}

/**
 * Centered icon, message and optional subtext for an area with nothing to show; it fills what it is
 * given. With an [action] it also offers the one button that fixes the emptiness.
 */
@Composable
fun EmptyState(
    message: String,
    mod: Mod = Mod,
    icon: String = "dot",
    subtext: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    if (action != null && onAction != null) {
        // The message block sits just above the one button that fixes the emptiness, centred together.
        Column(mod, gap = Space.MD, justify = Justify.Center, align = Align.Center) {
            Canvas(
                mod = Mod.fillWidth(),
                measureHeight = {
                    NodeCanvas.ICON_SIZE + EMPTY_GLYPH_ROOM + it.lineHeight +
                        (if (subtext != null) (it.lineHeight + 2) * 2 + 2 else 0)
                },
                onDraw = { scope ->
                    val b = scope.bounds
                    scope.canvas.emptyState(b.x, b.y, b.width, b.height, icon, message, subtext)
                },
            )
            Button(action, onAction, style = ButtonStyle.Primary)
        }
        return
    }
    Canvas(
        mod = mod,
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.emptyState(b.x, b.y, b.width, b.height, icon, message, subtext)
        },
    )
}

/** Room the empty state's glyph and its halo take above the message. */
private const val EMPTY_GLYPH_ROOM = 26

/** A thin horizontal bar that fills [progress] (0 to 1) of its width in [color]; give it a width and a height. */
@Composable
fun ProgressBar(
    progress: Float,
    mod: Mod = Mod,
    color: Int = VenusTheme.ACCENT,
) {
    Canvas(
        mod = mod,
        measureHeight = { PROGRESS_HEIGHT },
        onDraw = { scope ->
            val b = scope.bounds
            scope.canvas.progress(b.x, b.y, b.width, b.height, progress, color)
        },
    )
}

private const val PROGRESS_HEIGHT = 4

/** A short status line in muted text, such as "Steve whitelisted." after an add. */
@Composable
fun Notice(
    text: String,
    mod: Mod = Mod,
) {
    Text(text, mod, VenusTheme.TEXT_MUTED)
}
