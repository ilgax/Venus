package dev.ilgax.venus.client.ui.compose.editor

import dev.ilgax.venus.client.ui.compose.runtime.Keys

/** Maps key presses onto [CodeEditorState] operations; kept apart from the node so tests can drive it. */
object EditorKeys {
    /** Handles a key press (GLFW [key] and [modifiers]); true when the editor used it, so it goes no further. */
    fun handle(
        state: CodeEditorState,
        key: Int,
        modifiers: Int,
    ): Boolean {
        val shift = modifiers and Keys.MOD_SHIFT != 0
        val ctrl = modifiers and (Keys.MOD_CONTROL or Keys.MOD_SUPER) != 0
        if (ctrl) return control(state, key, shift)
        when (key) {
            Keys.LEFT -> state.moveLeft(shift)
            Keys.RIGHT -> state.moveRight(shift)
            Keys.UP -> state.moveUp(shift)
            Keys.DOWN -> state.moveDown(shift)
            Keys.HOME -> state.home(shift)
            Keys.END -> state.end(shift)
            Keys.PAGE_UP -> state.pageUp(shift)
            Keys.PAGE_DOWN -> state.pageDown(shift)
            Keys.BACKSPACE -> state.backspace()
            Keys.DELETE -> state.delete()
            Keys.TAB -> if (shift) state.backtab() else state.tab()
            else -> if (Keys.isEnter(key)) state.newline() else return false
        }
        return true
    }

    private fun control(
        state: CodeEditorState,
        key: Int,
        shift: Boolean,
    ): Boolean {
        when (key) {
            Keys.A -> state.selectAll()
            Keys.C -> state.copy()
            Keys.X -> state.cut()
            Keys.V -> state.paste()
            Keys.Z -> if (shift) state.redo() else state.undo()
            Keys.Y -> state.redo()
            Keys.LEFT -> state.moveLeft(shift, word = true)
            Keys.RIGHT -> state.moveRight(shift, word = true)
            Keys.HOME -> state.documentStart(shift)
            Keys.END -> state.documentEnd(shift)
            Keys.BACKSPACE -> state.backspace(word = true)
            Keys.DELETE -> state.delete(word = true)
            else -> return false
        }
        return true
    }
}
