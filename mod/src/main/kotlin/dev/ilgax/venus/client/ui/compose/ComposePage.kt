package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.node.VenusNodeCanvas
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.CutTextTip
import dev.ilgax.venus.client.ui.compose.runtime.InputDispatcher
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.runtime.NativeFieldHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.compose.ui.LocalCopy
import dev.ilgax.venus.client.ui.compose.ui.LocalMenu
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.VenusPageContract
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * A Venus page whose body is a Compose [content] tree. It sits next to the hand-written pages:
 * the screen treats it like any [VenusPageContract], while a [ComposeHost] recomposes the content,
 * lays it out with the flex engine, and the nodes draw through `VenusDraw`.
 *
 * Text input stays with Minecraft's own `EditBox`: declare the boxes in [fields], put
 * `TextField(key = ...)` where one belongs, and add [widgets] to the screen. The page keeps each
 * box on top of its node. Keys go to [keyPressed], which routes them to the focused node or the
 * tree's key handlers.
 *
 * The page must be [dispose]d when it is thrown away (the page contract has no such hook), or
 * its composition and the global snapshot observer stay registered.
 */
class ComposePage(
    content: @Composable () -> Unit,
    fields: List<TextFieldSpec> = emptyList(),
) : VenusPageContract {
    private val canvas = VenusNodeCanvas()
    private val host = ComposeHost(canvas)
    private val nativeFields = if (fields.isEmpty()) null else NativeFieldHost(fields, UiRuntime.font())
    private var bounds = Bounds(0, 0, 0, 0)
    private var paused = false

    /** The page's dropdown menu: drawn over everything, and first to get clicks and keys while it is open. */
    private val menu = MenuState()

    private val cutText = CutTextTip(host.input)

    /** Bumped when the theme or a font changes, so the content is built again with the new colours and widths. */
    private val contentGeneration = mutableIntStateOf(0)
    private var themeSignature = currentThemeSignature()
    private var fonts = currentFonts()

    init {
        host.setContent {
            CompositionLocalProvider(LocalMenu provides menu, LocalCopy provides ::copy) { key(contentGeneration.intValue) { content() } }
        }
        host.input.modifiersProvider = {
            (if (shiftDown()) Keys.MOD_SHIFT else 0) or (if (controlDown()) Keys.MOD_CONTROL else 0)
        }
        host.input.minHitProvider = { minHitUnits(UiRuntime.guiScale()) }
    }

    /** Where the page's action and save bars are, which toasts must not cover (see `Mod.keepClear`). */
    fun keepClear(): List<Bounds> {
        fun find(node: VNode): List<Bounds> = (if (node.keepClear) listOf(node.bounds) else emptyList()) + node.children.flatMap(::find)
        return if (paused) emptyList() else find(host.root)
    }

    /** The native text boxes, for the screen to add; empty when the page declares none. */
    fun widgets(): List<AbstractWidget> = nativeFields?.widgets().orEmpty()

    /** The text boxes made since the last call (see [NativeFieldHost.takeNew]), for the screen to add. */
    fun takeNewWidgets(): List<AbstractWidget> = nativeFields?.takeNew().orEmpty()

    override fun layout(contentBounds: Bounds) {
        // The menu hangs off a button that is about to move.
        if (contentBounds != bounds) menu.close()
        bounds = contentBounds
        host.setBounds(contentBounds)
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        canvas.begin(g, font)
        val signature = currentThemeSignature()
        val used = currentFonts()
        if (signature != themeSignature || used != fonts) {
            // Composables read theme colours and measure text while composing, and skip when their inputs are
            // unchanged; layout also keeps the sizes of unchanged nodes. So a Dusk/Dawn or colour change, or
            // another font (Venus builds one per GUI scale), rebuilds the content.
            themeSignature = signature
            if (used != fonts) nativeFields?.refont(used.first, used.second)
            fonts = used
            contentGeneration.intValue++
        }
        host.frame(System.nanoTime())
        if (!paused) nativeFields?.sync(host.root, bounds, g, mouseX, mouseY, still = menu.isOpen)
        host.input.mouseMoved(mouseX, mouseY, !paused && !menu.isOpen && bounds.contains(mouseX, mouseY))
        NodeRenderer.draw(host.root, canvas, VenusTheme.ACCENT)
        renderTooltip(mouseX, mouseY)
        menu.draw(canvas, bounds, mouseX, mouseY)
    }

    /**
     * The hovered node's tooltip, or all of a text that is cut off under the pointer, once the pointer has
     * rested there for [TOOLTIP_DELAY_MS].
     */
    private fun renderTooltip(
        mouseX: Int,
        mouseY: Int,
    ) {
        if (paused || menu.isOpen || !bounds.contains(mouseX, mouseY)) {
            cutText.clear()
            return
        }
        val textWidth = (bounds.width - VenusSpacing.SM * 4).coerceIn(1, TOOLTIP_MAX_WIDTH)
        val cut = cutText.lines(canvas, mouseX, mouseY, textWidth, TOOLTIP_DELAY_MS)
        val rested = System.currentTimeMillis() - host.input.hoveredSince >= TOOLTIP_DELAY_MS
        val own =
            host.input.hovered
                ?.tooltip
                ?.takeIf { it.isNotEmpty() && rested }
        val lines = own ?: cut ?: return
        // The same padding the box is drawn with, or it runs past the page's edge.
        val width = lines.maxOf { canvas.width(it) } + VenusSpacing.SM * 2
        val height = lines.size * canvas.lineHeight + VenusSpacing.SM * 2
        // Below and right of the pointer, kept inside the page.
        val x = (mouseX + 8).coerceAtMost(bounds.right - width).coerceAtLeast(bounds.x)
        val below = mouseY + 14
        val y = if (below + height <= bounds.bottom) below else (mouseY - height - 4).coerceAtLeast(bounds.y)
        canvas.tooltip(lines, x, y)
    }

    /**
     * Moves keyboard focus to the next control (previous when [backwards]): buttons and other
     * focusable nodes and the native text boxes, in the order they appear. True when something took it.
     */
    fun cycleFocus(backwards: Boolean): Boolean {
        if (paused) return false
        // A field that hasn't got its box yet (only just scrolled into view) is passed over.
        val order = host.input.focusOrder().filter { it !is TextFieldNode || nativeFields?.has(it.key) == true }
        if (order.isEmpty()) return false
        val current =
            order.indexOfFirst {
                if (it is TextFieldNode) nativeFields?.isFocused(it.key) == true else it.id == host.input.focusedId
            }
        val next =
            when {
                current < 0 -> if (backwards) order.lastIndex else 0
                backwards -> (current - 1 + order.size) % order.size
                else -> (current + 1) % order.size
            }
        val target = order[next]
        nativeFields?.blurAll()
        if (target is TextFieldNode) {
            host.input.clearFocus()
            nativeFields?.setFocused(target.key, true)
        } else {
            host.input.requestFocus(target)
        }
        return true
    }

    /** Enter or Space on a focused control presses it. True when one was pressed. */
    fun activateFocused(): Boolean = !paused && host.input.activateFocused()

    /** Takes keyboard focus off whatever holds it on this page. True when something had it. */
    fun blurFocus(): Boolean {
        val hadNode = hasFocusedNode()
        val hadField = nativeFields?.anyFocused() == true
        host.input.clearFocus()
        nativeFields?.blurAll()
        return hadNode || hadField
    }

    /** Whether one of the page's native text boxes has keyboard focus and takes typing. */
    fun hasFocusedField(): Boolean = nativeFields?.typingFocused() == true

    override fun onEnter() {
        paused = false
    }

    override fun onLeave() {
        paused = true
        menu.close()
        nativeFields?.hideAll()
        host.input.clearFocus()
        host.input.mouseMoved(0, 0, inside = false)
    }

    /** Whether the declared text box named [key] has keyboard focus. */
    fun isFieldFocused(key: String): Boolean = nativeFields?.isFocused(key) == true

    /** The name of the declared text box with keyboard focus, or null. */
    fun focusedFieldKey(): String? = nativeFields?.focusedKey()

    /** What the declared text box named [key] holds right now (it may differ from the Compose value while typing), or null. */
    fun fieldText(key: String): String? = nativeFields?.text(key)

    /** Gives the declared text box named [key] keyboard focus, or takes it away. */
    fun setFieldFocused(
        key: String,
        focused: Boolean,
    ) {
        nativeFields?.setFocused(key, focused)
    }

    /**
     * A key went down, in Minecraft's numbers: it is turned into the [Keys] numbers Compose code
     * uses, then the focused node and the tree's key handlers see it. True when one consumed it.
     */
    fun keyPressed(
        key: Int,
        scanCode: Int,
        modifiers: Int,
    ): Boolean = composeKeyPressed(composeKey(key), composeModifiers(modifiers))

    /** A key already in [Keys] numbers (Escape sent by the screen to close a dialog). True when one consumed it. */
    fun composeKeyPressed(
        key: Int,
        modifiers: Int = 0,
    ): Boolean = host.input.keyPressed(key, modifiers)

    /** Whether a dropdown menu is open; it takes every key and click until it closes. */
    val menuOpen: Boolean get() = menu.isOpen

    /** Closes the dropdown menu, for a click outside the page. */
    fun closeMenu() = menu.close()

    /** A key went down (in Minecraft's numbers) while the dropdown menu is open. */
    fun menuKey(key: Int) = menu.key(composeKey(key))

    /** A character was typed: the focused node (the code editor) takes it. True when one did. */
    fun charTyped(codepoint: Int): Boolean = !paused && (menu.isOpen || host.input.charTyped(codepoint))

    /** Whether a Compose node (the code editor) holds keyboard focus, so typing belongs to it and not to a text box. */
    fun hasFocusedNode(): Boolean = host.input.focusedId != InputDispatcher.NO_FOCUS

    /** The pointer moved with a button held: the node that was pressed (a text selection) follows it. */
    fun mouseDragged(
        mouseX: Double,
        mouseY: Double,
    ): Boolean = host.input.mouseDragged(mouseX, mouseY)

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (menu.isOpen) {
            menu.scroll(scrollY)
            return true
        }
        return bounds.contains(mouseX, mouseY) && host.input.mouseScrolled(mouseX.toInt(), mouseY.toInt(), scrollY)
    }

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (menu.isOpen) {
            menu.click(mouseX.toInt(), mouseY.toInt(), composeButton(button) == COMPOSE_LEFT_BUTTON)
            return true
        }
        if (button == InputConstants.MOUSE_BUTTON_RIGHT &&
            bounds.contains(mouseX, mouseY) &&
            host.input.contextClicked(mouseX.toInt(), mouseY.toInt())
        ) {
            return true
        }
        if (button == 0 && nativeFields?.click(mouseX, mouseY) == true) return true
        val handled = bounds.contains(mouseX, mouseY) && host.input.mouseClicked(mouseX, mouseY, composeButton(button))
        // A click that put focus on a Compose node takes it from the native text boxes, and the other way round.
        if (hasFocusedNode()) nativeFields?.blurAll()
        return handled
    }

    override fun mouseReleased(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = host.input.mouseReleased(mouseX, mouseY, composeButton(button))

    /**
     * Minecraft's button number turned into the Compose one: Compose code treats 0 as the left
     * button, but Minecraft's left button is [InputConstants.MOUSE_BUTTON_LEFT], which is not 0
     * under SDL. Other buttons move out of the way so none of them reads as left.
     */
    private fun composeButton(button: Int): Int =
        if (button == InputConstants.MOUSE_BUTTON_LEFT) COMPOSE_LEFT_BUTTON else COMPOSE_OTHER_BUTTONS + button

    /** Whether [dispose] has run, for tests. */
    internal val isDisposedForTest: Boolean get() = host.isDisposed

    /** Stops recomposition and drops the node tree. The page is unusable afterwards. */
    fun dispose() {
        host.dispose()
    }
}

/** [MIN_HIT_PIXELS] in GUI units at [guiScale], rounded up. */
internal fun minHitUnits(guiScale: Int): Int = (MIN_HIT_PIXELS + guiScale - 1) / guiScale

/** The least a control reacts to in screen pixels, so none gets too small to hit at scale 1. */
private const val MIN_HIT_PIXELS = 12

/** Whether either Shift key is held, for clicks that extend a selection. */
private fun shiftDown(): Boolean =
    InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) ||
        InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)

private fun controlDown(): Boolean =
    InputConstants.isKeyDown(InputConstants.KEY_LCONTROL) ||
        InputConstants.isKeyDown(InputConstants.KEY_RCONTROL)

/** How long the pointer rests on a control before its tooltip shows. */
private const val TOOLTIP_DELAY_MS = 450L

/** The widest line of a tooltip showing a text that was cut off. */
private const val TOOLTIP_MAX_WIDTH = 260

private fun copy(text: String) {
    Minecraft.getInstance().keyboardHandler.setClipboard(text)
}

/** The left button as Compose code sees it. */
private const val COMPOSE_LEFT_BUTTON = 0

/** Added to every other Minecraft button so it never reads as the Compose left button. */
private const val COMPOSE_OTHER_BUTTONS = 100

/**
 * Minecraft's key numbers (SDL scancodes in 26.3) mapped to the [Keys] numbers Compose code uses.
 * Keys not listed are moved out of the way by [COMPOSE_OTHER_KEYS] so none reads as a Compose key.
 */
private val composeKeyTable: Map<Int, Int> =
    mapOf(
        InputConstants.KEY_ESCAPE to Keys.ESCAPE,
        InputConstants.KEY_RETURN to Keys.ENTER,
        InputConstants.KEY_NUMPADENTER to Keys.KEYPAD_ENTER,
        InputConstants.KEY_TAB to Keys.TAB,
        InputConstants.KEY_UP to Keys.UP,
        InputConstants.KEY_DOWN to Keys.DOWN,
        InputConstants.KEY_LEFT to Keys.LEFT,
        InputConstants.KEY_RIGHT to Keys.RIGHT,
        InputConstants.KEY_HOME to Keys.HOME,
        InputConstants.KEY_END to Keys.END,
        InputConstants.KEY_PAGEUP to Keys.PAGE_UP,
        InputConstants.KEY_PAGEDOWN to Keys.PAGE_DOWN,
        InputConstants.KEY_BACKSPACE to Keys.BACKSPACE,
        InputConstants.KEY_DELETE to Keys.DELETE,
        InputConstants.KEY_A to Keys.A,
        InputConstants.KEY_SPACE to Keys.SPACE,
        InputConstants.KEY_S to Keys.S,
        InputConstants.KEY_R to Keys.R,
        InputConstants.KEY_C to Keys.C,
        InputConstants.KEY_V to Keys.V,
        InputConstants.KEY_X to Keys.X,
        InputConstants.KEY_Y to Keys.Y,
        InputConstants.KEY_Z to Keys.Z,
    )

/** Added to every Minecraft key that has no [Keys] name. */
private const val COMPOSE_OTHER_KEYS = 100_000

internal fun composeKey(key: Int): Int = composeKeyTable[key] ?: (COMPOSE_OTHER_KEYS + key)

/** Minecraft's modifier bits turned into the [Keys] ones. */
private fun composeModifiers(modifiers: Int): Int {
    var out = 0
    if (modifiers and InputConstants.MOD_SHIFT != 0) out = out or Keys.MOD_SHIFT
    if (modifiers and InputConstants.MOD_CONTROL != 0) out = out or Keys.MOD_CONTROL
    return out
}

/** The fonts pages measure with; each is one object for as long as its glyph widths stay the same. */
private fun currentFonts(): Pair<Font, Font> = UiRuntime.font() to UiRuntime.consoleFont()

/** A fingerprint of the theme tokens composables read, which changes whenever the theme does. */
private fun currentThemeSignature(): Int =
    listOf(
        VenusTheme.BACKGROUND,
        VenusTheme.WINDOW,
        VenusTheme.TOP_BAR,
        VenusTheme.SIDEBAR,
        VenusTheme.SURFACE,
        VenusTheme.RAISED,
        VenusTheme.HOVER,
        VenusTheme.ACTIVE,
        VenusTheme.BORDER,
        VenusTheme.ACCENT,
        VenusTheme.ACCENT_2,
        VenusTheme.TEXT,
        VenusTheme.TEXT_MUTED,
        VenusTheme.SUCCESS,
        VenusTheme.WARNING,
        VenusTheme.DANGER,
        VenusTheme.RADIUS,
    ).hashCode()
