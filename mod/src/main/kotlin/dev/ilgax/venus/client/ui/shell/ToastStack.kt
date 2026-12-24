package dev.ilgax.venus.client.ui.shell

import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ToastKind

/**
 * The toasts in the panel's bottom-right corner, oldest first. Up to [MAX] show at once; a new one
 * pushes the oldest out. Success, info and warnings fade after [FADE_MS]; errors stay until they
 * are dismissed, and may offer a retry. A toast with an action (Retry, Undo) stays [ACTION_FADE_MS]
 * so there is time to use it. Showing a toast that is already up moves it to the front
 * and restarts its time instead of stacking a copy.
 */
class ToastStack(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    class Toast(
        val kind: ToastKind,
        val title: String?,
        val message: String,
        val action: (() -> Unit)?,
        val actionLabel: String,
        val createdAt: Long,
    ) {
        /** How long it shows before fading, unless it is an error. */
        val lifetime: Long get() = if (action != null) ACTION_FADE_MS else FADE_MS

        /** Errors wait for the reader; everything else fades on its own. */
        val sticky: Boolean get() = kind == ToastKind.DANGER

        internal fun sameAs(other: Toast): Boolean = kind == other.kind && title == other.title && message == other.message
    }

    private val items = ArrayList<Toast>()

    /** The toasts showing now, oldest first. */
    val toasts: List<Toast> get() = items

    fun show(
        kind: ToastKind,
        title: String?,
        message: String,
        action: (() -> Unit)? = null,
        actionLabel: String = RETRY,
    ) {
        val toast = Toast(kind, title, message, action, actionLabel, clock())
        items.removeAll { it.sameAs(toast) }
        items += toast
        while (items.size > MAX) items.removeAt(0)
    }

    fun dismiss(toast: Toast) {
        items.remove(toast)
    }

    /** Runs [toast]'s action (Retry, Undo), if it has one, and takes it away. */
    fun act(toast: Toast) {
        items.remove(toast)
        toast.action?.invoke()
    }

    /** Drops the toasts whose time is up. Call once per frame. */
    fun prune() {
        val now = clock()
        items.removeAll { !it.sticky && now - it.createdAt >= it.lifetime }
    }

    /** How long [toast] has been up, in milliseconds. */
    fun age(toast: Toast): Long = clock() - toast.createdAt

    /** The share of [toast]'s time still left, 1 to 0, or null for an error, which waits to be dismissed. */
    fun life(toast: Toast): Float? = if (toast.sticky) null else (1f - age(toast).toFloat() / toast.lifetime).coerceIn(0f, 1f)

    companion object {
        const val MAX = 3

        /** The most lines of a message a toast shows before cutting it off. */
        const val MAX_LINES = 3
        const val FADE_MS = 4000L
        const val ACTION_FADE_MS = 8000L
        const val RETRY = "Retry"
        const val UNDO = "Undo"

        /**
         * [message] broken into at most [MAX_LINES] lines no wider than [width]; what is left over stays on
         * the last one, which the drawing then cuts off.
         */
        fun lines(
            message: String,
            width: Int,
            widthOf: (String) -> Int,
        ): List<String> {
            val lines = mutableListOf<String>()
            for (word in message.split(' ')) {
                val joined = lines.lastOrNull()?.let { "$it $word" }
                if (joined != null && (lines.size == MAX_LINES || widthOf(joined) <= width)) {
                    lines[lines.lastIndex] = joined
                } else {
                    lines += word
                }
            }
            return lines
        }

        /**
         * Where the stack's bottom edge goes: [bottom], raised [gap] above any of [bars] that a stack [height]
         * tall between [left] and [right] would cover.
         */
        fun floor(
            bottom: Int,
            left: Int,
            right: Int,
            height: Int,
            gap: Int,
            bars: List<Bounds>,
        ): Int =
            bars.sortedByDescending { it.bottom }.fold(bottom) { floor, bar ->
                val covered = bar.x < right && bar.right > left && bar.y < floor && bar.bottom > floor - height
                if (covered) bar.y - gap else floor
            }
    }
}
