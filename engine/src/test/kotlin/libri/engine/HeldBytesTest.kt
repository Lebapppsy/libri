package libri.engine

import libri.engine.book.TextBooks
import libri.engine.io.ArraySource
import libri.engine.xml.Name
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a book holds in memory while it is open: what keeping it open costs (the kept books are held under a sum of these). */
class HeldBytesTest {
    private val words = (0 until 20_000).joinToString(" ") { "word${it}" }

    @Test fun anEpubHoldsItsDirectoryAloneAnFb2ItsFileAndChaptersAMobiItsText() {
        val epub = TextBooks.open(ArraySource(Books.epub(listOf("<p>${words}</p>"))), Name.interner())
        assertTrue("an EPUB is read from its file as asked: ${epub.heldBytes}", epub.heldBytes in 1..20_000)
        val fb2File = OtherBooks.fb2("<body><section><p>${words}</p></section></body>")
        val fb2 = TextBooks.open(ArraySource(fb2File), Name.interner())
        assertTrue("an FB2 is its file and its chapters: ${fb2.heldBytes}", fb2.heldBytes >= fb2File.size + words.length)
        val mobi = TextBooks.open(ArraySource(OtherBooks.mobi("<html><body><p>${words}</p></body></html>")), Name.interner())
        assertTrue("a MOBI is its unpacked text: ${mobi.heldBytes}", mobi.heldBytes >= words.length)
    }
}
