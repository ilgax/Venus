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
    fun `without a registered pipeline shapes fall back to fills`() {
        // JVM tests never register the pipeline, so even with the setting on nothing touches the GPU.
        assertFalse(GpuShapes.available())
        VenusDraw.roundRect(graphics, 10, 20, 100, 40, 0xFF102030.toInt(), 6)
        verify(atLeast = 1) { graphics.fill(any(), any(), any(), any(), 0xFF102030.toInt()) }
    }
}
