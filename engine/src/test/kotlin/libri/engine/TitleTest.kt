package libri.engine

import libri.engine.book.shownTitle
import org.junit.Assert.assertEquals
import org.junit.Test

class TitleTest {
    @Test fun ownTitleWins() = assertEquals("Dune", shownTitle("  Dune ", "dune.epub"))

    @Test fun fileNameWithoutItsExtension() {
        assertEquals("War and Peace", shownTitle("", "War_and  Peace.fb2.zip"))
        assertEquals("notes v2", shownTitle("", "notes_v2.MOBI"))
    }

    @Test fun nothingLeftIsUntitled() = assertEquals("Untitled", shownTitle("", ".epub"))
}
