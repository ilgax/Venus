package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.render.font.VenusFonts
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ConfirmLinkScreen
import org.joml.Matrix3x2fStack
import java.net.URI
import java.nio.file.Path

/**
 * Narrow runtime boundary for UI services that are otherwise only reachable
 * through the live Minecraft singleton. Defaults preserve normal client
 * behavior; JVM tests can replace and restore individual providers.
 */
internal object UiRuntime {
    private val defaultFontProvider: () -> Font = { VenusFonts.ui() }
    private val defaultConsoleFontProvider: () -> Font = { VenusFonts.console() }
    private val defaultClipboardWriter: (String) -> Unit = { Minecraft.getInstance().keyboardHandler.setClipboard(it) }
    private val defaultClipboardReader: () -> String = { Minecraft.getInstance().keyboardHandler.clipboard }
    private val defaultLinkOpener: (String) -> Unit = { url ->
        // Minecraft's own "open this link?" screen, which comes back to the panel afterwards.
        ConfirmLinkScreen.confirmLinkNow(Minecraft.getInstance().gui.screen(), URI.create(url))
    }
    private val defaultGameDirectoryProvider: () -> Path = { Minecraft.getInstance().gameDirectory.toPath() }
    private val defaultPoseProvider: (GuiGraphicsExtractor) -> Matrix3x2fStack = { it.pose() }
    private val defaultGuiScaleProvider: () -> Int = { Minecraft.getInstance().window.guiScale }

    var fontProvider: () -> Font = defaultFontProvider
    var consoleFontProvider: () -> Font = defaultConsoleFontProvider
    var clipboardWriter: (String) -> Unit = defaultClipboardWriter
    var clipboardReader: () -> String = defaultClipboardReader
    var linkOpener: (String) -> Unit = defaultLinkOpener
    var gameDirectoryProvider: () -> Path = defaultGameDirectoryProvider
    var poseProvider: (GuiGraphicsExtractor) -> Matrix3x2fStack = defaultPoseProvider
    var guiScaleProvider: () -> Int = defaultGuiScaleProvider

    fun font(): Font = fontProvider()

    /** The monospaced console font. */
    fun consoleFont(): Font = consoleFontProvider()

    fun copyToClipboard(text: String) = clipboardWriter(text)

    /** The system clipboard's text. */
    fun readClipboard(): String = clipboardReader()

    /**
     * True while [openLink] runs. Minecraft's question replaces the open screen within that call, so a screen
     * removed now is coming back and must not throw itself away.
     */
    var openingLink = false
        private set

    /** Opens [url] in the browser, after Minecraft asks to confirm. */
    fun openLink(url: String) {
        openingLink = true
        try {
            linkOpener(url)
        } finally {
            openingLink = false
        }
    }

    fun gameDirectory(): Path = gameDirectoryProvider()

    /** The 2D transform stack for [graphics]; used for slide/scale motion and scaled text. */
    fun pose(graphics: GuiGraphicsExtractor): Matrix3x2fStack = poseProvider(graphics)

    /** Screen pixels per GUI unit; lets shapes draw curves finer than one GUI pixel. */
    fun guiScale(): Int = runCatching(guiScaleProvider).getOrDefault(1).coerceAtLeast(1)

    fun reset() {
        fontProvider = defaultFontProvider
        consoleFontProvider = defaultConsoleFontProvider
        clipboardWriter = defaultClipboardWriter
        clipboardReader = defaultClipboardReader
        linkOpener = defaultLinkOpener
        gameDirectoryProvider = defaultGameDirectoryProvider
        poseProvider = defaultPoseProvider
        guiScaleProvider = defaultGuiScaleProvider
    }
}
