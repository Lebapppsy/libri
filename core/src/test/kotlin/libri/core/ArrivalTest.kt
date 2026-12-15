package libri.core

import libri.core.audio.Arrival
import libri.core.audio.Arrive
import libri.core.audio.arrival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The player's landing from the paired book, every case of what it holds. */
class ArrivalTest {
    /** decided, loaded, playing, other, play → the choice. Cases where `loaded` and `other` are both true cannot happen. */
    private val table = listOf(
        // Not decided: the place waits, whatever else.
        listOf(false, false, false, false, true) to Arrival(Arrive.WAIT, false),
        listOf(false, false, false, true, false) to Arrival(Arrive.WAIT, false),
        // This book loaded: moved there; started only to play and not playing already.
        listOf(true, true, false, false, true) to Arrival(Arrive.SEEK, true),
        listOf(true, true, true, false, true) to Arrival(Arrive.SEEK, false),
        listOf(true, true, false, false, false) to Arrival(Arrive.SEEK, false),
        listOf(true, true, true, false, false) to Arrival(Arrive.SEEK, false),
        // Another book plays: not to play, the place shown moves and the other plays on; to play, this one loaded and played.
        listOf(true, false, false, true, false) to Arrival(Arrive.SHOW, false),
        listOf(true, false, false, true, true) to Arrival(Arrive.LOAD, true),
        // Nothing plays, this book not loaded (another paused, none, or this one would not load): loaded there.
        listOf(true, false, false, false, false) to Arrival(Arrive.LOAD, false),
        listOf(true, false, false, false, true) to Arrival(Arrive.LOAD, true),
    )

    @Test fun choosesByWhatThePlayerHolds() {
        for ((given, want) in table) {
            val (decided, loaded, playing, other, play) = given
            assertEquals("decided $decided, loaded $loaded, playing $playing, other $other, play $play", want, arrival(decided, loaded, playing, other, play))
        }
    }

    /** The menus' plan: with play false nothing starts and nothing stops. */
    @Test fun notToPlayStartsAndStopsNothing() {
        for (decided in listOf(false, true)) for (loaded in listOf(false, true)) for (playing in listOf(false, true)) for (other in listOf(false, true)) {
            if (loaded && other || playing && !loaded) continue
            val a = arrival(decided, loaded, playing, other, play = false)
            assertFalse("nothing starts: $decided $loaded $playing $other", a.start)
            // Loading this book over another that plays would stop it.
            if (other) assertNotEquals("the other plays on: $decided $loaded $playing $other", Arrive.LOAD, a.how)
        }
    }
}
