package libri.core

import libri.core.sync.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An audiobook's files as one stretch of sound: where each begins, in ms and in samples, and back. */
class TimelineTest {
    private val three = Timeline(listOf(600_000L, 1_200_500L, 300_000L))

    @Test fun filesBeginWhereTheOnesBeforeEnd() {
        assertEquals(listOf(0L, 600_000L, 1_800_500L, 2_100_500L), (0..3).map { three.beginMs(it) })
        assertEquals(2_100_500L, three.ms)
        assertEquals(2_100_500L * 16, three.samples)
        assertEquals(600_000L * 16, three.beginSample(1))
        assertTrue(three.whole)
    }

    @Test fun aTimeGoesToItsFileAndBack() {
        for ((index, ms) in listOf(0 to 0L, 0 to 599_999L, 1 to 0L, 1 to 1_200_499L, 2 to 0L, 2 to 299_999L)) {
            val second = three.secondOf(index, ms)
            val at = three.at(Math.round(second * 1000))
            assertEquals(index, at.index)
            assertEquals(ms, at.ms)
            assertEquals(index, three.fileAt((three.beginMs(index) + ms) * 16))
        }
    }

    @Test fun aTimePastTheEndFallsInTheLastFile() {
        val at = three.at(three.ms + 5_000)
        assertEquals(2, at.index)
        assertEquals(305_000L, at.ms)
    }

    @Test fun aLengthNotKnownIsSaidAndCountsAsNothing() {
        val t = Timeline(listOf(100_000L, 0L, 200_000L, -1L))
        assertFalse(t.whole)
        assertEquals(listOf(1, 3), t.unknown)
        assertEquals(300_000L, t.ms)
        // The file after one of no length begins where that one does, and a time there is the later file's.
        assertEquals(100_000L, t.beginMs(2))
        assertEquals(2, t.at(100_000L).index)
    }

    @Test fun noFilesIsAnEmptyStretch() {
        val t = Timeline(emptyList())
        assertEquals(0L, t.ms)
        assertTrue(t.whole)
        assertEquals(0, t.at(10).index)
    }
}
