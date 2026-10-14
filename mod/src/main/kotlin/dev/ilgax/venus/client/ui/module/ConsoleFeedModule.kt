package dev.ilgax.venus.client.ui.module

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.component.VenusConsoleLine
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.profile.UiModuleInstance
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Small live console for the dashboard: the newest log lines that fit,
 * bottom-aligned like a terminal. Clicking it opens the full Console page.
 */
class ConsoleFeedModule(
    instance: UiModuleInstance,
    private val onOpenConsole: (() -> Unit)? = null,
) : BaseUiModule(instance) {
    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || onOpenConsole == null || !bounds.contains(mouseX, mouseY)) return false
        onOpenConsole.invoke()
        return true
    }

    override fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val live = SessionState.sessionActive
        val inner =
            surface(graphics, font, mouseX, mouseY) { right, y ->
                if (live) {
                    val label = "Live"
                    VenusDraw.text(graphics, font, label, right - font.width(label), y, VenusTheme.TEXT_MUTED)
                    VenusDraw.pulseDot(
                        graphics,
                        right - font.width(label) - 7,
                        y + font.lineHeight / 2 - 1,
                        VenusTheme.SUCCESS,
                        Motion.phase(1600f),
                        2,
                    )
                }
            }
        val lines = SessionState.consoleLines
        if (lines.isEmpty()) {
            val message = if (live) "Waiting for logs..." else "Authenticate to view console"
            VenusDraw.textCentered(graphics, font, message, inner, VenusTheme.TEXT_MUTED, false)
            return
        }
        val lineH = font.lineHeight + 2
        val count = (inner.height / lineH).coerceAtLeast(1)
        val shown = lines.takeLast(count)
        // Bottom-align so the newest line always sits on the card's last row.
        val top = inner.bottom - shown.size * lineH
        ScissorStack.with(graphics, inner) {
            shown.forEachIndexed { i, raw ->
                val parsed = ConsoleLineParser.parse(raw)
                VenusConsoleLine(
                    bounds = Bounds(inner.x - 2, top + i * lineH, inner.width + 4, lineH),
                    // No timestamps on the dashboard card; the full Console page keeps them.
                    timestamp = "",
                    level = parsed.level,
                    text = parsed.text,
                    logger = parsed.logger,
                    message = parsed.message,
                ).render(graphics, UiRuntime.consoleFont())
            }
        }
    }
}
