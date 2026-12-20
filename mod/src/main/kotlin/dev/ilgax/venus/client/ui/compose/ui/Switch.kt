package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme

private const val LEFT_BUTTON = 0

/** Size of a switch's track. */
const val SWITCH_W = 26
val SWITCH_H: Int get() = 14 + VenusDimensions.GROW / 2

/** Width a switch adds to its label: the track and the gap between them. */
const val SWITCH_LABEL_ROOM = SWITCH_W + Space.SM

/** Names a [Switch] in the node tree, for layout and for tests to find it by. */
data class SwitchKey(
    val on: Boolean,
    val label: String? = null,
)

/**
 * An on/off setting. [onToggle] gets the value a click (or Enter) asks for; the switch itself follows [on].
 * A [label] is drawn at its right and can be clicked too. While [busy] (its request is waiting for the
 * server) it dims and ignores clicks; then a [result] that failed outlines it for a moment.
 */
@Composable
fun Switch(
    on: Boolean,
    onToggle: (Boolean) -> Unit,
    mod: Mod = Mod,
    label: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    busy: Boolean = false,
    result: ActionResult? = null,
) {
    val fade = remember { HoverFade() }
    // It starts where it stands instead of sliding there when the page opens.
    val slide = remember { Animation(VenusDimensions.ANIM_HOVER_MS).apply { setImmediate(if (on) 1f else 0f) } }
    val live = enabled && !busy
    val clickable = if (live) mod.clickable { if (it == LEFT_BUTTON) onToggle(!on) }.focusable().ownFocusRing() else mod
    val withTip = if (!enabled && disabledReason != null) clickable.tooltip(listOf(disabledReason)) else clickable
    Canvas(
        mod = withTip.hoverable(),
        layoutKey = SwitchKey(on, label),
        measureWidth = { if (label == null) SWITCH_W else SWITCH_LABEL_ROOM + it.width(label) },
        measureHeight = { SWITCH_H },
        onDraw = { scope ->
            val b = scope.bounds
            val canvas = scope.canvas
            val hover = fade.update(scope.hovered && live)
            slide.target = if (on) 1f else 0f
            slide.tickFrame()
            val y = b.y + (b.height - SWITCH_H) / 2
            canvas.switch(b.x, y, SWITCH_W, SWITCH_H, slide.eased(), hover, live)
            if (label != null) {
                val color = if (on) VenusTheme.TEXT else Colors.blend(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, hover)
                canvas.text(
                    label,
                    b.x + SWITCH_LABEL_ROOM,
                    b.y + (b.height - canvas.lineHeight) / 2 + 1,
                    color,
                    b.width - SWITCH_LABEL_ROOM,
                )
            }
            val failed = !busy && result != null && !result.ok && result.flash() != null
            if (scope.focused || failed) {
                val ring = if (failed) VenusTheme.DANGER else VenusTheme.ACCENT
                canvas.box(b.x - 2, y - 2, SWITCH_W + 4, SWITCH_H + 4, SWITCH_H / 2 + 2, 0, 0, ring)
            }
        },
    )
}
