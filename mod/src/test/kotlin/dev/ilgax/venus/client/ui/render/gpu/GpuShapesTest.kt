package dev.ilgax.venus.client.ui.render.gpu

import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.render.VenusDraw
import io.mockk.verify
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class GpuShapesTest : UiTestFixture() {
    @AfterTest
    fun resetEffects() = VenusEffects.resetForTest()

    /** Mirrors `unpackArgb` in gui_shape.vsh: two signed shorts back to A, R, G, B. */
    private fun unpack(
        high: Int,
        low: Int,
    ): Int {
        val h = high and 0xFFFF
        val l = low and 0xFFFF
        val a = h ushr 8
        val r = h and 0xFF
        val g = l ushr 8
        val b = l and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    @Test
    fun `colours survive the trip through two signed shorts`() {
        for (argb in listOf(0, -1, 0x12345678, 0xF2C27F80.toInt(), 0x80FFFFFF.toInt(), 0x7F00FF00)) {
            val high = ShapeRenderState.highHalf(argb)
            val low = ShapeRenderState.lowHalf(argb)
            // They must fit the RG16_SINT attribute the vertex format declares.
            assert(high in Short.MIN_VALUE..Short.MAX_VALUE && low in Short.MIN_VALUE..Short.MAX_VALUE)
            assertEquals(argb, unpack(high, low))
        }
    }

    @Test
    fun `graph slopes fit the short they travel in`() {
        assertEquals(96, GraphSegmentRenderState.packSlope(3f))
        assertEquals(-16, GraphSegmentRenderState.packSlope(-0.5f))
        assertEquals(Short.MAX_VALUE.toInt(), GraphSegmentRenderState.packSlope(5000f))
    }

    @Test
    fun `strips and middle tile the quad exactly`() {
        val quad = ShapeBands.Rect(9.5f, 19f, 111.5f, 61f)
        val split = ShapeBands.split(quad, 10.5f, 20f, 100f, 40f, inset = 7f)!!
        // The middle snaps inward to whole GUI units, clear of the corners.
        assertEquals(ShapeBands.Rect(18f, 27f, 103f, 53f), split.middle)
        // Sample a fine grid: every point of the quad is covered by exactly one piece.
        val pieces = split.strips + split.middle
        var y = quad.y0 + 0.125f
        while (y < quad.y1) {
            var x = quad.x0 + 0.125f
            while (x < quad.x1) {
                val hits = pieces.count { x >= it.x0 && x < it.x1 && y >= it.y0 && y < it.y1 }
                assertEquals(1, hits, "($x, $y)")
                x += 0.25f
            }
            y += 0.25f
        }
    }

    @Test
    fun `small shapes stay a single quad`() {
        val quad = ShapeBands.Rect(0f, 0f, 30f, 20f)
        assertEquals(null, ShapeBands.split(quad, 1f, 1f, 28f, 18f, inset = 4f))
    }

    @Test
    fun `middle gradient matches the shader blend`() {
        assertEquals(0xFF000000.toInt(), GpuShapes.lerpArgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFF808080.toInt(), GpuShapes.lerpArgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
        assertEquals(0x40FF0000, GpuShapes.lerpArgb(0x40FF0000, 0x40FF0000, 0.3f))
    }

    @Test
    fun `fully clipped pieces have no bounds so Minecraft drops them`() {
        // An empty clip (e.g. a graph on the first frame of its open animation) must not reach the draw
        // with a 0x0 scissor: vanilla skips elements whose bounds are null.
        val empty =
            net.minecraft.client.gui.navigation.ScreenRectangle
                .empty()
        val elsewhere =
            net.minecraft.client.gui.navigation
                .ScreenRectangle(500, 500, 10, 10)
        val pose = org.joml.Matrix3x2f()
        val shape = { clip: net.minecraft.client.gui.navigation.ScreenRectangle? ->
            ShapeRenderState(pose, 0f, 0f, 20f, 20f, 10f, 10f, 10f, 10f, 4f, -1, -1, 0, 0f, 0f, 0f, clip)
        }
        val segment = { clip: net.minecraft.client.gui.navigation.ScreenRectangle? ->
            GraphSegmentRenderState(pose, 0f, 20f, 2f, 5f, 8f, 3f, 3f, -1, -1, 30, 28, 0.6f, 0.26f, clip)
        }
        assertEquals(null, shape(empty).bounds())
        assertEquals(null, shape(elsewhere).bounds())
        assertEquals(null, segment(empty).bounds())
        assertEquals(
            net.minecraft.client.gui.navigation
                .ScreenRectangle(0, 0, 20, 20),
            shape(null).bounds(),
        )
    }

    @Test
    fun `without a registered pipeline shapes fall back to fills`() {
        // JVM tests never register the pipeline, so even with the setting on nothing touches the GPU.
        assertFalse(GpuShapes.available())
        VenusDraw.roundRect(graphics, 10, 20, 100, 40, 0xFF102030.toInt(), 6)
        verify(atLeast = 1) { graphics.fill(any(), any(), any(), any(), 0xFF102030.toInt()) }
    }
}
