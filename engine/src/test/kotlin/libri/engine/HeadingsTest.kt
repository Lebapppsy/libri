package libri.engine

import libri.engine.book.headingIn
import libri.engine.xml.HtmlParser
import libri.engine.xml.Name
import org.junit.Assert.assertEquals
import org.junit.Test

/** A chapter file's own title, for a book whose contents list does not reach it (as many of Project Gutenberg's). */
class HeadingsTest {
    private fun heading(html: String): String {
        val chars = html.toCharArray()
        return headingIn(HtmlParser(Name.interner()).parse(chars, chars.size))
    }

    @Test fun aChapterGoesByItsFirstHeadingOrTheElementItsClassCallsOne() {
        assertEquals("Chapter Two", heading("<body><p class=\"x\">A line.</p><h2>Chapter  Two</h2><h3>The Pool</h3></body>"))
        // Gutenberg's Rackham Alice: the title is a div of class "chapter".
        assertEquals("CHAPTER I", heading("<body><div class=\"chapter\">CHAPTER I</div><div class=\"sidenote\">Down the Rabbit-Hole</div></body>"))
        // None, or one too long to be a title (a paragraph set as a heading): nothing.
        assertEquals("", heading("<body><p>Only words.</p></body>"))
        assertEquals("", heading("<body><h1>" + "word ".repeat(30) + "</h1></body>"))
    }
}
