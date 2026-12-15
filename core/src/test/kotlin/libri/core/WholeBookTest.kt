package libri.core

import libri.core.sync.readsWholeBook
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pairing tells a recording of part of a book apart before it tries to match the two. */
class WholeBookTest {
    @Test fun aRecordingOfPartOfTheBookIsToldApart() {
        // A novel of 1.2 million characters read in 23 hours goes at some 15 a second.
        assertTrue(readsWholeBook(1_232_629, 23 * 3600.0))
        // A fast reading, at twice that, is still the whole book.
        assertTrue(readsWholeBook(1_232_629, 11.5 * 3600.0))
        // Its first two chapters alone, 20 minutes, go at over 1,000 a second.
        assertFalse(readsWholeBook(1_232_629, 1201.0))
        // A recording of no known length is not refused for it.
        assertTrue(readsWholeBook(1_232_629, 0.0))
    }
}
