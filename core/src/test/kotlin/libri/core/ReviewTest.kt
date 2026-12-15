package libri.core

import libri.core.stats.REVIEW_LINE_MAX
import libri.core.stats.halfStars
import libri.core.stats.parseReview
import libri.core.stats.starsLabel
import libri.core.stats.tapStar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** test/review.test.ts ("reviews"). */
class ReviewTest {
    @Test fun takesATapOnAStarAsThatManyAndATapAgainAsHalfOfItThenTheOneBelow() {
        assertEquals(4.0, tapStar(0.0, 4), 0.0)
        assertEquals(3.5, tapStar(4.0, 4), 0.0)
        assertEquals(3.0, tapStar(3.5, 4), 0.0)
        assertEquals(5.0, tapStar(3.0, 5), 0.0)
        assertEquals(0.5, tapStar(1.0, 1), 0.0)
        assertEquals(0.0, tapStar(0.5, 1), 0.0)
    }

    @Test fun holdsStarsToHalvesFrom0To5AndLabelsThem() {
        assertEquals(4.5, halfStars(4.26), 0.0)
        assertEquals(5.0, halfStars(7.0), 0.0)
        assertEquals(0.0, halfStars(-1.0), 0.0)
        assertEquals(0.0, halfStars(Double.NaN), 0.0)
        assertEquals("4.5", starsLabel(4.5))
        assertEquals("3", starsLabel(3.0))
        assertEquals("", starsLabel(0.0))
    }

    @Test fun readsAStoredReviewTrimsItsLineAndKeepsNothingEmpty() {
        assertEquals(REVIEW_LINE_MAX, parseReview(mapOf("stars" to 3, "finishedOn" to 5, "line" to "x".repeat(300)))!!.line.length)
        val words = parseReview(mapOf("stars" to 0, "line" to "Only words"))!!
        assertEquals(0.0, words.stars, 0.0)
        assertEquals(0L, words.finishedOn)
        assertEquals("Only words", words.line)
        assertNull(parseReview(mapOf("stars" to 0, "line" to "  ")))
        assertNull(parseReview(null))
        assertNull(parseReview("4 stars"))
    }
}
