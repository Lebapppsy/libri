package libri.core

import libri.core.reader.KeptShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The kept books' rules: what is kept, for how long, what is open, what may be read ahead. */
class KeptShelfTest {
    private class Book(val name: String, val bytes: Long = 0L)

    private var clock = 0L
    private val closed = ArrayList<String>()
    /** Tasks put off by the shelf, with when they are due; run by [pass]. */
    private val tasks = ArrayList<Pair<Long, () -> Unit>>()
    private fun shelf(most: Int = 2, keepMs: Long = 600_000L, mostBytes: Long = Long.MAX_VALUE) =
        KeptShelf<Book>(most, keepMs, { clock }, { ms, task -> tasks += Pair(clock + ms, task) }, { it.bytes }, mostBytes) { closed += it.name }

    /** Time passes to `to`: every task due by then runs. */
    private fun pass(to: Long) {
        clock = to
        val due = tasks.filter { it.first <= to }
        tasks.removeAll(due)
        due.forEach { it.second() }
    }

    // A book kept and nothing else done: it is closed when its time is up, not only at the next take or keep (a kept FB2
    // holds its whole text the while).
    @Test fun aKeptBookIsClosedWhenItsTimeIsUpThoughNothingElseHappens() {
        val s = shelf(keepMs = 600_000L)
        s.keep("a", Book("a"))
        pass(600_000L)
        assertTrue("not before its time", closed.isEmpty())
        pass(600_001L)
        assertEquals(listOf("a"), closed)
        assertEquals(0, s.size)
    }

    // A kept FB2 or MOBI holds its whole text: the kept books stay under a sum of bytes, the oldest closed first; a book
    // over the sum alone is not kept at all, nor read ahead, and the others stay as they were.
    @Test fun keepsBooksUnderASumOfBytesAndNoneOverItAlone() {
        val s = shelf(most = 2, mostBytes = 16L shl 20)
        s.keep("a", Book("a", 8L shl 20))
        s.keep("b", Book("b", 12L shl 20))
        assertEquals("a and b hold 20 MB: the oldest goes", listOf("a"), closed)
        assertTrue(s.has("b"))
        s.keep("c", Book("c", 20L shl 20))
        assertEquals("a book of 20 MB is not kept, and b stays", listOf("a", "c"), closed)
        assertTrue(s.has("b"))
        assertFalse("nor read ahead", s.mayReadAhead("d", 20L shl 20))
        assertTrue(s.mayReadAhead("d", 1L shl 20))
    }

    // A book opened again while its reader is still closing (its place being worked out, up to half a second): the
    // closing hands the book back as it begins, so the new reader finds it kept, and nothing at the closing's end marks
    // it not open while the new reader has it. A reader that kept nothing of its book lets it go as it begins too.
    @Test fun aBookOpenedAgainWhileItsReaderClosesIsFoundKeptAndStaysOpen() {
        val s = shelf()
        assertNull(s.take("a"))
        val a = Book("a")
        s.leaving("a", a)
        assertSame("taken again before the closing ends", a, s.take("a"))
        assertTrue("open in the new reader", s.isOpen("a"))
        assertNull(s.take("b"))
        s.leaving("b", null)
        assertFalse("nothing kept: no longer open", s.isOpen("b"))
        assertTrue(closed.isEmpty())
    }

    // A book being read ahead is opened meanwhile the ordinary way: the read-ahead's copy is kept for the next opening,
    // and the book stays open in its reader; when the reader hands its own back, the copy goes.
    @Test fun aReadAheadThatEndsWhileItsBookIsOpenLeavesItOpen() {
        val s = shelf()
        assertTrue(s.mayReadAhead("a"))
        s.readingAhead("a")
        assertNull("nothing kept yet: opened from its file", s.take("a"))
        val copy = Book("copy")
        s.readAheadDone("a", copy)
        assertTrue("still open in its reader", s.isOpen("a"))
        assertTrue(s.has("a"))
        s.leaving("a", Book("own"))
        assertEquals(listOf("copy"), closed)
        assertFalse(s.isOpen("a"))
    }

    // A reader takes the kept book and closes before using it (its place was still being read): it lets the book go as it
    // closes, the same book is opened again from its file, and only then is the unused copy handed back. The book stays
    // open in the new reader, and the copy waits for the next opening.
    @Test fun aKeptCopyHandedBackUnusedLeavesTheBookOpenInTheNextReader() {
        val s = shelf()
        val a = Book("a")
        s.keep("a", a)
        assertSame(a, s.take("a"))
        s.leaving("a", null)
        assertNull("the copy is still with the closed reader", s.take("a"))
        s.putBack("a", a)
        assertTrue("open in the new reader", s.isOpen("a"))
        assertTrue(s.has("a"))
    }

    // A book that alone holds more than all kept may (a MOBI of 20 MB of text) is read, then closed at once: it is not read
    // ahead again, each time the shelf shows, only to be thrown away.
    @Test fun aBookTooBigToKeepIsNotReadAheadAgain() {
        val s = shelf(mostBytes = 16L shl 20)
        assertTrue(s.mayReadAhead("big"))
        s.readingAhead("big")
        s.readAheadDone("big", Book("big", 20L shl 20))
        assertEquals(listOf("big"), closed)
        assertFalse(s.mayReadAhead("big"))
        assertTrue(s.mayReadAhead("small"))
    }

    @Test fun aBookHandedBackIsTakenAgainAndCountsAsOpen() {
        val s = shelf()
        assertNull(s.take("a"))
        assertTrue(s.isOpen("a"))
        val a = Book("a")
        s.keep("a", a)
        assertFalse(s.isOpen("a"))
        assertSame(a, s.take("a"))
        assertTrue(s.isOpen("a"))
        assertEquals(0, s.size)
        assertTrue(closed.isEmpty())
    }

    @Test fun keepsTheNewestUpToTheMostAndClosesTheOldest() {
        val s = shelf(most = 2)
        s.keep("a", Book("a"))
        s.keep("b", Book("b"))
        s.keep("c", Book("c"))
        assertEquals(listOf("a"), closed)
        assertEquals(2, s.size)
        assertTrue(s.has("b") && s.has("c"))
    }

    @Test fun aSecondCopyOfTheSameBookReplacesTheFirst() {
        val s = shelf()
        s.keep("a", Book("a1"))
        s.keep("a", Book("a2"))
        assertEquals(listOf("a1"), closed)
        assertEquals("a2", s.take("a")!!.name)
    }

    @Test fun aBookPastItsTimeIsClosedAtTheNextTakeOrKeep() {
        val s = shelf(keepMs = 1000L)
        s.keep("a", Book("a"))
        clock = 1000L
        assertNull(s.take("b"))
        assertTrue(closed.isEmpty())
        clock = 1001L
        assertNull(s.take("a"))
        assertEquals(listOf("a"), closed)
        // At a keep too.
        s.keep("c", Book("c"))
        clock = 2002L
        s.keep("d", Book("d"))
        assertEquals(listOf("a", "c"), closed)
        assertTrue(s.has("d"))
    }

    @Test fun readsAheadOneBookNotOpenNotKept() {
        val s = shelf()
        assertTrue(s.mayReadAhead("a"))
        s.readingAhead("a")
        assertFalse("one at a time", s.mayReadAhead("b"))
        s.readAheadDone("a", Book("a"))
        assertTrue(s.has("a"))
        assertFalse("kept already", s.mayReadAhead("a"))
        s.take("b")
        assertFalse("open in a reader", s.mayReadAhead("b"))
        s.readingAhead("c")
        s.readAheadDone("c", null)
        assertTrue("a read-ahead that failed keeps nothing and frees the next", s.mayReadAhead("d"))
    }

    @Test fun releaseDiscardAndDrop() {
        val s = shelf()
        s.take("a")
        s.release("a")
        assertFalse(s.isOpen("a"))
        s.take("b")
        s.discard("b", Book("b"))
        assertFalse(s.isOpen("b"))
        assertEquals(listOf("b"), closed)
        s.keep("c", Book("c"))
        s.keep("d", Book("d"))
        s.drop()
        assertEquals(0, s.size)
        assertEquals(listOf("b", "d", "c"), closed)
    }
}
