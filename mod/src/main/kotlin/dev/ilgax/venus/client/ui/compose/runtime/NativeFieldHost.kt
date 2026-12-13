package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusSearchField
import dev.ilgax.venus.client.ui.widget.VenusTextField
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.network.chat.Component

/**
 * Declares a native text box a Compose page owns. [key] is what the page's `TextField(key = ...)`
 * composable refers to. With [search] the box gets the search icon and style. With [prompt] it
 * is a command line: a prompt glyph before the text and an "Enter" hint while there is something to send;
 * [consoleFont] sets its text in the console font. With [multiline] it is Minecraft's multi-line
 * editor instead (a file editor): [maxLength] counts characters and [lineLimit], when above zero,
 * caps the lines.
 */
data class TextFieldSpec(
    val key: String,
    val placeholder: String = "",
    val maxLength: Int = 256,
    val search: Boolean = false,
    val prompt: Boolean = false,
    val consoleFont: Boolean = false,
    val multiline: Boolean = false,
    val lineLimit: Int = 0,
)

/**
 * Owns the Minecraft text boxes for a Compose page. Editing stays with Minecraft's `EditBox`
 * (clipboard, selection, focus); Compose only reserves the space. Every frame [sync] finds the
 * `TextField` node for each declared box, moves the box onto the node's bounds, shows or hides it
 * (see [TextFieldScan]) and copies the Compose value into it when it differs. Typing flows the
 * other way through the node's `onValueChange`.
 *
 * A multi-line editor is placed and shown the same way, but its text is one-way: the Compose
 * value is copied in only when it changes (a different file was opened), never over what was
 * typed, and the typed text is read back with [text].
 *
 * The boxes are created up front, because the screen collects its widgets once when it opens.
 */
class NativeFieldHost(
    specs: List<TextFieldSpec>,
    font: Font,
) {
    private val entries: List<Entry> = specs.map { if (it.multiline) AreaEntry(it) else FieldEntry(it, font) }

    /** The text boxes, in declaration order, for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = entries.map { it.widget }

    /** Places, shows, hides and paints the boxes for the laid-out tree under [root]. */
    fun sync(
        root: VNode,
        area: Bounds,
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val found = TextFieldScan.scan(root, area)
        for (entry in entries) {
            val hit = found[entry.spec.key]
            entry.node = hit?.node
            if (hit == null) entry.detached()
            if (hit == null || !hit.visible) {
                entry.hide()
                hit?.node?.painter = null
                continue
            }
            val node: TextFieldNode = hit.node
            entry.show(node.bounds)
            entry.hint(node.placeholder ?: entry.spec.placeholder)
            entry.sync(node.value)
            node.painter = { entry.paint(graphics, mouseX, mouseY) }
        }
    }

    /** Whether the box named [key] has keyboard focus. */
    fun isFocused(key: String): Boolean = entries.firstOrNull { it.spec.key == key }?.widget?.isFocused == true

    /** Gives the box named [key] keyboard focus, or takes it away. */
    fun setFocused(
        key: String,
        focused: Boolean,
    ) {
        entries.firstOrNull { it.spec.key == key }?.widget?.setFocused(focused)
    }

    /** Takes keyboard focus from every box, for when a Compose node (the code editor) takes it. */
    fun blurAll() {
        entries.forEach { if (it.widget.isFocused) it.widget.setFocused(false) }
    }

    /** What is in the box named [key] right now, or null when there is no such box. */
    fun text(key: String): String? = entries.firstOrNull { it.spec.key == key }?.value

    /** Hides every box, for when the page is left. */
    fun hideAll() {
        entries.forEach {
            it.node?.painter = null
            it.hide()
        }
    }

    /** One declared box: the widget and how it follows its node. */
    private abstract class Entry(
        val spec: TextFieldSpec,
    ) {
        var node: TextFieldNode? = null
        abstract val widget: AbstractWidget
        abstract val value: String

        /** Moves the widget onto [bounds] and makes it visible. */
        abstract fun show(bounds: Bounds)

        /** Brings the widget's text in line with the node's [nodeValue]. */
        abstract fun sync(nodeValue: String)

        abstract fun hide()

        /** Shows [text] as the hint while the box is empty. */
        open fun hint(text: String) {}

        abstract fun paint(
            g: GuiGraphicsExtractor,
            mouseX: Int,
            mouseY: Int,
        )

        /** The node left the tree (not just scrolled out of view). */
        open fun detached() {}
    }

    /** A single-line `EditBox`, with Compose and the box kept equal both ways. */
    private class FieldEntry(
        spec: TextFieldSpec,
        font: Font,
    ) : Entry(spec) {
        private val search: VenusSearchField?
        private val plain: VenusTextField?
        private val labelFont = font
        val editBox: EditBox
        override val widget: AbstractWidget get() = editBox

        init {
            val forward: (String) -> Unit = { text -> node?.onValueChange?.invoke(text) }
            if (spec.search) {
                val field = VenusSearchField(font, 0, 0, 100, placeholder = spec.placeholder, onQueryChange = forward)
                search = field
                plain = null
                editBox = field.editBox()
            } else {
                val textFont = if (spec.consoleFont) UiRuntime.consoleFont() else font
                val field = VenusTextField(textFont, 0, 0, 100, placeholder = spec.placeholder)
                if (spec.prompt) field.leadingInset = PROMPT_INSET
                search = null
                plain = field
                editBox = field.editBox
                editBox.setResponder(forward)
            }
            editBox.setMaxLength(spec.maxLength)
        }

        override val value: String get() = editBox.value

        override fun sync(nodeValue: String) {
            if (editBox.value != nodeValue) setValue(nodeValue)
        }

        private fun setValue(text: String) {
            if (plain != null) plain.setValue(text) else editBox.setValue(text)
        }

        override fun show(bounds: Bounds) {
            if (search != null) search.layout(bounds) else plain?.layout(bounds)
            editBox.setVisible(true)
        }

        override fun hide() {
            if (editBox.isFocused) editBox.setFocused(false)
            editBox.setVisible(false)
        }

        override fun hint(text: String) {
            if (plain != null && plain.placeholder != text) plain.placeholder = text
        }

        override fun paint(
            g: GuiGraphicsExtractor,
            mouseX: Int,
            mouseY: Int,
        ) {
            if (search != null) search.render(g, mouseX, mouseY) else plain?.renderBackground(g, mouseX, mouseY)
            if (spec.prompt) plain?.let { paintPrompt(g, it) }
        }

        private fun paintPrompt(
            g: GuiGraphicsExtractor,
            field: VenusTextField,
        ) {
            val b = field.bounds
            val y = b.centerY - labelFont.lineHeight / 2 + 1
            VenusDraw.text(g, labelFont, "\u203A", b.x + 8, y, if (field.isFocused) VenusTheme.ACCENT else VenusTheme.TEXT_MUTED, false)
            if (field.isFocused && field.value.isNotEmpty() && b.width > HINT_MIN_WIDTH) {
                VenusDraw.textRight(g, labelFont, "Enter \u21B5", b.right - 8, y, VenusTheme.TEXT_DISABLED, false)
            }
        }
    }

    /**
     * Minecraft's multi-line editor. It draws and edits itself; the page only places it and
     * outlines it in the accent colour, brighter while it has focus.
     */
    private class AreaEntry(
        spec: TextFieldSpec,
    ) : Entry(spec) {
        private val area: MultiLineEditBox =
            MultiLineEditBox
                .builder()
                .setPlaceholder(Component.literal(spec.placeholder))
                .setShowBackground(true)
                .setShowDecorations(true)
                .build(UiRuntime.font(), 200, 120, Component.literal(spec.placeholder))
                .apply {
                    setCharacterLimit(spec.maxLength)
                    if (spec.lineLimit > 0) setLineLimit(spec.lineLimit)
                    visible = false
                }
        private var placed: Bounds? = null

        // The last Compose value given to the editor, so typing is never overwritten by it.
        private var pushed: String? = null
        override val widget: AbstractWidget get() = area
        override val value: String get() = area.value

        override fun show(bounds: Bounds) {
            if (placed != bounds) {
                area.setX(bounds.x)
                area.setY(bounds.y)
                area.setWidth(bounds.width)
                area.setHeight(bounds.height)
                placed = bounds
            }
            area.visible = true
        }

        override fun sync(nodeValue: String) {
            if (nodeValue != pushed) {
                area.setValue(nodeValue)
                pushed = nodeValue
            }
        }

        override fun hide() {
            if (area.isFocused) area.setFocused(false)
            area.visible = false
        }

        override fun detached() {
            pushed = null
        }

        override fun paint(
            g: GuiGraphicsExtractor,
            mouseX: Int,
            mouseY: Int,
        ) {
            VenusDraw.roundOutline(
                g,
                area.x - 2,
                area.y - 2,
                area.width + 4,
                area.height + 4,
                VenusDraw.withAlpha(VenusTheme.ACCENT, if (area.isFocused) 0.45f else 0.12f),
                VenusTheme.RADIUS + 2,
            )
        }
    }

    private companion object {
        /** Room left of a command line's text for its prompt glyph. */
        const val PROMPT_INSET = 10

        /** Narrower command lines leave out the Enter hint. */
        const val HINT_MIN_WIDTH = 240
    }
}
