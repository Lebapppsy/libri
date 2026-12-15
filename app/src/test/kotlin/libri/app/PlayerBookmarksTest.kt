package libri.app

import libri.app.screens.player.bookmarkAt
import libri.core.model.AudioBookmark
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Which bookmark the player's place is at (screens/player/PlayerBookmarks): one in the same file within five seconds either
 * way, the nearest when there are two. The bookmark key is painted solid by it, and a press on it takes that one away.
 */
class PlayerBookmarksTest {
    private fun mark(index: Int, positionMs: Long) = AudioBookmark("$index-$positionMs", index, positionMs, "Chapter Two", 0)

    @Test fun aBookmarkUpToFiveSecondsEitherSideOfThePlaceIsTheOneItIsAt() {
        val before = mark(2, 55_000)
        val after = mark(2, 65_000)
        assertSame(before, bookmarkAt(listOf(before), 2, 60_000))
        assertSame(after, bookmarkAt(listOf(after), 2, 60_000))
    }

    @Test fun aBookmarkAMomentMoreThanFiveSecondsAwayIsNot() {
        assertNull(bookmarkAt(listOf(mark(2, 54_999), mark(2, 65_001)), 2, 60_000))
    }

    @Test fun aBookmarkAtTheSameTimeInAnotherFileIsNot() {
        assertNull(bookmarkAt(listOf(mark(1, 60_000), mark(3, 60_000)), 2, 60_000))
        // Nearer in time in another file does not beat one in this file.
        val here = mark(2, 64_000)
        assertSame(here, bookmarkAt(listOf(mark(1, 60_000), here, mark(3, 60_000)), 2, 60_000))
    }

    @Test fun ofTwoNearBookmarksTheNearerIsTakenInWhateverOrderTheyCome() {
        val far = mark(2, 56_000)
        val near = mark(2, 61_000)
        assertSame(near, bookmarkAt(listOf(far, near), 2, 60_000))
        assertSame(near, bookmarkAt(listOf(near, far), 2, 60_000))
    }

    @Test fun aBookmarkAtTheVeryStartOfAFileIsFoundFromItsFirstSeconds() {
        val start = mark(0, 0)
        assertSame(start, bookmarkAt(listOf(start), 0, 0))
        assertSame(start, bookmarkAt(listOf(start), 0, 4_000))
    }

    @Test fun noBookmarksMeansNone() {
        assertNull(bookmarkAt(emptyList(), 0, 0))
    }
}
