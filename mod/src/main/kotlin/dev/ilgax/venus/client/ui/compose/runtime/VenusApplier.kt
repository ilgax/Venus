package dev.ilgax.venus.client.ui.compose.runtime

import androidx.compose.runtime.AbstractApplier
import dev.ilgax.venus.client.ui.compose.node.VNode

/**
 * Applies the Compose runtime's tree edits to [VNode]s. Nodes are attached bottom-up (a node is
 * fully built before it joins its parent), so [insertTopDown] does nothing. Every edit marks the
 * affected parent dirty through [VNode], which is how layout learns it has work to do.
 */
class VenusApplier(
    root: VNode,
) : AbstractApplier<VNode>(root) {
    override fun insertTopDown(
        index: Int,
        instance: VNode,
    ) {
        // Built bottom-up: see insertBottomUp.
    }

    override fun insertBottomUp(
        index: Int,
        instance: VNode,
    ) {
        current.insertChild(index, instance)
    }

    override fun remove(
        index: Int,
        count: Int,
    ) {
        current.removeChildren(index, count)
    }

    override fun move(
        from: Int,
        to: Int,
        count: Int,
    ) {
        current.moveChildren(from, to, count)
    }

    override fun onClear() {
        root.clearChildren()
    }
}
