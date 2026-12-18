package dev.ilgax.venus.client.ui.shell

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
        const val FADE_MS = 4000L
        const val ACTION_FADE_MS = 8000L
        const val RETRY = "Retry"
        const val UNDO = "Undo"
    }
}
