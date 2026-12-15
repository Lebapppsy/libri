package libri.app

import libri.app.page.TurnState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A page view's turn as it runs (page/TurnState): which turns tapped meanwhile wait behind it and how many, the order they
 * come off in, how quick they run, and the numbers for the Curl's picture of scrolled text.
 */
class TurnStateTest {
    @Test fun aNewStateHasNothingQueuedAndRunsAtItsOwnPace() {
        val t = TurnState()
        assertEquals(0, t.nextQueued())
        assertEquals(1f, t.hurry, 0f)
        assertNull(t.finishing)
    }

    @Test fun aTurnEitherWayWaitsWhenNoneIsQueued() {
        val t = TurnState()
        assertTrue(t.waits(1))
        assertTrue(t.waits(-1))
    }

    @Test fun aTurnTheOtherWayDoesNotWaitBehindQueuedOnes() {
        val t = TurnState()
        t.queue(1, 3)
        assertTrue(t.waits(1))
        assertFalse(t.waits(-1))
    }

    @Test fun queuedTurnsComeOffOneAtATimeThenNone() {
        val t = TurnState()
        t.queue(-1, 3)
        t.queue(-1, 3)
        assertEquals(-1, t.nextQueued())
        assertEquals(-1, t.nextQueued())
        assertEquals(0, t.nextQueued())
    }

    @Test fun noMoreThanTheMostWait() {
        val t = TurnState()
        repeat(5) { t.queue(1, 3) }
        assertEquals(listOf(1, 1, 1, 0), List(4) { t.nextQueued() })
    }

    @Test fun aQueuedTurnRunsQuickerUntilNoneIsLeft() {
        val t = TurnState()
        t.queue(1, 3)
        t.queue(1, 3)
        // The view takes each off as a turn ends and runs it quicker.
        assertEquals(1, t.nextQueued())
        t.quicker(0.5f)
        assertEquals(1, t.nextQueued())
        assertEquals(0.5f, t.hurry, 0f)
        assertEquals(0, t.nextQueued())
        assertEquals(1f, t.hurry, 0f)
    }

    @Test fun onceTheQueueIsEmptyATurnTheOtherWayWaitsAgain() {
        val t = TurnState()
        t.queue(1, 3)
        t.nextQueued()
        assertTrue(t.waits(-1))
    }

    @Test fun droppedTurnsNoLongerWait() {
        val t = TurnState()
        t.queue(1, 3)
        t.queue(1, 3)
        t.dropQueued()
        assertTrue(t.waits(-1))
        assertEquals(0, t.nextQueued())
    }

    @Test fun aResetDropsTheQueueAndThePace() {
        val t = TurnState()
        t.queue(1, 3)
        t.quicker(0.4f)
        t.reset()
        assertEquals(1f, t.hurry, 0f)
        assertTrue(t.waits(-1))
        assertEquals(0, t.nextQueued())
    }

    @Test fun eachPictureOfScrolledTextGetsANewNumberBelowAnyPages() {
        // A page's content number counts up from 0 (KeptPage): the pictures' start at -2 and only go down, so none is a page's.
        val t = TurnState()
        val numbers = List(4) { t.newShownContent() }
        assertEquals(listOf(-2, -3, -4, -5), numbers)
        assertEquals(-5, t.shownContent)
    }
}
