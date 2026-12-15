package libri.app

import libri.app.kit.Strings
import libri.app.screens.reader.entryChapters
import libri.app.screens.reader.entryStep
import libri.app.screens.reader.fileAfter
import libri.app.screens.reader.nextChapterOf
import libri.app.screens.reader.previousChapterOf
import libri.app.screens.reader.startRow
import libri.engine.book.ContentsEntry
import libri.engine.book.Page
import libri.engine.place.Place
import libri.engine.render.DisplayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Where the chapter keys of a book of text go (screens/reader/ReaderChapters): the row for the book's first page put
 * before its contents, the step by contents entries when the page knows its own (parts, chapters sharing a file or a
 * page, rows with no place), and the step by the book's files when it does not, with the book's ends.
 */
class ReaderChaptersTest {
    private fun row(title: String, chapter: Int, fragment: String? = null, depth: Int = 0) = ContentsEntry(title, chapter, fragment, depth)

    /** A page of file `chapter`, its `index` there, in contents entry `entry`, which `opens` on it, `first` the first that does. */
    private fun page(chapter: Int, index: Int = 0, entry: Int = -1, opens: Boolean = false, first: Int = -1) =
        Page(chapter, index, -1, DisplayList(), Place(chapter, 0, 0), 0.0, -1, -1, entry = entry, entryOpens = opens, entryFirst = first)

    /** A made-up book's contents as the screen holds them: a start row, two parts, two chapters in one file, a row with no place. */
    private val contents = listOf(
        row("Start", 0),
        row("Part One", 1),
        row("The Lighthouse", 1, depth = 1),
        row("The Harbor", 1, "harbor", depth = 1),
        row("Part Two", 3),
        row("The Island", 3, depth = 1),
        row("Maps", -1),
        row("Afterword", 4),
    )

    // ---- the row for the book's first page ----

    @Test fun aBookWithContentsGetsARowForItsCoverFirst() {
        val start = startRow(listOf(row("Chapter One", 1), row("Chapter Two", 2)), hasCover = true)
        assertNotNull(start)
        assertEquals(Strings.Reader.COVER, start!!.title)
        assertEquals(0, start.chapter)
        assertNull(start.fragment)
    }

    @Test fun aBookWithNoCoverGetsARowForItsStart() {
        assertEquals(Strings.Reader.BOOK_START, startRow(listOf(row("Chapter One", 1)), hasCover = false)?.title)
    }

    @Test fun aBookThatListsItsCoverAtItsStartGetsNoSecondRow() {
        assertNull(startRow(listOf(row("Cover", 0), row("Chapter One", 1)), true))
        assertNull(startRow(listOf(row("  FRONT COVER ", 0)), true))
        // Rows with no place before it do not hide it.
        assertNull(startRow(listOf(row("Maps", -1), row("Cover", 0)), true))
    }

    @Test fun aCoverRowAnywhereButTheBooksStartStillGetsTheStartRow() {
        assertNotNull(startRow(listOf(row("Cover", 0, "back")), true))
        assertNotNull(startRow(listOf(row("Chapter One", 0), row("Cover", 5)), true))
        assertNotNull(startRow(listOf(row("Cover", 2)), true))
    }

    @Test fun aBookWithNoPlacedContentsGetsNoStartRow() {
        assertNull(startRow(emptyList(), true))
        assertNull(startRow(listOf(row("Maps", -1)), true))
    }

    // ---- by contents entries ----

    @Test fun forwardGoesToTheNextEntryAtAnyDepth() {
        // From a part's first chapter to its next, not to the next part.
        assertEquals(3, entryStep(contents, page(1, 2, entry = 2), 1))
        assertEquals(4, entryStep(contents, page(2, 0, entry = 3), 1))
    }

    @Test fun forwardSkipsARowWithNoPlace() {
        assertEquals(7, entryStep(contents, page(3, 4, entry = 5), 1))
    }

    @Test fun forwardFromTheLastEntryGoesNowhere() {
        assertNull(entryStep(contents, page(4, 2, entry = 7), 1))
    }

    @Test fun backInsideAnEntryGoesToItsStart() {
        assertEquals(3, entryStep(contents, page(1, 6, entry = 3), -1))
        assertEquals(5, entryStep(contents, page(3, 1, entry = 5), -1))
    }

    @Test fun backAtAnEntrysStartGoesToTheOneBefore() {
        assertEquals(2, entryStep(contents, page(1, 4, entry = 3, opens = true, first = 3), -1))
    }

    @Test fun backFromAPageAPartSharesWithItsFirstChapterGoesBeforeThePart() {
        assertEquals(3, entryStep(contents, page(3, 0, entry = 5, opens = true, first = 4), -1))
        assertEquals(0, entryStep(contents, page(1, 0, entry = 2, opens = true, first = 1), -1))
    }

    @Test fun backAtAnEntrysStartSkipsARowWithNoPlace() {
        assertEquals(5, entryStep(contents, page(4, 0, entry = 7, opens = true, first = 7), -1))
    }

    @Test fun backFromTheBooksFirstPageGoesNowhere() {
        assertNull(entryStep(contents, page(0, 0, entry = 0, opens = true, first = 0), -1))
    }

    @Test fun aPageOutsideTheContentsTakesNoStepByThem() {
        assertNull(entryStep(contents, page(2, 0, entry = -1), 1))
        assertNull(entryStep(contents, page(2, 0, entry = -1), -1))
        assertNull(entryStep(contents, page(2, 0, entry = contents.size), 1))
        assertNull(entryStep(emptyList(), page(0, 0, entry = 0), 1))
    }

    // ---- by the book's files ----

    @Test fun theFilesTheContentsStartAreEachListedOnceInOrder() {
        assertEquals(listOf(0, 1, 3, 4), entryChapters(contents))
        assertEquals(listOf(0, 2, 5), entryChapters(listOf(row("C", 5), row("A", 0), row("B", 2), row("A2", 0, "two"), row("Maps", -1))))
    }

    @Test fun backInsideAChapterGoesToItsStart() {
        assertEquals(1, previousChapterOf(contents, page(1, 3)))
        // File 2 is not listed: it belongs to the chapter that starts in file 1.
        assertEquals(1, previousChapterOf(contents, page(2, 0)))
    }

    @Test fun backAtAChaptersFirstPageGoesToTheOneBefore() {
        assertEquals(1, previousChapterOf(contents, page(3, 0)))
        assertEquals(0, previousChapterOf(contents, page(1, 0)))
    }

    @Test fun backFromTheFirstChaptersStartOrBeforeItGoesNowhere() {
        assertNull(previousChapterOf(contents, page(0, 0)))
        val later = listOf(row("Chapter One", 2), row("Chapter Two", 4))
        assertNull(previousChapterOf(later, page(1, 3)))
    }

    @Test fun forwardGoesToTheNextFileTheContentsStart() {
        assertEquals(3, nextChapterOf(contents, page(1, 5)))
        assertEquals(3, nextChapterOf(contents, page(2, 0)))
        assertNull(nextChapterOf(contents, page(4, 0)))
    }

    @Test fun withNoContentsTheKeysByFileGoNowhere() {
        assertNull(previousChapterOf(emptyList(), page(3, 2)))
        assertNull(nextChapterOf(emptyList(), page(3, 2)))
    }

    @Test fun theFileAfterIsTheNextTheContentsStart() {
        assertEquals(3, fileAfter(contents, page(2, 1), files = 6))
        // Past the last file the contents start there is none, though the book has more.
        assertNull(fileAfter(contents, page(4, 1), files = 6))
    }

    @Test fun withNoContentsTheFileAfterIsTheBooksNext() {
        assertEquals(3, fileAfter(emptyList(), page(2, 7), files = 5))
        assertEquals(1, fileAfter(listOf(row("Maps", -1)), page(0, 0), files = 5))
        assertNull(fileAfter(emptyList(), page(4, 0), files = 5))
        // No text open: no file after.
        assertNull(fileAfter(emptyList(), page(0, 0), files = 0))
    }
}
