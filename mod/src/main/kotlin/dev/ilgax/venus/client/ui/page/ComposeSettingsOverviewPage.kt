package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.AlertSettings
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.EffectsConfig
import dev.ilgax.venus.client.ui.core.EffectsLevel
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.TextSize
import dev.ilgax.venus.client.ui.core.UiThemeRuntime
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusPalette
import dev.ilgax.venus.client.ui.core.VenusScale
import dev.ilgax.venus.client.ui.page.uisettings.AlertsCardState
import dev.ilgax.venus.client.ui.page.uisettings.AlertsSession
import dev.ilgax.venus.client.ui.page.uisettings.FaceStatus
import dev.ilgax.venus.client.ui.page.uisettings.GpuSupport
import dev.ilgax.venus.client.ui.page.uisettings.ScalePreview
import dev.ilgax.venus.client.ui.page.uisettings.UiSettingsContent
import dev.ilgax.venus.client.ui.page.uisettings.UiSettingsSession
import dev.ilgax.venus.client.ui.page.uisettings.UiSettingsSnapshot
import dev.ilgax.venus.client.ui.page.uisettings.UiSettingsState
import dev.ilgax.venus.client.ui.render.font.ConsoleFace
import dev.ilgax.venus.client.ui.render.font.FontDownloads
import dev.ilgax.venus.client.ui.render.font.FontFile
import dev.ilgax.venus.client.ui.render.font.UiFace
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.AlertKind
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The Settings overview built with Compose: the active UI profile at a glance with its Theme, Font and
 * Scale pickers, readability check and motion state, the way into the editor, the machine-wide Effects
 * card (presets plus Advanced switches) and the font settings popup, as the classic `SettingsOverviewPage` does and
 * with the same constructor. All the logic lives in [UiSettingsState] and `UiSettingsModel`;
 * `UiSettingsContent` draws it. This class connects them to the screen: it feeds the UI settings into
 * the state every frame. The page has no text boxes. The font popup is part of the page (an overlay)
 * when the page is big enough to hold it; a small dashboard cell calls [onFontSettings] instead, so the
 * screen can open its own.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeSettingsOverviewPage(
    profileName: () -> String,
    onCustomize: () -> Unit,
    /** The whole page, or just one of its cards when the page is built from separate modules. */
    parts: SettingsParts = SettingsParts.FULL,
    /** Re-applies the theme after the Dusk/Dawn choice changes. */
    onThemeChange: () -> Unit = {},
    /** Opens the screen's own font settings popup; used when the page is too small to hold one. */
    onFontSettings: () -> Unit = {},
    /** Tells the server the low-TPS threshold changed. */
    onThresholdChange: () -> Unit = {},
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: UiSettingsState =
        UiSettingsState(UiSettingsSessionView, profileName, onCustomize, parts, onThemeChange, onFontSettings)
    private val width = mutableIntStateOf(0)
    private val height = mutableIntStateOf(0)
    private val alerts = AlertsCardState(AlertsSessionView, onThresholdChange)
    private val page: ComposePage = ComposePage({ UiSettingsContent(state, width.intValue, height.intValue, alerts) })

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): UiSettingsSnapshot = state.snapshot()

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
        alerts.poll()
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() = page.onEnter()

    override fun onLeave() {
        state.closeFonts()
        state.previewScale(null)
        page.onLeave()
    }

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

    /** The pointer moved with a button held: the Scale picker previews the scale under it. */
    fun mouseDragged(
        mouseX: Double,
        mouseY: Double,
    ): Boolean = page.mouseDragged(mouseX, mouseY)

    /** Escape closes the font popup before it closes the panel. Returns whether there was one to close. */
    fun dismissOverlay(): Boolean = page.composeKeyPressed(Keys.ESCAPE)

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

private object AlertsSessionView : AlertsSession {
    override fun isOn(kind: AlertKind): Boolean = AlertSettings.isOn(kind)

    override fun set(
        kind: AlertKind,
        on: Boolean,
    ) = AlertSettings.set(kind, on)

    override var tpsThreshold: Int
        get() = AlertSettings.tpsThreshold
        set(value) = AlertSettings.setTpsThreshold(value)

    override val serverTooOld: Boolean
        get() = SessionState.sessionActive && !SessionState.serverProtocol.supports(VenusProtocol.ALERTS)
}

/** The UI settings as the Settings page reads and changes them: straight from `VenusEffects` and its neighbours. */
private object UiSettingsSessionView : UiSettingsSession {
    override val paletteLabels: List<String> = VenusPalette.entries.map { it.label }
    override val palette: Int get() = VenusEffects.palette.ordinal
    override val fonts: Boolean get() = VenusEffects.fonts
    override val guiScale: Int get() = VenusEffects.guiScale
    override val guiScaleChoices: List<Int> get() = VenusScale.CHOICES
    override val config: EffectsConfig get() = VenusEffects.config
    override val gpu: GpuSupport get() = GpuSupport(GpuShapes.available(), GpuShapes.graphsAvailable())
    override val uiFont: UiFace get() = VenusEffects.uiFont
    override val consoleFont: ConsoleFace get() = VenusEffects.consoleFont
    override val warnings: List<String> get() = UiThemeRuntime.contrastWarnings(UiThemeRuntime.current)
    override val motionReduced: Boolean get() = Motion.reduced
    override val motionScale: Float get() = Motion.scale

    override fun faceStatus(face: FontFile): FaceStatus = fontFaceStatus(face)

    override fun pickPalette(index: Int) = VenusEffects.setPalette(VenusPalette.entries[index])

    override fun useFonts(on: Boolean) = VenusEffects.setFonts(on)

    override fun previewScale(choice: Int): ScalePreview? =
        runCatching {
            val (scale, now) = VenusScale.resolve(choice)
            val window = Minecraft.getInstance().window
            ScalePreview(scale, scale / now.toFloat(), window.guiScaledWidth * now / scale, window.guiScaledHeight * now / scale)
        }.getOrNull()

    override fun applyGuiScale(scale: Int) {
        VenusEffects.setGuiScale(scale)
        VenusScale.reapply()
    }

    override fun applyConfig(config: EffectsConfig) = VenusEffects.set(config)

    override fun applyPreset(level: EffectsLevel) = VenusEffects.applyPreset(level)

    override fun pickUiFace(face: UiFace) {
        VenusEffects.setUiFont(face)
        // Picking an interface face means using Venus fonts.
        VenusEffects.setFonts(true)
        FontDownloads.download(face)
    }

    override fun pickConsoleFace(face: ConsoleFace) {
        VenusEffects.setConsoleFont(face)
        FontDownloads.download(face)
    }

    override val textSize: Int get() = VenusEffects.textSize.ordinal

    override fun pickTextSize(index: Int) = VenusEffects.setTextSize(TextSize.entries[index])

    override val reduceEffects: Boolean get() = VenusEffects.reduceEffects

    override fun useReducedEffects(on: Boolean) = VenusEffects.setReduceEffects(on)
}
