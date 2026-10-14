package dev.ilgax.venus.client.ui.render

import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import dev.ilgax.venus.client.ui.render.gpu.PixelSprites
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Hand-drawn 9px line icons rasterized from tiny bitmaps. Runs of set pixels are
 * merged into single fills so each icon costs only a few draw calls. Icons are
 * keyed by the page `icon` string from the UI profile; unknown keys fall back
 * to a neutral dot glyph so custom pages still render something sensible.
 */
object VenusIcons {
    const val SIZE = 9

    private val glyphs: Map<String, List<IntArray>> =
        mapOf(
            "dashboard" to
                compile(
                    "###.#####",
                    "#.#.#...#",
                    "###.#...#",
                    "....#####",
                    ".........",
                    "#####.###",
                    "#...#.#.#",
                    "#...#.###",
                    "#####....",
                ),
            "players" to
                compile(
                    "...###...",
                    "..#...#..",
                    "..#...#..",
                    "..#...#..",
                    "...###...",
                    ".........",
                    "..#####..",
                    ".#.....#.",
                    "#########",
                ),
            "files" to
                compile(
                    "####.....",
                    "#...#....",
                    "#....####",
                    "#.......#",
                    "#.......#",
                    "#.......#",
                    "#.......#",
                    "#########",
                    ".........",
                ),
            "console" to
                compile(
                    "#########",
                    "#.......#",
                    "#.#.....#",
                    "#..#....#",
                    "#...#...#",
                    "#..#....#",
                    "#.#..##.#",
                    "#.......#",
                    "#########",
                ),
            "access" to
                compile(
                    "..#####..",
                    ".#.....#.",
                    ".#.....#.",
                    "#########",
                    "#.......#",
                    "#...#...#",
                    "#...#...#",
                    "#.......#",
                    "#########",
                ),
            "settings" to
                compile(
                    "..#......",
                    "#########",
                    "..#......",
                    "......#..",
                    "#########",
                    "......#..",
                    "...#.....",
                    "#########",
                    "...#.....",
                ),
            "edit" to
                compile(
                    "......##.",
                    ".....#..#",
                    "....#..#.",
                    "...#..#..",
                    "..#..#...",
                    ".#..#....",
                    "#..#.....",
                    "#.#......",
                    "##.......",
                ),
            "close" to
                compile(
                    ".........",
                    ".#.....#.",
                    "..#...#..",
                    "...#.#...",
                    "....#....",
                    "...#.#...",
                    "..#...#..",
                    ".#.....#.",
                    ".........",
                ),
            "search" to
                compile(
                    ".####....",
                    "#....#...",
                    "#....#...",
                    "#....#...",
                    "#....#...",
                    ".####....",
                    ".....##..",
                    "......##.",
                    ".......##",
                ),
            "folder" to
                compile(
                    ".........",
                    "###......",
                    "#..#####.",
                    "#.......#",
                    "#.......#",
                    "#.......#",
                    "#########",
                    ".........",
                    ".........",
                ),
            "file" to
                compile(
                    ".#####...",
                    ".#...##..",
                    ".#....##.",
                    ".#.....#.",
                    ".#.###.#.",
                    ".#.....#.",
                    ".#.###.#.",
                    ".#.....#.",
                    ".#######.",
                ),
            "link" to
                compile(
                    ".........",
                    "....####.",
                    "...#...#.",
                    "..#..#.#.",
                    "....#....",
                    ".#.#..#..",
                    ".#...#...",
                    ".####....",
                    ".........",
                ),
            "back" to
                compile(
                    ".........",
                    "...#.....",
                    "..#......",
                    ".########",
                    "..#......",
                    "...#.....",
                    ".........",
                    ".........",
                    ".........",
                ),
            "dot" to
                compile(
                    ".........",
                    ".........",
                    "...###...",
                    "..#####..",
                    "..#####..",
                    "..#####..",
                    "...###...",
                    ".........",
                    ".........",
                ),
        )

    fun has(name: String): Boolean = name in glyphs

    private val glyphNames = glyphs.keys.toList()

    /** Every glyph side by side in one texture, so all icons on screen draw as one batch. */
    private fun atlas(): PixelSprites.Sprite? =
        PixelSprites.sprite("icons", SIZE * glyphNames.size, SIZE) { x, y ->
            val runs = glyphs.getValue(glyphNames[x / SIZE])[y]
            val column = x % SIZE
            (runs.indices step 2).any { column >= runs[it] && column < runs[it + 1] }
        }

    fun draw(
        g: GuiGraphicsExtractor,
        name: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        val atlas = if (GpuShapes.available()) atlas() else null
        if (atlas != null) {
            val index = glyphNames.indexOf(name).takeIf { it >= 0 } ?: glyphNames.indexOf("dot")
            PixelSprites.draw(g, atlas, x, y, color, u = index * SIZE, width = SIZE, height = SIZE)
            return
        }
        val rows = glyphs[name] ?: glyphs.getValue("dot")
        rows.forEachIndexed { row, runs ->
            var i = 0
            while (i < runs.size) {
                g.fill(x + runs[i], y + row, x + runs[i + 1], y + row + 1, color)
                i += 2
            }
        }
    }

    /**
     * The Venus mark: a gold-to-rose planet with a tilted orbit ring and a tiny
     * satellite that slowly circles it. [size] is the planet diameter.
     */
    fun logo(
        g: GuiGraphicsExtractor,
        cx: Int,
        cy: Int,
        radius: Int = 6,
        alpha: Float = 1f,
    ) {
        val ringA = radius + 5f
        val ringB = (radius + 5f) * 0.32f
        val tilt = -0.32f
        val ringColor = VenusDraw.withAlpha(VenusTheme.ACCENT, 0.55f * alpha)
        // Back half of the ring sits behind the planet.
        drawRing(g, cx, cy, ringA, ringB, tilt, ringColor, back = true)
        VenusDraw.disc(g, cx, cy, radius + 2, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.10f * alpha))
        VenusDraw.gradientDisc(
            g,
            cx,
            cy,
            radius,
            VenusDraw.withAlpha(VenusTheme.ACCENT, alpha),
            VenusDraw.withAlpha(VenusTheme.ACCENT_2, alpha),
        )
        // Soft specular highlight.
        VenusDraw.disc(
            g,
            cx - radius / 3,
            cy - radius / 3,
            (radius / 3).coerceAtLeast(1),
            VenusDraw.withAlpha(
                0xFFFFFFFF.toInt(),
                0.22f * alpha,
            ),
        )
        drawRing(g, cx, cy, ringA, ringB, tilt, ringColor, back = false)
        // Satellite
        val angle = Motion.phase(9000f) * 2f * PI.toFloat() + 0.6f
        val (sx, sy) = ringPoint(cx, cy, ringA, ringB, tilt, angle)
        if (sin(angle) > 0f || distanceSq(sx, sy, cx, cy) > radius * radius) {
            VenusDraw.disc(g, sx, sy, 1, VenusDraw.withAlpha(VenusTheme.TEXT, alpha))
        }
    }

    private fun drawRing(
        g: GuiGraphicsExtractor,
        cx: Int,
        cy: Int,
        a: Float,
        b: Float,
        tilt: Float,
        color: Int,
        back: Boolean,
    ) {
        if (GpuShapes.available()) {
            // The ring's pixels only depend on its size, so they bake into a sprite once.
            val half = ceil(maxOf(a, b)).toInt() + 1
            val side = half * 2 + 1
            // Only computed if the sprite is baked this frame.
            val points by lazy { ringPixels(half, half, a, b, tilt, back) }
            val sprite =
                PixelSprites.sprite("logo_ring_${if (back) "back" else "front"}_${a}_${b}_$tilt", side, side) { x, y ->
                    (x to y) in points
                }
            if (sprite != null) {
                PixelSprites.draw(g, sprite, cx - half, cy - half, color)
                return
            }
        }
        for ((px, py) in ringPixels(cx, cy, a, b, tilt, back)) g.fill(px, py, px + 1, py + 1, color)
    }

    private fun ringPixels(
        cx: Int,
        cy: Int,
        a: Float,
        b: Float,
        tilt: Float,
        back: Boolean,
    ): Set<Pair<Int, Int>> {
        val points = LinkedHashSet<Pair<Int, Int>>()
        val steps = 72
        for (i in 0 until steps) {
            val angle = i * 2f * PI.toFloat() / steps
            val isBack = sin(angle) < 0f
            if (isBack != back) continue
            points += ringPoint(cx, cy, a, b, tilt, angle)
        }
        return points
    }

    private fun ringPoint(
        cx: Int,
        cy: Int,
        a: Float,
        b: Float,
        tilt: Float,
        angle: Float,
    ): Pair<Int, Int> {
        val ex = a * cos(angle)
        val ey = b * sin(angle)
        val rx = ex * cos(tilt) - ey * sin(tilt)
        val ry = ex * sin(tilt) + ey * cos(tilt)
        return (cx + rx).roundToInt() to (cy + ry).roundToInt()
    }

    private fun distanceSq(
        x: Int,
        y: Int,
        cx: Int,
        cy: Int,
    ): Int = (x - cx) * (x - cx) + (y - cy) * (y - cy)

    /** Encode each row as [start, end) pairs of set-pixel runs. */
    private fun compile(vararg rows: String): List<IntArray> =
        rows.map { row ->
            val runs = mutableListOf<Int>()
            var i = 0
            while (i < row.length) {
                if (row[i] == '#') {
                    val start = i
                    while (i < row.length && row[i] == '#') i++
                    runs += start
                    runs += i
                } else {
                    i++
                }
            }
            runs.toIntArray()
        }
}
