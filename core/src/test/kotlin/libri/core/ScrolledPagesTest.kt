package libri.core

import libri.core.reader.ScrolledPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scrolled text's numbers on a book of seven pages in three chapters, lines 20 px apart in an area 200 px high (ten lines
 * a page): A is pages 0 to 2 (its last 120 px of text), B pages 3 and 4 (its last 80 px), C pages 5 and 6.
 */
class ScrolledPagesTest {
    private class Book(
        val heights: List<Float> = listOf(200f, 200f, 120f, 200f, 80f, 200f, 200f),
        val ends: MutableSet<Int> = mutableSetOf(2, 4, 6),
        val entries: Set<Int> = setOf(0, 3, 5),
    ) : ScrolledPages.Pages {
        var shown = 0
        val notReady = HashSet<Int>()
        override var turning = false

        private fun at(offset: Int) = shown + offset
        override fun has(offset: Int) = at(offset) in heights.indices
        override fun ready(offset: Int) = has(offset) && at(offset) !in notReady
        override fun height(offset: Int) = if (ready(offset)) heights[at(offset)] else 0f
        override fun rowTops(offset: Int): FloatArray? =
            if (ready(offset)) FloatArray((heights[at(offset)] / LINE).toInt()) { it * LINE } else null
        override fun rowBottoms(offset: Int): FloatArray? = rowTops(offset)?.let { t -> FloatArray(t.size) { t[it] + LINE } }
        override fun endsChapter(offset: Int) = ready(offset) && at(offset) in ends
        override fun opensEntry(offset: Int) = ready(offset) && at(offset) in entries
        override fun chapterAfter(offset: Int) = has(offset) && ends.any { it >= at(offset) && it < heights.size - 1 }
        override fun turn(direction: Int) { shown += direction }
    }

    private fun scrolled(book: Book, shown: Int = 0): ScrolledPages {
        book.shown = shown
        return ScrolledPages(book).apply { area(BAND) }
    }

    /** A drag: the finger down, then moves of `dy` until the text stops (or `most` of them), then the finger up. */
    private fun drag(s: ScrolledPages, dy: Float, most: Int = 40) {
        s.touchDown()
        var n = 0
        while (n < most && s.scrollBy(dy)) n++
        s.release()
    }

    @Test fun theNearestLineIsFoundForAFlingToGlideOnto() {
        val s = scrolled(Book())
        s.scrollBy(-35f)
        assertEquals(-40f, s.lineRest(s.y)!!, 0.01f)
        s.scrollBy(10f)
        assertEquals(-20f, s.lineRest(s.y)!!, 0.01f)
    }

    @Test fun aDragStopsWithTheChaptersLastLineWholeAtTheFoot() {
        val book = Book()
        val s = scrolled(book)
        drag(s, -150f)
        // Page 1's last four lines and page 2's 120 px fill the area: A's last line ends at its foot.
        assertEquals(1, book.shown)
        assertEquals(-120f, s.y, 0.01f)
        assertFalse(s.scrollBy(-10f))
    }

    @Test fun aPullPastTheChaptersEndOpensTheNextOnlyWhenFarEnough() {
        val book = Book()
        val s = scrolled(book)
        drag(s, -150f)
        assertEquals("A's end seen, its last page the next one kept", 1, s.endSeen())
        // A further pull: the text holds at its last line, standing up by a little of the finger's way.
        s.touchDown()
        assertTrue(s.drag(-20f))
        assertEquals(-120f, s.y, 0.01f)
        assertEquals(1, book.shown)
        assertEquals(10f, s.pullShift(), 0.01f)
        assertFalse(s.pulledEnough())
        assertEquals("let go short of it, nothing opens", -1, s.release())
        assertEquals(0f, s.pullShift(), 0.01f)
        s.touchDown()
        s.drag(-20f)
        s.drag(-20f)
        assertTrue(s.pulledEnough())
        // Back down undoes the pull first, then moves the text.
        s.drag(15f)
        assertFalse(s.pulledEnough())
        s.drag(40f)
        assertEquals(0f, s.pull, 0.01f)
        assertEquals(-105f, s.y, 0.01f)
        s.drag(-15f)
        s.drag(-40f)
        assertEquals("far enough: the chapter after the kept page 1 opens", 1, s.release())
        assertEquals(0f, s.pull, 0.01f)
    }

    @Test fun aSwipeThatRunsIntoTheEndStopsThereAndPullsNothing() {
        // Begun inside the chapter, the finger goes on past its end: the text stops, and only a new gesture pulls.
        val book = Book()
        val s = scrolled(book)
        s.touchDown()
        s.drag(-200f)
        s.drag(-200f)
        s.drag(-200f)
        assertEquals(-120f, s.y, 0.01f)
        assertEquals(0f, s.pull, 0.01f)
        assertEquals(-1, s.release())
        s.touchDown()
        assertTrue(s.drag(-200f))
        assertTrue(s.pulledEnough())
    }

    @Test fun aPullGoesNoFurtherThanAShareOfTheArea() {
        val s = scrolled(Book(), shown = 2)
        s.touchDown()
        s.drag(-1000f)
        assertEquals(BAND * ScrolledPages.PULL_MOST, s.pullShift(), 0.01f)
        assertEquals("A's last page is the shown one", 0, s.release())
    }

    @Test fun theBooksLastChapterHasNothingToPullTo() {
        val s = scrolled(Book(), shown = 6)
        s.touchDown()
        assertFalse(s.drag(-60f))
        assertEquals(0f, s.pull, 0.01f)
    }

    @Test fun aTurnOnOpensTheNextChapterOnceItsEndIsSeen() {
        val book = Book()
        val s = scrolled(book)
        assertEquals("inside A", -1, s.endSeen())
        drag(s, -150f)
        assertEquals(1, s.endSeen())
        // Where A's last line ends: page 1 from -120, page 2's 120 px under its 200.
        assertEquals(BAND, s.chapterFoot(), 0.01f)
        val last = scrolled(Book(), shown = 2)
        assertEquals("A's last page shown at its top", 0, last.endSeen())
        assertEquals(120f, last.chapterFoot(), 0.01f)
    }

    @Test fun aFlingStopsAtTheEndAndPullsNothing() {
        val book = Book()
        val s = scrolled(book)
        drag(s, -150f)
        s.stopMotion()
        assertEquals(ScrolledPages.STOPPED, s.step(-200f))
        assertEquals(0f, s.pull, 0.01f)
    }

    @Test fun oneLongMoveStopsAtTheFirstWall() {
        // A fling that waited for a page moves all it owed at once: page by page, it stops at the wall it meets.
        val book = Book()
        val s = scrolled(book)
        s.touchDown()
        assertTrue(s.scrollBy(-1000f))
        assertEquals(1, book.shown)
        assertEquals(-120f, s.y, 0.01f)
    }

    @Test fun goingBackAChaptersStartStopsAndAPassIsGoodForOneStart() {
        val book = Book()
        val s = scrolled(book, shown = 5)
        s.scrollBy(-100f)
        drag(s, 150f)
        assertEquals("C's start stops the text", 5, book.shown)
        assertEquals(0f, s.y, 0.01f)
        drag(s, 150f)
        // Begun there, the drag goes back through B (two pages) to its start, and stops: the pass was C's.
        assertEquals(3, book.shown)
        assertEquals(0f, s.y, 0.01f)
    }

    @Test fun textFoundPastAWallKnownLateStopsWhereItIs() {
        // Page 2's chapter end is not known at first (its chapter not counted yet): the text runs past where the wall is.
        val book = Book(ends = mutableSetOf(4, 6))
        val s = scrolled(book, shown = 1)
        s.touchDown()
        s.scrollBy(-150f)
        assertEquals(-150f, s.y, 0.01f)
        book.ends += 2
        s.pagesChanged()
        assertFalse("past the wall now known, it stops where it is", s.scrollBy(-10f))
        assertEquals(-150f, s.y, 0.01f)
        // A finger there pulls towards the next chapter.
        s.touchDown()
        assertTrue(s.drag(-10f))
        assertEquals(-150f, s.y, 0.01f)
        assertTrue(s.pull > 0f)
    }

    @Test fun aMotionWaitsForItsNextPageAndStopsAtAWallAtOnce() {
        // With the next page not here, the text holds where it is (it would show nothing under the shown page).
        val book = Book()
        book.notReady += 1
        val s = scrolled(book)
        s.touchDown()
        s.stopMotion()
        assertEquals(ScrolledPages.WAITING, s.step(-30f))
        assertEquals(0f, s.y, 0.01f)
        book.notReady -= 1
        // The page came: the move owed goes with this frame's.
        assertEquals(ScrolledPages.MOVED, s.step(-10f))
        assertEquals(-40f, s.y, 0.01f)
        // At A's end the motion stops with no waiting.
        repeat(20) { s.step(-30f) }
        assertEquals(1, book.shown)
        assertEquals(-120f, s.y, 0.01f)
        assertEquals(ScrolledPages.STOPPED, s.step(-30f))
    }

    @Test fun aMotionWaitsNoLongerThanItsFrames() {
        val book = Book()
        book.notReady += 1
        val s = scrolled(book)
        s.scrollBy(-190f)
        s.stopMotion()
        repeat(ScrolledPages.WAIT_FRAMES) { assertEquals(ScrolledPages.WAITING, s.step(-5f)) }
        assertEquals(ScrolledPages.STOPPED, s.step(-5f))
        assertEquals(ScrolledPages.STILL, s.step(0f))
    }

    @Test fun aFlingIsAimedAtTheWallItWouldRunPastOrAtANearLine() {
        val book = Book()
        val s = scrolled(book, shown = 1)
        s.touchDown()
        s.scrollBy(-100f)
        assertEquals("past the wall: onto it", -120f, s.aim(-2000f, -600f)!!, 0.01f)
        assertEquals("short of it: the nearest line", -100f, s.aim(-2000f, -105f)!!, 0.01f)
        val far = scrolled(Book())
        far.touchDown()
        assertNull("beyond the pages kept: it runs, and rests after", far.aim(-2000f, -1000f))
        val back = scrolled(Book(), shown = 3)
        back.scrollBy(-100f)
        back.touchDown()
        assertEquals("back past the chapter's start: onto it", 0f, back.aim(2000f, 300f)!!, 0.01f)
    }

    @Test fun theTextIsSeenDownToTheAreasFootLinesCutOrNot() {
        val s = scrolled(Book())
        s.scrollBy(-30f)
        // Page 0's lines from -30 to 170, page 1's from 170: its second line is cut at the foot, and shows so.
        assertEquals(BAND, s.seenFoot(), 0.01f)
        assertEquals("it stands where it was moved to", -30f, s.y, 0.01f)
    }

    @Test fun aTurnLandsTheFirstLineNotWhollySeenAtTheTop() {
        val s = scrolled(Book())
        s.scrollBy(-30f)
        // 30 px of page 1 were seen: its first line whole, its second not.
        assertEquals(20f, s.landing(), 0.01f)
        val alone = scrolled(Book())
        assertEquals("a page seen alone lands the next at its top", 0f, alone.landing(), 0.01f)
    }

    @Test fun aShortPageShowsTheNextUnderItUnlessItOpensAChapter() {
        val inside = scrolled(Book(heights = listOf(120f, 200f, 200f), ends = mutableSetOf(2), entries = setOf(0)))
        inside.toTop()
        assertTrue(inside.runsOn())
        val beforeEntry = scrolled(Book(heights = listOf(120f, 200f, 200f), ends = mutableSetOf(2), entries = setOf(0, 1)))
        beforeEntry.toTop()
        assertFalse(beforeEntry.runsOn())
        val chapterEnd = scrolled(Book(), shown = 2)
        chapterEnd.toTop()
        assertFalse("a chapter's last page stands alone", chapterEnd.runsOn())
        assertEquals("the whole area, its rest empty", BAND, chapterEnd.seenFoot(), 0.01f)
    }

    @Test fun aChaptersLastPageStandsTheWholeArea() {
        val s = scrolled(Book(), shown = 1)
        assertEquals(200f, s.offsetOf(1), 0.01f)
        assertEquals(BAND, s.pageHeight(1), 0.01f)
        assertEquals("a page's scroll on goes to the next page's top", 200f, s.pageDistance(1), 0.01f)
    }

    @Test fun theBooksEndAndATurnPlayingHoldTheText() {
        val book = Book()
        val s = scrolled(book, shown = 6)
        assertFalse(s.scrollBy(-50f))
        val playing = Book()
        playing.turning = true
        assertFalse(scrolled(playing).scrollBy(-50f))
    }

    private companion object {
        const val LINE = 20f
        const val BAND = 200f
    }
}
