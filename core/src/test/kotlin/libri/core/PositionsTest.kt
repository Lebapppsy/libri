package libri.core

import libri.core.model.ReadingPosition
import libri.core.reader.PositionSaver
import libri.core.reader.parsePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream

/* The parsePosition and PositionSaver cases of test/reader-core.test.ts. */

class ParsePositionTest {
    @Test fun acceptsASavedPositionAndClampsTheFraction() {
        val p = parsePosition(mapOf("cfi" to "epubcfi(/6/4!/4/2)", "fraction" to 1.5, "chapter" to "One", "updated" to 5))!!
        assertEquals("epubcfi(/6/4!/4/2)", p.cfi)
        assertEquals(1.0, p.fraction, 0.0)
        assertEquals("One", p.chapter)
        assertEquals(5L, p.updated)
    }

    @Test fun rejectsAnythingThatIsNotACfiPosition() {
        assertNull(parsePosition(null))
        assertNull(parsePosition(mapOf("cfi" to "/6/4", "fraction" to 0.2)))
        assertNull(parsePosition(mapOf("fraction" to 0.2)))
        assertEquals(0.0, parsePosition(mapOf("cfi" to "epubcfi(/6/2)", "fraction" to Double.NaN))!!.fraction, 0.0)
    }
}

class PositionSaverTest {
    private class Setup {
        val timers = ManualTimers()
        val saved = ArrayList<ReadingPosition>()
        val saver = PositionSaver({ saved.add(it) }, 1000, timers)
    }

    private fun pos(n: Int) = ReadingPosition("epubcfi(/6/$n)", n / 10.0, "", n.toLong())

    @Test fun savesOnlyTheLatestPositionOncePerInterval() {
        val s = Setup()
        s.saver.update(pos(1))
        s.saver.update(pos(2))
        s.saver.update(pos(3))
        assertEquals(0, s.saved.size)
        s.timers.advance(1000)
        assertEquals(listOf(3L), s.saved.map { it.updated })
        s.saver.update(pos(4))
        s.timers.advance(999)
        assertEquals(1, s.saved.size)
        s.timers.advance(1)
        assertEquals(listOf(3L, 4L), s.saved.map { it.updated })
    }

    @Test fun flushesImmediatelyAndDoesNothingWhenNothingIsPending() {
        val s = Setup()
        s.saver.flush()
        assertEquals(0, s.saved.size)
        s.saver.update(pos(7))
        s.saver.flush()
        assertEquals(listOf(7L), s.saved.map { it.updated })
        s.timers.advance(5000)
        assertEquals(1, s.saved.size)
    }

    @Test fun keepsWorkingAfterAFailedSave() {
        val errors = ByteArrayOutputStream()
        val err = System.err
        System.setErr(PrintStream(errors, true))
        try {
            var calls = 0
            val saver = PositionSaver({
                calls++
                if (calls == 1) throw IOException("disk full")
            }, 10, ManualTimers())
            saver.update(ReadingPosition("epubcfi(/6/2)", 0.0, "", 1))
            saver.flush()
            saver.update(ReadingPosition("epubcfi(/6/4)", 0.0, "", 2))
            saver.flush()
            assertEquals(2, calls)
            assertEquals(1, errors.toString().lines().count { it.isNotBlank() })
        } finally {
            System.setErr(err)
        }
    }
}
