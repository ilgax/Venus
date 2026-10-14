package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.render.font.VenusFonts
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import org.joml.Matrix3x2fStack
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
    private val defaultGameDirectoryProvider: () -> Path = { Minecraft.getInstance().gameDirectory.toPath() }
    private val defaultPoseProvider: (GuiGraphicsExtractor) -> Matrix3x2fStack = { it.pose() }
    private val defaultGuiScaleProvider: () -> Int = { Minecraft.getInstance().window.guiScale }

    var fontProvider: () -> Font = defaultFontProvider
    var consoleFontProvider: () -> Font = defaultConsoleFontProvider
    var clipboardWriter: (String) -> Unit = defaultClipboardWriter
    var gameDirectoryProvider: () -> Path = defaultGameDirectoryProvider
    var poseProvider: (GuiGraphicsExtractor) -> Matrix3x2fStack = defaultPoseProvider
    var guiScaleProvider: () -> Int = defaultGuiScaleProvider

    fun font(): Font = fontProvider()

    /** The monospaced console font. */
    fun consoleFont(): Font = consoleFontProvider()

    fun copyToClipboard(text: String) = clipboardWriter(text)

    fun gameDirectory(): Path = gameDirectoryProvider()

    /** The 2D transform stack for [graphics]; used for slide/scale motion and scaled text. */
    fun pose(graphics: GuiGraphicsExtractor): Matrix3x2fStack = poseProvider(graphics)

    /** Screen pixels per GUI unit; lets shapes draw curves finer than one GUI pixel. */
    fun guiScale(): Int = runCatching(guiScaleProvider).getOrDefault(1).coerceAtLeast(1)

    fun reset() {
        fontProvider = defaultFontProvider
        consoleFontProvider = defaultConsoleFontProvider
        clipboardWriter = defaultClipboardWriter
        gameDirectoryProvider = defaultGameDirectoryProvider
        poseProvider = defaultPoseProvider
        guiScaleProvider = defaultGuiScaleProvider
    }
}
