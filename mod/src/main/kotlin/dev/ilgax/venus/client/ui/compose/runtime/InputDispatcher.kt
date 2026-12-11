package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.VNode
import kotlin.math.roundToInt

/**
 * Routes pointer and keyboard input to a laid-out [VNode] tree: hit testing, click dispatch,
 * hover tracking, wheel scrolling and Tab focus cycling. Pure logic over node bounds, so it
 * runs without Minecraft.
 *
 * Hit tests honour clipping: a node that clips (see [VNode.style]) hides every descendant
 * outside its bounds. Scroll offsets need no special handling because layout stores final,
 * already scroll-shifted bounds.
 */
class InputDispatcher(
    private val root: VNode,
) {
    private var hoverTarget: VNode? = null
    private var pressTarget: VNode? = null

    /** Id of the node holding keyboard focus, or [NO_FOCUS]. */
    var focusedId: Int = NO_FOCUS
        private set

    /**
     * Deepest node under the point for which [accepts] is true. Later siblings are on top, so
     * they are tried first; a node is only tried after its children.
     */
    fun hitTest(
        x: Int,
        y: Int,
        accepts: (VNode) -> Boolean,
    ): VNode? = hit(root, x, y, accepts)

    private fun hit(
        node: VNode,
        x: Int,
        y: Int,
        accepts: (VNode) -> Boolean,
    ): VNode? {
        val inside = node.bounds.contains(x, y)
        if (!inside && clips(node)) return null
        val kids = node.children
        for (i in kids.indices.reversed()) {
            hit(kids[i], x, y, accepts)?.let { return it }
        }
        return if (inside && accepts(node)) node else null
    }

    private fun clips(node: VNode): Boolean = node.style.clip || node.style.scrollable

    /** A mouse button went down. Returns true when a node handled it. */
    fun mouseClicked(
        x: Double,
        y: Double,
        button: Int,
    ): Boolean {
        val target = hitTest(x.toInt(), y.toInt()) { it.wantsPointer || it.focusable || it.nativeInput }
        if (target == null) {
            clearFocus()
            return false
        }
        if (target.nativeInput) {
            // A native widget sits over this node; let the click through to it.
            clearFocus()
            return false
        }
        if (target.focusable) requestFocus(target) else clearFocus()
        if (!target.wantsPointer) return target.focusable
        pressTarget = target
        target.onPress?.invoke(button)
        target.onPointer?.invoke(x.toInt(), y.toInt(), button)
        target.onClick?.invoke(button)
        return true
    }

    /** A mouse button came up; the node that received the press is told, wherever the pointer is. */
    fun mouseReleased(
        x: Double,
        y: Double,
        button: Int,
    ): Boolean {
        val target = pressTarget ?: return false
        pressTarget = null
        target.onRelease?.invoke(button)
        return true
    }

    /** The pointer moved to [x] and [y] (or left the tree when [inside] is false). Fires enter/leave. */
    fun mouseMoved(
        x: Int,
        y: Int,
        inside: Boolean = true,
    ) {
        val old = hoverTarget
        val target = if (inside) hitTest(x, y) { it.wantsHover } else null
        if (target != null) {
            target.pointerX = x
            target.pointerY = y
        }
        if (target === old && (old == null || old.root() === root)) return
        if (old != null) {
            old.hovered = false
            old.onHoverChange?.invoke(false)
        }
        hoverTarget = target
        if (target != null) {
            target.hovered = true
            target.onHoverChange?.invoke(true)
        }
    }

    /**
     * Mouse wheel at [x] and [y] ([dy] positive scrolls up). The nearest ancestor of the node under
     * the pointer that handles it wins: a node's own [VNode.onScroll], or a scroll container
     * that has somewhere to scroll. Returns true when something consumed it.
     */
    fun mouseScrolled(
        x: Int,
        y: Int,
        dy: Double,
    ): Boolean {
        var node: VNode? = hitTest(x, y) { true }
        while (node != null) {
            if (node.onScroll?.invoke(dy) == true) return true
            if (node.style.scrollable && node.maxScrollY > 0) {
                val step = node.scrollStep.takeIf { it > 0 } ?: SCROLL_STEP
                val next = (node.scrollY - dy * step).roundToInt().coerceIn(0, node.maxScrollY)
                if (next != node.scrollY) {
                    node.scrollY = next
                    node.onScrollChange?.invoke(next)
                }
                return true
            }
            node = node.parent
        }
        return false
    }

    // ---- Keys ----

    /**
     * A key went down. The focused node and its ancestors see it first (innermost first), then the
     * nodes marked [VNode.keyGlobal], topmost first. Returns true when a handler consumed it.
     */
    fun keyPressed(
        key: Int,
        modifiers: Int = 0,
    ): Boolean {
        var node = if (focusedId == NO_FOCUS) null else findById(root, focusedId)
        while (node != null) {
            if (node.onKey?.invoke(key, modifiers) == true) return true
            node = node.parent
        }
        return globalKey(root, key, modifiers)
    }

    private fun globalKey(
        node: VNode,
        key: Int,
        modifiers: Int,
    ): Boolean {
        val kids = node.children
        for (i in kids.indices.reversed()) if (globalKey(kids[i], key, modifiers)) return true
        return node.keyGlobal && node.onKey?.invoke(key, modifiers) == true
    }

    // ---- Focus ----

    /** Gives [node] keyboard focus (it must be focusable). */
    fun requestFocus(node: VNode) {
        if (!node.focusable || node.id == focusedId) return
        clearFocus()
        node.focused = true
        focusedId = node.id
    }

    fun clearFocus() {
        if (focusedId == NO_FOCUS) return
        findById(root, focusedId)?.focused = false
        focusedId = NO_FOCUS
    }

    /**
     * Moves focus to the next focusable node in tree order (previous when [backwards]), wrapping
     * around. Returns the newly focused node, or null when nothing is focusable.
     */
    fun focusNext(backwards: Boolean = false): VNode? {
        val order = ArrayList<VNode>()
        collectFocusable(root, order)
        if (order.isEmpty()) {
            clearFocus()
            return null
        }
        val current = order.indexOfFirst { it.id == focusedId }
        val next =
            when {
                current < 0 -> if (backwards) order.lastIndex else 0
                backwards -> (current - 1 + order.size) % order.size
                else -> (current + 1) % order.size
            }
        requestFocus(order[next])
        return order[next]
    }

    /** Enter/Space on the focused node: fires its click handler. Returns true if one ran. */
    fun activateFocused(): Boolean {
        val node = findById(root, focusedId) ?: return false
        val click = node.onClick ?: return false
        click(0)
        return true
    }

    private fun collectFocusable(
        node: VNode,
        out: MutableList<VNode>,
    ) {
        if (node.focusable) out.add(node)
        for (c in node.children) collectFocusable(c, out)
    }

    private fun findById(
        node: VNode,
        id: Int,
    ): VNode? {
        if (node.id == id) return node
        for (c in node.children) findById(c, id)?.let { return it }
        return null
    }

    companion object {
        const val NO_FOCUS = -1

        /** Pixels moved per wheel notch. */
        const val SCROLL_STEP = 18
    }
}

/** GLFW key codes the page logic cares about, so it does not need Minecraft's `InputConstants`. */
object Keys {
    const val ESCAPE = 256
    const val ENTER = 257
    const val TAB = 258
    const val KEYPAD_ENTER = 335
    const val UP = 265
    const val DOWN = 264
    const val C = 67

    /** The Control modifier bit in a key event's modifiers. */
    const val MOD_CONTROL = 2

    /** Enter on the main keyboard or the keypad. */
    fun isEnter(key: Int): Boolean = key == ENTER || key == KEYPAD_ENTER
}
