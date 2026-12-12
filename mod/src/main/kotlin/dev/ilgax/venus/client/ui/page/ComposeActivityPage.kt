package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.ActivityServices
import dev.ilgax.venus.client.ui.page.activity.ActivityContent
import dev.ilgax.venus.client.ui.page.activity.ActivityFields
import dev.ilgax.venus.client.ui.page.activity.ActivityModel
import dev.ilgax.venus.client.ui.page.activity.ActivityPageState
import dev.ilgax.venus.client.ui.page.activity.ActivitySession
import dev.ilgax.venus.client.ui.page.activity.ActivityUiSnapshot
import dev.ilgax.venus.protocol.MAX_ACTIVITY_QUERY_LENGTH
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.ActivityState
import dev.ilgax.venus.state.ActivityView
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Activity page built with Compose: who did what through Venus, newest first, with a server-side
 * search and category filter, Refresh, paging as the list is scrolled to its end and a tooltip with the
 * full date, as [ActivityPage] does and with the same constructor. All the logic lives in
 * [ActivityPageState] and `ActivityModel`; `ActivityContent` draws it. This class connects them to the
 * screen: it feeds the session into the state every frame and hosts the native search box. Set the JVM
 * property `venus.legacyActivity=true` to get [ActivityPage] instead.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeActivityPage(
    services: ActivityServices,
    showPlayerHeads: () -> Boolean = { true },
) : VenusPageContract {
    private val state: ActivityPageState = ActivityPageState(ActivitySessionView, services.request, showPlayerHeads)
    private val width = mutableIntStateOf(0)
    private val measurer: TextMeasurer = ActivityFontMeasurer()
    private val page: ComposePage =
        ComposePage(
            { ActivityContent(state, width.intValue, measurer) },
            listOf(
                TextFieldSpec(
                    ActivityFields.SEARCH,
                    ActivityModel.SEARCH_PLACEHOLDER,
                    maxLength = MAX_ACTIVITY_QUERY_LENGTH,
                    search = true,
                ),
            ),
        )

    /** The page's native text box (the search box), for the screen to add as a widget. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): ActivityUiSnapshot = state.snapshot()

    override fun layout(contentBounds: Bounds) {
        width.intValue = contentBounds.width
        page.layout(contentBounds)
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        state.poll()
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() {
        state.onEnter()
        page.onEnter()
    }

    override fun onLeave() = page.onLeave()

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean = page.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseClicked(mouseX, mouseY, button)

    override fun mouseReleased(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseReleased(mouseX, mouseY, button)

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

/** Measures text with the game's font, for the controls that size themselves to their labels. */
private class ActivityFontMeasurer : TextMeasurer {
    override fun width(text: String): Int = UiRuntime.font().width(text)

    override val lineHeight: Int get() = UiRuntime.font().lineHeight
}

/** The session as the Activity page reads it: straight from [SessionState] and [ActivityState]. */
private object ActivitySessionView : ActivitySession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.ACTIVITY)
    override val view: ActivityView get() = ActivityState.view
}
