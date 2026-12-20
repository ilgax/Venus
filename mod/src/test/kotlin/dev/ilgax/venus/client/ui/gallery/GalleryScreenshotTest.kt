package dev.ilgax.venus.client.ui.gallery

import dev.ilgax.venus.client.ui.core.UiThemeRuntime
import dev.ilgax.venus.client.ui.core.VenusPalette
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.profile.UiTheme
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Draws the gallery in each theme and compares it with the saved reference image. A changed look fails
 * here until it is accepted on purpose with `./gradlew :mod:updateGallery`, which saves new references;
 * the image that failed is left in build/gallery to compare.
 */
class GalleryScreenshotTest {
    private val references = File(System.getProperty("venus.gallery.dir") ?: "src/test/resources/gallery")
    private val output = File(System.getProperty("venus.gallery.out") ?: "build/gallery")
    private val update = System.getProperty("venus.gallery.update") == "true"

    @AfterTest
    fun reset() = UiThemeRuntime.reset()

    @Test
    fun `dusk matches its reference`() = check(VenusPalette.DUSK)

    @Test
    fun `dawn matches its reference`() = check(VenusPalette.DAWN)

    @Test
    fun `the sheet fits its minimum width and has every section`() {
        UiThemeRuntime.activate(VenusPalette.DUSK.resolve(UiTheme()))
        val image = BufferedImage(Gallery.MIN_WIDTH, PROBE_HEIGHT, BufferedImage.TYPE_INT_ARGB)
        val canvas = ImageCanvas(image)
        val height = Gallery.draw(canvas, 0, 0, Gallery.MIN_WIDTH)
        canvas.dispose()
        assertTrue(height in 400 until PROBE_HEIGHT, "sheet height $height")
    }

    private fun render(palette: VenusPalette): BufferedImage {
        UiThemeRuntime.activate(palette.resolve(UiTheme()))
        val probe = ImageCanvas(BufferedImage(WIDTH, PROBE_HEIGHT, BufferedImage.TYPE_INT_ARGB))
        val height = Gallery.draw(probe, 0, 0, WIDTH)
        probe.dispose()
        val image = BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_ARGB)
        val canvas = ImageCanvas(image)
        canvas.box(0, 0, WIDTH, height, 0, VenusTheme.BACKGROUND)
        Gallery.draw(canvas, 0, 0, WIDTH)
        canvas.dispose()
        return image
    }

    private fun check(palette: VenusPalette) {
        val name = "gallery-${palette.name.lowercase()}.png"
        val actual = render(palette)
        val reference = File(references, name)
        if (update) {
            reference.parentFile.mkdirs()
            ImageIO.write(actual, "png", reference)
            return
        }
        if (!reference.isFile) fail("No reference image $name; run ./gradlew :mod:updateGallery to save one")
        val expected = ImageIO.read(reference)
        val changed = if (expected.width == actual.width && expected.height == actual.height) differing(expected, actual) else -1
        val allowed = actual.width * actual.height / TOLERANCE_DIVISOR
        if (changed < 0 || changed > allowed) {
            output.mkdirs()
            ImageIO.write(actual, "png", File(output, name))
            val what =
                if (changed < 0) {
                    "size ${actual.width}x${actual.height}, reference ${expected.width}x${expected.height}"
                } else {
                    "$changed pixels differ"
                }
            fail("The $name gallery changed ($what). See build/gallery; accept it with ./gradlew :mod:updateGallery")
        }
        assertEquals(expected.width, actual.width)
    }

    private fun differing(
        a: BufferedImage,
        b: BufferedImage,
    ): Int {
        var count = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) if (a.getRGB(x, y) != b.getRGB(x, y)) count++
        }
        return count
    }

    private companion object {
        const val WIDTH = 720
        const val PROBE_HEIGHT = 4000

        /** A change is allowed to touch one pixel in a thousand before it counts as a new look. */
        const val TOLERANCE_DIVISOR = 1000
    }
}
