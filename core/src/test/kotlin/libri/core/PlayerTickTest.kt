package libri.core

import libri.core.audio.PlayerTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the player's next tick is due, by a made clock. */
class PlayerTickTest {
    private val now = 1_000_000L

    @Test fun noneWhilePausedWithNoTimer() {
        assertNull(PlayerTick.nextMs(false, 0, now))
    }

    @Test fun theSlowTickWhilePlaying() {
        assertEquals(30_000L, PlayerTick.nextMs(true, 0, now))
    }

    @Test fun pausedUnderATimerOneTickAtItsDeadline() {
        assertEquals(25 * 60_000L, PlayerTick.nextMs(false, now + 25 * 60_000, now))
        assertEquals(3_000L, PlayerTick.nextMs(false, now + 3_000, now))
        // At the deadline and past it: at once, which is 20 ms.
        assertEquals(20L, PlayerTick.nextMs(false, now, now))
        assertEquals(20L, PlayerTick.nextMs(false, now - 60_000, now))
    }

    @Test fun playingUnderATimerTheSlowTickUntilTheFadeIsNear() {
        assertEquals(30_000L, PlayerTick.nextMs(true, now + 15 * 60_000, now))
        assertEquals(30_000L, PlayerTick.nextMs(true, now + 40_000, now))
    }

    @Test fun theTickBeforeTheFadeLandsOnItsStart() {
        assertEquals(29_999L, PlayerTick.nextMs(true, now + 39_999, now))
        assertEquals(12_000L, PlayerTick.nextMs(true, now + 22_000, now))
        // Never sooner than 20 ms.
        assertEquals(20L, PlayerTick.nextMs(true, now + 10_005, now))
    }

    @Test fun theFadesStepsToItsEndAndPast() {
        assertEquals(250L, PlayerTick.nextMs(true, now + 10_000, now))
        assertEquals(250L, PlayerTick.nextMs(true, now + 3_000, now))
        assertEquals(250L, PlayerTick.nextMs(true, now + 1, now))
        assertEquals(250L, PlayerTick.nextMs(true, now - 5_000, now))
    }
}
