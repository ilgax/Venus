package dev.ilgax.venus.client.ui.render.font

import org.lwjgl.system.Configuration
import org.lwjgl.system.MemoryUtil
import org.lwjgl.util.harfbuzz.HarfBuzz
import org.slf4j.LoggerFactory
import java.nio.ByteBuffer

/**
 * Texture healing for the console. Monaspace evens out its monospaced grid by swapping letters
 * for wider or narrower alternates depending on their neighbours, an OpenType `calt` rule that
 * Minecraft's text renderer never runs. HarfBuzz (shipped inside the FreeType library Minecraft
 * already loads) shapes each line; every glyph it picks is written as the private-use character
 * [GLYPH_BASE] + glyph index, which [dev.ilgax.venus.mixin.TrueTypeGlyphProviderMixin] maps
 * back to that glyph. The shaped line is still one character per character, so widths,
 * truncation and selection work as before.
 */
object ConsoleShaper {
    /** First character of the glyph-index range: the start of the private-use area. */
    const val GLYPH_BASE = 0xE000

    /** Glyph indices that fit in the private-use area (U+E000 to U+F8FF). */
    const val GLYPH_SLOTS = 0x1900

    private const val CACHE_SIZE = 2048

    private val LOGGER = LoggerFactory.getLogger("venus")

    @Volatile
    private var glyphsMapped = false

    @Volatile
    private var failed = false

    private class Shaper(
        val memory: ByteBuffer,
        val font: Long,
    )

    /** HarfBuzz fonts by face; null records a face that couldn't be opened. */
    private val shapers = HashMap<ConsoleFace, Shaper?>()
    private var buffer = 0L

    private val cache =
        object : LinkedHashMap<Pair<ConsoleFace, String>, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<ConsoleFace, String>, String>?): Boolean = size > CACHE_SIZE
        }

    /** True for the console typefaces (the Frozen Monaspace builds), whose glyphs get mapped by index. */
    @JvmStatic
    fun isConsoleFamily(family: String?): Boolean = family != null && family.startsWith("Monaspace ") && family.endsWith(" Frozen")

    /** Called once Minecraft's console font can draw glyphs by index. */
    @JvmStatic
    fun markGlyphsMapped() {
        glyphsMapped = true
    }

    /** Turns shaping off for the session; lines are then drawn as plain text. */
    @JvmStatic
    fun disable(
        reason: String,
        error: Throwable,
    ) {
        if (failed) return
        failed = true
        LOGGER.warn("Venus console texture healing is off: {}", reason, error)
    }

    /** [text] with each character replaced by the glyph [face] picks for it in context. */
    fun heal(
        text: String,
        face: ConsoleFace,
    ): String {
        if (failed || !glyphsMapped || text.isEmpty() || face == ConsoleFace.MINECRAFT) return text
        val key = face to text
        cache[key]?.let { return it }
        val shaped = runCatching { shape(text, face) }.getOrElse { error -> disable("shaping failed", error).let { text } }
        cache[key] = shaped
        return shaped
    }

    private fun shape(
        text: String,
        face: ConsoleFace,
    ): String {
        // Characters outside the basic plane span two chars, so the one-to-one mapping can't hold.
        if (text.any { it.isSurrogate() }) return text
        val font = shaper(face)?.font ?: return text
        HarfBuzz.hb_buffer_clear_contents(buffer)
        HarfBuzz.hb_buffer_add_utf16(buffer, text, 0, text.length)
        HarfBuzz.hb_buffer_guess_segment_properties(buffer)
        HarfBuzz.hb_shape(font, buffer, null)
        val infos = HarfBuzz.hb_buffer_get_glyph_infos(buffer) ?: return text
        if (infos.remaining() != text.length) return text
        val out = CharArray(text.length)
        for (i in text.indices) {
            val info = infos.get(i)
            // A ligature or reordering would break one char per glyph; draw the line unshaped.
            if (info.cluster() != i) return text
            val glyph = info.codepoint()
            // Glyph 0 means the face lacks the character; keep it so Minecraft's font draws it.
            out[i] = if (glyph == 0 || glyph >= GLYPH_SLOTS) text[i] else (GLYPH_BASE + glyph).toChar()
        }
        return String(out)
    }

    private fun shaper(face: ConsoleFace): Shaper? {
        if (shapers.containsKey(face)) return shapers[face]
        val bytes = VenusFonts.bytes(face) ?: return null
        val shaper =
            runCatching { open(bytes) }
                .onFailure { LOGGER.warn("Venus could not open the {} console font for shaping", face.label, it) }
                .getOrNull()
        shapers[face] = shaper
        return shaper
    }

    private fun open(bytes: ByteArray): Shaper {
        // HarfBuzz is compiled into Minecraft's FreeType library rather than shipped on its own.
        Configuration.HARFBUZZ_LIBRARY_NAME.set("freetype")
        if (buffer == 0L) buffer = HarfBuzz.hb_buffer_create()
        val data = MemoryUtil.memAlloc(bytes.size).put(bytes).flip()
        val blob = HarfBuzz.hb_blob_create(data, HarfBuzz.HB_MEMORY_MODE_READONLY, 0L, null)
        val face = HarfBuzz.hb_face_create(blob, 0)
        val font = HarfBuzz.hb_font_create(face)
        HarfBuzz.hb_face_destroy(face)
        HarfBuzz.hb_blob_destroy(blob)
        return Shaper(data, font)
    }
}
