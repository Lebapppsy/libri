package libri.core

import libri.core.audio.skipRoom
import libri.core.audio.skipTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A skip across the files of an audiobook (a long hold on plus over short files). */
class SkipTest {
    private val lengths = listOf(60_000L, 20_000L, 20_000L, 90_000L)

    @Test fun goesOnAcrossAsManyFilesAsItTakes() {
        assertEquals(0 to 40_000L, skipTarget(lengths, 0, 30_000, 10_000))
        assertEquals(1 to 0L, skipTarget(lengths, 0, 50_000, 10_000))
        // 50 s from 10 s before the first file's end: past two short files into the fourth.
        assertEquals(3 to 0L, skipTarget(lengths, 0, 50_000, 50_000))
        assertEquals(3 to 5_000L, skipTarget(lengths, 0, 50_000, 55_000))
        // Past the end: the book's end.
        assertEquals(3 to 90_000L, skipTarget(lengths, 2, 0, 600_000))
    }

    @Test fun goesBackAcrossFilesAndStopsAtTheStart() {
        assertEquals(2 to 15_000L, skipTarget(lengths, 3, 5_000, -10_000))
        assertEquals(0 to 50_000L, skipTarget(lengths, 3, 5_000, -55_000))
        assertEquals(0 to 0L, skipTarget(lengths, 1, 5_000, -600_000))
    }

    @Test fun saysNothingWhereALengthIsNotKnown() {
        val unknown = listOf(60_000L, -1L, 20_000L)
        assertEquals(0 to 55_000L, skipTarget(unknown, 0, 50_000, 5_000))
        assertNull(skipTarget(unknown, 0, 50_000, 20_000))
        assertNull(skipTarget(unknown, 2, 5_000, -10_000))
        assertNull(skipTarget(emptyList(), 0, 0, 10_000))
    }

    @Test fun countsAsFarAsTheKnownFilesGo() {
        assertEquals(30_000.0 + 20_000 + 20_000 + 90_000, skipRoom(lengths, 0, 30_000, true), 0.0)
        assertEquals(5_000.0 + 20_000 + 20_000 + 60_000, skipRoom(lengths, 3, 5_000, false), 0.0)
        assertEquals(10_000.0, skipRoom(listOf(60_000L, -1L), 0, 50_000, true), 0.0)
        assertEquals(Double.POSITIVE_INFINITY, skipRoom(listOf(-1L, 60_000L), 0, 50_000, true), 0.0)
        assertEquals(0.0, skipRoom(lengths, 3, 90_000, true), 0.0)
    }
}
