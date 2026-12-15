package libri.core

import libri.core.audio.interruptionRewindMs
import libri.core.audio.pauseRewindMs
import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's step back after a break: each step of the two tables, at its edges. */
class StepBackTest {
    @Test fun afterAnotherAppSpoke() {
        val edges = listOf(
            0L to 0L, 1_499L to 0L,
            1_500L to 4_000L, 19_999L to 4_000L,
            20_000L to 8_000L, 119_999L to 8_000L,
            120_000L to 15_000L, 3_600_000L to 15_000L,
        )
        for ((away, back) in edges) assertEquals("away $away ms", back, interruptionRewindMs(away))
    }

    @Test fun afterAPauseByHand() {
        val edges = listOf(
            0L to 0L, 9_999L to 0L,
            10_000L to 3_000L, 59_999L to 3_000L,
            60_000L to 8_000L, 299_999L to 8_000L,
            300_000L to 15_000L, 1_799_999L to 15_000L,
            1_800_000L to 30_000L, 7 * 24 * 3_600_000L to 30_000L,
        )
        for ((away, back) in edges) assertEquals("away $away ms", back, pauseRewindMs(away))
    }

    /** A break measured as less than nothing (a clock set back) steps back nothing. */
    @Test fun aBreakBelowNothing() {
        assertEquals(0L, interruptionRewindMs(-5_000))
        assertEquals(0L, pauseRewindMs(-5_000))
    }
}
