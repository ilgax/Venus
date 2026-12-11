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

/**
 * Declares a native text box a Compose page owns. [key] is what the page's `TextField(key = ...)`
 * composable refers to. With [search] the box gets the search icon and style. With [prompt] it
 * is a command line: a prompt glyph before the text and an "Enter" hint while there is something to send;
 * [consoleFont] sets its text in the console font.
 */
data class TextFieldSpec(
    val key: String,
    val placeholder: String = "",
    val maxLength: Int = 256,
    val search: Boolean = false,
    val prompt: Boolean = false,
    val consoleFont: Boolean = false,
)

/**
 * Owns the Minecraft text boxes for a Compose page. Editing stays with Minecraft's `EditBox`
 * (clipboard, selection, focus); Compose only reserves the space. Every frame [sync] finds the
 * `TextField` node for each declared box, moves the box onto the node's bounds, shows or hides it
 * (see [TextFieldScan]) and copies the Compose value into it when it differs. Typing flows the
 * other way through the node's `onValueChange`.
 *
 * The boxes are created up front, because the screen collects its widgets once when it opens.
 */
class NativeFieldHost(
    specs: List<TextFieldSpec>,
    font: Font,
) {
    private val entries = specs.map { Entry(it, font) }

    /** The text boxes, in declaration order, for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = entries.map { it.editBox }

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
            if (hit == null || !hit.visible) {
                entry.hide()
                hit?.node?.painter = null
                continue
            }
            val node: TextFieldNode = hit.node
            entry.show(node.bounds)
            if (entry.value != node.value) entry.setValue(node.value)
            node.painter = { entry.paint(graphics, mouseX, mouseY) }
        }
    }

    /** Whether the box named [key] has keyboard focus. */
    fun isFocused(key: String): Boolean = entries.firstOrNull { it.spec.key == key }?.editBox?.isFocused == true

    /** Gives the box named [key] keyboard focus, or takes it away. */
    fun setFocused(
        key: String,
        focused: Boolean,
    ) {
        entries.firstOrNull { it.spec.key == key }?.editBox?.setFocused(focused)
    }

    /** Hides every box, for when the page is left. */
    fun hideAll() {
        entries.forEach {
            it.node?.painter = null
            it.hide()
        }
    }

    private class Entry(
        val spec: TextFieldSpec,
        font: Font,
    ) {
        var node: TextFieldNode? = null
        private val search: VenusSearchField?
        private val plain: VenusTextField?
        private val labelFont = font
        val editBox: EditBox

        init {
            val forward: (String) -> Unit = { text -> node?.onValueChange?.invoke(text) }
            if (spec.search) {
                val field = VenusSearchField(font, 0, 0, 100, placeholder = spec.placeholder, onQueryChange = forward)
                search = field
                plain = null
                editBox = field.editBox()
            } else {
                val field =
                    VenusTextField(if (spec.consoleFont) UiRuntime.consoleFont() else font, 0, 0, 100, placeholder = spec.placeholder)
                if (spec.prompt) field.leadingInset = PROMPT_INSET
                search = null
                plain = field
                editBox = field.editBox
                editBox.setResponder(forward)
            }
            editBox.setMaxLength(spec.maxLength)
        }

        val value: String get() = editBox.value

        fun setValue(text: String) {
            if (plain != null) plain.setValue(text) else editBox.setValue(text)
        }

        fun show(bounds: Bounds) {
            if (search != null) search.layout(bounds) else plain?.layout(bounds)
            editBox.setVisible(true)
        }

        fun hide() {
            if (editBox.isFocused) editBox.setFocused(false)
            editBox.setVisible(false)
        }

        fun paint(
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

    private companion object {
        /** Room left of a command line's text for its prompt glyph. */
        const val PROMPT_INSET = 10

        /** Narrower command lines leave out the Enter hint. */
        const val HINT_MIN_WIDTH = 240
    }
}
