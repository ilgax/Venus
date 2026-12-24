package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Space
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
 *
 * A [pooled] spec declares no box of its own: it stands for every field whose key starts with [key] and a dot,
 * which get boxes as they come on screen (see [BoxPool]).
 */
data class TextFieldSpec(
    val key: String,
    val placeholder: String = "",
    val maxLength: Int = 256,
    val search: Boolean = false,
    val prompt: Boolean = false,
    val consoleFont: Boolean = false,
    val pooled: Boolean = false,
)

/**
 * Owns the Minecraft text boxes for a Compose page. Editing stays with Minecraft's `EditBox`
 * (clipboard, selection, focus); Compose only reserves the space. Every frame [sync] finds the
 * `TextField` node for each declared box, moves the box onto the node's bounds, shows or hides it
 * (see [TextFieldScan]) and copies the Compose value into it when it differs. Typing flows the
 * other way through the node's `onValueChange`.
 *
 * The declared boxes are created up front, because the screen collects its widgets when it opens. A pooled
 * spec's boxes are created as they are first needed; the screen picks those up with [takeNew].
 */
class NativeFieldHost(
    specs: List<TextFieldSpec>,
    font: Font,
) {
    /** The interface font new boxes are made with; [refont] moves it and every box made so far. */
    private var font: Font = font

    private val fixed: List<Entry> = specs.filterNot { it.pooled }.map { FieldEntry(it, font) }
    private val pools: List<Pair<TextFieldSpec, BoxPool<Entry>>> =
        specs.filter { it.pooled }.map { spec ->
            spec to BoxPool<Entry> { FieldEntry(spec, this.font).also { fresh += it.widget } }
        }
    private var fresh = mutableListOf<AbstractWidget>()

    /** The boxes in use: the declared ones and the pooled ones that have a name. */
    private var entries: List<Entry> = fixed

    /** The text boxes, the declared ones in declaration order first, for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = fixed.map { it.widget } + pools.flatMap { (_, pool) -> pool.all.map { it.widget } }

    /**
     * Moves every box, the pooled ones resting in their pools too, onto [ui] (or [console], for a console box)
     * after the text size, GUI scale or face changed. The boxes stay the same widgets, so they keep their text,
     * caret, selection and focus, and the screen has nothing new to add.
     */
    fun refont(
        ui: Font,
        console: Font,
    ) {
        font = ui
        (fixed + pools.flatMap { (_, pool) -> pool.all }).forEach { it.refont(ui, console) }
    }

    /** The boxes made since the last call, for the screen to add; usually none. */
    fun takeNew(): List<AbstractWidget> {
        if (fresh.isEmpty()) return emptyList()
        return fresh.also { fresh = mutableListOf() }
    }

    /** Whether the field named [key] has a box to focus right now. */
    fun has(key: String): Boolean = entries.any { it.key == key }

    /**
     * Places, shows, hides and paints the boxes for the laid-out tree under [root]. Minecraft draws the
     * boxes over the page, so while something has to lie on top of them (a dropdown menu) [still] hides
     * them and their nodes draw a picture of them instead.
     */
    fun sync(
        root: VNode,
        area: Bounds,
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        still: Boolean = false,
    ) {
        val found = TextFieldScan.scan(root, area)
        // A field whose box has gone to another must not go on painting it.
        found.values.forEach { it.node.painter = null }
        if (pools.isNotEmpty()) assign(found)
        hideFree()
        for (entry in entries) {
            val hit = found[entry.key]
            entry.node = hit?.node
            if (hit == null) entry.detached()
            if (hit == null || !hit.visible) {
                // A pooled box scrolled away keeps its focus and takes typing, which scrolls it back; one
                // under a dialog keeps its focus only.
                when {
                    hit == null || !entry.spec.pooled -> entry.hide()
                    hit.covered -> entry.tuck()
                    entry.park(hit.node.value) -> scrollIntoView(hit.node)
                }
                continue
            }
            val node: TextFieldNode = hit.node
            if (still) {
                entry.hide()
                node.painter = { entry.paintStill(graphics) }
                continue
            }
            entry.show(node.bounds)
            entry.hint(node.placeholder ?: entry.spec.placeholder)
            entry.status(node.status)
            entry.error(node.error)
            entry.sync(node.value)
            node.painter = { entry.paint(graphics, mouseX, mouseY) }
        }
    }

    /**
     * Gives the pooled fields on screen their boxes. A box stays with its field while that is visible, or has focus
     * and is still in the tree.
     */
    private fun assign(found: Map<String, TextFieldScan.Found>) {
        var bound = fixed
        for ((spec, pool) in pools) {
            val prefix = spec.key + "."
            val wanted = found.filter { (key, hit) -> hit.visible && key.startsWith(prefix) }.keys
            val new =
                pool.update(
                    wanted,
                    keep = { key, entry -> key in found && entry.widget.isFocused },
                    freed = {
                        it.node = null
                        it.hide()
                    },
                )
            for ((key, entry) in pool.bound()) {
                entry.key = key
                if (key in new) entry.rebind(found.getValue(key).node.value)
            }
            bound = bound + pool.bound().values
        }
        entries = bound
    }

    /** A click at [x], [y]: true when it hit a search box's clear button, which empties the box. */
    fun click(
        x: Double,
        y: Double,
    ): Boolean = entries.any { it.clickClear(x, y) }

    /** Whether the box named [key] has keyboard focus. */
    fun isFocused(key: String): Boolean = entries.firstOrNull { it.key == key }?.widget?.isFocused == true

    /** Gives the box named [key] keyboard focus, or takes it away. */
    fun setFocused(
        key: String,
        focused: Boolean,
    ) {
        entries.firstOrNull { it.key == key }?.widget?.setFocused(focused)
    }

    /** Whether any box has keyboard focus. */
    fun anyFocused(): Boolean = entries.any { it.widget.isFocused }

    /** Whether a box that takes typing has keyboard focus: one on screen, or one scrolled off it. */
    fun typingFocused(): Boolean = entries.any { it.widget.isFocused && it.widget.visible }

    /** The key of the box with keyboard focus, or null. */
    fun focusedKey(): String? = entries.firstOrNull { it.widget.isFocused }?.key

    /** Takes keyboard focus from every box, for when a Compose node (the code editor) takes it. */
    fun blurAll() {
        entries.forEach { if (it.widget.isFocused) it.widget.setFocused(false) }
    }

    /** What is in the box named [key] right now, or null when there is no such box. */
    fun text(key: String): String? = entries.firstOrNull { it.key == key }?.value

    /** Hides every box, for when the page is left. */
    fun hideAll() {
        entries.forEach {
            it.node?.painter = null
            it.hide()
        }
        hideFree()
    }

    /**
     * Keeps the boxes no field has out of sight: the screen makes every widget of a page visible when it
     * activates the page or lays itself out again, and they would show their old text where they last were.
     */
    private fun hideFree() {
        for ((_, pool) in pools) pool.free().forEach { it.hide() }
    }

    /** One declared box: the widget and how it follows its node. */
    private abstract class Entry(
        val spec: TextFieldSpec,
    ) {
        var node: TextFieldNode? = null

        /** The field the box serves: its spec's key, or the pooled field it has been given to. */
        var key: String = spec.key

        /** The box now serves another field, which holds [value]; shows it from its start. */
        open fun rebind(value: String) {}

        /** Hides the box but leaves it its focus. */
        open fun tuck() = hide()

        /**
         * Puts the box, which holds [nodeValue], out of sight and reach while it goes on taking keys. True when
         * its text or caret was changed since the last call.
         */
        open fun park(nodeValue: String): Boolean {
            hide()
            return false
        }

        abstract val widget: AbstractWidget
        abstract val value: String

        /** Moves the widget onto [bounds] and makes it visible. */
        abstract fun show(bounds: Bounds)

        /** Brings the widget's text in line with the node's [nodeValue]. */
        abstract fun sync(nodeValue: String)

        abstract fun hide()

        /** Shows [text] as the hint while the box is empty. */
        open fun hint(text: String) {}

        open fun status(text: String?) {}

        /** Outlines the box in red while what it holds is wrong. */
        open fun error(wrong: Boolean) {}

        open fun clickClear(
            x: Double,
            y: Double,
        ): Boolean = false

        abstract fun paint(
            g: GuiGraphicsExtractor,
            mouseX: Int,
            mouseY: Int,
        )

        /** Draws the box as it looks at rest, while the widget itself is hidden. */
        abstract fun paintStill(g: GuiGraphicsExtractor)

        /** The node left the tree (not just scrolled out of view). */
        open fun detached() {}

        /** Moves the box onto [ui], or [console] when it's a console box. */
        open fun refont(
            ui: Font,
            console: Font,
        ) {}
    }

    /** A single-line `EditBox`, with Compose and the box kept equal both ways. */
    private class FieldEntry(
        spec: TextFieldSpec,
        font: Font,
    ) : Entry(spec) {
        private val search: VenusSearchField?
        private val plain: VenusTextField?
        private var labelFont = font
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

        override fun refont(
            ui: Font,
            console: Font,
        ) {
            labelFont = ui
            if (search != null) search.setFont(ui) else plain?.setFont(if (spec.consoleFont) console else ui)
        }

        /** What a parked box held at the last [park]: text, caret and selection; null while it isn't parked. */
        private var parked: Triple<String, Int, String>? = null

        override fun rebind(value: String) {
            // The node isn't attached yet, so this reports nothing.
            node = null
            setValue(value)
            editBox.moveCursorToStart(false)
        }

        override fun tuck() {
            parked = null
            editBox.setVisible(false)
        }

        override fun park(nodeValue: String): Boolean {
            val changed = parked != null && parked != state()
            sync(nodeValue)
            // Minecraft's EditBox takes input only while visible, so it stays so, far outside the window.
            editBox.setVisible(true)
            editBox.setX(PARKED)
            editBox.setY(PARKED)
            parked = state()
            return changed
        }

        private fun state() = Triple(editBox.value, editBox.cursorPosition, editBox.highlighted)

        override fun sync(nodeValue: String) {
            if (editBox.value != nodeValue) setValue(nodeValue)
        }

        private fun setValue(text: String) {
            if (plain != null) plain.setValue(text) else editBox.setValue(text)
        }

        override fun show(bounds: Bounds) {
            parked = null
            if (search != null) search.layout(bounds) else plain?.layout(bounds)
            editBox.setVisible(true)
        }

        override fun hide() {
            parked = null
            if (editBox.isFocused) editBox.setFocused(false)
            editBox.setVisible(false)
        }

        override fun hint(text: String) {
            if (plain != null && plain.placeholder != text) plain.placeholder = text
        }

        override fun status(text: String?) {
            search?.status = text
        }

        override fun error(wrong: Boolean) {
            plain?.error = wrong
        }

        override fun paintStill(g: GuiGraphicsExtractor) {
            if (search != null) search.renderStill(g) else plain?.renderStill(g)
            if (spec.prompt) plain?.let { paintPrompt(g, it) }
        }

        override fun clickClear(
            x: Double,
            y: Double,
        ): Boolean = editBox.isVisible && parked == null && search?.clickClear(x, y) == true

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

    private companion object {
        /** Room left of a command line's text for its prompt glyph. */
        const val PROMPT_INSET = Space.MD

        /** Where a box scrolled off screen waits: no window reaches this far left or up. */
        const val PARKED = -100_000

        /** Narrower command lines leave out the Enter hint. */
        const val HINT_MIN_WIDTH = 240
    }
}
