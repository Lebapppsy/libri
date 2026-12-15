package libri.core

import libri.core.audio.chapterStepTo
import libri.core.audio.nextChapterStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A chapter back or on in a one-file audiobook, by its chapter marks. */
class ChapterStepTest {
    private val starts = longArrayOf(0, 60_000, 180_000, 600_000)

    @Test fun onGoesToTheNextChaptersStart() {
        assertEquals(60_000L, chapterStepTo(starts, 0, 1))
        assertEquals(180_000L, chapterStepTo(starts, 100_000, 1))
        assertEquals(600_000L, chapterStepTo(starts, 180_000, 1))
    }

    /** A place within a quarter second before a mark is taken as that chapter already: on goes to the one after. */
    @Test fun onFromJustBeforeAMarkSkipsIt() {
        assertEquals(60_000L, chapterStepTo(starts, 59_749, 1))
        assertEquals(180_000L, chapterStepTo(starts, 59_750, 1))
        assertEquals(180_000L, nextChapterStart(starts, 59_750))
    }

    @Test fun onInTheLastChapterStays() {
        assertNull(chapterStepTo(starts, 600_000, 1))
        assertNull(chapterStepTo(starts, 900_000, 1))
        assertNull(chapterStepTo(starts, 599_750, 1))
    }

    @Test fun backGoesToThisChaptersStart() {
        assertEquals(60_000L, chapterStepTo(starts, 63_001, -1))
        assertEquals(180_000L, chapterStepTo(starts, 599_000, -1))
        assertEquals(600_000L, chapterStepTo(starts, 900_000, -1))
    }

    @Test fun backWithinThreeSecondsGoesToTheChapterBefore() {
        assertEquals(0L, chapterStepTo(starts, 63_000, -1))
        assertEquals(0L, chapterStepTo(starts, 60_000, -1))
        assertEquals(60_000L, chapterStepTo(starts, 181_500, -1))
    }

    @Test fun backInTheFirstChapterGoesToTheStart() {
        assertEquals(0L, chapterStepTo(starts, 30_000, -1))
        assertEquals(0L, chapterStepTo(starts, 1_000, -1))
        assertEquals(0L, chapterStepTo(starts, 0, -1))
    }

    /** A file whose first mark is not at its start: before that mark, and from its first three seconds, back is the file's start. */
    @Test fun beforeTheFirstMark() {
        val late = longArrayOf(5_000, 60_000)
        assertEquals(0L, chapterStepTo(late, 2_000, -1))
        assertEquals(0L, chapterStepTo(late, 4_000, -1))
        assertEquals(0L, chapterStepTo(late, 7_000, -1))
        assertEquals(5_000L, chapterStepTo(late, 9_000, -1))
        assertEquals(5_000L, chapterStepTo(late, 2_000, 1))
    }

    /** No marks: the player asks only when there are some; asked all the same, back is the start and on is nowhere. */
    @Test fun noMarks() {
        assertEquals(0L, chapterStepTo(LongArray(0), 50_000, -1))
        assertNull(chapterStepTo(LongArray(0), 50_000, 1))
    }
}
