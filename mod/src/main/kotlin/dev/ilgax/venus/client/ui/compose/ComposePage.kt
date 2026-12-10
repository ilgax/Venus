package dev.ilgax.venus.client.ui.compose

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.VenusNodeCanvas
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.VenusPageContract
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * A Venus page whose body is a Compose [content] tree. It sits next to the hand-written pages:
 * the screen treats it like any [VenusPageContract], while a [ComposeHost] recomposes the content,
 * lays it out with the flex engine, and the nodes draw through `VenusDraw`.
 *
 * The page must be [dispose]d when it is thrown away (the page contract has no such hook), or
 * its composition and the global snapshot observer stay registered.
 */
class ComposePage(
    content: @Composable () -> Unit,
) : VenusPageContract {
    private val canvas = VenusNodeCanvas()
    private val host = ComposeHost(canvas)
    private var bounds = Bounds(0, 0, 0, 0)
    private var paused = false

    init {
        host.setContent(content)
    }

    override fun layout(contentBounds: Bounds) {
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
        host.frame(System.nanoTime())
        host.input.mouseMoved(mouseX, mouseY, !paused && bounds.contains(mouseX, mouseY))
        NodeRenderer.draw(host.root, canvas, VenusTheme.ACCENT)
    }

    override fun onEnter() {
        paused = false
    }

    override fun onLeave() {
        paused = true
        host.input.mouseMoved(0, 0, inside = false)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean = bounds.contains(mouseX, mouseY) && host.input.mouseScrolled(mouseX.toInt(), mouseY.toInt(), scrollY)

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = bounds.contains(mouseX, mouseY) && host.input.mouseClicked(mouseX, mouseY, button)

    override fun mouseReleased(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = host.input.mouseReleased(mouseX, mouseY, button)

    /** Stops recomposition and drops the node tree. The page is unusable afterwards. */
    fun dispose() {
        host.dispose()
    }
}
