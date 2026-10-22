package dev.ilgax.venus.client.ui.render.image

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ImageDecodingTest {
    @Test
    fun decodesLossyLosslessAndPng() {
        for ((name, bytes) in listOf("lossy webp" to LOSSY_WEBP, "png" to png())) {
            val image = ImageDecoding.decode(bytes)
            assertEquals(400, image.width, name)
            assertEquals(300, image.height, name)
        }
        val lossless = ImageDecoding.decode(LOSSLESS_WEBP)
        assertEquals(400, lossless.width)
    }

    @Test
    fun coverCropsToTheBoxAndRoundsCorners() {
        val pixels = ImageDecoding.render(ImageDecoding.decode(LOSSY_WEBP), 64, 64, ImageDecoding.Fit.COVER, radius = 8)
        assertEquals(64, pixels.width)
        assertEquals(64, pixels.height)
        assertEquals(0, pixels.argb[0] ushr 24, "corner is transparent")
        val edge = pixels.argb[32 * 64 + 2]
        assertEquals(0xFF, edge ushr 24)
        assertTrue((edge shr 16 and 0xFF) > 200, "left edge stays red")
    }

    @Test
    fun containKeepsTheAspectRatio() {
        val pixels = ImageDecoding.render(ImageDecoding.decode(png()), 100, 100, ImageDecoding.Fit.CONTAIN, radius = 0)
        assertEquals(100, pixels.width)
        assertEquals(75, pixels.height)
    }

    @Test
    fun readsTheFirstFrameOfAnAnimation() {
        val pixels = ImageDecoding.render(ImageDecoding.decode(ANIMATED_WEBP), 48, 48, ImageDecoding.Fit.COVER, radius = 0)
        val first = pixels.argb[0]
        assertTrue((first shr 8 and 0xFF) > 240 && (first and 0xFF) < 16, "first frame is green")
    }

    @Test
    fun shrinkFitsTheLongerEdge() {
        val shrunk = ImageDecoding.shrink(ImageDecoding.decode(png()), 200)
        assertEquals(200, shrunk.width)
        assertEquals(150, shrunk.height)
    }

    @Test
    fun refusesUnreadableBytes() {
        assertFailsWith<IOException> { ImageDecoding.decode(ByteArray(100) { 7 }) }
    }

    private fun png(): ByteArray {
        val image = BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.color = Color.RED
        g.fillRect(0, 0, 400, 300)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private companion object {
        fun base64(value: String): ByteArray = Base64.getDecoder().decode(value)

        /** 400 × 300 red with a translucent blue square, quality 80. */
        val LOSSY_WEBP =
            base64(
                "UklGRmoCAABXRUJQVlA4WAoAAAAQAAAAjwEAKwEAQUxQSCQAAAABD/DA/4iIoCYAIcimfyPNbAq4J6L/E4D3fzPLMd9/ZfX+L1FW" +
                    "UDggIAIAADAmAJ0BKpABLAE+bTaZSSQjIqEhqACADYlpbuF1+8APxV23HgH4I/tJvAP1mxET4B+On8z9wFsV/wDpAOAY/R30Q/8t" +
                    "7lfkgADvBfetOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDX" +
                    "PwuUla3njitbthyIfcpw4cOHDhXyYz6XLhzp06dOnTpsmNJyVMaTlOHDhw4cK+UM7e8oZ3KcOHDhw3UxpOSpjScpw4cOHDhXyhnb" +
                    "3lDO5Thw4cOG6EvUC6l4YrW88cVfUGXVvjb0kCBAgQIGiToi5zWnDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cOHDhw4cO" +
                    "HDhw4cOHDhw4cOHDhw4cOHDhw4a4AP7/KL78ic2nQpP20/woC2jDPWlCWV0IAAAAAAhtNNWNGyezC+TlYLQ1xvxt2OpoP6Z6tRNk" +
                    "g/cqZone3b84S2WQic9HIzNv+ejGdXxc1N0V+HOoeWlDo3ztarUWRaJp6CRz/HHyLY/275ZRtCY4pSTHC1/4un4FsdlsA/XmBwYx" +
                    "EIiqRt9rdtdGNFpQjDAROPbJb966LMj+Em30t/CTDWKrDfxAG0z2cvUSP7+YEeX07wJ/wcZ1ei2eN+AoWuQEIzPf7OOuNLiPI06Q" +
                    "izMzb1nuUWwNOzgTW7DNl7gAAAAAAAAAAAA=",
            )

        val LOSSLESS_WEBP = base64("UklGRjgAAABXRUJQVlA4TCsAAAAvj8FKEA8Q+z//D/yPCmoCEIJs+jfSzKaAeyL6PwF4/zezHPP9V1bv/xIFAA==")

        /** Two 16 × 16 frames, green then blue. */
        val ANIMATED_WEBP =
            base64(
                "UklGRsYAAABXRUJQVlA4WAoAAAACAAAADwAADwAAQU5JTQYAAAAAAAAAAABBTk1GTAAAAAAAAAAAAA8AAA8AAGQAAAJWUDggNAAA" +
                    "ADABAJ0BKhAAEAABQCYloAADcAD+6SIf//efP/+58//7nz/oz///Kfv/8jj//yOP/lAgAABBTk1GRgAAAAAAAAAAAA8AAA8AAGQA" +
                    "AABWUDggLgAAADQBAJ0BKhAAEAAAACYloAADcAD++1Xj//9Lg//6XB//0uD/0uD/+tXlV6yroAA=",
            )
    }
}
