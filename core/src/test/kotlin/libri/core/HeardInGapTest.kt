package libri.core

import libri.core.audio.heardInGap
import org.junit.Assert.assertEquals
import org.junit.Test

/** The time heard between two counts: a tick's gap whole, a long gap by what the player went through. */
class HeardInGapTest {
    @Test fun aTicksGapCountsWhole() {
        assertEquals(30_000L, heardInGap(30_000, true, true, 30_000, 1f))
        assertEquals(120_000L, heardInGap(120_000, true, true, 0, 1f))
        // Whatever the player says of itself: the gap is short, so it is the clock's.
        assertEquals(45_000L, heardInGap(45_000, false, false, -900_000, 2f))
    }

    @Test fun aLongGapCountsWhatWasPlayedAtItsSpeed() {
        assertEquals(120_001L, heardInGap(120_001, true, true, 120_001, 1f))
        assertEquals(300_000L, heardInGap(600_000, true, true, 450_000, 1.5f))
        assertEquals(400_000L, heardInGap(600_000, true, true, 200_000, 0.5f))
    }

    @Test fun neverMoreThanTheClockNorLessThanNothing() {
        // The place moved on by more than the gap (a skip ahead in it), and back (a skip back).
        assertEquals(600_000L, heardInGap(600_000, true, true, 900_000, 1f))
        assertEquals(0L, heardInGap(600_000, true, true, -30_000, 1f))
    }

    @Test fun aLongGapNotPlayingOrAcrossFilesCountsNothing() {
        assertEquals(0L, heardInGap(600_000, false, true, 450_000, 1f))
        assertEquals(0L, heardInGap(600_000, true, false, 450_000, 1f))
    }

    /** A speed of nothing is taken as a tenth, so the division stands. */
    @Test fun aSpeedOfNothing() {
        assertEquals(500_000L, heardInGap(600_000, true, true, 50_000, 0f))
    }

    /** A gap below nothing comes back as it is; the player counts only what is above nothing. */
    @Test fun aGapBelowNothing() {
        assertEquals(-5L, heardInGap(-5, true, true, 0, 1f))
    }

    /** The division is made in single precision: ten hours played come out to within four milliseconds. */
    @Test fun aVeryLongGapIsRounded() {
        assertEquals(36_000_000L, heardInGap(40_000_000, true, true, 36_000_001, 1f))
    }
}
