package libri.core

import libri.core.reader.popupPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The selection's popup by its words: the bar over them and the card under, each moved to the other side, never off the screen. */
class PopupPlaceTest {
    private val screenW = 1080f
    private val ceiling = 100f
    private val floor = 2200f
    private val edge = 20f
    private val gap = 10f

    private fun place(wordsTop: Float, wordsBottom: Float, left: Float = 400f, right: Float = 600f, cardH: Float = 500f) =
        popupPlace(left, right, wordsTop - gap, wordsBottom + gap, 600f, 120f, 900f, cardH, ceiling, floor, screenW, edge, gap)

    @Test fun theBarOverTheWordsAndTheCardUnderThem() {
        val p = place(1000f, 1050f)
        assertEquals(1000f - gap - 120f, p.barY, 0f)
        assertEquals(1050f + gap, p.cardY, 0f)
        assertEquals(0f, p.short, 0f)
    }

    @Test fun eachCenteredOnTheWordsAndNeverPastTheEdges() {
        val mid = place(1000f, 1050f)
        assertEquals(500f - 300f, mid.barX, 0f)
        val atLeft = place(1000f, 1050f, left = 0f, right = 40f)
        assertEquals(edge, atLeft.barX, 0f)
        assertEquals(edge, atLeft.cardX, 0f)
        val atRight = place(1000f, 1050f, left = 1040f, right = 1080f)
        assertEquals(screenW - 600f - edge, atRight.barX, 0f)
        assertEquals(screenW - 900f - edge, atRight.cardX, 0f)
    }

    @Test fun withNoRoomOverTheWordsTheBarGoesUnderAndTheCardPastIt() {
        val p = place(150f, 200f)
        assertEquals(200f + gap, p.barY, 0f)
        assertEquals(200f + gap + 120f + gap, p.cardY, 0f)
    }

    @Test fun withNoRoomUnderTheWordsTheCardGoesOverPastTheBar() {
        val p = place(1900f, 1950f)
        assertEquals(1900f - gap - 120f, p.barY, 0f)
        assertEquals(1900f - gap - 120f - gap - 500f, p.cardY, 0f)
    }

    @Test fun withRoomNeitherWayTheCardTakesTheLargerAndSaysHowShort() {
        val p = place(1000f, 1050f, cardH = 1500f)
        // Under: 2200 - 1060 = 1140; over: 870 - 10 - 100 = 760. The larger is under; till the meaning is cut to it the
        // card stands whole on the screen, its foot on the floor.
        assertEquals(floor - 1500f, p.cardY, 0f)
        assertEquals(1500f - 1140f, p.short, 1e-3f)
    }

    @Test fun neverPastTheCeilingOrTheFloor() {
        for (top in 0..2300 step 25) for (cardH in listOf(0f, 200f, 800f, 2500f)) {
            val p = place(top.toFloat(), top + 50f, cardH = cardH)
            assertTrue("bar at $top", p.barY >= ceiling && (p.barY + 120f <= floor || p.barY == ceiling))
            assertTrue("card at $top, $cardH", p.cardY >= ceiling && (p.cardY + cardH <= floor || p.cardY == ceiling))
        }
    }
}
