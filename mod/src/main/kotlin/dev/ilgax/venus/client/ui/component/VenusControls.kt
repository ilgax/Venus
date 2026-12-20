package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Spring
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.TextRenderUtil
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Per-key hover easing for immediate-mode controls. Pages that draw buttons
 * directly each frame keep one [HoverSet] so every control fades smoothly
 * without a dedicated widget instance.
 */
class HoverSet {
    private val anims = HashMap<String, Animation>()

    fun value(
        key: String,
        hovered: Boolean,
    ): Float {
        val anim = anims.getOrPut(key) { Animation(VenusDimensions.ANIM_HOVER_MS) }
        anim.target = if (hovered) 1f else 0f
        anim.tickFrame()
        return anim.eased()
    }
}

/**
 * Slide state of a [VenusControls.segmented] thumb: its left edge and width spring toward the
 * selected segment, so it glides (and stretches between segments of different widths) instead
 * of jumping. Keep one per control.
 */
class SegmentThumb {
    internal val x = Spring(stiffness = 380f, damping = 30f)
    internal val width = Spring(stiffness = 380f, damping = 30f)
}

/**
 * Immediate-mode controls shared by pages: buttons and segmented pickers that
 * all speak the same visual language as [dev.ilgax.venus.client.ui.widget.VenusButton].
 */
object VenusControls {
    /** The accent bar under a segmented control's chosen label: its height and how far it stays from the thumb's sides. */
    private const val THUMB_BAR_H = 2f
    private const val THUMB_BAR_INSET = 6f

    enum class Style {
        /** Filled gold call-to-action. */
        PRIMARY,

        /** Quiet raised surface — the default. */
        SECONDARY,

        /** Transparent until hovered. */
        GHOST,

        /** Accent border and label that fill on hover: an action repeated on every row of a list. */
        OUTLINE,

        /** Coral-tinted destructive action. */
        DANGER,
    }

    /** A button's fill, border and label colours for [style] at [h] hover (0..1); disabled ones are greyed. */
    fun buttonColors(
        style: Style,
        h: Float,
        enabled: Boolean,
    ): Triple<Int, Int, Int> =
        when {
            !enabled ->
                Triple(VenusDraw.withAlpha(VenusTheme.RAISED, 0.5f), VenusTheme.BORDER, VenusTheme.TEXT_DISABLED)
            style == Style.PRIMARY ->
                Triple(
                    VenusDraw.blendColor(VenusTheme.ACCENT, VenusTheme.LIGHT, 0.18f * h),
                    VenusDraw.blendColor(VenusTheme.ACCENT, VenusTheme.LIGHT, 0.25f * h),
                    VenusTheme.ON_ACCENT,
                )
            style == Style.DANGER ->
                Triple(
                    VenusDraw.blendColor(
                        VenusTheme.DANGER_DIM,
                        VenusDraw.blendColor(VenusTheme.DANGER_DIM, VenusTheme.DANGER, 0.35f),
                        h,
                    ),
                    VenusDraw.blendColor(VenusDraw.blendColor(VenusTheme.BORDER, VenusTheme.DANGER, 0.45f), VenusTheme.DANGER, h),
                    VenusDraw.blendColor(VenusTheme.DANGER, VenusTheme.LIGHT, 0.2f * h),
                )
            style == Style.OUTLINE ->
                Triple(
                    VenusDraw.withAlpha(VenusTheme.ACCENT, h),
                    VenusTheme.ACCENT,
                    VenusDraw.blendColor(VenusTheme.ACCENT, VenusTheme.WINDOW, h),
                )
            style == Style.GHOST ->
                Triple(
                    VenusDraw.withAlpha(VenusTheme.HOVER, h),
                    VenusDraw.withAlpha(VenusTheme.BORDER_BRIGHT, h),
                    VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, h),
                )
            else ->
                Triple(
                    VenusDraw.blendColor(VenusTheme.RAISED, VenusTheme.HOVER, h),
                    VenusDraw.blendColor(VenusTheme.BORDER, VenusTheme.BORDER_BRIGHT, 0.5f + 0.5f * h),
                    VenusTheme.TEXT,
                )
        }

    fun button(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        hover: Float,
        style: Style = Style.SECONDARY,
        enabled: Boolean = true,
        icon: String? = null,
        /** 0..1 while the button is held down: it darkens and its label sinks a pixel. */
        press: Float = 0f,
    ) {
        val r = VenusTheme.RADIUS
        val h = if (enabled) hover else 0f
        val p = if (enabled) press.coerceIn(0f, 1f) else 0f
        val (fill, border, text) = buttonColors(style, h, enabled)
        // Lit from above: the top is a touch lighter than the bottom, and pressing darkens both.
        val pressed = shade(fill, 0x000000, 0.18f * p)
        val top = shade(pressed, 0xFFFFFF, if (style == Style.PRIMARY) 0.10f * (1f - p) else 0.03f * (1f - p))
        VenusDraw.card(g, bounds, top, border, r, fillBottom = pressed)
        if (style == Style.PRIMARY && enabled && !GpuShapes.available()) {
            // Lit top edge for a subtle bevel (the GPU gradient already carries it).
            VenusDraw.rect(g, bounds.x + r, bounds.y + 1, bounds.width - r * 2, 1, VenusDraw.withAlpha(VenusTheme.LIGHT, 0.25f))
        }
        val sink = if (p > 0.5f) 1 else 0
        val iconW = if (icon != null) VenusIcons.SIZE + 5 else 0
        val labelW = font.width(label)
        val total = iconW + labelW
        if (total > bounds.width - 6) {
            VenusDraw.textCentered(g, font, TextRenderUtil.truncate(font, label, bounds.width - 6), bounds.translate(0, sink), text, false)
            return
        }
        val sx = bounds.centerX - total / 2
        if (icon != null) VenusIcons.draw(g, icon, sx, bounds.centerY - VenusIcons.SIZE / 2 + sink, text)
        VenusDraw.text(g, font, label, sx + iconW, bounds.centerY - font.lineHeight / 2 + 1 + sink, text)
    }

    /** A switch's track, border and knob colours at [on] (0 off, 1 on) and [hover]; disabled ones are faded. */
    fun switchColors(
        on: Float,
        hover: Float,
        enabled: Boolean,
    ): Triple<Int, Int, Int> {
        val off = VenusDraw.blendColor(VenusTheme.RAISED, VenusTheme.HOVER, hover)
        val edge = VenusDraw.blendColor(VenusTheme.FIELD_BORDER, VenusTheme.TEXT_MUTED, hover)
        val alpha = if (enabled) 1f else 0.45f
        return Triple(
            VenusDraw.withAlpha(VenusDraw.blendColor(off, VenusTheme.ACCENT, on), alpha),
            VenusDraw.withAlpha(VenusDraw.blendColor(edge, VenusTheme.ACCENT, on), alpha),
            VenusDraw.withAlpha(VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.WINDOW, on), alpha),
        )
    }

    /** An on/off switch filling [bounds]: grey with the knob at the left when off, accent with the knob at the right when on. */
    fun switch(
        g: GuiGraphicsExtractor,
        bounds: Bounds,
        progress: Float,
        hover: Float,
        enabled: Boolean = true,
    ) {
        val on = progress.coerceIn(0f, 1f)
        val (track, border, color) = switchColors(on, hover, enabled)
        val x = bounds.x.toFloat()
        val y = bounds.y.toFloat()
        val w = bounds.width.toFloat()
        val h = bounds.height.toFloat()
        VenusDraw.box(g, x, y, w, h, h / 2f, track, track, border)
        val knob = h - 4f
        VenusDraw.box(g, x + 2f + (w - h) * on, y + 2f, knob, knob, knob / 2f, color, color, 0)
    }

    /** [color] moved toward the RGB [toward] by [t], keeping its own alpha. */
    private fun shade(
        color: Int,
        toward: Int,
        t: Float,
    ): Int = VenusDraw.blendArgb(color, (color and 0xFF000000.toInt()) or (toward and 0xFFFFFF), t)

    /**
     * Segmented control with a sliding thumb. Returns the bounds of each
     * segment so callers can hit-test clicks. [thumb] keeps the slide state.
     */
    fun segmented(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        labels: List<String>,
        selected: Int,
        thumb: SegmentThumb,
        hovers: HoverSet,
        mouseX: Int,
        mouseY: Int,
    ): List<Bounds> {
        val segments = segmentBounds(font, bounds, labels)
        VenusDraw.card(g, bounds, VenusDraw.withAlpha(VenusTheme.BACKGROUND, 0.55f), VenusTheme.BORDER)
        val target = segments.getOrNull(selected)
        if (target != null) {
            thumb.x.target = target.x.toFloat()
            thumb.width.target = target.width.toFloat()
            val x = thumb.x.tick()
            val w = thumb.width.tick()
            // Kept inside the track while the spring overshoots.
            val left = x.coerceIn(bounds.x + 2f, bounds.right - 2f - w)
            VenusDraw.box(
                g,
                left,
                target.y.toFloat(),
                w,
                target.height.toFloat(),
                VenusTheme.RADIUS - 1f,
                VenusTheme.ACTIVE,
                VenusTheme.ACTIVE,
                VenusTheme.BORDER_BRIGHT,
            )
            // The one touch of accent: a thin bar under the chosen label.
            val inset = minOf(THUMB_BAR_INSET, w / 4)
            VenusDraw.box(
                g,
                left + inset,
                target.bottom - THUMB_BAR_H,
                w - inset * 2,
                THUMB_BAR_H,
                1f,
                VenusTheme.ACCENT,
                VenusTheme.ACCENT,
                0,
            )
        }
        labels.forEachIndexed { i, label ->
            val sb = segments[i]
            val h = hovers.value("seg:$label", sb.contains(mouseX, mouseY) && i != selected)
            val color = if (i == selected) VenusTheme.TEXT else VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, h)
            VenusDraw.textCentered(g, font, label, sb, color, false)
        }
        return segments
    }

    fun segmentBounds(
        font: Font,
        bounds: Bounds,
        labels: List<String>,
    ): List<Bounds> = SegmentMath.bounds(bounds, labels.map { font.width(it) })

    fun segmentedWidth(
        font: Font,
        labels: List<String>,
    ): Int = SegmentMath.width(labels.map { font.width(it) })

    /** Section header: eyebrow title with an optional muted caption after it. */
    fun sectionHeader(
        g: GuiGraphicsExtractor,
        font: Font,
        title: String,
        x: Int,
        y: Int,
        caption: String? = null,
        maxWidth: Int = Int.MAX_VALUE,
    ) {
        val w = VenusDraw.eyebrow(g, font, title, x, y, VenusTheme.TEXT_MUTED)
        if (caption != null && w + 10 < maxWidth) {
            VenusDraw.textTruncated(g, font, caption, x + w + 8, y, maxWidth - w - 8, VenusTheme.TEXT_DISABLED)
        }
    }
}
