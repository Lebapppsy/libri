package libri.core

import libri.core.stats.WallLayout
import libri.core.stats.mosaicWeight
import libri.core.stats.wallMosaic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The Wall as a mosaic, in the box a picture has under its title (320 by 340 units): every cover at its own shape, none
 * over another, one gap between neighbors, the box filled, the better rated bigger.
 */
class WallMosaicTest {
    private val book = 1.5
    private val audio = 1.0
    private val width = 320.0
    private val height = 340.0
    private val gap = 4.0

    /** A made list of `n` covers, the best rated first as the Wall gives them: every fourth an audiobook. */
    private fun covers(n: Int): Pair<List<Double>, List<Double>> {
        val stars = List(n) { listOf(5.0, 5.0, 4.5, 4.0, 4.0, 3.5, 3.0, 3.0, 2.5, 0.0, 0.0)[it * 11 / n] }
        val tall = List(n) { if (it % 4 == 3) audio else book }
        return tall to stars
    }

    private class Box(val x: Double, val y: Double, val w: Double, val h: Double)

    private fun boxes(g: WallLayout) = g.tiles.map { Box(it.x, it.y, it.w, it.h) } + listOfNotNull(g.moreTile).map { Box(it.x, it.y, it.w, it.h) }

    /** Every box inside the box given, none nearer another than the gap. */
    private fun sound(g: WallLayout) {
        val all = boxes(g)
        for (b in all) {
            assertTrue(b.x >= -0.01 && b.y >= -0.01)
            assertTrue(b.x + b.w <= width + 0.01)
            assertTrue(b.y + b.h <= height + 0.01)
        }
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]
            val b = all[j]
            assertTrue(a.x + a.w + gap <= b.x + 0.01 || b.x + b.w + gap <= a.x + 0.01 || a.y + a.h + gap <= b.y + 0.01 || b.y + b.h + gap <= a.y + 0.01)
        }
    }

    private fun filled(g: WallLayout): Double = boxes(g).sumOf { it.w * it.h } / (width * height)

    @Test fun everyCoverKeepsItsOwnShape() {
        for (n in listOf(1, 2, 3, 5, 12, 24, 40)) {
            val (tall, stars) = covers(n)
            val g = wallMosaic(tall, stars, width, height, gap)!!
            assertEquals(n, g.tiles.size)
            assertEquals((0 until n).toSet(), g.tiles.map { it.index }.toSet())
            for (t in g.tiles) assertEquals("cover ${t.index} of $n", tall[t.index], t.h / t.w, 0.001)
            sound(g)
        }
    }

    @Test fun theBoxIsFilled() {
        // Covers and the gaps between them take the box: what the covers alone hold is most of it.
        for (n in listOf(12, 24, 40)) {
            val (tall, stars) = covers(n)
            val g = wallMosaic(tall, stars, width, height, gap)!!
            assertTrue("$n covers hold ${filled(g)}", filled(g) > 0.78)
        }
    }

    @Test fun itIsAMosaicNotRows() {
        val (tall, stars) = covers(24)
        val g = wallMosaic(tall, stars, width, height, gap)!!
        val widths = g.tiles.filter { tall[it.index] == book }.map { it.w }
        // Big and small together: the biggest book at least twice the smallest across.
        assertTrue(widths.max() >= 2 * widths.min())
        // And no cut runs the box's whole width between two rows of covers, as the old Wall's rows did, more than once.
        val rowCuts = g.tiles.map { it.y + it.h }.distinct().count { y ->
            y < height - 20 && g.tiles.none { it.y < y - 0.01 && it.y + it.h > y + 0.01 } && g.tiles.sumOf { if (abs(it.y + it.h - y) < 0.01) it.w + gap else 0.0 } >= width - 1
        }
        assertTrue("whole-width cuts: $rowCuts", rowCuts <= 2)
    }

    @Test fun ofTwoOfOneShapeTheBetterRatedIsNeverSmaller() {
        for (n in listOf(12, 24, 40)) {
            val (tall, stars) = covers(n)
            val g = wallMosaic(tall, stars, width, height, gap)!!.tiles.associateBy { it.index }
            for (i in 0 until n) for (j in 0 until n) {
                if (tall[i] == tall[j] && mosaicWeight(stars[i], n) > mosaicWeight(stars[j], n)) assertTrue("$i against $j of $n", g[i]!!.w >= g[j]!!.w - 0.01)
            }
        }
    }

    @Test fun theSameCoversGiveTheSameWall() {
        val (tall, stars) = covers(30)
        val a = wallMosaic(tall, stars, width, height, gap)!!.tiles
        val b = wallMosaic(tall, stars, width, height, gap)!!.tiles
        assertEquals(a, b)
    }

    @Test fun everyCoverReadsOrThereIsNoMosaic() {
        for (n in listOf(12, 24, 40, 50, 75, 200)) {
            val (tall, stars) = covers(n)
            val g = wallMosaic(tall, stars, width, height, gap)
            if (g != null) assertTrue("$n covers", g.tiles.minOf { it.w } >= 26.0)
            if (n <= 40) assertTrue("$n covers stand as a mosaic", g != null)
            if (n >= 75) assertNull("$n covers are too many for one", g)
        }
    }

    @Test fun allAudiobooksAndNone() {
        val g = wallMosaic(List(6) { audio }, List(6) { 4.0 }, width, height, gap)!!
        for (t in g.tiles) assertEquals(t.w, t.h, 0.001)
        sound(g)
        assertEquals(0, wallMosaic(emptyList(), emptyList(), width, height, gap)!!.tiles.size)
    }
}
