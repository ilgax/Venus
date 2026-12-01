package dev.ilgax.venus.client.ui.render

import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.gpu.GpuShapes
import dev.ilgax.venus.client.ui.render.gpu.IconPipeline
import dev.ilgax.venus.client.ui.render.gpu.PixelSprites
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Hand-drawn 9px line icons rasterized from tiny bitmaps. Runs of set pixels are
 * merged into single fills so each icon costs only a few draw calls. Icons are
 * keyed by the page `icon` string from the UI profile; unknown keys fall back
 * to a neutral dot glyph so custom pages still render something sensible.
 */
object VenusIcons {
    const val SIZE = 9

    /** Icons the GPU draws from a signed distance when it can. */
    private val SHADED = mapOf("close" to IconPipeline.Kind.CLOSE, "gear" to IconPipeline.Kind.GEAR)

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
            "gear" to
                compile(
                    "....#....",
                    ".#.###.#.",
                    "..##.##..",
                    ".##...##.",
                    "###...###",
                    ".##...##.",
                    "..##.##..",
                    ".#.###.#.",
                    "....#....",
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
            // A package box: the Plugins / Mods page.
            "plugins" to
                compile(
                    "...###...",
                    ".##...##.",
                    "#.......#",
                    "###...###",
                    "#..###..#",
                    "#...#...#",
                    "#...#...#",
                    ".##.#.##.",
                    "...###...",
                ),
            // A lightning bolt: the Events page.
            "events" to
                compile(
                    ".....##..",
                    "....##...",
                    "...##....",
                    "..##.....",
                    ".#######.",
                    ".....##..",
                    "....##...",
                    "...##....",
                    "..#......",
                ),
            // A stopwatch: the Profiler page.
            "profiler" to
                compile(
                    "...###...",
                    "....#....",
                    "..#####..",
                    ".#.....#.",
                    "#...#...#",
                    "#...##..#",
                    "#.......#",
                    ".#.....#.",
                    "..#####..",
                ),
            // A box with a down arrow: the Backups page.
            "backups" to
                compile(
                    "....#....",
                    "....#....",
                    "..#.#.#..",
                    "...###...",
                    "#...#...#",
                    "#.......#",
                    "#.......#",
                    "#.......#",
                    "#########",
                ),
            // Two stacked server units with status lights: the Server Settings page.
            "server" to
                compile(
                    "#########",
                    "#.......#",
                    "#.##...##",
                    "#.......#",
                    "#########",
                    "#.......#",
                    "#.##...##",
                    "#.......#",
                    "#########",
                ),
            // A clock: the Activity page.
            "activity" to
                compile(
                    "..#####..",
                    ".#..#..#.",
                    "#...#...#",
                    "#...#...#",
                    "#...###.#",
                    "#.......#",
                    "#.......#",
                    ".#.....#.",
                    "..#####..",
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
        // Icons with a shader version are drawn smooth, as strokes, instead of from pixels.
        val kind = SHADED[name]
        if (kind != null && GpuShapes.iconsAvailable()) {
            GpuShapes.icon(g, kind, x + SIZE / 2f, y + SIZE / 2f, SIZE.toFloat(), color)
            return
        }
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
     * The Venus mark ([LogoMark], "dawn and dusk") in gold to rose, centred on ([cx], [cy]).
     * [radius] sizes it like the old planet logo did: the mark is (radius + 5) × 2 GUI units
     * square. [rise] (0..1) lifts the planets into place for an opening animation.
     */
    fun logo(
        g: GuiGraphicsExtractor,
        cx: Int,
        cy: Int,
        radius: Int = 6,
        alpha: Float = 1f,
        rise: Float = 1f,
    ) {
        val size = (radius + 5) * 2
        val gold = VenusDraw.withAlpha(VenusTheme.ACCENT, alpha)
        val rose = VenusDraw.withAlpha(VenusTheme.ACCENT_2, alpha)
        if (GpuShapes.logoAvailable()) {
            GpuShapes.logo(g, cx.toFloat(), cy.toFloat(), size.toFloat(), gold, rose, rise)
            return
        }
        // Fill path: the same mark rasterised once at this size, in the theme's colours.
        val sprite =
            PixelSprites.colorSprite("logo_${size}_${VenusTheme.ACCENT}_${VenusTheme.ACCENT_2}", size, size) { x, y ->
                val unit = LogoMark.EXTENT * 2f / size
                val mx = (x + 0.5f) * unit - LogoMark.EXTENT
                val my = (y + 0.5f) * unit - LogoMark.EXTENT
                // The big planet is gold with rose belts; the rest shades along the gradient.
                val belts = LogoMark.planetBands(mx, my, unit)
                val color = VenusDraw.blendArgb(VenusTheme.ACCENT, VenusTheme.ACCENT_2, belts ?: LogoMark.gradient(mx, my))
                VenusDraw.withAlpha(color, LogoMark.coverage(mx, my, unit))
            }
        if (sprite != null) {
            PixelSprites.draw(g, sprite, cx - size / 2, cy - size / 2, VenusDraw.withAlpha(0xFFFFFFFF.toInt(), alpha))
            return
        }
        // No textures (tests): the horizon and the two planets.
        val unit = size / (LogoMark.EXTENT * 2f)
        VenusDraw.rect(g, cx - (LogoMark.BAR * unit).toInt(), cy, (LogoMark.BAR * 2 * unit).toInt(), 1, gold)
        VenusDraw.disc(
            g,
            cx + (LogoMark.PLANET_X * unit).toInt(),
            cy + (LogoMark.PLANET_Y * unit).toInt(),
            (LogoMark.PLANET_R * unit).toInt().coerceAtLeast(1),
            gold,
        )
        VenusDraw.disc(
            g,
            cx + (LogoMark.MOON_X * unit).toInt(),
            cy + (LogoMark.MOON_Y * unit).toInt(),
            (LogoMark.MOON_R * unit).toInt().coerceAtLeast(1),
            rose,
        )
    }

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
