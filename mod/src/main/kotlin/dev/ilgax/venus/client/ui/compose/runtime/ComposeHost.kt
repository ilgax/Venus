package dev.ilgax.venus.client.ui.compose.runtime

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import dev.ilgax.venus.client.ui.compose.layout.FlexLayout
import dev.ilgax.venus.client.ui.compose.node.RootNode
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.core.Bounds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext

/**
 * Runs a Compose composition with no threads of its own. Everything the runtime schedules
 * (recomposition, effects, `delay` wake-ups) lands in a queue that [frame] drains on the
 * caller's thread, which for Venus is Minecraft's render thread. Nothing recomposes or
 * mutates the node tree outside [frame] and [setContent].
 *
 * A frame does, in order: publish pending state writes, let the recomposer see them, deliver the
 * frame clock tick (recomposition + node edits happen here), drain follow-up work, and relayout
 * if any node is dirty. State that layout itself writes is settled with up to two more passes. Tests drive it with fake nanoseconds, so it is fully deterministic.
 */
class ComposeHost(
    private val measurer: TextMeasurer,
) {
    /** Top of the node tree; the composition's content becomes its children. */
    val root = RootNode()

    /** Hit testing, hover, scroll and focus for the tree. */
    val input = InputDispatcher(root)

    private val dispatcher = DrainableDispatcher()
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(dispatcher + clock + Job())
    private val recomposer = Recomposer(scope.coroutineContext)
    private val composition = Composition(VenusApplier(root), recomposer)

    @Volatile
    private var writesPending = false
    private val writeObserver = Snapshot.registerGlobalWriteObserver { writesPending = true }

    private var area = Bounds(0, 0, 0, 0)
    private var disposed = false

    /** Whether [dispose] has run. */
    val isDisposed: Boolean get() = disposed

    init {
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        dispatcher.drain()
    }

    /** Replaces the content; the first composition happens synchronously. */
    fun setContent(content: @Composable () -> Unit) {
        check(!disposed) { "ComposeHost is disposed" }
        composition.setContent(content)
        dispatcher.drain()
    }

    /** Sets the rectangle the tree is laid out into and schedules a relayout. */
    fun setBounds(bounds: Bounds) {
        if (bounds == area) return
        area = bounds
        root.markLayoutDirty()
    }

    /**
     * Advances one frame at [nanos] (any monotonic clock): recomposes what changed and, when
     * the tree changed shape, lays it out again. Returns true if a layout ran.
     */
    fun frame(nanos: Long): Boolean {
        if (disposed) return false
        var laidOut = false
        var passes = 0
        do {
            settle(nanos)
            laidOut = layoutIfNeeded() || laidOut
            passes++
            // Layout can write state (a list learning its viewport height); recompose and lay out
            // again at once so that does not show a frame late, but never spin.
        } while ((writesPending || recomposer.hasPendingWork) && passes < MAX_PASSES)
        return laidOut
    }

    private fun settle(nanos: Long) {
        var rounds = 0
        do {
            if (writesPending) {
                writesPending = false
                Snapshot.sendApplyNotifications()
            }
            dispatcher.drain()
            if (clock.hasAwaiters) clock.sendFrame(nanos)
            dispatcher.drain()
            rounds++
            // Effects may write state again; settle that within the same frame, but never spin.
        } while ((writesPending || recomposer.hasPendingWork) && rounds < MAX_ROUNDS)
    }

    /** Runs layout now when something changed. Returns true if it did. */
    fun layoutIfNeeded(): Boolean {
        if (!root.layoutDirty) return false
        FlexLayout.layout(root, area, measurer)
        return true
    }

    /** Stops the composition and releases every callback; the host cannot be used afterwards. */
    fun dispose() {
        if (disposed) return
        disposed = true
        composition.dispose()
        recomposer.cancel()
        scope.cancel()
        writeObserver.dispose()
        dispatcher.drain()
        root.clearChildren()
    }

    /**
     * A dispatcher that only queues. Work may be posted from any thread (a `delay` timer
     * resumes on its own), but it only runs when [drain] is called by the host.
     */
    private class DrainableDispatcher : CoroutineDispatcher() {
        private val queue = ConcurrentLinkedQueue<Runnable>()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            queue.add(block)
        }

        fun drain() {
            while (true) queue.poll()?.run() ?: return
        }
    }

    private companion object {
        const val MAX_ROUNDS = 8
        const val MAX_PASSES = 3
    }
}
