package dev.ilgax.venus.client.ui.shell

import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ToastKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToastStackTest {
    private var now = 1_000L
    private val stack = ToastStack { now }

    @Test
    fun `success and info fade after four seconds, errors stay`() {
        stack.show(ToastKind.SUCCESS, "Saved", "Done")
        stack.show(ToastKind.INFO, null, "Note")
        stack.show(ToastKind.DANGER, "Couldn't save", "Disk full")
        now += ToastStack.FADE_MS - 1
        stack.prune()
        assertEquals(3, stack.toasts.size)
        now += 1
        stack.prune()
        assertEquals(listOf("Disk full"), stack.toasts.map { it.message })
        now += 60_000
        stack.prune()
        assertEquals(1, stack.toasts.size)
        assertNull(stack.life(stack.toasts.single()))
    }

    @Test
    fun `at most three show and the oldest goes first`() {
        for (i in 1..5) stack.show(ToastKind.INFO, null, "t$i")
        assertEquals(listOf("t3", "t4", "t5"), stack.toasts.map { it.message })
    }

    @Test
    fun `the same toast again moves to the front instead of stacking`() {
        stack.show(ToastKind.DANGER, "Couldn't", "Disk full")
        stack.show(ToastKind.INFO, null, "Other")
        now += 500
        stack.show(ToastKind.DANGER, "Couldn't", "Disk full")
        assertEquals(listOf("Other", "Disk full"), stack.toasts.map { it.message })
        assertEquals(0L, stack.age(stack.toasts.last()))
    }

    @Test
    fun `retry runs the action and dismisses the toast`() {
        var retried = 0
        stack.show(ToastKind.DANGER, "Couldn't install", "Timed out", action = { retried++ })
        stack.act(stack.toasts.single())
        assertEquals(1, retried)
        assertTrue(stack.toasts.isEmpty())
    }

    @Test
    fun `a toast with an action stays long enough to use it`() {
        stack.show(ToastKind.SUCCESS, null, "Rule off", { }, ToastStack.UNDO)
        now += ToastStack.FADE_MS
        stack.prune()
        assertEquals(1, stack.toasts.size)
        now += ToastStack.ACTION_FADE_MS - ToastStack.FADE_MS
        stack.prune()
        assertTrue(stack.toasts.isEmpty())
    }

    @Test
    fun `life runs down from one`() {
        stack.show(ToastKind.SUCCESS, null, "ok")
        now += ToastStack.FADE_MS / 2
        assertEquals(0.5f, stack.life(stack.toasts.single()))
    }

    @Test
    fun `a long message wraps to a few lines`() {
        val width = { text: String -> text.length * 6 }
        assertEquals(
            listOf("Couldn't remove it:", "the jar is in use"),
            ToastStack.lines("Couldn't remove it: the jar is in use", 120, width),
        )
        val long = ToastStack.lines("one two three four five six seven", 30, width)
        assertEquals(listOf("one", "two", "three four five six seven"), long)
    }

    @Test
    fun `the stack goes above a bar it would cover`() {
        // 1920x1080 at scale 3: a save bar at the bottom right of the panel.
        val bar = Bounds(70, 318, 556, 24)
        assertEquals(312, ToastStack.floor(346, 390, 626, 46, 6, listOf(bar)))
        // A bar that ends left of the toasts, or above them, leaves them where they are.
        assertEquals(346, ToastStack.floor(346, 390, 626, 46, 6, listOf(Bounds(0, 318, 200, 24))))
        assertEquals(346, ToastStack.floor(346, 390, 626, 46, 6, listOf(Bounds(70, 100, 556, 24))))
    }
}
