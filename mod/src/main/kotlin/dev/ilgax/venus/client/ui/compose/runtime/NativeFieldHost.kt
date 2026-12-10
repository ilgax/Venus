package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.widget.VenusSearchField
import dev.ilgax.venus.client.ui.widget.VenusTextField
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox

/**
 * Declares a native text box a Compose page owns. [key] is what the page's `TextField(key = ...)`
 * composable refers to. With [search] the box gets the search icon and style.
 */
data class TextFieldSpec(
    val key: String,
    val placeholder: String = "",
    val maxLength: Int = 256,
    val search: Boolean = false,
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
        val editBox: EditBox

        init {
            val forward: (String) -> Unit = { text -> node?.onValueChange?.invoke(text) }
            if (spec.search) {
                val field = VenusSearchField(font, 0, 0, 100, placeholder = spec.placeholder, onQueryChange = forward)
                search = field
                plain = null
                editBox = field.editBox()
            } else {
                val field = VenusTextField(font, 0, 0, 100, placeholder = spec.placeholder)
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
        }
    }
}
