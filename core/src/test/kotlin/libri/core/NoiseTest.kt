package libri.core

import libri.core.reader.TileKind
import libri.core.reader.TileSpec
import libri.core.reader.TilePixels
import libri.core.reader.paperLayers
import libri.core.reader.renderHeight
import libri.core.reader.renderTile
import libri.core.reader.tileKey
import libri.core.reader.tileScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** test/print-ink.test.ts: its cases on the tiles' pixels (noise.ts renderTile and tileKey), left out of PrintInkTest until now. */
class NoiseTest {
    private fun alphaOf(t: TilePixels) = (0 until t.width * t.height).map { t.at(it * 4 + 3) }

    // describe('print papers')
    private val base = TileSpec(size = 40, cells = listOf(1, 1), octaves = 1, seed = 3, kind = TileKind.MOTTLE, amount = 0.05, dark = false)

    @Test fun drawsALitSurfaceThatMostlyShadesALightPageInAWarmBrown() {
        val t = renderTile(base.copy(kind = TileKind.SURFACE, cells = listOf(1, 1)), 1.0)
        val alpha = alphaOf(t)
        assertTrue(alpha.max() < 80)
        assertTrue(alpha.any { it > 0 })
        val shaded = (0 until t.data.size).first { i -> i % 4 == 3 && t.at(i) > 0 && t.at(i - 3) != 255 }
        assertTrue(t.at(shaded - 3) > t.at(shaded - 1))
    }

    @Test fun drawsLaidPaperRibsAcrossNoChainLinesDownRepeatingWithoutASeam() {
        val t = renderTile(base.copy(size = 80, kind = TileKind.LAID, cells = listOf(3, 3), octaves = 2, amount = 0.5, rib = 4.2), 1.0)
        val width = t.width
        fun alpha(x: Int, y: Int) = t.at((y * width + x) * 4 + 3)
        // No column stands out (there is no chain line); the ribs make rows come and go.
        fun column(x: Int) = (0 until width).sumOf { y -> alpha(x, y) }
        assertTrue(column(40) < column(20) * 1.5)
        assertTrue(column(40) > column(20) / 1.5)
        val rows = (0 until width).map { y -> alpha(10, y) }
        assertTrue(rows.max() - rows.min() > 20)
        // Ribs fitted to the tile: the first row and the row after the last match.
        assertTrue(Math.abs(Math.sin((2 * Math.PI * 80) / (80.0 / Math.round(80 / 4.2)))) < 1e-9)
        assertTrue(paperLayers("laid", false).any { it.tile?.kind == TileKind.LAID })
    }

    @Test fun givesTheInkTheHeightAFeltOrLaidSheetOrAToothIsLitFrom() {
        // Felt's surface, Laid's ribs and a tooth are heights before they are lit; the ink grips that height, gray from
        // a valley (0) to a peak (255), repeating as the tile does.
        fun gray(t: TilePixels) = (0 until t.width * t.height).map { t.at(it * 4) }
        val felt = renderHeight(base.copy(kind = TileKind.SURFACE), 1.0)!!
        assertEquals(40, felt.width)
        val f = gray(felt)
        assertTrue("valleys and peaks", f.min() < 70 && f.max() > 185)
        assertTrue("about level on the whole", Math.abs(f.average() - 128) < 20)
        assertTrue("opaque gray", (0 until 40 * 40).all { felt.at(it * 4 + 3) == 255 && felt.at(it * 4) == felt.at(it * 4 + 2) })
        // The height does not change with how strongly the paper is drawn, nor with the page's darkness.
        assertEquals(f, gray(renderHeight(base.copy(kind = TileKind.SURFACE, amount = 0.01, dark = true), 1.0)!!))
        // Laid: rows of ribs, a column the same from top to bottom only where the noise is.
        val laid = renderHeight(base.copy(size = 80, kind = TileKind.LAID, cells = listOf(3, 3), octaves = 2, rib = 4.2), 1.0)!!
        val rows = (0 until 80).map { y -> laid.at((y * 80 + 10) * 4) }
        assertTrue(rows.max() - rows.min() > 100)
        val tooth = renderHeight(base.copy(size = 60, cells = listOf(30, 30), octaves = 2), 1.0)!!
        assertTrue(gray(tooth).toSet().size > 20)
        // The reverse page's words are no height.
        assertEquals(null, renderHeight(base.copy(kind = TileKind.GHOST, line = 25.0), 1.0))
    }

    @Test fun drawsOnionskinLinesOfWordLongSmudgesFromThePageBehindClearBetweenTheLines() {
        val t = renderTile(base.copy(size = 100, kind = TileKind.GHOST, cells = listOf(1, 1), amount = 1.0, line = 25.0), 1.0)
        val width = t.width
        fun row(y: Int) = (0 until width).map { x -> t.at((y * width + x) * 4 + 3) }
        fun sum(y: Int) = row(y).sum()
        // A line of words runs through the middle of each 25 px band, clear at its edge.
        assertTrue(sum(12) > sum(0) * 4)
        assertTrue(row(12).any { it == 0 })
        assertTrue(paperLayers("onion", false).any { it.tile?.kind == TileKind.GHOST })
    }

    // The reverse page's lines are narrow and clear: in each 25 px band a line's smudges take at most 11 rows, and where a
    // line's last word wraps onto its first, the darker of the two shows, not a darker spot (their sum).
    @Test fun drawsTheReversePagesLinesNarrowWithNoDarkSpots() {
        val t = renderTile(base.copy(size = 100, kind = TileKind.GHOST, cells = listOf(1, 1), amount = 0.5, line = 25.0), 1.0)
        val width = t.width
        fun inked(y: Int) = (0 until width).any { x -> t.at((y * width + x) * 4 + 3) > 0 }
        for (band in 0 until 4) {
            val rows = (band * 25 until band * 25 + 25).count { inked(it) }
            assertTrue("band ${band}: ${rows} rows of ink", rows in 1..11)
        }
        assertTrue("no pixel past the line's own strength: ${alphaOf(t).max()}", alphaOf(t).max() <= 128)
    }

    // Grain: an even grain drawn at the screen's density, as much light as shade (it neither dirties nor lifts the page),
    // no part of the tile busier than another.
    @Test fun drawsAnEvenGrainAsMuchLightAsShade() {
        val spec = base.copy(size = 100, kind = TileKind.GRAIN, cells = listOf(1, 1), seed = 91, amount = 0.14)
        assertEquals(2.0, tileScale(spec, 2.6), 0.0)
        val t = renderTile(spec, 2.0)
        val w = t.width
        var light = 0L
        var shade = 0L
        val quarters = LongArray(4)
        for (i in 0 until w * w) {
            val a = t.at(i * 4 + 3)
            if (t.at(i * 4) == 255) light += a else shade += a
            quarters[(if (i % w < w / 2) 0 else 1) + (if (i / w < w / 2) 0 else 2)] += a.toLong()
        }
        assertTrue("light ${light}, shade ${shade}", light > 0 && shade.toDouble() / light in 0.8..1.4)
        assertTrue("even: ${quarters.toList()}", quarters.max() < quarters.min() * 1.1)
    }

    // describe('papers on a dark page')
    private val mottle = TileSpec(size = 60, cells = listOf(60, 60), octaves = 2, seed = 2, kind = TileKind.MOTTLE, amount = 0.2, dark = true)

    private fun pixels(spec: TileSpec, scale: Double = 1.0): List<IntArray> {
        val t = renderTile(spec, scale)
        return (0 until t.width * t.height).map { i -> intArrayOf(t.at(i * 4), t.at(i * 4 + 1), t.at(i * 4 + 2), t.at(i * 4 + 3)) }
    }

    @Test fun lightsItsGrainInAWarmWhiteFainterAndDeepensItsShade() {
        val kinds = listOf(
            mottle,
            mottle.copy(kind = TileKind.RELIEF, cells = listOf(16, 16), depth = 0.3),
            mottle.copy(kind = TileKind.SURFACE, cells = listOf(1, 1)),
            mottle.copy(kind = TileKind.LAID, cells = listOf(3, 3), rib = 4.2),
            mottle.copy(kind = TileKind.GHOST, cells = listOf(1, 1), line = 25.0),
            mottle.copy(kind = TileKind.GRAIN, cells = listOf(1, 1)),
        )
        for (spec in kinds) {
            for (p in pixels(spec).filter { it[3] > 0 }) {
                if (p[0] == 255) assertEquals(spec.kind, listOf(238, 214), listOf(p[1], p[2]))
                else assertEquals(spec.kind, listOf(0, 0, 0), listOf(p[0], p[1], p[2]))
            }
        }
        // More shade than light in an even grain (3.2 × 0.5 against 0.84): the page is not lifted.
        fun sum(light: Boolean) = pixels(mottle).filter { (it[0] == 255) == light }.sumOf { it[3] }
        assertTrue(sum(false).toDouble() / sum(true) > 1.5)
        // A light page's grain as it was.
        assertTrue(pixels(mottle.copy(dark = false)).filter { it[3] > 0 && it[0] == 255 }.all { it[1] == 255 && it[2] == 255 })
    }

    @Test fun lightsOnlyThePeaksOfABlackPageMostOfItsPixelsOffAndKeepsItsTilesApart() {
        val black = pixels(mottle.copy(black = true))
        assertEquals(0, black.count { it[0] != 255 && it[3] > 0 })
        assertTrue(black.count { it[3] == 0 } > black.size * 0.6)
        assertTrue(black.any { it[3] > 0 })
        assertNotEquals(tileKey(mottle), tileKey(mottle.copy(black = true)))
        assertNotEquals(tileKey(mottle), tileKey(mottle.copy(light = 0.6)))
    }

    @Test fun keysATileByEverythingThatShowsInIt() {
        assertEquals("60,60,60,2,2,mottle,0.200,1,1,,0,0,0,0,0", tileKey(mottle))
        assertEquals("250,1,1,1,71,ghost,0.070,1,1,214.226.255,0,25,0,0,1.2", tileKey(mottle.copy(size = 250, cells = listOf(1, 1), octaves = 1, seed = 71, kind = TileKind.GHOST, amount = 0.07, tint = listOf(214, 226, 255), line = 25.0, light = 1.2)))
    }
}
