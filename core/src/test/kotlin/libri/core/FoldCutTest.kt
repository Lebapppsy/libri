package libri.core

import libri.core.reader.FoldCut
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * The flat part of a page before a curl's fold, at the tilts the curl makes: the fold's normal (cos φ, sin φ), φ within
 * ±0.45 rad (PageCurl.MAX_TILT), the fold moved by its distance; a turn back moves the distance, not the normal.
 */
class FoldCutTest {
    private val w = 400f
    private val h = 600f
    private val out = FloatArray(10)

    private fun points(phi: Float, d0: Float): List<Pair<Float, Float>> {
        val n = FoldCut.flat(cos(phi), sin(phi), d0, w, h, out)
        return (0 until n).map { Pair(out[it * 2], out[it * 2 + 1]) }
    }

    private fun assertPoints(expected: List<Pair<Float, Float>>, actual: List<Pair<Float, Float>>) {
        assertEquals("count: $actual", expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("x of point $i: $actual", expected[i].first, actual[i].first, 0.05f)
            assertEquals("y of point $i: $actual", expected[i].second, actual[i].second, 0.05f)
        }
    }

    @Test fun noTiltTheLeftPartOfThePage() {
        assertPoints(listOf(0f to 0f, 200f to 0f, 200f to 600f, 0f to 600f), points(0f, 200f))
    }

    @Test fun aFoldTiltedOneWayCutsTheTopAndBottomEdges() {
        // φ = 0.3: x·0.9553 + y·0.2955 = 300 crosses the top at x = 314.03 and the bottom at x = 128.43.
        assertPoints(listOf(0f to 0f, 314.03f to 0f, 128.43f to 600f, 0f to 600f), points(0.3f, 300f))
    }

    @Test fun aFoldTiltedTheOtherWayCutsTheTopAndRightEdgesFivePoints() {
        // φ = −0.3: x·0.9553 − y·0.2955 = 300 crosses the top at x = 314.03 and the right edge at y = 277.92; the lower
        // right corner is before the fold.
        assertPoints(listOf(0f to 0f, 314.03f to 0f, 400f to 277.92f, 400f to 600f, 0f to 600f), points(-0.3f, 300f))
    }

    @Test fun aCornerExactlyOnTheFoldIsTakenOnce() {
        // The fold through the corner (400, 0) at φ = 0.3: the corner once, then where the bottom edge crosses.
        val phi = 0.3f
        assertPoints(listOf(0f to 0f, 400f to 0f, 214.40f to 600f, 0f to 600f), points(phi, 400f * cos(phi)))
    }

    @Test fun theWholePageBeforeTheFoldOrNoneOfIt() {
        assertPoints(listOf(0f to 0f, 400f to 0f, 400f to 600f, 0f to 600f), points(0.45f, 1000f))
        assertPoints(emptyList(), points(0.45f, -1f))
        // Tilted the other way the lower left corner reaches furthest back (x·cos φ + y·sin φ = −261.6 there).
        assertPoints(emptyList(), points(-0.45f, -300f))
    }
}
