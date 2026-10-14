package dev.ilgax.venus.client.ui.render.gpu

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.Identifier
import org.slf4j.LoggerFactory

/**
 * Pixel bitmaps (icons, and the logo on the fill path) baked once into small white-on-clear textures and drawn
 * tinted, one textured quad each, instead of one fill per run of pixels. Sampling is nearest, so
 * they look exactly like the fills did.
 */
internal object PixelSprites {
    private val LOGGER = LoggerFactory.getLogger("venus")

    class Sprite internal constructor(
        val id: Identifier,
        val width: Int,
        val height: Int,
    )

    /** Built sprites by key; null records one that failed, so it isn't retried every frame. */
    private val sprites = HashMap<String, Sprite?>()

    /**
     * The sprite for [key], baking it from [pixel] (true = lit) on first use. Null when the
     * texture can't be made; callers then draw with fills.
     */
    fun sprite(
        key: String,
        width: Int,
        height: Int,
        pixel: (x: Int, y: Int) -> Boolean,
    ): Sprite? = sprites.getOrPut(key) { bake(key, width, height) { x, y -> if (pixel(x, y)) -1 else 0 } }

    /** Like [sprite], but each pixel carries its own ARGB colour; draw it with a white tint. */
    fun colorSprite(
        key: String,
        width: Int,
        height: Int,
        argb: (x: Int, y: Int) -> Int,
    ): Sprite? = sprites.getOrPut(key) { bake(key, width, height, argb) }

    /** Draws the [width] × [height] region at ([u], [v]) of [sprite] at ([x], [y]), tinted [color]. */
    fun draw(
        g: GuiGraphicsExtractor,
        sprite: Sprite,
        x: Int,
        y: Int,
        color: Int,
        u: Int = 0,
        v: Int = 0,
        width: Int = sprite.width,
        height: Int = sprite.height,
    ) {
        g.blit(RenderPipelines.GUI_TEXTURED, sprite.id, x, y, u.toFloat(), v.toFloat(), width, height, sprite.width, sprite.height, color)
    }

    private fun bake(
        key: String,
        width: Int,
        height: Int,
        argb: (Int, Int) -> Int,
    ): Sprite? =
        runCatching {
            val image = NativeImage(width, height, true)
            for (y in 0 until height) {
                for (x in 0 until width) image.setPixel(x, y, argb(x, y))
            }
            val id = Identifier.fromNamespaceAndPath("venus", "pixel/" + key.lowercase().replace(Regex("[^a-z0-9/._-]"), "_"))
            Minecraft.getInstance().textureManager.register(id, DynamicTexture({ "Venus $key" }, image))
            Sprite(id, width, height)
        }.onFailure { LOGGER.warn("Venus could not bake the {} sprite; drawing it with fills", key, it) }
            .getOrNull()
}
