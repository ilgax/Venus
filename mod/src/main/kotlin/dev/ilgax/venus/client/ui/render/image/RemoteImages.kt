package dev.ilgax.venus.client.ui.render.image

import com.mojang.blaze3d.platform.NativeImage
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.protocol.isModrinthImageUrl
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.Identifier
import org.slf4j.LoggerFactory
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Modrinth icons and gallery images, fetched by the client straight from cdn.modrinth.com and
 * baked into textures at the exact pixel size they're drawn at, so they stay sharp without
 * filtering. [draw] returns false until an image is ready, and the caller draws a placeholder.
 * Everything but the download and decode runs on the render thread.
 */
internal object RemoteImages {
    private val LOGGER = LoggerFactory.getLogger("venus")

    private sealed interface Entry

    private data object Loading : Entry

    private data object Failed : Entry

    private class Ready(
        val id: Identifier,
        val width: Int,
        val height: Int,
    ) : Entry

    /** Textures by url and size, least recently drawn first. */
    private val textures = LinkedHashMap<String, Entry>(64, 0.75f, true)

    /** Decoded sources by url, so a thumbnail and its full view download once. Touched by workers only. */
    private val sources = LinkedHashMap<String, BufferedImage>(8, 0.75f, true)

    private val counter = AtomicInteger()
    private val workers =
        Executors.newFixedThreadPool(2) { task ->
            Thread(task, "Venus image loader").apply { isDaemon = true }
        }
    private val client: HttpClient =
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()

    /**
     * Draws [url] into the [width] × [height] GUI box at ([x], [y]), or starts loading it. With
     * [ImageDecoding.Fit.CONTAIN] the image is centered in the box. Returns whether it was drawn.
     */
    fun draw(
        g: GuiGraphicsExtractor,
        url: String?,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fit: ImageDecoding.Fit = ImageDecoding.Fit.COVER,
    ): Boolean {
        if (url == null || width <= 0 || height <= 0 || !isModrinthImageUrl(url)) return false
        val scale = UiRuntime.guiScale()
        val key = "$url|${width * scale}x${height * scale}|${radius * scale}|$fit"
        val entry = textures[key]
        if (entry == null) {
            textures[key] = Loading
            load(key, url, width * scale, height * scale, radius * scale, fit)
            return false
        }
        if (entry !is Ready) return false
        // Back to GUI units; CONTAIN images can be narrower or shorter than the box.
        val drawW = (entry.width + scale - 1) / scale
        val drawH = (entry.height + scale - 1) / scale
        val dx = x + (width - drawW) / 2
        val dy = y + (height - drawH) / 2
        g.blit(
            RenderPipelines.GUI_TEXTURED,
            entry.id,
            dx,
            dy,
            0f,
            0f,
            drawW,
            drawH,
            entry.width,
            entry.height,
            entry.width,
            entry.height,
            -1,
        )
        return true
    }

    private fun load(
        key: String,
        url: String,
        width: Int,
        height: Int,
        radius: Int,
        fit: ImageDecoding.Fit,
    ) {
        workers.execute {
            val image =
                try {
                    val pixels = ImageDecoding.render(source(url), width, height, fit, radius)
                    NativeImage(pixels.width, pixels.height, false).also { native ->
                        for (py in 0 until pixels.height) {
                            for (px in 0 until pixels.width) native.setPixel(px, py, pixels.argb[py * pixels.width + px])
                        }
                    }
                } catch (e: Exception) {
                    LOGGER.debug("Venus could not load {}", url, e)
                    null
                }
            Minecraft.getInstance().execute { finish(key, image) }
        }
    }

    private fun finish(
        key: String,
        image: NativeImage?,
    ) {
        if (textures[key] !== Loading) {
            image?.close()
            return
        }
        if (image == null) {
            textures[key] = Failed
            return
        }
        val id = Identifier.fromNamespaceAndPath("venus", "remote/${counter.incrementAndGet()}")
        try {
            Minecraft.getInstance().textureManager.register(id, DynamicTexture({ "Venus image $id" }, image))
            textures[key] = Ready(id, image.width, image.height)
        } catch (e: Exception) {
            LOGGER.warn("Venus could not upload an image texture", e)
            image.close()
            textures[key] = Failed
        }
        evict()
    }

    private fun evict() {
        val ready = textures.values.count { it is Ready }
        if (ready <= MAX_TEXTURES) return
        val iterator = textures.entries.iterator()
        var excess = ready - MAX_TEXTURES
        while (excess > 0 && iterator.hasNext()) {
            val entry = iterator.next().value
            if (entry is Ready) {
                Minecraft.getInstance().textureManager.release(entry.id)
                iterator.remove()
                excess--
            }
        }
    }

    private fun source(url: String): BufferedImage {
        synchronized(sources) { sources[url] }?.let { return it }
        val image = ImageDecoding.shrink(ImageDecoding.decode(download(url)), MAX_SOURCE_SIDE)
        synchronized(sources) {
            sources[url] = image
            while (sources.size > MAX_SOURCES) sources.remove(sources.keys.first())
        }
        return image
    }

    private fun download(url: String): ByteArray {
        val request =
            HttpRequest
                .newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .GET()
                .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        response.body().use { input ->
            if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()}")
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                if (output.size() > MAX_BYTES) throw IOException("Image is bigger than ${MAX_BYTES / (1024 * 1024)} MB")
            }
            return output.toByteArray()
        }
    }

    private const val MAX_TEXTURES = 160
    private const val MAX_SOURCES = 6

    /** Sources are kept at most this big, so six of them stay around 40 MB. */
    private const val MAX_SOURCE_SIDE = 1280
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val USER_AGENT = "ilgax/Venus (server panel)"
}
