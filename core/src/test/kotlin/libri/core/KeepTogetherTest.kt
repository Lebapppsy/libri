package libri.core

import libri.core.util.keepTogether
import org.junit.Assert.assertEquals
import org.junit.Test

/** The keep-together case of test/settings-pages.test.ts ("the wrapping rules"). */
class KeepTogetherTest {
    private val nb = " "

    @Test fun rule4ANumberNeverBreaksFromItsUnitAndADateOrATimeNeverBreaks() {
        assertEquals("2.5${nb}MB", keepTogether("2.5 MB"))
        assertEquals("Finished 19${nb}Nov", keepTogether("Finished 19 Nov"))
        assertEquals("Nov${nb}19, 2026", keepTogether("Nov 19, 2026"))
        assertEquals("1${nb}h${nb}20${nb}min left", keepTogether("1 h 20 min left"))
        assertEquals("79${nb}fonts found, and 75${nb}more", keepTogether("79 fonts found, and 75 more"))
        assertEquals("4${nb}styles", keepTogether("4 styles"))
        // Not a unit: "3 shelves" is not "3 s"; words with no number are left alone.
        assertEquals("3 shelves", keepTogether("3 shelves"))
        assertEquals("May I read on", keepTogether("May I read on"))
        assertEquals("05:00", keepTogether("05:00"))
    }
}
