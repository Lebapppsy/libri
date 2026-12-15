package libri.app

import libri.app.screens.reader.ReaderTouches.Companion.stillTurn
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A finger on a book of text (screens/reader/ReaderTouches): which way a drag of scrolled text with E-ink on turns it as
 * the finger lifts, and how long the drag must be.
 */
class ReaderTouchesTest {
    @Test fun aDragUpTurnsOn() {
        assertEquals(1, stillTurn(-100f, 1f))
    }

    @Test fun aDragDownTurnsBack() {
        assertEquals(-1, stillTurn(100f, 1f))
    }

    @Test fun aDragOfTwentyFourDpOrLessTurnsNothing() {
        assertEquals(0, stillTurn(0f, 1f))
        assertEquals(0, stillTurn(-48f, 2f))
        assertEquals(0, stillTurn(48f, 2f))
        assertEquals(1, stillTurn(-49f, 2f))
        assertEquals(-1, stillTurn(49f, 2f))
    }

    @Test fun theShortestDragGrowsWithTheScreensDensity() {
        // 60 px is past 24 dp at two pixels to the dp, short of it at three.
        assertEquals(1, stillTurn(-60f, 2f))
        assertEquals(0, stillTurn(-60f, 3f))
    }
}
