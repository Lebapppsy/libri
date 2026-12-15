package libri.app

import libri.app.kit.PagerMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The Pager's arithmetic (kit/Pager): which page a released drag settles on by its speed, how far a drag may go, how
 * the pages go round or stop at the ends, and how a still pager's pages fade so that never two show at once.
 */
class PagerMathTest {
    private val fling = 1500f

    @Test fun aSlowReleaseSettlesOnTheNearestPage() {
        assertEquals(2, PagerMath.settle(2.4f, 0f, 5, loop = true))
        assertEquals(3, PagerMath.settle(2.6f, 0f, 5, loop = true))
        assertEquals(3, PagerMath.settle(2.6f, -900f, 5, loop = true))
        assertEquals(2, PagerMath.settle(2.4f, 900f, 5, loop = true))
        // A speed of 1000 px a second is still slow.
        assertEquals(2, PagerMath.settle(2.2f, -1000f, 5, loop = true))
        assertEquals(3, PagerMath.settle(2.8f, 1000f, 5, loop = true))
    }

    @Test fun aFlingGoesOnOrBackAPageHoweverLittleTheDragMoved() {
        // Toward the next page (the finger going left) after a short drag on from page 2.
        assertEquals(3, PagerMath.settle(2.05f, -fling, 5, loop = true))
        // Back after nearly reaching page 3: the page it came from.
        assertEquals(2, PagerMath.settle(2.95f, fling, 5, loop = true))
        // Back from page 2 a little: page 1.
        assertEquals(1, PagerMath.settle(1.9f, fling, 5, loop = true))
    }

    @Test fun aFlingPastTheLastPageGoesRoundWhenThePagesGoRound() {
        // Places past either end: settleAt wraps them, so the pages glide on to the first or back to the last.
        assertEquals(5, PagerMath.settle(4.1f, -fling, 5, loop = true))
        assertEquals(-1, PagerMath.settle(-0.3f, fling, 5, loop = true))
        assertEquals(0, PagerMath.wrap(5, 5))
        assertEquals(4, PagerMath.wrap(-1, 5))
    }

    @Test fun aFlingPastTheLastPageStopsThereWhenThePagesDoNotGoRound() {
        assertEquals(4, PagerMath.settle(4f, -fling, 5, loop = false))
        assertEquals(4, PagerMath.settle(4.6f, 0f, 5, loop = false))
        assertEquals(0, PagerMath.settle(0f, fling, 5, loop = false))
        assertEquals(0, PagerMath.settle(-0.4f, fling, 5, loop = false))
        assertEquals(0, PagerMath.settle(0f, -fling, 1, loop = false))
    }

    @Test fun anIndexWrapsIntoThePagesFromEitherSide() {
        for (count in 1..6) for (i in -20..20) {
            val w = PagerMath.wrap(i, count)
            assertTrue("$i of $count: $w", w in 0 until count)
            assertEquals("$i of $count", 0, Math.floorMod(i - w, count))
        }
        assertEquals(2, PagerMath.wrap(12, 5))
        assertEquals(4, PagerMath.wrap(-6, 5))
    }

    @Test fun aDragStaysWithinAPageOfWhereItStarted() {
        val w = 100f
        assertEquals(300f, PagerMath.held(399f, w, 2, 5, loop = true))
        assertEquals(100f, PagerMath.held(42f, w, 2, 5, loop = true))
        assertEquals(250f, PagerMath.held(250f, w, 2, 5, loop = true))
        // Round past the ends where the pages go round.
        assertEquals(-60f, PagerMath.held(-60f, w, 0, 5, loop = true))
        assertEquals(-100f, PagerMath.held(-180f, w, 0, 5, loop = true))
        assertEquals(500f, PagerMath.held(530f, w, 4, 5, loop = true))
    }

    @Test fun aDragStopsAtTheEndsWhenThePagesDoNotGoRound() {
        val w = 100f
        assertEquals(0f, PagerMath.held(-60f, w, 0, 5, loop = false))
        assertEquals(400f, PagerMath.held(470f, w, 4, 5, loop = false))
        assertEquals(330f, PagerMath.held(330f, w, 4, 5, loop = false))
        // A single page does not move.
        assertEquals(0f, PagerMath.held(35f, w, 0, 1, loop = false))
    }

    @Test fun aPageStandsTheShortWayRoundFromThePlaceShown() {
        // On the last of five pages, the first stands just after it and the last but one just before.
        assertEquals(1f, PagerMath.distance(0, 4f, 5, loop = true))
        assertEquals(-1f, PagerMath.distance(3, 4f, 5, loop = true))
        assertEquals(-1f, PagerMath.distance(4, 0f, 5, loop = true))
        // Where they do not go round, they stand in a row.
        assertEquals(-4f, PagerMath.distance(0, 4f, 5, loop = false))
        assertEquals(4f, PagerMath.distance(4, 0f, 5, loop = false))
        // A single page is never moved round.
        assertEquals(-0.5f, PagerMath.distance(0, 0.5f, 1, loop = true))
    }

    @Test fun everyPageHasOnePlaceRoundTheRing() {
        // Each page within half the ring of the place shown, on one side only, whatever the place.
        for (count in 2..6) for (step in -8..(count + 1) * 8) {
            val pos = step / 8f
            for (i in 0 until count) {
                val d = PagerMath.distance(i, pos, count, loop = true)
                assertTrue("page $i of $count at $pos: $d", d >= -count / 2f && d < count / 2f)
                val turns = (i - pos - d) / count
                assertEquals("page $i of $count at $pos", Math.round(turns).toFloat(), turns, 1e-4f)
            }
        }
    }

    @Test fun showingAPageGoesTheShorterWayRound() {
        // From the last of five pages to the first: on one, not back four.
        assertEquals(5, PagerMath.nearest(0, 4f, 5))
        assertEquals(-1, PagerMath.nearest(4, 0f, 5))
        assertEquals(2, PagerMath.nearest(2, 0f, 5))
        assertEquals(3, PagerMath.nearest(3, 2.6f, 5))
        for (count in 1..6) for (target in 0 until count) for (step in -4..(count + 1) * 4) {
            val pos = step / 4f
            val to = PagerMath.nearest(target, pos, count)
            assertEquals("$target of $count from $pos", target, PagerMath.wrap(to, count))
            assertTrue("$target of $count from $pos: $to", abs(to - pos) <= count / 2f)
        }
    }

    @Test fun aStillPageFadesOutByHalfwayToTheNext() {
        assertEquals(1f, PagerMath.alpha(0f))
        assertEquals(0.5f, PagerMath.alpha(0.25f))
        assertEquals(0.5f, PagerMath.alpha(-0.25f))
        assertEquals(0f, PagerMath.alpha(0.5f))
        assertEquals(0f, PagerMath.alpha(-0.75f))
        assertEquals(0f, PagerMath.alpha(3f))
    }

    @Test fun aStillPagerNeverShowsTwoPagesAtOnce() {
        val count = 4
        for (loop in listOf(true, false)) {
            val steps = if (loop) -20..(count + 1) * 20 else 0..(count - 1) * 20
            for (step in steps) {
                val pos = step / 20f
                val seen = (0 until count).filter { PagerMath.alpha(PagerMath.distance(it, pos, count, loop)) > 0f }
                assertTrue("loop $loop at $pos: $seen", seen.size <= 1)
                // At rest on a page, that page is whole.
                if (step % 20 == 0) {
                    val page = PagerMath.wrap(Math.floorDiv(step, 20), count)
                    assertEquals("loop $loop at $pos", 1f, PagerMath.alpha(PagerMath.distance(page, pos, count, loop)))
                }
            }
        }
    }
}
