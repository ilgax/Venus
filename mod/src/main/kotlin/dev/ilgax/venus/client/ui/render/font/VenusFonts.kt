package dev.ilgax.venus.client.ui.render.font

import com.mojang.blaze3d.font.GlyphProvider
import com.mojang.blaze3d.font.TrueTypeGlyphProvider
import dev.ilgax.venus.client.ui.core.TextSize
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.mixin.FontAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GlyphSource
import net.minecraft.client.gui.font.FontOption
import net.minecraft.client.gui.font.FontSet
import net.minecraft.client.gui.font.GlyphStitcher
import net.minecraft.client.gui.font.glyphs.BakedGlyph
import net.minecraft.client.gui.font.glyphs.EffectGlyph
import net.minecraft.client.gui.font.providers.FreeTypeUtil
import net.minecraft.network.chat.FontDescription
import net.minecraft.resources.Identifier
import net.minecraft.util.RandomSource
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.util.freetype.FT_Face
import org.lwjgl.util.freetype.FreeType
import org.slf4j.LoggerFactory
import java.nio.file.Files

/**
 * Venus' typefaces: an interface face ([UiFace], Mona Sans by default) and a Monaspace family for
 * the console ([ConsoleFace]). Each is a [Font] built on Minecraft's own glyph provider that draws
 * unstyled text in the Venus face instead of the Minecraft one. Characters the face lacks fall
 * back to Minecraft's font.
 *
 * Fonts are built here from the font file, bundled or downloaded, so a face fetched mid-session
 * works without a resource reload. Every face is built once per pixel density (1 to 12 screen
 * pixels per GUI unit: the GUI scale, times the text scale for headline text) and rasterised at
 * exactly that density, so glyphs map one to one onto screen pixels. A single oversample would
 * be scaled down or up at most GUI scales, which makes thin stems drop out and big text blocky.
 */
internal object VenusFonts {
    private const val MAX_DENSITY = 12
    private const val SHIFT = 0.5f

    private val LOGGER = LoggerFactory.getLogger("venus")

    private var base: Font? = null

    /** The text size the cached fonts were built at; they are built again when it changes. */
    private var builtSize: TextSize? = null

    /**
     * Counts the times the caches were emptied. It is part of each glyph atlas' texture name, so a font
     * built again (another text size, or Minecraft's fonts reloaded) gets new textures and never replaces
     * ones that a font made earlier still draws from; that freed the old atlas under any text box still
     * holding the old font, which garbled its text and then crashed the game. The old atlases are small
     * and stay until the game closes.
     */
    private var generation = 0

    /** Built fonts by face and density; null records one that failed to load. */
    private val built = HashMap<Pair<FontFile, Int>, Font?>()
    private val faces = HashMap<Font, Pair<FontFile, Int>>()

    /** The interface font: the chosen face, or Minecraft's with Venus fonts off. */
    fun ui(): Font {
        if (!VenusEffects.fonts) return minecraft()
        return at(drawable(VenusEffects.uiFont, UiFace.MONA_SANS), density(1f)) ?: minecraft()
    }

    /** The console font: the chosen Monaspace family, or Minecraft's. */
    fun console(): Font {
        val face = drawable(VenusEffects.consoleFont, ConsoleFace.NEON)
        if (face == ConsoleFace.MINECRAFT) return minecraft()
        return at(face, density(1f)) ?: minecraft()
    }

    /** The Monaspace family [font] draws, when it's a Venus console font; its text can then be shaped. */
    fun consoleFace(font: Font): ConsoleFace? = faces[font]?.first as? ConsoleFace

    /**
     * [font] for text drawn [scale] times larger: the same Venus face rasterised for the bigger
     * size, so headline numbers stay sharp. Other fonts are returned unchanged.
     */
    fun scaled(
        font: Font,
        scale: Float,
    ): Font {
        if (scale <= 1f) return font
        val (face, _) = faces[font] ?: return font
        return at(face, density(scale)) ?: font
    }

    /** The bytes of [face]'s font file, or null when it isn't available. */
    fun bytes(face: FontFile): ByteArray? =
        when {
            face.bundled -> VenusFonts::class.java.getResourceAsStream(face.resource)?.use { it.readBytes() }
            face.downloadable && FontDownloads.state(face) == FontDownloads.State.Ready -> Files.readAllBytes(FontDownloads.file(face))
            else -> null
        }

    /** [face] once it's downloaded; until then [fallback], the bundled face. */
    private fun <T : FontFile> drawable(
        face: T,
        fallback: T,
    ): T = if (face.downloadable && FontDownloads.state(face) != FontDownloads.State.Ready) fallback else face

    private fun minecraft(): Font = Minecraft.getInstance().font

    private fun guiScale(): Int =
        Minecraft
            .getInstance()
            .window.guiScale
            .coerceAtLeast(1)

    private fun density(scale: Float): Int =
        kotlin.math
            .ceil(guiScale() * scale - 0.01f)
            .toInt()
            .coerceIn(1, MAX_DENSITY)

    /** Minecraft's glyph provider; the caches are rebuilt when Minecraft makes a new font. */
    private fun provider(): Font.Provider {
        val mc = minecraft()
        val size = VenusEffects.textSize
        if (mc !== base || size != builtSize) {
            base = mc
            builtSize = size
            generation++
            built.clear()
            faces.clear()
        }
        return (mc as FontAccessor).`venus$provider`()
    }

    private fun at(
        face: FontFile,
        density: Int,
    ): Font? {
        val provider = provider()
        val key = face to density
        if (built.containsKey(key)) return built[key]
        val font =
            runCatching { build(provider, face, density) }
                .onFailure { LOGGER.warn("Venus could not load the {} font", face.label, it) }
                .getOrNull()
        built[key] = font
        if (font != null) faces[font] = key
        return font
    }

    private fun build(
        provider: Font.Provider,
        face: FontFile,
        density: Int,
    ): Font? {
        val bytes = bytes(face) ?: return null
        val memory = MemoryUtil.memAlloc(bytes.size).put(bytes).flip()
        val ftFace =
            synchronized(FreeTypeUtil.LIBRARY_LOCK) {
                MemoryStack.stackPush().use { stack ->
                    val pointer = stack.mallocPointer(1)
                    FreeTypeUtil.assertError(
                        FreeType.FT_New_Memory_Face(FreeTypeUtil.getLibrary(), memory, 0, pointer),
                        "Initializing font face",
                    )
                    FT_Face.create(pointer.get())
                }
            }
        val glyphs = TrueTypeGlyphProvider(memory, ftFace, face.size + VenusEffects.textSize.delta, density.toFloat(), 0f, SHIFT, "")
        val name = face.fileName.substringBeforeLast('.')
        val atlas = Identifier.fromNamespaceAndPath("venus", "font/${name}_${density}_$generation")
        val set = FontSet(GlyphStitcher(Minecraft.getInstance().textureManager, atlas))
        set.reload(listOf(GlyphProvider.Conditional(glyphs, FontOption.Filter.ALWAYS_PASS)), emptySet())
        return Font(FaceProvider(provider, glyphs, set.source(false)))
    }

    /**
     * Minecraft's provider, with unstyled text drawn from a face built in code. Characters the
     * face lacks come from Minecraft's default font, like a font definition's fallback.
     */
    private class FaceProvider(
        private val provider: Font.Provider,
        private val glyphs: TrueTypeGlyphProvider,
        private val own: GlyphSource,
    ) : Font.Provider {
        private val source =
            object : GlyphSource {
                override fun getGlyph(codepoint: Int): BakedGlyph =
                    if (glyphs.getGlyph(codepoint) != null) own.getGlyph(codepoint) else fallback().getGlyph(codepoint)

                override fun getRandomGlyph(
                    random: RandomSource,
                    width: Int,
                ): BakedGlyph = own.getRandomGlyph(random, width)
            }

        private fun fallback(): GlyphSource = provider.glyphs(FontDescription.DEFAULT)

        override fun glyphs(description: FontDescription): GlyphSource =
            if (description == FontDescription.DEFAULT) source else provider.glyphs(description)

        override fun effect(): EffectGlyph = provider.effect()
    }
}
