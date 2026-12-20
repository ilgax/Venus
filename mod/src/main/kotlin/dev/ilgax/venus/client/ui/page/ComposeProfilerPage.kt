package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.ProfilerServices
import dev.ilgax.venus.client.ui.page.profiler.ProfilerContent
import dev.ilgax.venus.client.ui.page.profiler.ProfilerPageState
import dev.ilgax.venus.client.ui.page.profiler.ProfilerSession
import dev.ilgax.venus.client.ui.page.profiler.ProfilerUiSnapshot
import dev.ilgax.venus.client.ui.shell.QuickAction
import dev.ilgax.venus.protocol.ProfilerResultPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.ProfilerState
import dev.ilgax.venus.state.ProfilerStatusView
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The Profiler page built with Compose: the length and options, Start profiler and Heap summary, the
 * profile in progress with Stop and Cancel, and the recent profiles with Open and Copy, as
 * the classic `ProfilerPage` does and with the same constructor. All the logic lives in [ProfilerPageState] and
 * `ProfilerModel`; `ProfilerContent` draws it. This class connects them to the screen: it feeds the
 * session into the state every frame. The page has no text boxes.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeProfilerPage(
    services: ProfilerServices,
    confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: ProfilerPageState =
        ProfilerPageState(
            session = ProfilerSessionView,
            requestStatus = services.requestStatus,
            action = services.action,
            confirm = confirm,
            toast = toast,
            copyToClipboard = { UiRuntime.copyToClipboard(it) },
            openUrl = { UiRuntime.openLink(it) },
        )
    private val width = mutableIntStateOf(0)
    private val measurer: TextMeasurer = ProfilerFontMeasurer()
    private val page: ComposePage = ComposePage({ ProfilerContent(state, width.intValue, measurer) })

    override fun quickActions(): List<QuickAction> =
        if (state.canStart) {
            listOf(
                QuickAction("Start profiling") {
                    state.start()
                },
            )
        } else {
            emptyList()
        }

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): ProfilerUiSnapshot = state.snapshot()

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
private class ProfilerFontMeasurer : TextMeasurer {
    override fun width(text: String): Int = UiRuntime.font().width(text)

    override val lineHeight: Int get() = UiRuntime.font().lineHeight
}

/** The session as the Profiler page reads it: straight from [SessionState] and [ProfilerState]. */
private object ProfilerSessionView : ProfilerSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.PROFILER)
    override val status: ProfilerStatusView get() = ProfilerState.status
    override val result: ProfilerResultPacket? get() = ProfilerState.result
}
