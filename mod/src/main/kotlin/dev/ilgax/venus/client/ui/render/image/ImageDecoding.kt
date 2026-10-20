package dev.ilgax.venus.client.ui.render.image

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.IOException
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.stream.MemoryCacheImageInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Turns downloaded image bytes into ARGB pixels sized for one spot in the panel. No Minecraft
 * classes here, so it runs on a worker thread and in tests. WebP, which most Modrinth images are,
 * is read with the bundled TwelveMonkeys reader; PNG, JPEG and GIF with the JDK's own.
 */
internal object ImageDecoding {
    /** How the image fills the box: [COVER] crops to fill it, [CONTAIN] fits inside it. */
    enum class Fit { COVER, CONTAIN }

    class Pixels(
        val width: Int,
        val height: Int,
        /** Row-major ARGB. */
        val argb: IntArray,
    )

    /** Images bigger than this are refused before decoding, so a hostile file can't eat the heap. */
    const val MAX_SOURCE_PIXELS = 4096 * 4096

    /** Decodes [bytes], the first frame of an animation. Throws [IOException] for anything unreadable. */
    fun decode(bytes: ByteArray): BufferedImage {
        val input = MemoryCacheImageInputStream(ByteArrayInputStream(bytes))
        input.use {
            val reader = readerFor(bytes, input) ?: throw IOException("Unsupported image format")
            try {
                reader.setInput(input, true, true)
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                if (width <= 0 || height <= 0 || width.toLong() * height > MAX_SOURCE_PIXELS) {
                    throw IOException("Image is too large (${width}x$height)")
                }
                return reader.read(0)
            } finally {
                reader.dispose()
            }
        }
    }

    /**
     * [source] scaled into a [boxWidth] × [boxHeight] box by [fit], with corners rounded to
     * [radius] pixels. Small images (pixel art, mostly) are scaled with nearest sampling so they
     * stay crisp; everything else is smoothed.
     */
    fun render(
        source: BufferedImage,
        boxWidth: Int,
        boxHeight: Int,
        fit: Fit,
        radius: Int,
    ): Pixels {
        require(boxWidth > 0 && boxHeight > 0) { "box must be positive" }
        val sx = boxWidth.toDouble() / source.width
        val sy = boxHeight.toDouble() / source.height
        val scale = if (fit == Fit.COVER) max(sx, sy) else min(sx, sy)
        val outW = if (fit == Fit.COVER) boxWidth else (source.width * scale).roundToInt().coerceIn(1, boxWidth)
        val outH = if (fit == Fit.COVER) boxHeight else (source.height * scale).roundToInt().coerceIn(1, boxHeight)
        // The part of the source that ends up visible: all of it for CONTAIN, a centered crop for COVER.
        val cropW = min(source.width.toDouble(), outW / scale)
        val cropH = min(source.height.toDouble(), outH / scale)
        val cropX = ((source.width - cropW) / 2).roundToInt()
        val cropY = ((source.height - cropH) / 2).roundToInt()
        val crop =
            source.getSubimage(
                cropX,
                cropY,
                cropW.roundToInt().coerceIn(1, source.width - cropX),
                cropH.roundToInt().coerceIn(1, source.height - cropY),
            )
        val pixelArt = max(source.width, source.height) <= PIXEL_ART_MAX && scale >= 1.0
        val scaled = if (pixelArt) scaleNearest(crop, outW, outH) else scaleSmooth(crop, outW, outH)
        val argb = scaled.getRGB(0, 0, outW, outH, null, 0, outW)
        roundCorners(argb, outW, outH, radius)
        return Pixels(outW, outH, argb)
    }

    /** [image] scaled down to fit [maxSide] on its longer edge, or itself when it already does. */
    fun shrink(
        image: BufferedImage,
        maxSide: Int,
    ): BufferedImage {
        if (max(image.width, image.height) <= maxSide) return image
        val pixels = render(image, maxSide, maxSide, Fit.CONTAIN, radius = 0)
        return BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB).apply {
            setRGB(0, 0, pixels.width, pixels.height, pixels.argb, 0, pixels.width)
        }
    }

    private fun readerFor(
        bytes: ByteArray,
        input: MemoryCacheImageInputStream,
    ): ImageReader? {
        if (isWebP(bytes)) return WEBP.createReaderInstance(null)
        val readers = ImageIO.getImageReaders(input)
        return if (readers.hasNext()) readers.next() else null
    }

    internal fun isWebP(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()

    private fun scaleNearest(
        source: BufferedImage,
        width: Int,
        height: Int,
    ): BufferedImage {
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) {
            val srcY = min(source.height - 1, y * source.height / height)
            for (x in 0 until width) out.setRGB(x, y, source.getRGB(min(source.width - 1, x * source.width / width), srcY))
        }
        return out
    }

    /** Halves the image with bilinear steps until it is near the target, then a last bicubic step; plain bilinear aliases. */
    private fun scaleSmooth(
        source: BufferedImage,
        width: Int,
        height: Int,
    ): BufferedImage {
        var current = toArgb(source)
        while (current.width / 2 >= width && current.height / 2 >= height) {
            current = draw(current, current.width / 2, current.height / 2, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        }
        return if (current.width == width && current.height == height) {
            current
        } else {
            draw(current, width, height, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        }
    }

    private fun toArgb(source: BufferedImage): BufferedImage =
        if (source.type == BufferedImage.TYPE_INT_ARGB) {
            source
        } else {
            draw(source, source.width, source.height, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        }

    private fun draw(
        source: BufferedImage,
        width: Int,
        height: Int,
        interpolation: Any,
    ): BufferedImage {
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(source, 0, 0, width, height, null)
        } finally {
            g.dispose()
        }
        return out
    }

    /** Fades the pixels outside each rounded corner, anti-aliased over one pixel. */
    private fun roundCorners(
        argb: IntArray,
        width: Int,
        height: Int,
        radius: Int,
    ) {
        val r = radius.coerceAtMost(min(width, height) / 2)
        if (r <= 0) return
        for (y in 0 until r) {
            for (x in 0 until r) {
                val dx = r - (x + 0.5)
                val dy = r - (y + 0.5)
                val coverage = (r - sqrt(dx * dx + dy * dy) + 0.5).coerceIn(0.0, 1.0)
                if (coverage >= 1.0) continue
                fade(argb, y * width + x, coverage)
                fade(argb, y * width + (width - 1 - x), coverage)
                fade(argb, (height - 1 - y) * width + x, coverage)
                fade(argb, (height - 1 - y) * width + (width - 1 - x), coverage)
            }
        }
    }

    private fun fade(
        argb: IntArray,
        index: Int,
        coverage: Double,
    ) {
        val pixel = argb[index]
        val alpha = ((pixel ushr 24) * coverage).roundToInt()
        argb[index] = (alpha shl 24) or (pixel and 0xFFFFFF)
    }

    private const val PIXEL_ART_MAX = 64
    private val WEBP = WebPImageReaderSpi()
}
