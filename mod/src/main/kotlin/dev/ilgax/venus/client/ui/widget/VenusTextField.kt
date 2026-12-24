package dev.ilgax.venus.client.ui.widget

import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component

/**
 * Venus-styled text field wrapping Minecraft's native [EditBox]. Preserves all
 * native behavior: clipboard shortcuts, selection, cursor movement, Unicode,
 * and focus handling. We do NOT rebuild text editing from scratch.
 *
 * The [EditBox] is added to the screen as a renderable widget; this class
 * styles its background/border to match the Venus theme and delegates all
 * input to the native implementation.
 */
class VenusTextField(
    font: Font,
    x: Int = 0,
    y: Int = 0,
    width: Int,
    height: Int = VenusDimensions.INPUT_HEIGHT,
    placeholder: String = "",
) {
    val editBox: EditBox =
        EditBox(font, x, y, width, height, Component.literal(placeholder)).apply {
            setMaxLength(256)
            setBordered(false)
            setSuggestion(null)
            setTextColor(VenusTheme.TEXT)
            setTextColorUneditable(VenusTheme.TEXT_MUTED)
            setTextShadow(false)
        }

    var bounds: Bounds = Bounds(x, y, width, height)
        private set

    /** The font the box draws and measures its text with; see [setFont]. */
    var font: Font = font
        private set

    /**
     * Moves the box onto [newFont], after the text size, GUI scale or face changed. The box stays the same
     * widget, so its text, caret, selection and focus stay; only the glyphs and their widths change.
     */
    fun setFont(newFont: Font) {
        if (newFont === font) return
        font = newFont
        EditBoxFont.set(editBox, newFont)
        layout(bounds)
        // Scrolls the text again for the new glyph widths; the selection's other end is left where it was.
        editBox.setCursorPosition(editBox.cursorPosition)
    }

    /** Extra left padding reserved for a leading glyph (e.g. search icon). */
    var leadingInset: Int = 0

    /** Extra right padding kept clear of text, for a trailing count or button. */
    var trailingInset: Int = 0

    private val hover = Animation(VenusDimensions.ANIM_HOVER_MS)
    private val focus = Animation(VenusDimensions.ANIM_HOVER_MS)

    // Drawn in renderBackground, clipped to the box and only while it's empty. EditBox's own
    // suggestion would trail the typed text and spill past the box, so it stays off.
    var placeholder: String = placeholder

    /** Whether what the box holds is wrong; it is outlined in red. */
    var error: Boolean = false

    val value: String get() = editBox.value

    val isFocused: Boolean get() = editBox.isFocused

    fun layout(b: Bounds) {
        bounds = b
        editBox.setX(b.x + INSET + leadingInset)
        // An unbordered EditBox draws its text at getY(); match the baseline the
        // rest of the panel's labels (and the console prompt) use.
        editBox.setY(textBaseline())
        editBox.setWidth((b.width - INSET * 2 - leadingInset - trailingInset).coerceAtLeast(1))
        editBox.setHeight(font.lineHeight + 2)
    }

    fun editBox(): EditBox = editBox

    fun setVisible(v: Boolean) {
        editBox.setVisible(v)
    }

    fun setFocused(v: Boolean) {
        editBox.setFocused(v)
    }

    fun setValue(v: String) {
        editBox.setValue(v)
        // EditBox leaves the cursor at the end, which scrolls a long value so only its
        // tail shows; when the field isn't being edited, show the start instead.
        if (!editBox.isFocused) editBox.moveCursorToStart(false)
    }

    fun moveCursorToEnd(select: Boolean = false) {
        editBox.moveCursorToEnd(select)
    }

    fun clear() {
        editBox.setValue("")
    }

    /**
     * Draw the Venus background/border behind the native EditBox. The EditBox
     * itself is rendered by the screen's renderable list; this draws the frame.
     */
    fun renderBackground(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (!editBox.isVisible) return
        val hovered = bounds.contains(mouseX, mouseY)
        hover.target = if (hovered) 1f else 0f
        hover.tickFrame()
        focus.target = if (isFocused) 1f else 0f
        focus.tickFrame()
        val f = focus.eased()
        val h = hover.eased()
        val r = VenusTheme.RADIUS
        val glow = if (error) VenusTheme.DANGER else VenusTheme.ACCENT
        if (f > 0f) {
            if (GpuShapes.available()) {
                // A soft accent glow fades in around the field while it has focus.
                val (x, y, w, fh) = bounds
                GpuShapes.shadow(
                    g,
                    x.toFloat(),
                    y.toFloat(),
                    w.toFloat(),
                    fh.toFloat(),
                    r.toFloat(),
                    VenusDraw.withAlpha(
                        glow,
                        0.3f * f,
                    ),
                    4f,
                    cutout = true,
                )
            } else {
                VenusDraw.roundOutline(
                    g,
                    bounds.x - 2,
                    bounds.y - 2,
                    bounds.width + 4,
                    bounds.height + 4,
                    VenusDraw.withAlpha(glow, 0.22f * f),
                    r + 2,
                )
            }
        }
        val idle = VenusDraw.blendColor(VenusTheme.FIELD_BORDER, VenusTheme.TEXT_MUTED, h)
        VenusDraw.card(
            g,
            bounds,
            VenusDraw.blendColor(VenusTheme.SURFACE, VenusTheme.RAISED, 0.35f + 0.25f * h),
            if (error) VenusTheme.DANGER else VenusDraw.blendColor(idle, VenusTheme.ACCENT, f * 0.85f),
            r,
        )
        if (value.isEmpty() && placeholder.isNotEmpty()) drawContents(g, placeholder, VenusTheme.TEXT_DISABLED)
    }

    /** Draws the box at rest with its text, for while the native EditBox is hidden under a menu. */
    fun renderStill(g: GuiGraphicsExtractor) {
        VenusDraw.card(
            g,
            bounds,
            VenusDraw.blendColor(VenusTheme.SURFACE, VenusTheme.RAISED, 0.35f),
            if (error) VenusTheme.DANGER else VenusTheme.FIELD_BORDER,
            VenusTheme.RADIUS,
        )
        if (value.isEmpty()) {
            drawContents(g, placeholder, VenusTheme.TEXT_DISABLED)
        } else {
            drawContents(g, value, VenusTheme.TEXT)
        }
    }

    private fun drawContents(
        g: GuiGraphicsExtractor,
        text: String,
        color: Int,
    ) {
        if (text.isEmpty()) return
        val room = bounds.width - INSET * 2 - leadingInset - trailingInset
        VenusDraw.textTruncated(g, font, text, bounds.x + INSET + leadingInset, textBaseline(), room, color, false)
    }

    private fun textBaseline(): Int = bounds.centerY - font.lineHeight / 2 + 1

    private companion object {
        const val INSET = Space.SM
    }
}

/**
 * Search field — a [VenusTextField] with a leading search glyph and live
 * query callback. Pure filter logic lives in [SearchFilter] for unit testing.
 */
class VenusSearchField(
    font: Font,
    x: Int = 0,
    y: Int = 0,
    width: Int,
    height: Int = VenusDimensions.INPUT_HEIGHT,
    placeholder: String = "Search...",
    private val onQueryChange: (String) -> Unit = {},
) {
    private val textField = VenusTextField(font, x, y, width, height, placeholder)
    private val font: Font get() = textField.font

    /** Moves the box onto [newFont]; see [VenusTextField.setFont]. */
    fun setFont(newFont: Font) {
        textField.setFont(newFont)
        layout(textField.bounds)
    }

    /** How many results the query found ("12 found"); shown at the right end while there is a query. */
    var status: String? = null

    val bounds: Bounds get() = textField.bounds
    val query: String get() = textField.value
    var placeholder: String
        get() = textField.placeholder
        set(value) {
            textField.placeholder = value
        }
    val isFocused: Boolean get() = textField.isFocused

    init {
        textField.leadingInset = VenusIcons.SIZE + 4
        textField.editBox.setResponder { onQueryChange(it) }
    }

    fun layout(b: Bounds) {
        textField.trailingInset = trailingWidth()
        textField.layout(b)
    }

    /** Room the count and the clear button take at the right end; none while the box is empty. */
    private fun trailingWidth(): Int {
        if (query.isEmpty()) return 0
        val count = status?.let { font.width(it) + COUNT_GAP } ?: 0
        return CLEAR_SIZE + COUNT_GAP + count
    }

    /** Where the clear button sits, inside the box's right end. */
    fun clearBounds(): Bounds {
        val b = textField.bounds
        return Bounds(b.right - CLEAR_SIZE - CLEAR_PAD, b.y, CLEAR_SIZE, b.height)
    }

    /** Empties the box when [x], [y] is on its clear button; true when it was. */
    fun clickClear(
        x: Double,
        y: Double,
    ): Boolean {
        if (query.isEmpty() || !clearBounds().contains(x, y)) return false
        textField.clear()
        textField.setFocused(true)
        return true
    }

    fun editBox(): EditBox = textField.editBox

    fun setVisible(v: Boolean) {
        textField.setVisible(v)
    }

    fun setFocused(v: Boolean) {
        textField.setFocused(v)
    }

    fun render(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        textField.renderBackground(g, mouseX, mouseY)
        drawDetails(g, mouseX, mouseY)
    }

    /** Draws the box at rest with its text, for while the native EditBox is hidden under a menu. */
    fun renderStill(g: GuiGraphicsExtractor) {
        textField.renderStill(g)
        drawDetails(g, OFF_SCREEN, OFF_SCREEN)
    }

    /** The search glyph, and while there is a query its count and the clear button. */
    private fun drawDetails(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val color = if (isFocused) VenusTheme.ACCENT else VenusTheme.TEXT_MUTED
        VenusIcons.draw(g, "search", textField.bounds.x + 6, textField.bounds.centerY - VenusIcons.SIZE / 2, color)
        if (query.isEmpty()) return
        val clear = clearBounds()
        val hovered = clear.contains(mouseX, mouseY)
        val y = clear.centerY - font.lineHeight / 2 + 1
        VenusDraw.text(
            g,
            font,
            "×",
            clear.x + (clear.width - font.width("×")) / 2,
            y,
            if (hovered) VenusTheme.TEXT else VenusTheme.TEXT_MUTED,
        )
        status?.let { VenusDraw.text(g, font, it, clear.x - COUNT_GAP - font.width(it), y, VenusTheme.TEXT_DISABLED) }
    }

    private companion object {
        const val CLEAR_SIZE = 12
        const val CLEAR_PAD = 4
        const val COUNT_GAP = 6

        /** A pointer position nothing is under. */
        const val OFF_SCREEN = -1000
    }
}

/**
 * Pure search/filter logic — unit-testable without Minecraft.
 */
object SearchFilter {
    fun <T> apply(
        items: List<T>,
        query: String,
        extractor: (T) -> String,
    ): List<T> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return items
        return items.filter { extractor(it).lowercase().contains(q) }
    }

    fun matches(
        text: String,
        query: String,
    ): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return text.lowercase().contains(q)
    }
}
