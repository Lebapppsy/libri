package libri.core

import libri.core.sync.PairingAnswer
import libri.core.sync.PairingAnswer.Card
import libri.core.sync.PairingAnswer.End
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pairing from its third place on: what its card shows after each thing that can happen to it. */
class PairingAnswerTest {
    /** Answered and kept: the card says so and stays, finding the last places, until the search has ended. */
    @Test fun theCardStaysUntilTheSearchHasEnded() {
        val a = PairingAnswer()
        assertEquals(Card.MATCHING, a.card)
        assertTrue(a.answer())
        assertEquals("the pair on its way to the store", Card.MATCHING, a.card)
        assertFalse(a.kept)
        a.saved(true)
        assertTrue(a.kept)
        assertEquals(Card.FINISHING, a.card)
        assertFalse(a.stops)
        a.ended(End.KEPT)
        assertEquals(Card.PAIRED, a.card)
    }

    /** The minute comes after the answer: the search ends accepted with what it has, and the card ends as any end. */
    @Test fun theMinuteAfterTheAnswerEndsAsPaired() {
        val a = PairingAnswer()
        a.answer()
        a.saved(true)
        a.ended(End.KEPT)
        assertEquals(Card.PAIRED, a.card)
        assertFalse(a.stops)
    }

    /** The key after the answer calls the rest off: the pair stands, the card says Paired, nothing is said to have stopped. */
    @Test fun calledOffAfterTheAnswerThePairStands() {
        val a = PairingAnswer()
        a.answer()
        a.saved(true)
        assertTrue("the answer had come", a.callOff())
        assertTrue(a.stops)
        assertTrue(a.kept)
        assertEquals(Card.PAIRED, a.card)
        a.ended(End.STANDS)
        assertEquals(Card.PAIRED, a.card)
    }

    /** The key between the answer and the save's word: the card waits for that word, then says what it is. */
    @Test fun calledOffBeforeTheSaveIsKnown() {
        val a = PairingAnswer()
        a.answer()
        assertTrue(a.callOff())
        assertEquals(Card.MATCHING, a.card)
        a.saved(true)
        assertTrue("the open book is told", a.kept)
        assertEquals(Card.PAIRED, a.card)

        val b = PairingAnswer()
        b.answer()
        b.callOff()
        b.saved(false)
        assertEquals(Card.WENT_WRONG, b.card)
    }

    /** Called off first, the third place found in the same instant: not answered, nothing kept, the card only goes. */
    @Test fun calledOffBeforeTheAnswerIsNotAnswered() {
        val a = PairingAnswer()
        assertFalse("no answer had come", a.callOff())
        assertFalse(a.answer())
        assertEquals(Card.GONE, a.card)
        assertFalse(a.kept)
        assertTrue(a.stops)
    }

    /** An error or no memory after the answer: the pair stands and the card says Paired. */
    @Test fun anErrorAfterTheAnswerThePairStands() {
        val a = PairingAnswer()
        a.answer()
        a.saved(true)
        a.ended(End.STANDS)
        assertEquals(Card.PAIRED, a.card)
        assertTrue(a.kept)
    }

    /** The save at the answer failed: no pair, so the search stops and the card ends as a pairing that went wrong, whatever follows. */
    @Test fun aFailedSaveEndsAsWentWrong() {
        val a = PairingAnswer()
        a.answer()
        a.saved(false)
        assertFalse(a.kept)
        assertTrue(a.stops)
        assertEquals(Card.WENT_WRONG, a.card)
        a.saved(true)
        assertFalse("the first word stands", a.kept)
        a.ended(End.STANDS)
        assertEquals(Card.WENT_WRONG, a.card)
        a.callOff()
        assertEquals(Card.WENT_WRONG, a.card)
    }

    /** Unpaired by the reader while the last places were looked for: the card goes and does not say Paired. */
    @Test fun unpairedSinceTheAnswerTheCardOnlyGoes() {
        val a = PairingAnswer()
        a.answer()
        a.saved(true)
        a.ended(End.UNPAIRED)
        assertEquals(Card.GONE, a.card)
        a.callOff()
        assertEquals(Card.GONE, a.card)
    }
}
