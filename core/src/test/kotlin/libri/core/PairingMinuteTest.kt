package libri.core

import libri.core.sync.PairingMinute
import libri.core.sync.SYNC_PAIRING_S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pairing's time (three minutes), counted by its card's ticks: three minutes of Libri running, not of the wall clock. */
class PairingMinuteTest {
    @Test fun comesAtTheHundredAndEightiethTickOfASecond() {
        assertEquals(180.0, SYNC_PAIRING_S, 0.0)
        val m = PairingMinute(1000, 5_000)
        for (k in 1..179) assertFalse("tick $k", m.tick(5_000L + k * 1000))
        assertFalse(m.over)
        assertTrue("the tick it comes", m.tick(185_000))
        assertTrue(m.over)
        assertEquals(180.0, m.seconds, 1e-9)
        assertFalse("told once", m.tick(186_000))
        assertTrue("and stays", m.over)
    }

    /** No tick came for five minutes (Android kept Libri frozen): that stretch counts as two ticks' worth. */
    @Test fun aStretchFrozenCountsAsNextToNothing() {
        val m = PairingMinute(1000, 0)
        for (k in 1..10) m.tick(k * 1000L)
        m.tick(10_000L + 300_000)
        assertEquals(12.0, m.seconds, 1e-9)
        assertFalse(m.over)
        for (k in 1..167) m.tick(310_000L + k * 1000)
        assertFalse(m.over)
        assertTrue(m.tick(310_000L + 168 * 1000))
    }

    /** Ticks that come late, as on a busy main thread or behind another app, count the time they took, up to two ticks. */
    @Test fun lateTicksCountTheirTime() {
        val m = PairingMinute(1000, 0)
        for (k in 1..119) assertFalse(m.tick(k * 1500L))
        assertTrue(m.tick(120 * 1500L))
        assertEquals(180.0, m.seconds, 1e-9)
    }
}
