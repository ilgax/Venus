package dev.ilgax.venus.client.ui.module

import dev.ilgax.venus.client.ui.component.VenusPopup
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.profile.UiModuleInstance
import dev.ilgax.venus.client.ui.profile.UiModuleSettings
import dev.ilgax.venus.client.ui.profile.UiModuleStyle
import dev.ilgax.venus.client.ui.profile.UiModuleType
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Floating panel that shows a metric's history graph above the main window,
 * opened by clicking a metric card. The graph itself is a bare
 * [StatGraphModule]; [VenusPopup] adds the frame, header and close button.
 */
class MetricHistoryPopup(
    title: String,
    private val primary: String,
    private val secondary: String?,
) : VenusPopup(title) {
    private val graph =
        StatGraphModule(
            UiModuleInstance(
                id = "history_popup:$primary",
                type = UiModuleType.STAT_GRAPH,
                title = title,
                settings = UiModuleSettings(primary, secondary),
                // Transparent, untitled card: the popup frame provides the chrome.
                style = UiModuleStyle(showTitle = false, backgroundOverride = 0, borderOverride = 0, padding = 0),
            ),
        )

    override fun open() = graph.onActivate()

    override fun size(
        maxWidth: Int,
        maxHeight: Int,
    ): Pair<Int, Int> = minOf(MAX_WIDTH, maxWidth) to minOf(MAX_HEIGHT, maxHeight)

    override fun layout(bounds: Bounds) {
        super.layout(bounds)
        graph.layout(body())
    }

    override fun headerDetail(): String =
        when {
            secondary == null -> formatMetric(primary)
            isPair(primary, secondary) -> "${formatMetric(primary)} of ${formatMetric(secondary)}"
            else -> "${formatMetric(primary)} ${metricLabel(primary)} · ${formatMetric(secondary)} ${metricLabel(secondary)}"
        }

    override fun renderBody(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) = graph.render(g, font, mouseX, mouseY, partialTick)

    private companion object {
        const val MAX_WIDTH = 560
        const val MAX_HEIGHT = 280
    }
}
