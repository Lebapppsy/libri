package libri.core

import libri.core.sync.Known
import libri.core.sync.NextTry
import libri.core.sync.Search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * What a pairing stopped at its minute kept, held for the next pairing of the same book, audiobook and voice only, and
 * how a pairing ends: held when it stopped further on than it began; dropped when it was paired, ran its course and
 * can't match, or kept exactly what it was given (then it ends as can't match).
 */
class NextTryTest {
    private val kept = Search.Kept(listOf(Known.Place(11749.0, 602.70), Known.Place(19585.0, 1039.43)), 1.0, 1)

    /** A pairing stopped at its minute with fewer than three places, keeping `k`, as Search hands it back. */
    private fun outOfTime(k: Search.Kept) = Search.Paired(false, k.places.size, k.alpha, emptyList(), emptyMap(), outOfTime = true, kept = k)

    @Test fun theSameThreeGoOnFromIt() {
        val n = NextTry()
        assertNull(n.of("book", "audio", "voice"))
        assertEquals(NextTry.Ending.OUT_OF_TIME, n.after("book", "audio", "voice", null, outOfTime(kept)))
        assertSame(kept, n.of("book", "audio", "voice"))
        assertSame("held until dropped", kept, n.of("book", "audio", "voice"))
        n.drop()
        assertNull("dropped: the book too short to match", n.of("book", "audio", "voice"))
    }

    /** The voice a try went on with (another chosen at its first place) is held with it, for the next try to go on with. */
    @Test fun theVoiceItWentOnWithIsHeld() {
        val n = NextTry()
        assertNull(n.goesOnWith("book", "audio", "voice"))
        n.after("book", "audio", "voice", null, outOfTime(kept), goesOnWith = "other voice")
        assertEquals("other voice", n.goesOnWith("book", "audio", "voice"))
        assertNull("not for another voice", n.goesOnWith("book", "audio", "voice 2"))
        assertSame("asking drops nothing", kept, n.of("book", "audio", "voice"))
        n.after("book", "audio", "voice", null, outOfTime(kept))
        assertEquals("none given: the voice it began with", "voice", n.goesOnWith("book", "audio", "voice"))
    }

    @Test fun anotherBookAudiobookOrVoiceDropsIt() {
        for ((book, audio, voice) in listOf(Triple("book 2", "audio", "voice"), Triple("book", "audio 2", "voice"), Triple("book", "audio", "voice 2"))) {
            val n = NextTry()
            n.after("book", "audio", "voice", null, outOfTime(kept))
            assertNull("not for $book, $audio, $voice", n.of(book, audio, voice))
            assertNull("and dropped", n.of("book", "audio", "voice"))
        }
    }

    @Test fun droppedWhenPairedOrWhenItCantMatch() {
        val paired = Search.Paired(true, 3, 1.0, emptyList(), emptyMap())
        val atTheMinute = Search.Paired(true, 3, 1.0, emptyList(), emptyMap(), outOfTime = true)
        val cantMatch = Search.Paired(false, 2, 1.0, emptyList(), emptyMap())
        for ((p, ending) in listOf(paired to NextTry.Ending.PAIRED, atTheMinute to NextTry.Ending.PAIRED, cantMatch to NextTry.Ending.CANT_MATCH)) {
            val n = NextTry()
            n.after("book", "audio", "voice", null, outOfTime(kept))
            assertEquals(ending, n.after("book", "audio", "voice", n.of("book", "audio", "voice"), p))
            assertNull("dropped: $ending", n.of("book", "audio", "voice"))
        }
    }

    /** A try that got further than what it was given (a place more, another band number, a look more) holds what it kept. */
    @Test fun heldWhenItMovedOn() {
        val placeMore = Search.Kept(kept.places + Known.Place(27409.0, 1475.53), 1.0, 1)
        val otherBands = Search.Kept(kept.places, 1.1, 1)
        val lookMore = Search.Kept(emptyList(), 1.0, 5)
        for ((given, now) in listOf(kept to placeMore, kept to otherBands, Search.Kept(emptyList(), 1.0, 4) to lookMore)) {
            val n = NextTry()
            n.after("book", "audio", "voice", null, outOfTime(given))
            assertEquals(NextTry.Ending.OUT_OF_TIME, n.after("book", "audio", "voice", n.of("book", "audio", "voice"), outOfTime(now)))
            assertSame(now, n.of("book", "audio", "voice"))
        }
        // A first try is given nothing, so it always holds what it kept, a look finished or none (as the reference's loop).
        val n = NextTry()
        val none = Search.Kept(emptyList(), 1.0, 0)
        assertEquals(NextTry.Ending.OUT_OF_TIME, n.after("book", "audio", "voice", null, outOfTime(none)))
        assertSame(none, n.of("book", "audio", "voice"))
    }

    /**
     * A try that stopped at its minute keeping exactly what it was given (the same places, the same band number, the same
     * looks finished) got no further, and the next would only make the same minute again: it ends as can't match, and what
     * was held is dropped. The places are made again, as a try makes them, not the same objects.
     */
    @Test fun aTryThatKeptWhatItWasGivenCantMatch() {
        for (given in listOf(kept, Search.Kept(emptyList(), 0.8, 41))) {
            val n = NextTry()
            n.after("book", "audio", "voice", null, outOfTime(given))
            val same = Search.Kept(given.places.map { Known.Place(it.ch, it.t) }, given.alpha, given.looks)
            assertEquals(NextTry.Ending.CANT_MATCH, n.after("book", "audio", "voice", n.of("book", "audio", "voice"), outOfTime(same)))
            assertNull("dropped", n.of("book", "audio", "voice"))
        }
    }
}
