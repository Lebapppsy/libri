package libri.engine

import libri.engine.book.BookSession
import libri.engine.book.chapterTree
import libri.engine.epub.EpubBook
import libri.engine.io.ArraySource
import libri.engine.io.Zip
import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import libri.engine.xml.Dom
import libri.engine.xml.Name
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bugs another reader's engine met (KitePDF's issues and releases), each tried on ours, with books made here. Nothing
 * of theirs is used but the bug's description. With [FakeText] a letter is 8 px at 16 px, a space 4.
 */
class OtherReadersTest {
    private fun layout(body: String, width: Float, css: String = "p{margin:0}", height: Float = 400f, extra: Map<String, ByteArray> = emptyMap(), items: String = "", spine: String? = null, chapter: Int = 0):
        Pair<ChapterLayout, BookSession> {
        val session = Books.session(Books.epub(listOf(body), css, extra, items, spine), FakeText())
        val l = ChapterLayout()
        session.layout(chapter, LayoutSpec(width, height, 16f, "serif", "p{line-height:20px}"), l)
        return l to session
    }

    private fun textRows(l: ChapterLayout) = (0 until l.rowCount).filter { l.rowFlags[it] and ChapterLayout.BOX == 0 && (l.rowSeg0[it] until l.rowSeg1[it]).any { s -> l.segWord[s] >= 0 } }

    private fun treeText(epub: ByteArray, chapter: Int = 0): String {
        val names = Name.interner()
        val dom: Dom = EpubBook(Zip(ArraySource(epub)), names).chapterTree(chapter, names)
        return (1 until dom.size).filter { dom.isText(it) }.joinToString("") { dom.textOf(it) }
    }

    @Test fun aWordLongerThanTheLineStaysOnThePage() {
        // KitePDF #574: a word longer than the line ran off the page.
        val (l, _) = layout("<p>${"a".repeat(60)}</p>", 100f)
        val rows = textRows(l)
        assertTrue("broken over several lines: ${rows.size}", rows.size > 1)
        for (r in rows) assertTrue("row $r is ${l.rowWidth[r]} px wide", l.rowWidth[r] <= 100.5f)
    }

    @Test fun aNoBreakSpaceIsNoPlaceToBreak() {
        // KitePDF #577: a no-break space collapsed and broke like a plain one.
        val (l, _) = layout("<p>aa bb&#160;cc</p>", 40f)
        val rows = textRows(l)
        assertEquals(2, rows.size)
        assertTrue("bb and cc kept together: ${l.rowWidth[rows[1]]}", l.rowWidth[rows[1]] > 30f)
    }

    @Test fun aJustifiedLineEndedByABreakIsNotStretched() {
        // KitePDF #573.
        val (l, _) = layout("<p style=\"text-align:justify\">aa bb<br/>cc dd ee ff gg hh ii jj kk</p>", 100f)
        val first = textRows(l).first()
        assertEquals(0f, l.rowStretch[first], 0.001f)
    }

    @Test fun aUnitlessLineHeightIsInheritedAsAFactor() {
        // KitePDF #831: a unitless line-height inherited as a length gave headings lines shorter than their letters.
        val (l, _) = layout("<h2>Big</h2>", 300f, "body{line-height:1.5} h2{font-size:32px;margin:0}")
        assertEquals(48f, l.rowHeight[textRows(l).first()], 0.5f)
    }

    @Test fun anInvalidValueDoesNotBeatAValidOne() {
        // KitePDF #575: an unreadable CSS value beat a valid one before it.
        val (l, _) = layout("<p class=\"x\">ab</p>", 300f, "p{margin:0} p.x{text-indent:16px; text-indent:bogus}")
        assertEquals(16f, l.rowX[textRows(l).first()], 0.5f)
    }

    @Test fun remFollowsTheBooksOwnRootSize() {
        // KitePDF #850: rem ignored the root's font size (html at 62.5%, the text at 1.6rem, so 16 px).
        val (l, _) = layout("<p>ab</p>", 300f, "html{font-size:62.5%} body{font-size:1.6rem} p{margin:0}")
        val row = textRows(l).first()
        assertEquals(16f, l.segSize[l.rowSeg0[row]], 0.5f)
    }

    @Test fun aHiddenPictureTakesNoRoom() {
        // KitePDF #426: an image with display:none still took space.
        val png = mapOf("OEBPS/img/p.png" to OtherBooks.png(300, 400))
        val (l, _) = layout("<p>a</p><img src=\"../img/p.png\" style=\"display:none\"/><p>b</p>", 300f, extra = png)
        assertFalse((0 until l.rowCount).any { l.rowFlags[it] and ChapterLayout.BOX != 0 })
    }

    @Test fun anImageInTheSpineIsAPictureNotItsBytesAsText() {
        // KitePDF #518: a spine item with no content document laid its bytes out as text.
        val png = mapOf("OEBPS/img/p.png" to OtherBooks.png(300, 400))
        val (l, _) = layout("<p>a</p>", 300f, extra = png, items = "<item id=\"img\" href=\"img/p.png\" media-type=\"image/png\"/>",
            spine = "<itemref idref=\"img\"/><itemref idref=\"c0\"/>")
        assertTrue("no text from the picture's bytes", textRows(l).isEmpty())
    }

    @Test fun htmlEntityNamesAndOldNumbersReadInABooksXhtml() {
        // KitePDF #570: &mdash; showed as written; #871: &#150; (windows-1252's en dash) was not remapped.
        val text = treeText(Books.epub(listOf("<p>a&mdash;b&nbsp;c&hellip; d&#150;e&#147;f&#148;</p>")))
        assertTrue(text, text.contains("a—b c… d–e“f”"))
    }

    @Test fun aDoctypeWithItsOwnEntitiesLeavesNothingOnThePageAndCannotBlowUp() {
        // KitePDF #571: an internal subset left "]>" on the page; #963: a 600-byte entity bomb hung every XML reader.
        val lols = (1..9).joinToString("") { i -> "<!ENTITY lol$i \"${"&lol${i - 1};".repeat(10)}\">" }
        val doc = "<?xml version=\"1.0\"?><!DOCTYPE html [<!ENTITY lol0 \"lol\">$lols]><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>t</title></head>" +
            "<body><p>start &lol9; end</p></body></html>"
        val epub = Books.epub(listOf("<p>x</p>"), extra = mapOf("OEBPS/text/c0.xhtml" to doc.toByteArray()))
        val started = System.nanoTime()
        val text = treeText(epub)
        val ms = (System.nanoTime() - started) / 1e6
        assertFalse(text, text.contains("]>"))
        assertTrue("$ms ms", ms < 2000)
        assertTrue("${text.length} chars", text.length < 100_000)
    }
}
