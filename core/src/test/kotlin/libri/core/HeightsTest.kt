package libri.core

import libri.core.reader.Heights
import libri.core.reader.TileKind
import libri.core.reader.TileSpec
import libri.core.reader.renderHeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A paper's height worked out from its lit tile. */
class HeightsTest {
    private fun correlation(a: FloatArray, b: FloatArray): Double {
        val ma = a.average()
        val mb = b.average()
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { val x = a[i] - ma; val y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y }
        return ab / Math.sqrt(aa * bb)
    }

    @Test fun aHeightsGrainIsHowWideItsRidgesAndValleysAre() {
        // Ribs 16 px apart are ridges and valleys 8 px wide, whichever way they run.
        val side = 64
        val across = IntArray(side * side) { i -> Math.round(128 + 100 * Math.sin(2 * Math.PI * (i % side) / 16.0)).toInt() }
        val down = IntArray(side * side) { i -> Math.round(128 + 60 * Math.sin(2 * Math.PI * (i / side) / 16.0)).toInt() }
        assertEquals(8.0, Heights.grain(side, side) { across[it] }, 0.5)
        assertEquals(8.0, Heights.grain(side, side) { down[it] }, 0.5)
        // A finer weave, a finer grain; a flat tile has none.
        val fine = IntArray(side * side) { i -> Math.round(128 + 100 * Math.sin(2 * Math.PI * (i % side) / 4.0)).toInt() }
        assertEquals(2.0, Heights.grain(side, side) { fine[it] }, 0.4)
        assertEquals(0.0, Heights.grain(side, side) { 128 }, 0.0)
    }

    @Test fun aTileLitFromTheTopLeftGivesBackItsHeight() {
        // A known height (a felted sheet's), lit as Papyrus's tile was made (the shift toward the light 0.45 and 0.9 px here,
        // a little flat height), then solved: what comes back is that height.
        val side = 64
        val px = renderHeight(TileSpec(size = side, cells = listOf(1, 1), octaves = 1, seed = 5, kind = TileKind.SURFACE, amount = 0.05, dark = false), 1.0)!!
        val height = FloatArray(side * side) { px.at(it * 4).toFloat() }
        val tile = Heights.light(height, side, 0.45, 0.9, 0.30, 0.05)
        val solved = Heights.fromLit(tile, side, 0.45, 0.9, 0.30, 0.05)
        // Much nearer the height than the tile is, which has the light in it.
        assertTrue("got back ${correlation(solved, height)}, the tile ${correlation(tile, height)}", correlation(solved, height) > 0.9 && correlation(solved, height) > correlation(tile, height) + 0.15)
        // Lit again, it is the tile.
        assertTrue("relit ${correlation(Heights.light(solved, side, 0.45, 0.9, 0.30, 0.05), tile)}", correlation(Heights.light(solved, side, 0.45, 0.9, 0.30, 0.05), tile) > 0.95)
    }
}
