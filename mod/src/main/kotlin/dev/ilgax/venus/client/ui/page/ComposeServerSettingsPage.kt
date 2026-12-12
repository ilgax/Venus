package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.ConfigFileServices
import dev.ilgax.venus.client.ui.module.ServerSettingsServices
import dev.ilgax.venus.client.ui.page.settings.ConfigFormsSession
import dev.ilgax.venus.client.ui.page.settings.ServerSettingsFormState
import dev.ilgax.venus.client.ui.page.settings.ServerSettingsSession
import dev.ilgax.venus.client.ui.page.settings.SettingsContent
import dev.ilgax.venus.client.ui.page.settings.SettingsFields
import dev.ilgax.venus.client.ui.page.settings.SettingsUiSnapshot
import dev.ilgax.venus.protocol.ConfigResultPacket
import dev.ilgax.venus.protocol.MAX_CONFIG_VALUE_LENGTH
import dev.ilgax.venus.protocol.MAX_SERVER_PROPERTY_VALUE_LENGTH
import dev.ilgax.venus.protocol.ServerSettingsResultPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.ConfigContentView
import dev.ilgax.venus.state.ConfigFilesView
import dev.ilgax.venus.state.ConfigState
import dev.ilgax.venus.state.ServerSettingsState
import dev.ilgax.venus.state.ServerSettingsView
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Server Settings page built with Compose: server.properties as a form by tab with a search, the
 * draft with its changed-key dots, validation, the save bar, and the Plugins / Mods config forms tab,
 * as [ServerSettingsPage] does and with the same constructor. All the logic lives in
 * [ServerSettingsFormState] and its models; `SettingsContent` draws it. This class connects them to
 * the screen: it feeds the session into the state every frame and hosts the native text boxes.
 *
 * The number of boxes a form needs depends on its rows, but the screen collects its widgets once, so
 * the page declares fixed pools (see [SettingsFields]): each row that edits text names the next box
 * of its pool, and only rows in view are composed, so every visible row gets its own box. Typing
 * flows into the draft by key, never by box, so a box moving to another row loses nothing. Set the
 * JVM property `venus.legacyServerSettings=true` to get [ServerSettingsPage] instead.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeServerSettingsPage(
    services: ServerSettingsServices,
    configServices: ConfigFileServices = ConfigFileServices(),
    confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
) : VenusPageContract {
    private val state: ServerSettingsFormState =
        ServerSettingsFormState(
            session = ServerSettingsSessionView,
            configSession = ConfigFormsSessionView,
            requestSettings = services.request,
            saveSettings = services.save,
            requestConfigFiles = configServices.requestFiles,
            readConfig = configServices.read,
            saveConfig = configServices.save,
            confirm = confirm,
            toast = toast,
        )
    private val width = mutableIntStateOf(0)
    private val measurer: TextMeasurer = SettingsFontMeasurer()
    private val page: ComposePage =
        ComposePage({ SettingsContent(state, width.intValue, measurer) }, serverSettingsFieldSpecs())

    /** The page's native text boxes (the search box, then the pools), for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): SettingsUiSnapshot = state.snapshot()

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

/** The boxes the page declares: search, then each pool of text boxes the forms name their rows' boxes from. */
private fun serverSettingsFieldSpecs(): List<TextFieldSpec> =
    listOf(TextFieldSpec(SettingsFields.SEARCH, "Search settings", maxLength = SEARCH_LENGTH, search = true)) +
        (0 until SettingsFields.VALUE_POOL).map {
            TextFieldSpec(SettingsFields.value(it), maxLength = MAX_SERVER_PROPERTY_VALUE_LENGTH)
        } +
        (0 until SettingsFields.SECRET_POOL).map {
            TextFieldSpec(
                SettingsFields.hidden(it),
                SettingsFields.SECRET_HIDDEN_PLACEHOLDER,
                maxLength = MAX_SERVER_PROPERTY_VALUE_LENGTH,
            )
        } +
        (0 until SettingsFields.SECRET_POOL).map {
            TextFieldSpec(
                SettingsFields.unset(it),
                SettingsFields.SECRET_UNSET_PLACEHOLDER,
                maxLength = MAX_SERVER_PROPERTY_VALUE_LENGTH,
            )
        } +
        (0 until SettingsFields.CONFIG_POOL).map {
            TextFieldSpec(SettingsFields.config(it), maxLength = MAX_CONFIG_VALUE_LENGTH)
        } +
        (0 until SettingsFields.LIST_POOL).map {
            TextFieldSpec(SettingsFields.list(it), SettingsFields.LIST_PLACEHOLDER, maxLength = MAX_CONFIG_VALUE_LENGTH)
        }

private const val SEARCH_LENGTH = 128

/** Measures text with the game's font, for the controls that size themselves to their labels. */
private class SettingsFontMeasurer : TextMeasurer {
    override fun width(text: String): Int = UiRuntime.font().width(text)

    override val lineHeight: Int get() = UiRuntime.font().lineHeight
}

/** The session as the Server Settings page reads it: straight from [SessionState] and [ServerSettingsState]. */
private object ServerSettingsSessionView : ServerSettingsSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.SERVER_SETTINGS)
    override val configFilesSupported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.CONFIG_FILES)
    override val status: ServerSettingsView get() = ServerSettingsState.status
    override val result: ServerSettingsResultPacket? get() = ServerSettingsState.result
}

/** The Plugins / Mods tab's session: straight from [ConfigState]. */
private object ConfigFormsSessionView : ConfigFormsSession {
    override val files: ConfigFilesView get() = ConfigState.files
    override val content: ConfigContentView get() = ConfigState.content
    override val result: ConfigResultPacket? get() = ConfigState.result
}
