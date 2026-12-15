package libri.engine

import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Books built to freeze the reading thread: each must lay out in moments. The timeouts are far above what the code
 * needs (milliseconds) and far below what a walk that grows with the nesting or the size takes (hours).
 */
class FreezeTest {
    private val spec = LayoutSpec(200f, 300f, 16f, "serif", "", "en")
    private fun words(n: Int) = (0 until n).joinToString(" ") { "word$it" }

    // A chapter wrapped in twenty tables of one cell, with more than a page of text: were each level to lay its cell out
    // twice, twenty levels would take a million layouts of the text.
    @Test(timeout = 20_000) fun tablesNestedTwentyDeepLayOutInMoments() {
        val inner = (0 until 30).joinToString("") { "<p>${words(30)}</p>" }
        val chapter = "<table><tr><td>".repeat(20) + inner + "</td></tr></table>".repeat(20)
        val session = Books.session(Books.epub(listOf(chapter)))
        val l = ChapterLayout()
        session.layout(0, spec, l)
        assertTrue("the text is laid out: ${l.pageCount} pages", l.pageCount > 1)
    }

    // A table of 20,000 rows: were every band to look at every cell of the table, a layout would take some 10^9 steps.
    @Test(timeout = 60_000) fun aTableOfTwentyThousandRowsLaysOutInMoments() {
        val rows = (0 until 20_000).joinToString("") { "<tr><td>$it</td><td>a b</td><td>c</td></tr>" }
        val session = Books.session(Books.epub(listOf("<table>$rows</table>")))
        val l = ChapterLayout()
        val t0 = System.nanoTime()
        session.layout(0, spec, l)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("A table of 20,000 rows laid out in $ms ms")
        assertTrue(l.pageCount > 100)
    }

    // A sheet that imports itself ten times: taken more than once, it fans out to 10^8 sheets at every layout.
    @Test(timeout = 20_000) fun aSheetThatImportsItselfManyTimesIsTakenOnce() {
        val css = "@import \"book.css\";\n".repeat(10) + "p{margin:0}"
        val session = Books.session(Books.epub(listOf("<p>${words(20)}</p>"), css = css))
        val l = ChapterLayout()
        session.layout(0, spec, l)
        assertTrue(l.rowCount > 0)
    }
}
