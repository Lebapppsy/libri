package libri.engine

import libri.engine.book.BookPictures
import libri.engine.epub.EpubBook
import libri.engine.io.ArraySource
import libri.engine.io.Zip
import libri.engine.xml.Name
import org.junit.Assert.assertEquals
import org.junit.Test

class BookPicturesTest {
    @Test fun findsTheBooksPicturesLessGlyphsAndOrnaments() {
        val rule = "<img src=\"../images/rule.png\"/>"
        val epub = Books.epub(listOf(
            "<p>One</p><img src=\"../images/map.png\" alt=\"The map\"/><img src=\"../images/dot.png\" width=\"8\" height=\"8\"/>$rule",
            "<p>Two</p>$rule<p>x</p>$rule<p><img src=\"../images/hero%20one.jpg\"/></p>",
            "<p>Three</p>$rule<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\"><image xlink:href=\"../images/plate.png\"/></svg>",
        ))
        val book = EpubBook(Zip(ArraySource(epub)), Name.interner())
        val found = BookPictures.find(book)
        assertEquals("the tiny dot and the rule used four times are left out", listOf("OEBPS/images/map.png", "OEBPS/images/hero one.jpg", "OEBPS/images/plate.png"), found.map { it.path })
        assertEquals(listOf(0, 1, 2), found.map { it.chapter })
        assertEquals("The map", found[0].alt)
    }

    @Test fun keepsTheFirstOnesOfABookFullOfPictures() {
        val chapters = (0 until 5).map { c -> (0 until 4).joinToString("") { i -> "<img src=\"../images/p$c-$i.png\"/>" } }
        val book = EpubBook(Zip(ArraySource(Books.epub(chapters))), Name.interner())
        assertEquals(7, BookPictures.find(book, limit = 7).size)
    }
}
