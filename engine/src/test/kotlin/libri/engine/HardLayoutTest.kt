package libri.engine

import libri.engine.book.BookSession
import libri.engine.layout.ChapterLayout
import libri.engine.layout.HitTest
import libri.engine.layout.LayoutSpec
import libri.engine.render.DisplayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Harder layout: tables, right-to-left text, lists, floating pictures, SVG covers. With [FakeText] a letter is 8 px at 16 px, a space 4. */
class HardLayoutTest {
    private fun layout(body: String, width: Float, css: String = "p{margin:0}", height: Float = 200f, extra: Map<String, ByteArray> = emptyMap(), language: String = ""):
        Pair<ChapterLayout, BookSession> {
        val session = Books.session(Books.epub(listOf(body), css, extra), FakeText())
        val l = ChapterLayout()
        session.layout(0, LayoutSpec(width, height, 16f, "serif", "p{line-height:20px}td{line-height:20px}", language), l)
        return l to session
    }

    /** The chars a laid-out word draws (FakeText's glyph ids are the chars). */
    private fun word(s: BookSession, word: Int): String = (s.words.g0[word] until s.words.g1[word]).map { s.words.glyphId[it].toChar() }.joinToString("")

    private fun textRows(l: ChapterLayout) = (0 until l.rowCount).filter { l.rowFlags[it] and ChapterLayout.BOX == 0 }

    @Test fun aTableSetsItsCellsSideBySideAndARowIsNeverCut() {
        val (l, s) = layout(
            "<table border=\"1\"><tr><td>a</td><td>bbbb cccc dddd eeee</td></tr><tr><td>f</td><td>gg</td></tr></table>",
            100f, "p{margin:0}td{padding:0}", height = 50f,
        )
        val rows = textRows(l)
        val x = rows.map { l.rowX[it] }
        assertEquals("a narrow column for 'a', the rest for the long cell", 0f, x[0])
        assertTrue("the second cell stands beside the first, not under it (the first, shorter, is in its middle): $x", x[1] > 0f && l.rowY[rows[1]] < l.rowY[rows[0]] + 20f)
        assertTrue("both rows are bands", (0 until l.rowCount).all { l.rowFlags[it] and ChapterLayout.BAND != 0 })
        assertEquals("one band start per table row (the table's foot line its own)", 3, (0 until l.rowCount).count { l.rowFlags[it] and ChapterLayout.BAND_START != 0 })
        assertTrue("its lines are drawn", (0 until l.rowCount).count { l.rowFlags[it] and ChapterLayout.RULE != 0 } >= 8)
        // In 100 px the long cell takes two lines (40 px); the second row (20 px) would end at 60, past the 50 px page: it goes whole to the next.
        assertEquals(2, l.pageCount)
        val second = (0 until l.rowCount).first { l.rowFlags[it] and ChapterLayout.BOX == 0 && word(s, l.segWord[l.rowSeg0[it]]) == "f" }
        assertEquals(1, l.pageOfRow(second))
        assertTrue("and every row of that band with it", (second until l.rowCount).all { l.pageOfRow(it) == 1 } || l.pageOfRow(l.rowCount - 1) == 1)
    }

    @Test fun rightToLeftTextStartsOnTheRight() {
        val (l, s) = layout("<p>שלום עולם abc</p>", 200f, language = "he")
        val row = textRows(l)[0]
        assertTrue(l.rowFlags[row] and ChapterLayout.RTL != 0 && l.rowFlags[row] and ChapterLayout.BIDI != 0)
        // Three words of 32, 32 and 24 px with two spaces: 96 px, set against the right edge.
        assertEquals("start-aligned is right-aligned", 104f, l.rowX[row])
        val list = DisplayList()
        s.page(l, 0, 0f, 0f, list)
        val first = list.glyphPositions[0]
        assertEquals("the first word read stands rightmost", 200f - 32f, first, 0.01f)
        val at = HitTest.placeAt(l, s.words, 0, 0, 199f, 5f)
        assertEquals("a finger at the right edge is at the paragraph's start", 0, at.offset)
    }

    @Test fun aDoubleBorderIsTwoLines() {
        // A chapter's double rules: two lines, a third of the border each, a third apart; a solid
        // one stays one line, and a double one too thin for two lines is one.
        val (l, s) = layout("<p style=\"border-top:3px double\">a</p><p style=\"border-top:3px solid\">b</p><p style=\"border-top:2px double\">c</p>", 200f)
        val rules = (0 until l.rowCount).filter { l.rowFlags[it] and ChapterLayout.RULE != 0 }
        assertEquals(3, rules.size)
        assertEquals(listOf(true, false, false), rules.map { l.rowFlags[it] and ChapterLayout.DOUBLE != 0 })
        val list = DisplayList()
        s.page(l, 0, 0f, 0f, list)
        assertEquals("two lines for the double one, one each for the others", 4, list.ruleCount)
    }

    @Test fun aBooksFixedFontSizesFollowTheReadersSize() {
        // Blood Meridian sizes its text with keywords (p{font-size:medium}, a title large): at the reader's 16 px they are
        // as the book made them; at 24 px all half as large again, as a size in em would be. Each line's height is its
        // text's size times the same: measured against a paragraph the book leaves at the reader's size.
        fun heights(readerSize: Float): List<Float> {
            val body = "<p>ab</p><p class=\"m\">ab</p><p class=\"l\">cd</p><p style=\"font-size:12pt\">ef</p>"
            val session = Books.session(Books.epub(listOf(body), "p{margin:0}.m{font-size:medium}.l{font-size:large}"), FakeText())
            val l = ChapterLayout()
            session.layout(0, LayoutSpec(300f, 400f, readerSize, "serif", "", ""), l)
            val rows = textRows(l)
            return rows.map { l.rowHeight[it] / l.rowHeight[rows[0]] }
        }
        for (size in listOf(16f, 24f)) {
            val h = heights(size)
            assertEquals("medium is the reader's size at $size px", 1f, h[1], 0.01f)
            assertEquals("large is 18/16 of it", 18f / 16f, h[2], 0.01f)
            assertEquals("12 pt is 16 px, the reader's size", 1f, h[3], 0.01f)
        }
    }

    @Test fun aBooksBodyMarginsGiveWayToTheReaders() {
        // Blood Meridian: body{margin-left:1em;margin-right:2em}. Under the reader's html, body { margin: 0 !important }
        // its lines start at the text area's edge, as another book's do.
        val body = "<p>ab</p>"
        val session = Books.session(Books.epub(listOf(body), "body{margin-left:1em;margin-right:2em;margin-top:1em}p{margin:0}"), FakeText())
        val own = ChapterLayout()
        session.layout(0, LayoutSpec(300f, 400f, 16f, "serif", "", ""), own)
        assertEquals("the book's own margin, with no reader's sheet", 16f, own.rowX[textRows(own)[0]], 0.01f)
        val reader = ChapterLayout()
        session.layout(0, LayoutSpec(300f, 400f, 16f, "serif", "html, body { margin: 0 !important; padding: 0 !important; }", ""), reader)
        assertEquals(0f, reader.rowX[textRows(reader)[0]], 0.01f)
        assertEquals("nor any room above", 0f, reader.rowY[textRows(reader)[0]], 0.01f)
    }

    @Test fun aZeroWidthNoBreakSpaceIsNoRightToLeftLetter() {
        // Standard Ebooks put U+FEFF before an em dash ("Jane﻿—you"); it ends the Arabic presentation forms' block but
        // is no letter of it: the word reads left to right, as written.
        val (l, s) = layout("<p>Why, Jane﻿—you never</p>", 400f)
        val row = textRows(l)[0]
        assertEquals("no right-to-left run in the line", 0, l.rowFlags[row] and ChapterLayout.BIDI)
        val words = (l.rowSeg0[row] until l.rowSeg1[row]).filter { l.segWord[it] >= 0 }.map { s.words.rtl[l.segWord[it]].toInt() }
        assertTrue("no word shaped right to left: $words", words.all { it == 0 })
    }

    @Test fun listsTakeTheirTypeCountDownAndStandInside() {
        val (l, s) = layout("<ol type=\"a\" reversed=\"\"><li>x</li><li>y</li></ol><ul style=\"list-style-position:inside;padding:0\"><li>z</li></ul>", 200f, "ol,ul{margin:0}")
        assertEquals(listOf("b.", "a.", "•"), (0 until l.markCount).map { word(s, l.markWord[it]) })
        val z = textRows(l)[2]
        assertEquals("inside: the marker at the line's start", 0f, l.markX[2])
        assertTrue("and the line set in past it", l.rowX[z] >= 8f + 4f)
    }

    @Test fun aFloatingPictureHasLinesBesideItAndAnSvgCoverIsItsPicture() {
        val extra = mapOf("OEBPS/p.png" to OtherBooks.png(40, 30), "OEBPS/c.png" to OtherBooks.png(100, 200))
        val (l, _) = layout(
            "<p><img src=\"../p.png\" style=\"float:left\"/>aaaa bbbb cccc dddd eeee ffff gggg</p>" +
                "<svg xmlns:xlink=\"http://www.w3.org/1999/xlink\"><image xlink:href=\"../c.png\" width=\"100\" height=\"200\"/></svg>",
            120f, extra = extra, height = 400f,
        )
        val rows = textRows(l)
        assertTrue("the first lines stand right of the picture: ${rows.map { l.rowX[it] }}", l.rowX[rows[0]] >= 40f && l.rowX[rows[1]] >= 40f)
        assertEquals("below it, the full width again", 0f, l.rowX[rows.last()])
        val boxes = (0 until l.rowCount).filter { l.rowFlags[it] and ChapterLayout.BOX != 0 }
        assertEquals(2, boxes.size)
        assertEquals("the SVG's picture", 100f, l.rowWidth[boxes[1]])
        // A drop cap: 48 px, two 20 px lines tall; the two lines beside it start past it (24 px and a gap), the third does not.
        val (c, s) = layout("<p><span style=\"float:left;font-size:48px\">T</span>he words of the paragraph go on and on</p>", 120f)
        val cap = textRows(c)
        assertEquals("T", word(s, c.segWord[c.rowSeg0[cap[0]]]))
        assertTrue("${cap.map { c.rowX[it] }}", c.rowX[cap[1]] >= 24f && c.rowX[cap[2]] >= 24f && c.rowX[cap[3]] == 0f)
        // With an indent on the paragraph, the line beside the cap starts where the next one does: the cap is the
        // paragraph's opening, no indent after it, so the first line is not set further in than those under it.
        val (d, _) = layout("<p><span style=\"float:left;font-size:48px\">T</span>he words of the paragraph go on and on</p>", 120f, "p{margin:0;text-indent:2em}")
        val beside = textRows(d)
        assertEquals("${beside.map { d.rowX[it] }}", d.rowX[beside[2]], d.rowX[beside[1]], 0.01f)
        // Its capital reaches from the first line's capitals' top down to the last beside line's baseline (FakeText's
        // capitals are 0.7 em): the cap is fitted to its lines, not set at the book's size a line low.
        val capRow = beside[0]
        val capSize = (d.rowBase[capRow] - (d.rowBase[beside[1]] - 0.7f * 16f)) / 0.7f
        assertEquals("the cap's baseline is the second line's", d.rowBase[beside[2]], d.rowBase[capRow], 0.01f)
        assertTrue("its capital is as tall as from the first line's capitals to that baseline: $capSize", capSize > 16f * 2f)
    }

    // A part laid out from any paragraph, by its number or by a node in it, has the chapter's own lines from there: the
    // paragraphs walked past before it (their text not gathered) are counted as the whole chapter counts them, whatever
    // they hold (pictures among words or alone, a <br> after a picture, white space, preformatted text, floats, a drop
    // cap, a table, a list).
    @Test fun aPartFromAnyParagraphHasTheChaptersOwnLines() {
        val extra = mapOf("OEBPS/p.png" to OtherBooks.png(40, 30), "OEBPS/i.png" to OtherBooks.png(10, 10))
        val body = "<p>aa <img src=\"../i.png\"/> bb</p> <p><img src=\"../p.png\"/></p>\n<p><img src=\"../p.png\"/><br/>cc dd</p>" +
            "<div> <span> </span> <p>ee ff gg hh ii</p></div><pre>jj\n\nkk</pre>" +
            "<p><img src=\"../p.png\" style=\"float:left\"/>ll mm nn oo pp qq rr ss</p><p>tt uu</p>" +
            "<p><span style=\"float:left;font-size:48px\">V</span>vv ww xx yy zz</p>" +
            "<table><tr><td>ab</td><td>cd ef</td></tr></table><ul><li>gh</li><li>ij <b>kl</b> mn</li></ul><p>op <i>qr</i> st</p>"
        val (l, s) = layout(body, 120f, "p{margin:0}pre{display:block;white-space:pre;margin:0}", extra = extra, height = 400f)
        val spec = LayoutSpec(120f, 400f, 16f, "serif", "p{line-height:20px}td{line-height:20px}", "")
        val part = ChapterLayout()
        for (p in 0 until l.paragraphs) {
            val first = (0 until l.rowCount).firstOrNull { l.rowParagraph[it] == p } ?: continue
            val node = if (l.rowFlags[first] and ChapterLayout.BOX != 0 || l.rowSeg0[first] >= l.rowSeg1[first]) l.rowNode[first] else l.segNode[l.rowSeg0[first]]
            for (byNode in listOf(false, true)) {
                if (byNode) s.layout(0, spec, part, startNode = node) else s.layout(0, spec, part, startParagraph = p)
                val from = part.rowParagraph[0]
                assertTrue("paragraph $p${if (byNode) " by its node" else ""}: the part starts at it or at a float before it, not at $from", from <= p)
                val at = (0 until l.rowCount).first { l.rowParagraph[it] == from }
                assertEquals("paragraph $p: as many rows as the chapter from there", l.rowCount - at, part.rowCount)
                for (r in 0 until part.rowCount) {
                    val w = at + r
                    assertEquals("paragraph $p, row $r", l.rowParagraph[w], part.rowParagraph[r])
                    assertEquals("paragraph $p, row $r", l.rowSeg1[w] - l.rowSeg0[w], part.rowSeg1[r] - part.rowSeg0[r])
                    assertEquals("paragraph $p, row $r", l.rowX[w], part.rowX[r], 0.01f)
                    assertEquals("paragraph $p, row $r", l.rowY[w] - l.rowY[at], part.rowY[r] - part.rowY[0], 0.01f)
                    if (part.rowSeg1[r] > part.rowSeg0[r]) assertEquals("paragraph $p, row $r", l.segFrom[l.rowSeg0[w]], part.segFrom[part.rowSeg0[r]])
                }
            }
        }
    }

    // A raised initial kept at the book's size (far from the size that fits its lines) has its row no lower than its
    // paragraph's first line, so a page that begins with it does not draw line 1 above the page.
    @Test fun aRaisedInitialAtTheBooksSizeStandsAtItsParagraphsTop() {
        val (l, _) = layout("<p><span style=\"float:left;font-size:20px\">T</span>he words of the paragraph go on and on</p>", 120f)
        val rows = textRows(l)
        val cap = rows[0]
        assertTrue("the cap's row starts no lower than the first line: ${l.rowY[cap]} against ${l.rowY[rows[1]]}", l.rowY[cap] <= l.rowY[rows[1]] + 0.01f)
        assertEquals("the page starts at the paragraph's top", l.rowY[rows[1]], l.rowY[l.pageRow[0]], 0.01f)
    }

    // A picture in an <svg width height> keeps its own shape, not that box's; one in a floated box with a width keeps its
    // own size, not the box's width (40% of the line for a 40 px picture).
    @Test fun aPictureKeepsItsShapeInAnSvgAndItsSizeInAFloatedBox() {
        val extra = mapOf("OEBPS/c.png" to OtherBooks.png(100, 200), "OEBPS/s.png" to OtherBooks.png(40, 30))
        val (l, _) = layout(
            "<svg width=\"800\" height=\"600\" xmlns:xlink=\"http://www.w3.org/1999/xlink\"><image xlink:href=\"../c.png\"/></svg>" +
                "<div style=\"float:left;width:40%\"><img src=\"../s.png\"/></div><p>words beside it</p>",
            300f, extra = extra, height = 400f,
        )
        val boxes = (0 until l.rowCount).filter { l.rowFlags[it] and ChapterLayout.BOX != 0 }
        assertEquals(2, boxes.size)
        assertEquals("its own shape, half as wide as tall", 0.5f, l.rowWidth[boxes[0]] / l.rowHeight[boxes[0]], 0.01f)
        assertEquals("its own size in the box", 40f, l.rowWidth[boxes[1]], 0.01f)
    }

    @Test fun aLineGrowsToItsLargestTextAndOldAttributesAlignWithoutNarrowing() {
        // A Mobipocket title: `<font size=7>` in a paragraph of the text's size. The line is as much taller as its text is
        // larger, so lines do not run into each other.
        val (l, _) = layout("<p>ab <span style=\"font-size:48px\">CD</span></p><p>ef</p><p align=\"center\">gh</p><p width=\"20\">ij kl mn</p>", 300f, height = 400f)
        val rows = textRows(l)
        assertEquals(4, rows.size)
        val (big, plain, centered, wide) = rows
        assertEquals("three times the text's size, three times the line", 60f, l.rowHeight[big], 0.01f)
        assertEquals(20f, l.rowHeight[plain], 0.01f)
        assertTrue("the next line starts below the tall one", l.rowY[plain] >= l.rowY[big] + l.rowHeight[big] - 0.01f)
        assertEquals("its baseline as far down", 3f * (l.rowBase[plain] - l.rowY[plain]), l.rowBase[big] - l.rowY[big], 0.01f)
        assertEquals("<p align=center>", (300f - 16f) / 2f, l.rowX[centered], 0.5f)
        assertEquals("a <p width> is no width: the words stay on one line", 0f, l.rowX[wide], 0.01f)
    }

    @Test fun pagesThatDrawNothingAtAChaptersEndAreNoPages() {
        val breaks = "<br/>".repeat(30)
        val (l, _) = layout("<p>ab</p><div>$breaks</div>", 300f)
        assertEquals("line breaks after the last word make no page of their own", 1, l.pageCount)
        val (empty, _) = layout("<div><br/></div>", 300f)
        assertEquals("a chapter of nothing has no page: the reader goes past it", 0, empty.pageCount)
        // Blank lines before the words that would fill a page alone make no blank page: the words begin the chapter's page.
        val (before, _) = layout("<div>$breaks</div><p>ab</p>", 300f)
        assertEquals("no blank page before the words", 1, before.pageCount)
        // Fewer than a page's worth stay above the words, the book's own space.
        val (some, _) = layout("<div><br/><br/><br/></div><p>ab</p>", 300f)
        assertTrue("a few blank lines stay", some.rowY[some.rowCount - 1] > some.rowY[some.pageRow[0]])
    }

}
