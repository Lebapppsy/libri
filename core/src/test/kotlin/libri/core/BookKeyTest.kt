package libri.core

import libri.core.model.BookRecord
import libri.core.platform.FileRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** One key for a book's file as it is now, for what is kept or made from it (the kept books, the page indexes). */
class BookKeyTest {
    private fun book(id: String, size: Long, modified: Long) = BookRecord(
        id = id, file = FileRef(id = id, uri = "content://$id", name = "$id.epub", size = size, mime = "", modified = modified),
        format = "epub", title = id, author = "", language = "", added = 1, opened = null, progress = 0.0, chapter = "",
        folderId = null, hasCover = false,
    )

    @Test fun aBooksFileKeyIsItsIdSizeAndTime() {
        // The made store keeps its files under it, and drops a book's by its id and a dash: the form stays.
        assertEquals("abc-1200-99", book("abc", 1200, 99).fileKey)
        // The same file changed (written over, its size or time new) is another key: nothing kept for the old is taken.
        assertNotEquals(book("abc", 1200, 99).fileKey, book("abc", 1300, 99).fileKey)
        assertNotEquals(book("abc", 1200, 99).fileKey, book("abc", 1200, 100).fileKey)
    }
}
