package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.AddonServices
import dev.ilgax.venus.client.ui.page.addons.AddonsContent
import dev.ilgax.venus.client.ui.page.addons.AddonsFields
import dev.ilgax.venus.client.ui.page.addons.AddonsModel
import dev.ilgax.venus.client.ui.page.addons.AddonsSession
import dev.ilgax.venus.client.ui.page.addons.AddonsState
import dev.ilgax.venus.client.ui.page.addons.AddonsUiSnapshot
import dev.ilgax.venus.protocol.ADDON_SOURCE_HANGAR
import dev.ilgax.venus.protocol.ADDON_SOURCE_MODRINTH
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.MAX_ADDON_QUERY_LENGTH
import dev.ilgax.venus.state.AddonInstalledView
import dev.ilgax.venus.state.AddonSearchView
import dev.ilgax.venus.state.AddonState
import dev.ilgax.venus.state.AddonVersionsView
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Plugins (Paper) or Mods (Fabric) page built with Compose: the same Browse and Installed
 * lists, Modrinth and Hangar search, project details with gallery and versions, and install,
 * update and remove as the classic `AddonsPage`, with the same constructor. All the logic lives in
 * [AddonsState] and [AddonsModel]; `AddonsContent` draws it. This class connects them to the
 * screen: it feeds `AddonState` into the state every frame and hosts the native search box. It
 * declares one box for the installed list and one per source so the placeholder can say "Search Modrinth..." or "Search
 * Hangar..."; only the one the page uses shows. Addon icons and gallery pictures are drawn by the
 * canvas, which loads them in the background.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeAddonsPage(
    services: AddonServices,
    confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
    failed: (String, String, () -> Unit) -> Unit = { title, message, _ -> toast(ToastKind.DANGER, title, message) },
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: AddonsState =
        AddonsState(
            session = AddonsSessionView,
            requestInfo = services.requestInfo,
            searchRequest = services.search,
            requestVersions = services.requestVersions,
            requestInstalled = services.requestInstalled,
            actionRequest = services.action,
            confirm = confirm,
            toast = toast,
            failed = failed,
        )
    private val width = mutableIntStateOf(0)
    private val height = mutableIntStateOf(0)
    private val lineHeight = UiRuntime.font().lineHeight
    private val page: ComposePage =
        ComposePage(
            { AddonsContent(state, width.intValue, height.intValue, lineHeight) },
            listOf(
                TextFieldSpec(AddonsFields.SEARCH_INSTALLED, "Search installed...", maxLength = MAX_ADDON_QUERY_LENGTH, search = true),
                TextFieldSpec(
                    AddonsFields.SEARCH_MODRINTH,
                    "Search ${AddonsModel.sourceName(ADDON_SOURCE_MODRINTH)}...",
                    maxLength = MAX_ADDON_QUERY_LENGTH,
                    search = true,
                ),
                TextFieldSpec(
                    AddonsFields.SEARCH_HANGAR,
                    "Search ${AddonsModel.sourceName(ADDON_SOURCE_HANGAR)}...",
                    maxLength = MAX_ADDON_QUERY_LENGTH,
                    search = true,
                ),
            ),
        )

    /** The page's native text boxes (one search box per source), for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): AddonsUiSnapshot = state.snapshot()

    override fun layout(contentBounds: Bounds) {
        width.intValue = contentBounds.width
        height.intValue = contentBounds.height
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

    override fun trail(): List<String> = state.versions?.let { listOf(it.project.title) }.orEmpty()

    override fun back(): Boolean {
        if (state.versions == null) return false
        state.closeProject()
        return true
    }

    override fun showPath(shown: Boolean) {
        state.pathShown = shown
    }

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

/** The session as the Addons page reads it: straight from [SessionState] and [AddonState]. */
private object AddonsSessionView : AddonsSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val info: AddonInfoPacket? get() = AddonState.info
    override val infoError: String? get() = AddonState.infoError
    override val search: AddonSearchView get() = AddonState.search
    override val versions: AddonVersionsView? get() = AddonState.versions
    override val installed: AddonInstalledView get() = AddonState.installed
    override val actionResult: AddonActionResultPacket? get() = AddonState.actionResult
    override val pendingChanges: Int get() = AddonState.pendingChanges

    override fun closeVersions() = AddonState.closeVersions()

    override fun markInstalled(projectId: String) = AddonState.markInstalled(projectId)
}
