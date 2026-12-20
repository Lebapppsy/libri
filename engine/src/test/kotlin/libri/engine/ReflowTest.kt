package libri.engine

import libri.engine.book.BookDetails
import libri.engine.book.Page
import libri.engine.book.Reader
import libri.engine.book.ReaderListener
import libri.engine.book.chapterTree
import libri.engine.cache.MadeStore
import libri.engine.io.BookError
import libri.engine.layout.LayoutSpec
import libri.engine.place.Search
import libri.engine.io.ArraySource
import libri.engine.pages.PdfPageText
import libri.engine.place.Cfi
import libri.engine.reflow.Block
import libri.engine.reflow.GrayPage
import libri.engine.reflow.PageLayout
import libri.engine.reflow.PaperClean
import libri.engine.reflow.PageText
import libri.engine.reflow.ReflowBook
import libri.engine.reflow.ReflowPlatform
import libri.engine.reflow.ScanPage
import libri.engine.reflow.ScanPages
import libri.engine.reflow.ScanWord
import libri.engine.reflow.TextLine
import libri.engine.xml.Name
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * A PDF reflowed: its pages' words read with their places, its columns read in order, its paragraphs put together
 * again, what is not prose kept as pictures, and the whole given to the engine as chapters. The PDFs are built here.
 */
class ReflowTest {
    @Test fun aPagesWordsAreReadWithTheirPlaces() {
        val page = read(pdf(listOf(line(72, 720, "Hello world, set in ten points.") + line(72, 700, "A second line.", font = "F2"))))
        assertEquals(2, page.lines.size)
        val first = page.lines.minByOrNull { it.baseline }!!
        assertEquals("Hello world, set in ten points.", first.text)
        assertEquals(72f, first.left, 0.5f)
        // The page is 792 points high and y runs down from its top.
        assertEquals(72f, first.baseline, 0.5f)
        assertEquals(10f, first.size, 0.1f)
        assertTrue("about as wide as Times sets it", first.right in 180f..215f)
        val second = page.lines.maxByOrNull { it.baseline }!!
        assertEquals("the bold font's look", 1f, second.share(TextLine.BOLD), 0.01f)
        assertEquals(0f, first.share(TextLine.BOLD), 0.01f)
    }

    @Test fun wordsSetApartByMovesAreSpacedAndLigaturesAreLetters() {
        // TeX's way: no space glyphs, a move between words (in thousandths of the size); 0x0C is not WinAnsi, the fi is named.
        val content = "BT /F3 10 Tf 1 0 0 1 72 720 Tm [(veri) -20 (\\001cation) -333 (of) -333 (a) -333 (system)] TJ ET\n"
        val page = read(pdf(listOf(content), extraFont = "<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman /Encoding << /Type /Encoding /BaseEncoding /WinAnsiEncoding /Differences [1 /fi] >> >>"))
        assertEquals("verification of a system", page.lines.single().text)
    }

    @Test fun twoColumnsAreReadOneAfterTheOther() {
        val content = StringBuilder()
        for (i in 0 until 20) {
            content.append(line(72, 700 - i * 12, "L%02d the left column's words run on to its edge here".format(i)))
            content.append(line(320, 700 - i * 12, "R%02d the right column's words run on to its edge too".format(i)))
        }
        val page = read(pdf(listOf(content.toString())))
        val blocks = PageLayout.analyze(page, 0, PageLayout.stats(listOf(page)))
        val text = blocks.filter { it.kind == Block.PARA }.joinToString(" ") { it.text }
        assertTrue("every line is there", (0 until 20).all { "L%02d".format(it) in text && "R%02d".format(it) in text })
        assertTrue("the left column whole, then the right", text.indexOf("L19") < text.indexOf("R00"))
        assertTrue("each column in its own order", text.indexOf("L00") < text.indexOf("L01") && text.indexOf("R00") < text.indexOf("R01"))
    }

    @Test fun aWordCutAtALinesEndIsOneWordAgainAndACompoundKeepsItsHyphen() {
        val content = line(72, 700, "The state of each machine is checked by a veri-") +
            line(72, 688, "fication step, and the whole is called a state-") +
            line(72, 676, "machine proof; its verification is the hard part.")
        val page = read(pdf(listOf(content)))
        val text = PageLayout.analyze(page, 0, PageLayout.stats(listOf(page))).single { it.kind == Block.PARA }.text
        assertTrue(text, "a verification step" in text)
        assertTrue(text, "a state-machine proof" in text)
    }

    @Test fun aFormulaWithItsNumberIsAPictureAndItsNumberStandsApart() {
        val content = StringBuilder()
        for (i in 0 until 4) content.append(line(72, 700 - i * 12, "The words before the formula fill their lines to the column's edge no. $i"))
        content.append(line(200, 628, "E = m c2"))
        content.append(line(380, 628, "(1)"))
        for (i in 0 until 4) content.append(line(72, 600 - i * 12, "The words after the formula fill their lines to the column's edge no. $i"))
        val page = read(pdf(listOf(content.toString())))
        val blocks = PageLayout.analyze(page, 0, PageLayout.stats(listOf(page)))
        assertEquals(listOf(Block.PARA, Block.CROP, Block.PARA), blocks.map { it.kind })
        val crop = blocks[1]
        assertEquals(Block.FORMULA, crop.cropKind)
        assertEquals("(1)", crop.number)
        assertTrue("the picture holds the formula", crop.left < 200f && crop.right > 235f && crop.top < 164f - 7f && crop.bottom > 164f)
        assertTrue("and not its number", crop.right < 380f)
        assertFalse(blocks.any { "E = m" in it.text })
    }

    @Test fun aTableBetweenRulesIsOnePicture() {
        val content = StringBuilder()
        for (i in 0 until 3) content.append(line(72, 720 - i * 12, "The words before the table fill their lines to the column's edge no. $i"))
        // Three rules of one width, a head row and three rows of cells between them.
        for (y in intArrayOf(670, 654, 610)) content.append("72 $y 300 0.5 re f\n")
        var y = 658
        for (row in listOf("Name" to "Count", "alpha" to "12", "beta" to "7", "gamma" to "31")) {
            content.append(line(80, y, row.first)).append(line(300, y, row.second))
            y -= if (y == 658) 16 else 12
        }
        for (i in 0 until 3) content.append(line(72, 590 - i * 12, "The words after the table fill their lines to the column's edge no. $i"))
        val page = read(pdf(listOf(content.toString())))
        val blocks = PageLayout.analyze(page, 0, PageLayout.stats(listOf(page)))
        assertEquals(listOf(Block.PARA, Block.CROP, Block.PARA), blocks.map { it.kind })
        assertEquals(Block.TABLE, blocks[1].cropKind)
        assertFalse("no cell is set as prose", blocks.any { "alpha" in it.text || "Count" in it.text })
        // From the first rule to the last (y down from the page's top: 792 - 670 and 792 - 610).
        assertTrue(blocks[1].top <= 122.5f && blocks[1].bottom >= 181.5f)
    }

    @Test fun pageNumbersAndRunningHeadsAreLeftOut() {
        val pages = (0 until 3).map { p ->
            val s = StringBuilder(line(72, 760, "A RUNNING HEAD")).append(line(500, 760, "${p + 7}"))
            for (i in 0 until 5) s.append(line(72, 700 - i * 12, "Page $p body text fills its lines to the column's edge, line no. $i"))
            s.toString()
        }
        val book = book(pdf(pages))
        val text = plain(String(book.chapterBytes(0), Charsets.UTF_8))
        assertFalse(text, "RUNNING" in text)
        assertTrue("Page 1 body" in text)
        assertFalse("a page's number is not text", Regex("\\b[789]\\b").containsMatchIn(text.replace(Regex("no\\. \\d"), "")))
    }

    @Test fun aRunningFootInAFrameIsLeftOutToo() {
        val pages = (0 until 3).map { p ->
            val s = StringBuilder()
            for (i in 0 until 5) s.append(line(72, 700 - i * 12, "Page $p body text fills its lines to the column's edge, line no. $i"))
            // The foot: a stroked box with the same words on every page.
            s.append("250 28 120 16 re S\n").append(line(258, 33, "To appear in print"))
            s.toString()
        }
        val book = book(pdf(pages))
        val xml = String(book.chapterBytes(0), Charsets.UTF_8)
        assertFalse(xml, "crop/" in xml)
        assertFalse("To appear" in xml)
        assertTrue("Page 2 body" in plain(xml))
        // A frame on one page only is that page's own: kept, as a picture.
        val one = book(pdf(listOf(pages[0], pages[1].substringBefore("250 28"), pages[2].substringBefore("250 28"))))
        assertTrue("crop/p0_" in String(one.chapterBytes(0), Charsets.UTF_8))
    }

    // A book that tells its story in one size and sets what was said in another, smaller and more of it (a therapist's
    // sessions, an interview): the telling is text too. Taken for headings, it filled a screen with each line.
    @Test fun textSetLargerThanMostOfABookIsNoHeading() {
        val said = StringBuilder()
        for (i in 0 until 40) said.append(line(90, 720 - i * 10, "Pt: what was said in the session, line $i of it, set small and to the edge", 8))
        val told = StringBuilder()
        told.append(line(72, 720, "Assessment", 13, "F2"))
        told.append(line(90, 700, "The telling starts here, set in at its first line and larger than what", 11))
        for (i in 1 until 14) told.append(line(72, 700 - i * 13, "was said: line $i of it runs on to the column's edge as the others do", 11))
        told.append(line(72, 700 - 14 * 13, "and here it ends.", 11))
        for (i in 0 until 12) told.append(line(90, 490 - i * 10, "Th: more of what was said, line $i, set small and to the edge again", 8))
        val pdf = PdfPageText(ArraySource(pdf(listOf(said.toString(), told.toString()))))
        val pages = listOf(pdf.read(0)!!.page, pdf.read(1)!!.page)
        val stats = PageLayout.stats(pages)
        assertEquals("most letters are in the small size", 8f, stats.body, 0.1f)
        assertEquals("and the larger is text's too", 11f, stats.text, 0.1f)
        val blocks = PageLayout.analyze(pages[1], 1, stats)
        assertEquals("the one heading", listOf("Assessment"), blocks.filter { it.kind == Block.HEADING }.map { it.text })
        val telling = blocks.single { it.kind == Block.PARA && it.text.startsWith("The telling") }
        assertTrue("one paragraph of all its lines: ${telling.text}", "line 13 of it" in telling.text && telling.text.endsWith("and here it ends."))
    }

    // And where the few pages looked at missed that size: lines enough of one large size, one under another, are a
    // paragraph whatever the book's commonest size says; a line or two are a heading still.
    @Test fun manyLargeLinesOneUnderAnotherAreTextAndAFewAreAHeading() {
        val small = StringBuilder()
        for (i in 0 until 40) small.append(line(72, 720 - i * 12, "the book's commonest size, line $i, running on to the column's edge"))
        val stats = PageLayout.stats(listOf(read(pdf(listOf(small.toString())))))
        val large = StringBuilder()
        large.append(line(72, 720, "A Heading in Large Type", 14, "F2"))
        for (i in 0 until 3) large.append(line(72, 690 - i * 12, "text under the heading, line $i, running on to the column's edge"))
        for (i in 0 until 9) large.append(line(72, 630 - i * 17, "large text, line $i of it, running on to the edge", 14))
        val blocks = PageLayout.analyze(read(pdf(listOf(large.toString()))), 0, stats)
        assertEquals(listOf("A Heading in Large Type"), blocks.filter { it.kind == Block.HEADING }.map { it.text })
        assertTrue("the nine lines are text", blocks.any { it.kind == Block.PARA && "large text, line 0" in it.text && "large text, line 8" in it.text })
    }

    // What two people said, each turn starting at the edge and going on set in: a paragraph a turn, not one for every
    // line set in with the next turns run into it.
    @Test fun aSpeakersTurnStartsAtTheEdgeAndGoesOnSetIn() {
        val s = StringBuilder()
        s.append(line(90, 700, "Th: Can you tell me of a time when you had a conflict, so we can see how it"))
        s.append(line(108, 688, "affects your symptoms?"))
        s.append(line(90, 676, "Pt: If I ever get in a conflict with someone I get a headache, and then it"))
        s.append(line(108, 664, "goes on for a day."))
        s.append(line(90, 652, "Th: Can you describe a time this happened?"))
        s.append(line(90, 640, "Pt: It happens with my husband sometimes."))
        s.append(line(90, 628, "Th: Can you tell me of a time when that happened with him, so we can look"))
        s.append(line(108, 616, "at it together?"))
        val page = read(pdf(listOf(s.toString())))
        val turns = PageLayout.analyze(page, 0, PageLayout.stats(listOf(page))).filter { it.kind == Block.PARA }.map { it.text }
        assertEquals(turns.toString(), 5, turns.size)
        assertEquals("Th: Can you tell me of a time when you had a conflict, so we can see how it affects your symptoms?", turns[0])
        assertEquals("Pt: It happens with my husband sometimes.", turns[3])
        assertTrue(turns[4].endsWith("so we can look at it together?"))
    }

    // A paragraph's last line may hold no word ("2007)." after a line full to the edge), and an index's entry go over
    // the line in figures alone: text, not pictures of it.
    @Test fun aLastLineOfFiguresIsTheParagraphsText() {
        val s = StringBuilder()
        s.append(line(72, 700, "Her tolerance of anxiety is built first, in the graded way described in chapter"))
        s.append(line(72, 688, "fifteen and elsewhere (Davanloo 1995; Whittemore 1996; Abbass and Bechard"))
        s.append(line(72, 676, "2007)."))
        s.append(line(90, 664, "A new paragraph follows it, set in, and runs on to the edge of the column"))
        s.append(line(72, 652, "and to its end."))
        val page = read(pdf(listOf(s.toString())))
        val blocks = PageLayout.analyze(page, 0, PageLayout.stats(listOf(page)))
        assertTrue("no picture: ${blocks.map { it.kind }}", blocks.none { it.kind == Block.CROP })
        assertTrue(blocks.first { it.kind == Block.PARA }.text.endsWith("Abbass and Bechard 2007)."))
    }

    // A table of contents: each entry a line of its own, the long ones too, and written so (the writer joins a full line
    // to the one under it only where the page did not tell them apart).
    @Test fun aListOfChaptersIsALineEach() {
        val s = StringBuilder()
        s.append(line(72, 700, "Chapter 1 Attachment Trauma, Transference, and Countertransference at Its Start"))
        s.append(line(72, 688, "Chapter 2 Unconscious Anxiety and Defenses"))
        s.append(line(72, 676, "Chapter 3 Spectra of Suitable Patients"))
        s.append(line(72, 664, "Chapter 4 Complex Transference Feelings and the Unconscious Alliance of Both"))
        s.append(line(72, 652, "Chapter 5 Somatic Experience of Emotions"))
        val xml = String(book(pdf(listOf(s.toString()))).chapterBytes(0), Charsets.UTF_8)
        for (n in 1..5) assertTrue("chapter $n starts a line: $xml", Regex("<p[^>]*>(<[^>]+>)*Chapter $n ").containsMatchIn(xml))
    }

    // ---- paper mode ----

    /** A paper of two pages: its text with marks into its references, the references over the page's end, an appendix. */
    private fun paperPdf(): ByteArray {
        val one = StringBuilder()
        one.append(line(72, 740, "A Paper About Queues", 18, "F2"))
        one.append(line(72, 700, "Permission to make digital or hard copies of all or part of this work is granted"))
        one.append(line(72, 688, "without fee provided that copies are not made for profit. Copyright 2016 ACM."))
        one.append(line(72, 650, "1 Introduction", 12, "F2"))
        one.append(line(90, 630, "Queues have been studied for decades [1, 2], and fast ones are hard to make, as"))
        one.append(line(72, 618, "shown in [3]. Earlier work (Smith and Jones, 2019; Lee et al., 2020) made them"))
        one.append(line(72, 606, "wait-free at a cost that later work [4] took away (see Figure 2) over the year."))
        one.append(line(72, 570, "References", 12, "F2"))
        one.append(line(72, 550, "[1] A. Smith and B. Jones. Queues that wait. In Proceedings of the Symposium"))
        one.append(line(90, 538, "on Queues, pages 1-10, 2019."))
        one.append(line(72, 526, "[2] C. Lee, D. Kim, and E. Park. Faster queues. Journal of Queues 4(2), 2020."))
        val two = StringBuilder()
        two.append(line(72, 740, "[3] F. Wu. Why fast queues are hard. Technical Report 12, University of Queues,"))
        two.append(line(90, 728, "2018."))
        two.append(line(72, 716, "[4] G. Chen and H. Liu. Wait-free at no cost. Transactions on Queues 9(1):"))
        two.append(line(90, 704, "20-31, 2021."))
        two.append(line(72, 670, "A Proofs", 12, "F2"))
        two.append(line(90, 650, "The appendix starts here and is read: its proof takes the rest of the page and"))
        two.append(line(72, 638, "ends with these words."))
        return pdf(listOf(one.toString(), two.toString()))
    }

    // A paper read for what it says: the list of references is left out, over a page's end too, and what is to be read
    // after it (an appendix) is not; the marks that point into the list go, but not one its sentence needs.
    @Test fun paperModeLeavesOutTheReferencesAndTheMarksIntoThem() {
        val whole = String(book(paperPdf()).chapterBytes(0), Charsets.UTF_8)
        assertTrue("read whole, the references are there: $whole", "Faster queues" in whole && "[1, 2]" in whole && "Permission to make" in whole)
        val xml = String(book(paperPdf(), paper = true).chapterBytes(0), Charsets.UTF_8)
        assertTrue("the text stays: $xml", "A Paper About Queues" in xml && "Introduction" in xml)
        assertTrue("no entry of the list: $xml", "Queues that wait" !in xml && "Faster queues" !in xml && "Why fast queues" !in xml && "at no cost. Transactions" !in xml)
        assertTrue("nor its heading: $xml", ">References<" !in xml)
        assertTrue("the appendix is read: $xml", "A Proofs" in xml && "ends with these words." in xml)
        assertTrue("the marks are gone: $xml", "studied for decades, and fast" in xml && "Earlier work made them" in xml && "later work took away" in xml)
        assertTrue("one its sentence needs stays, and what is no citation: $xml", "shown in [3]." in xml && "(see Figure 2)" in xml)
        assertTrue("the publisher's lines are gone: $xml", "Permission to make" !in xml && "Copyright 2016" !in xml)
        // The second page's number still finds its place.
        assertTrue(xml, "id=\"pg1\"" in xml)
    }

    // "Bibliography" as a line of a table of contents is no heading over a list: the lines after it are read.
    @Test fun paperModeReadsATableOfContentsThrough() {
        val one = StringBuilder()
        one.append(line(72, 740, "Contents", 18, "F2"))
        one.append(line(72, 700, "Chapter 1: The Queue"))
        one.append(line(72, 676, "Chapter 2: The Stack"))
        one.append(line(72, 652, "Bibliography"))
        one.append(line(72, 628, "Index"))
        one.append(line(72, 604, "About the Author"))
        val xml = String(book(pdf(listOf(one.toString())), paper = true).chapterBytes(0), Charsets.UTF_8)
        assertTrue(xml, "Bibliography" in xml && "Index" in xml && "About the Author" in xml)
    }

    // The two are kept apart: a chapter made in paper mode is not the one given when the PDF is read whole again.
    @Test fun paperModeKeepsItsChaptersUnderTheirOwnNames() {
        val made = Kept()
        book(paperPdf(), made = made, paper = true).chapterBytes(0)
        book(paperPdf(), made = made).chapterBytes(0)
        val chapters = made.files.keys.filter { it.endsWith("-c0") }
        assertEquals(chapters.toString(), 2, chapters.size)
        assertTrue("Faster queues" in String(book(paperPdf(), made = made).chapterBytes(0), Charsets.UTF_8))
        assertTrue("Faster queues" !in String(book(paperPdf(), made = made, paper = true).chapterBytes(0), Charsets.UTF_8))
    }

    // A manuscript for review numbers its lines in the margin: paper mode reads the text without them. A table's column
    // of other numbers stays.
    @Test fun paperModeReadsPastAMarginsLineNumbers() {
        val s = StringBuilder()
        for (i in 0 until 12) {
            s.append(line(40, 700 - i * 14, "${i + 1}", 8))
            s.append(line(72, 700 - i * 14, "The manuscript's line ${'a' + i} runs on to the edge of its column here"))
        }
        for (i in 0 until 9) s.append(line(300, 400 - i * 14, "${(i * 37) % 50 + 3}", 8))
        val page = read(pdf(listOf(s.toString())))
        val clean = PaperClean.withoutLineNumbers(page)
        assertEquals("the twelve numbers go", page.lines.size - 12, clean.lines.size)
        assertTrue(clean.lines.none { it.left < 60f })
        assertEquals("numbers that count nothing stay", 9, clean.lines.count { it.left in 290f..320f })
    }

    @Test fun aBookOfChaptersLosesNoWordAndSaysNoneTwice() {
        // Twenty pages, a sentence running over every page's end: each chapter finishes what its last page left open.
        val pages = (0 until 20).map { p ->
            val s = StringBuilder()
            s.append(line(72, 700, (if (p == 0) "Start" else "tail$p") + " of a sentence that fills its line to the very edge of it"))
            for (i in 1 until 6) s.append(line(72, 700 - i * 12, "body$p.$i words that fill their line to the very edge of the column"))
            s.append(line(72, 700 - 6 * 12, "and the last line of page $p ends without a full stop, head${p + 1}"))
            s.toString()
        }
        val book = book(pdf(pages))
        assertEquals(20, book.pageCount)
        assertEquals(8, book.span)
        assertEquals(3, book.chapterCount)
        val all = StringBuilder()
        for (c in 0 until book.chapterCount) {
            val xml = String(book.chapterBytes(c), Charsets.UTF_8)
            val dom = book.chapterTree(c, Name.interner())
            assertTrue("chapter $c is well-formed", dom.size > 4)
            all.append(plain(xml)).append('\n')
        }
        for (p in 0 until 20) for (i in 1 until 6) assertEquals("body$p.$i", 1, Regex("body$p\\.$i\\b").findAll(all).count())
        for (p in 1 until 20) {
            assertEquals("tail$p", 1, Regex("tail$p\\b").findAll(all).count())
            // The sentence goes on over the page's end, in one paragraph: no break between its head and its tail. (A
            // chapter's first page here is one paragraph, finished by the chapter before: what follows it starts anew.)
            if ((p - 1) % book.span != 0 || p == 1) assertTrue("head$p joins tail$p", Regex("head$p tail$p\\b").containsMatchIn(all))
        }
    }

    @Test fun aPagesPlaceInTheTextLeadsBackToThePage() {
        val pages = (0 until 20).map { p ->
            val s = StringBuilder()
            for (i in 0 until 6) s.append(line(72, 700 - i * 12, "Page $p line $i. Its words fill the line to the column's edge."))
            s.toString()
        }
        val book = book(pdf(pages))
        for (p in intArrayOf(0, 3, 7, 8, 13, 19)) {
            val cfi = book.cfiOfPage(p)
            val path = Cfi.parse(cfi)
            assertNotNull(cfi, path)
            val chapter = Cfi.chapterOf(path!!, book)
            assertEquals(book.chapterOfPage(p), chapter)
            val dom = book.chapterTree(chapter, Name.interner())
            val place = Cfi.toPlace(path, chapter, dom)
            // The page's mark stands before its words: the page has begun at them, not before.
            var words = place.node
            while (!dom.isText(words)) words++
            assertEquals("the place of page $p", p, book.pageAt(chapter, dom, words))
            if (p > book.firstPage(chapter)) assertEquals("the words before are the page before's", p - 1, book.pageAt(chapter, dom, place.node - 1))
            // And the words there are that page's.
            assertEquals("Page $p line 0", dom.textOf(place.node).take("Page $p line 0".length))
        }
    }

    @Test fun aPictureIsNamedByItsPlaceAndDrawnOnlyWhenAsked() {
        val content = StringBuilder()
        for (i in 0 until 3) content.append(line(72, 720 - i * 12, "The words before the figure fill their lines to the column's edge no. $i"))
        content.append("0.2 g 100 500 200 120 re f\n")
        for (i in 0 until 3) content.append(line(72, 460 - i * 12, "The words after the figure fill their lines to the column's edge no. $i"))
        val asked = ArrayList<String>()
        val book = book(pdf(listOf(content.toString())), object : ReflowPlatform {
            override fun picture(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int): ByteArray? {
                asked.add("$page:${left.toInt()}:${top.toInt()}:${right.toInt()}:${bottom.toInt()}")
                return ByteArray(4)
            }
        })
        val xml = String(book.chapterBytes(0), Charsets.UTF_8)
        val src = Regex("src=\"(crop/[^\"]+)\"").find(xml)?.groupValues?.get(1)
        assertNotNull(xml, src)
        val size = IntArray(2)
        assertTrue(book.pictureSize(src!!, size))
        assertTrue("as wide as asked, as tall as its part of the page", size[0] > 100 && Math.abs(size[1].toFloat() / size[0] - 126f / 206f) < 0.05f)
        assertTrue("nothing drawn for the layout", asked.isEmpty())
        assertNotNull(book.resource(src))
        // The filled box with a little round it: 100 to 300 across, 792 - 620 to 792 - 500 down.
        assertEquals(listOf("0:97:168:303:296"), asked)
        assertNull(book.resource("crop/nothing.png"))
        assertFalse(book.pictureSize("cover.jpg", size))
    }

    @Test fun aRecognizedLinesWordsSetFarApartAreSeparatePieces() {
        val words = listOf(ScanWord(72f, 100f, 110f, 109f, "Energy"), ScanWord(114f, 100f, 150f, 109f, "equals"), ScanWord(400f, 100f, 420f, 109f, "(12)"))
        val lines = ArrayList<TextLine>()
        ScanPages.pieces(words, lines)
        assertEquals(listOf("Energy equals", "(12)"), lines.map { it.text })
        assertEquals(72f, lines[0].left, 0.01f)
        assertEquals(150f, lines[0].right, 0.01f)
        // "Energy equals" has tall letters and tails: its box is its type's height above and below the baseline.
        assertEquals(9f / 0.94f, lines[0].size, 0.1f)
    }

    @Test fun aScansWordsAreKeptBetweenOpeningsAndItsDrawingIsAPicture() {
        // A page 200 by 200 points in gray, white with a dark square where no line of text is.
        val w = 100
        val pixels = ByteArray(w * w) { 255.toByte() }
        for (y in 60 until 90) for (x in 20 until 80) pixels[y * w + x] = 10
        for (y in 10 until 14) for (x in 10 until 90) if ((x + y) % 2 == 0) pixels[y * w + x] = 0
        val line = TextLine(20f, 18f, 180f, 30f, 27f, 12f, "A line of recognized words across the page", null)
        val page = ScanPages.page(ScanPage(200f, 200f, listOf(line), GrayPage(w, w, pixels)))
        assertTrue(page.scan)
        assertEquals("the square alone: the line's ink is the line's", 1, page.boxCount)
        assertTrue(page.boxes[0] <= 40f && page.boxes[1] <= 120f && page.boxes[2] >= 160f && page.boxes[3] >= 180f)
        val again = ScanPages.read(ScanPages.write(page))!!
        assertEquals(page.lines.single().text, again.lines.single().text)
        assertEquals(page.boxes.toList(), again.boxes.toList())
        assertNull(ScanPages.read(ByteArray(8)))
    }

    // ---- mathematics among the words ----

    @Test fun aFractionInALineIsOnePictureStandingInItsPlace() {
        // "The state is 1/q of it.": the 1 over a rule, the q under it, in small type as TeX sets it in a line.
        val content = line(72, 700, "The state is") + line(122, 704, "1", size = 7) + "121 702.3 6 0.4 re f\n" + line(122, 696, "q", size = 7) + line(131, 700, "of it.") +
            line(72, 688, "And the words go on under it, to the edge of the column.")
        val page = read(pdf(listOf(content)))
        val first = page.lines.minByOrNull { it.baseline }!!
        assertEquals("The state is ${TextLine.OBJECT} of it.", first.text)
        val o = first.objects!!
        assertEquals(4, o.size)
        assertTrue("the picture holds the rule and both rows", o[0] <= 121f && o[2] >= 127f && o[1] < 792f - 704f - 4f && o[3] > 792f - 696f)
        // Its middle is where a line's pictures have theirs, a little over the baseline: the reader's page stands it so.
        assertEquals(92f - 0.28f * 10f, (o[1] + o[3]) / 2f, 0.6f)
        val xml = String(book(pdf(listOf(content))).chapterBytes(0), Charsets.UTF_8)
        assertTrue(xml, Regex("is <img class=\"g\" src=\"crop/p0_[^\"]+\" alt=\"\" style=\"height:1\\.\\d\\dem;vertical-align:-0\\.\\d\\dem\"/> of it").containsMatchIn(xml))
        // A rule under a word with the line going on beside it is an underline: the words stay words.
        val underlined = read(pdf(listOf(line(72, 700, "An underlined word here.") + "88 698.4 44 0.4 re f\n" + line(72, 688, "And the next line of the words."))))
        assertTrue(underlined.lines.none { TextLine.OBJECT in it.text })
    }

    @Test fun anIndexUnderAnExponentStaysWithItsLetter() {
        // p, its exponent, then its index set back under the exponent: both are p's, in the order printed.
        val content = line(72, 700, "Let p") + line(95, 704, "a", size = 7) + line(95, 697, "i", size = 7) + line(101, 700, " be one.")
        val l = read(pdf(listOf(content))).lines.single()
        assertEquals("Let pai be one.", l.text)
        assertEquals(TextLine.SUPER, l.styles!![5].toInt() and (TextLine.SUPER or TextLine.SUB))
        assertEquals(TextLine.SUB, l.styles!![6].toInt() and (TextLine.SUPER or TextLine.SUB))
    }

    @Test fun aLargeSymbolSetFromItsTopIsOnItsOwnLine() {
        // TeX's sum hangs from where it is set, three quarters of an em over the baseline: nearer the line above than its own.
        val sum = "BT /F3 10 Tf 1 0 0 1 96 707.5 Tm (P) Tj ET\n"
        val content = line(72, 712, "The line above the sum is here.") + line(72, 700, "a =") + sum + line(108, 700, "x and so on.")
        val page = read(pdf(listOf(content), extraFont = "<< /Type /Font /Subtype /Type1 /BaseFont /CMEX10 /FirstChar 80 /LastChar 80 /Widths [1056] /Encoding << /Type /Encoding /Differences [80 /summationtext] >> >>"))
        val lines = page.lines.sortedBy { it.baseline }
        assertEquals(listOf("The line above the sum is here.", "a = ∑ x and so on."), lines.map { it.text })
    }

    // ---- a figure's own words ----

    @Test fun aLabelBetweenAFigureAndItsCaptionIsPartOfThePicture() {
        val content = StringBuilder()
        for (i in 0 until 3) content.append(line(72, 720 - i * 12, "The words before the figure fill their lines to the column's edge no. $i"))
        content.append("0.2 g 150 540 200 120 re f\n")
        content.append(line(215, 526, "Requests a second", size = 8))
        content.append(line(72, 508, "Figure 1. What the drawing shows, in the type of the text."))
        for (i in 0 until 3) content.append(line(72, 484 - i * 12, "The words after the figure fill their lines to the column's edge no. $i"))
        val page = read(pdf(listOf(content.toString())))
        val blocks = PageLayout.analyze(page, 0, PageLayout.stats(listOf(page)))
        assertEquals(listOf(Block.PARA, Block.CROP, Block.CAPTION, Block.PARA), blocks.map { it.kind })
        assertTrue("the picture reaches down over its label", blocks[1].bottom >= 792f - 526f)
        assertFalse(blocks.any { "Requests" in it.text })
        // The same words in the text's own size, with no caption after them, are words.
        val plain = read(pdf(listOf(content.toString().replace(line(215, 526, "Requests a second", size = 8), line(215, 526, "Requests a second")).replace("Figure 1. What", "Here is what"))))
        assertTrue(PageLayout.analyze(plain, 0, PageLayout.stats(listOf(plain))).any { it.kind == Block.PARA && "Requests" in it.text })
    }

    // ---- the PDF's own pages, and nothing made before the reader comes to it ----

    @Test fun theReaderCountsThePdfsOwnPagesAndLaysOutOnlyWhereItIs() {
        val pages = (0 until 40).map { p ->
            val s = StringBuilder()
            for (i in 0 until 8) s.append(line(72, 700 - i * 12, "Page $p line $i. Its words fill the line to the column's edge."))
            s.toString()
        }
        val made = Kept()
        val book = book(pdf(pages), made = made)
        assertEquals(40, book.ownPages)
        val seen = Seen()
        val names = Name.interner()
        val r = Reader(book, "pdf-1", names, FakeText(), FakeText(), "serif", made, InlineWork, seen, contents = book.contents())
        r.open(LayoutSpec(200f, 160f, 12f, "serif", ""), null, 0.0)
        assertNull(seen.error)
        assertEquals("the numbers are there from the start", 5 to 5, seen.indexed to seen.of)
        assertEquals(0, seen.current.number)
        assertEquals(40, seen.current.of)
        // Only the chapter the reader is in was made: the rest of the book waits for the reader.
        assertEquals(listOf("reflow/-r2-book", "reflow/-r2-1200-c0"), made.files.keys.filter { it.startsWith("reflow/") })
        assertTrue(r.goToPage(19))
        assertEquals(19, seen.current.number)
        assertEquals(book.chapterOfPage(19), seen.current.chapter)
        assertTrue(seen.current.list.glyphCount > 0)
        // Page by page from there, the number follows the PDF's pages, never back.
        var last = 19
        repeat(12) { if (r.next()) { assertTrue(seen.current.number >= last); last = seen.current.number } }
        assertTrue("some pages on", last > 19)
        assertFalse("no page index is kept for it", made.files.keys.any { it.startsWith("index/") })
        r.close()
    }

    @Test fun theChapterAfterTheReadersIsMadeReadyAndNoOther() {
        val pages = (0 until 40).map { p -> (0 until 6).joinToString("") { line(72, 700 - it * 12, "Page $p line $it. Its words fill the line to the column's edge.") } }
        val made = Kept()
        val book = book(pdf(pages), made = made, ahead = { it.run() })
        book.near(3)
        assertEquals(listOf("reflow/-r2-1200-c1"), made.files.keys.filter { "-c" in it })
        book.near(5)
        assertEquals("once", 1, made.files.keys.count { "-c" in it })
        book.near(17)
        assertEquals(listOf("reflow/-r2-1200-c1", "reflow/-r2-1200-c3"), made.files.keys.filter { "-c" in it })
        // Not while the book rests, and not once it is closed.
        book.rest()
        book.close()
        book.near(30)
        assertEquals(2, made.files.keys.count { "-c" in it })
    }

    // ---- scans: read near the reader, never the whole book ----

    @Test fun aScannedBookIsNotReadWhenItIsOpenedAndAPageIsReadWhenAskedFor() {
        val phone = Phone()
        val book = book(scans(60), phone)
        assertTrue(book.scanned)
        assertEquals(1, book.span)
        assertEquals("opening reads no page", emptyList<Int>(), phone.read)
        val text = plain(String(book.chapterBytes(5), Charsets.UTF_8))
        assertTrue(text, "Scan 5 line 0" in text && "Scan 5 line 3" in text)
        assertEquals("the page asked for and no other", listOf(5), phone.read)
        assertTrue(book.chapterReady(5))
        assertFalse(book.chapterReady(6))
    }

    @Test fun aTenthIsReadAheadFromTheOpeningThenATwentiethEachSideOfTheReader() {
        val phone = Phone()
        // The app's quiet thread stood in for: each run is done at once.
        val book = book(scans(100), phone, made = Kept(), ahead = { it.run() })
        book.near(0)
        assertEquals("the opening's tenth, the nearest first", (0..10).toList(), phone.read)
        phone.read.clear()
        book.near(3)
        assertEquals("inside what the opening asked for: nothing more", emptyList<Int>(), phone.read)
        book.near(50)
        assertEquals("the page, the one after, the one before, then on and back", listOf(50, 51, 49, 52, 53, 54, 55, 48, 47, 46, 45), phone.read)
        phone.read.clear()
        book.near(51)
        assertEquals("a page turned: one page more", listOf(56), phone.read)
        phone.read.clear()
        book.near(99)
        assertEquals(listOf(99, 98, 97, 96, 95, 94), phone.read)
    }

    @Test fun aShortBookStillHasAFewPagesReadAheadAndALongOneNoMoreThanForty() {
        val small = Phone()
        book(scans(12), small, ahead = { it.run() }).near(0)
        assertEquals((0..4).toList(), small.read)
        val large = Phone()
        book(scans(900), large, ahead = { it.run() }).near(0)
        assertEquals((0..40).toList(), large.read)
    }

    @Test fun nothingIsReadAheadWhenTheBookRestsOrIsClosedOrHasItsOwnText() {
        val phone = Phone()
        val book = book(scans(100), phone, ahead = { it.run() })
        book.rest()
        assertEquals(emptyList<Int>(), phone.read)
        book.close()
        book.near(10)
        assertEquals(emptyList<Int>(), phone.read)
        // A book of text has nothing to read ahead.
        val text = Phone()
        val pages = (0 until 20).map { p -> (0 until 6).joinToString("") { line(72, 700 - it * 12, "Page $p line $it. Its words fill the line to the column's edge.") } }
        book(pdf(pages), text, ahead = { it.run() }).near(5)
        assertEquals(emptyList<Int>(), text.read)
    }

    // A scan may be saved with a dot of its picture for a point (a phone's scanner app does): its lines are three times
    // as tall in points as a book's text, and text all the same. Measured against a book's ten points every line was a
    // heading, and a screen held one.
    @Test fun aScanSavedLargeReadsAsTextNotHeadings() {
        val book = book(scans(6), Phone(scale = 3f))
        val xml = String(book.chapterBytes(2), Charsets.UTF_8)
        assertTrue("no heading: $xml", "<h1" !in xml && "<h2" !in xml && "<h3" !in xml)
        assertTrue("its lines are text: $xml", Regex("<p[^>]*>Scan 2 line 0 ").containsMatchIn(xml) && "Scan 2 line 3 of the words" in xml)
    }

    @Test fun aRecognizedPageIsKeptBetweenOpenings() {
        val made = Kept()
        val first = Phone()
        val bytes = scans(30)
        val before = String(book(bytes, first, made = made, ahead = { it.run() }).also { it.near(4) }.chapterBytes(5), Charsets.UTF_8)
        assertTrue(first.read.isNotEmpty())
        val second = Phone()
        val again = book(bytes, second, made = made)
        assertTrue("known from the first opening to be a scan", again.scanned)
        assertEquals(before, String(again.chapterBytes(5), Charsets.UTF_8))
        assertTrue(again.chapterReady(6))
        assertEquals("nothing is recognized twice", emptyList<Int>(), second.read)
    }

    @Test fun aPageThatCouldNotBeReadIsShownAsItsPictureAndReadTheNextTime() {
        val made = Kept()
        val bytes = scans(30)
        val phone = Phone(failing = setOf(7))
        val book = book(bytes, phone, made = made)
        val xml = String(book.chapterBytes(7), Charsets.UTF_8)
        assertTrue("the page whole, as a picture", "crop/p7_0_0_6120_7920_" in xml)
        assertFalse("Scan 7" in xml)
        assertFalse("what came out short is not kept", made.files.keys.any { it.endsWith("-c7") || it.endsWith("-s7") })
        assertFalse(book.chapterReady(7))
        // The next opening, the recognizer answers.
        val text = plain(String(book(bytes, Phone(), made = made).chapterBytes(7), Charsets.UTF_8))
        assertTrue(text, "Scan 7 line 0" in text)
    }

    @Test fun aPageReadWhileTheBookClosesIsNotKept() {
        val made = Kept()
        val phone = Phone()
        val book = book(scans(30), phone, made = made)
        phone.onRead = { book.close() }
        book.chapterBytes(3)
        assertEquals(listOf(3), phone.read)
        assertEquals("nothing kept from a closing book but what was known of it before", listOf("reflow/-r2-book"), made.files.keys.toList())
    }

    @Test fun aSearchPassesOverPagesNotReadYetAndReadsNone() {
        val phone = Phone()
        val book = book(scans(40), phone, made = Kept(), ahead = { it.run() })
        book.near(20)
        val read = phone.read.toList()
        assertEquals(listOf(20, 21, 19, 22, 23, 24, 18, 17, 16), read)
        val found = ArrayList<Int>()
        val total = Search(book).find("line 2", 100) { hits -> hits.forEach { found.add(it.chapter) }; true }
        assertEquals("the pages read, each once", read.sorted(), found.sorted())
        assertEquals(read.size, total)
        assertEquals("the search recognized nothing", read, phone.read)
    }

    @Test fun aScannedPageKnowsItsRunningHeadOnceItsNeighborsAreRead() {
        val made = Kept()
        val phone = Phone(head = "THE RUNNING HEAD")
        val bytes = scans(30)
        val book = book(bytes, phone, made = made)
        // Read alone, the head cannot be told from the page's words: shown with it, and not kept so.
        assertTrue("RUNNING HEAD" in String(book.chapterBytes(10), Charsets.UTF_8))
        assertFalse(made.files.keys.any { it.endsWith("-c10") })
        // Its neighbors read (the reader went on), the page is made again without it, and kept.
        book.chapterBytes(9); book.chapterBytes(11)
        val again = book(bytes, Phone(head = "THE RUNNING HEAD"), made = made)
        val xml = String(again.chapterBytes(10), Charsets.UTF_8)
        assertFalse(xml, "RUNNING HEAD" in xml)
        assertTrue("Scan 10 line 0" in plain(xml))
        assertTrue(made.files.keys.any { it.endsWith("-c10") })
    }

    @Test fun aFileThatOpensWithNoPasswordIsRead() {
        // RC4, 40 bits, the empty user password: what a publisher's "print only" PDF is.
        val page = PdfPageText(ArraySource(encrypted("BT /F1 10 Tf 1 0 0 1 72 720 Tm (Unlocked words) Tj ET"))).read(0)
        assertNotNull(page)
        assertEquals("Unlocked words", page!!.page.lines.single().text)
    }

    // ---- PDFs built here ----

    private fun read(bytes: ByteArray): PageText = PdfPageText(ArraySource(bytes)).read(0)!!.page

    private fun book(bytes: ByteArray, platform: ReflowPlatform = object : ReflowPlatform {
        override fun picture(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int): ByteArray? = null
    }, made: MadeStore? = null, ahead: ((Runnable) -> Unit)? = null, paper: Boolean = false): ReflowBook {
        val pdf = PdfPageText(ArraySource(bytes))
        var pages = 0
        while (pdf.read(pages) != null) pages++
        return ReflowBook(pdf, pages, platform, BookDetails("A test", emptyList(), "en", "", null), made = made, ahead = ahead, paper = paper)
    }

    private class Kept : MadeStore {
        val files = LinkedHashMap<String, ByteArray>()
        override fun get(kind: String, key: String): ByteArray? = files["$kind/$key"]
        override fun put(kind: String, key: String, bytes: ByteArray) { files["$kind/$key"] = bytes }
        override fun drop(bookId: String) { files.clear() }
    }

    private class Seen : ReaderListener {
        lateinit var current: Page
        var indexed = -1
        var of = -1
        var error: BookError? = null
        override fun onPages(previous: Page?, current: Page, next: Page?) { this.current = current }
        override fun onIndexed(known: Int, total: Int) { indexed = known; of = total }
        override fun onError(error: BookError) { this.error = error }
    }

    /** The phone's part stood in for: each page "recognized" is four lines that name it, and is noted. */
    private class Phone(private val failing: Set<Int> = emptySet(), private val head: String? = null, private val scale: Float = 1f) : ReflowPlatform {
        val read = ArrayList<Int>()
        var onRead: (() -> Unit)? = null
        override fun picture(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int): ByteArray? = null
        override fun recognize(page: Int): ScanPage? {
            read.add(page)
            onRead?.invoke()
            if (page in failing) return null
            val lines = ArrayList<TextLine>()
            val k = scale
            if (head != null) lines.add(TextLine(200f * k, 30f * k, 400f * k, 42f * k, 39f * k, 12f * k, head, null))
            for (i in 0 until 4) {
                val y = 100f + i * 16f
                lines.add(TextLine(72f * k, y * k, 520f * k, (y + 12f) * k, (y + 9f) * k, 12f * k, "Scan $page line $i of the words that fill the line to the page's edge.", null))
            }
            return ScanPage(612f * k, 792f * k, lines, GrayPage(8, 8, ByteArray(64) { 255.toByte() }))
        }
    }

    /** A PDF of `n` pages that are each one picture and nothing else, as a scanner makes them. */
    private fun scans(n: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: String) { offsets.add(out.size()); write("${offsets.size} 0 obj\n$body\nendobj\n") }
        write("%PDF-1.4\n")
        val content = "q 612 0 0 792 0 0 cm /Im1 Do Q"
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        obj("<< /Type /Pages /Count $n /Kids [${(0 until n).joinToString(" ") { "${5 + it} 0 R" }}] /MediaBox [0 0 612 792] /Resources << /XObject << /Im1 3 0 R >> >> >>")
        obj("<< /Type /XObject /Subtype /Image /Width 1 /Height 1 /ColorSpace /DeviceGray /BitsPerComponent 8 /Length 1 >>\nstream\n\u00ff\nendstream")
        obj("<< /Length ${content.length} >>\nstream\n$content\nendstream")
        for (i in 0 until n) obj("<< /Type /Page /Parent 2 0 R /Contents 4 0 R >>")
        val xref = out.size()
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n" + offsets.joinToString("") { "%010d 00000 n \n".format(it) })
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    private fun plain(xml: String): String = xml.substringAfter("<body>").replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ")

    /** Words at (x, y), y up from the page's foot as PDF has it, in Times at `size` (F1; F2 is its bold). */
    private fun line(x: Int, y: Int, text: String, size: Int = 10, font: String = "F1"): String =
        "BT /$font $size Tf 1 0 0 1 $x $y Tm (${text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")}) Tj ET\n"

    private fun pdf(pages: List<String>, extraFont: String? = null): ByteArray {
        val out = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: String) { offsets.add(out.size()); write("${offsets.size} 0 obj\n$body\nendobj\n") }
        write("%PDF-1.4\n")
        val first = 6
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        obj("<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${first + it * 2} 0 R" }}] /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R >> >> >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman /Encoding /WinAnsiEncoding >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Times-Bold /Encoding /WinAnsiEncoding >>")
        obj(extraFont ?: "<< /Type /Font /Subtype /Type1 /BaseFont /Times-Italic /Encoding /WinAnsiEncoding >>")
        for ((i, c) in pages.withIndex()) {
            obj("<< /Type /Page /Parent 2 0 R /Contents ${first + i * 2 + 1} 0 R >>")
            obj("<< /Length ${c.length} >>\nstream\n$c\nendstream")
        }
        val xref = out.size()
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n" + offsets.joinToString("") { "%010d 00000 n \n".format(it) })
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    /** One page, its content stream encrypted as the standard handler's revision 2 does with an empty user password. */
    private fun encrypted(content: String): ByteArray {
        val pad = intArrayOf(0x28, 0xBF, 0x4E, 0x5E, 0x4E, 0x75, 0x8A, 0x41, 0x64, 0x00, 0x4E, 0x56, 0xFF, 0xFA, 0x01, 0x08,
            0x2E, 0x2E, 0x00, 0xB6, 0xD0, 0x68, 0x3E, 0x80, 0x2F, 0x0C, 0xA9, 0xFE, 0x64, 0x53, 0x69, 0x7A).let { p -> ByteArray(32) { p[it].toByte() } }
        val id = ByteArray(16) { (it * 7 + 1).toByte() }
        val owner = ByteArray(32) { (it * 3 + 5).toByte() }
        val permissions = -44
        val md = java.security.MessageDigest.getInstance("MD5")
        md.update(pad); md.update(owner)
        md.update(byteArrayOf(permissions.toByte(), (permissions shr 8).toByte(), (permissions shr 16).toByte(), (permissions shr 24).toByte()))
        md.update(id)
        val key = md.digest().copyOf(5)
        val user = rc4(key, pad)
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        // The stream is object 5, generation 0: its key is the file's with those worked in.
        val objectKey = java.security.MessageDigest.getInstance("MD5").digest(key + byteArrayOf(5, 0, 0, 0, 0)).copyOf(10)
        val locked = rc4(objectKey, content.toByteArray(Charsets.ISO_8859_1))
        val out = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun start() { offsets.add(out.size()); write("${offsets.size} 0 obj\n") }
        write("%PDF-1.4\n")
        start(); write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        start(); write("<< /Type /Pages /Count 1 /Kids [4 0 R] /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R >> >> >>\nendobj\n")
        start(); write("<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman /Encoding /WinAnsiEncoding >>\nendobj\n")
        start(); write("<< /Type /Page /Parent 2 0 R /Contents 5 0 R >>\nendobj\n")
        start(); write("<< /Length ${locked.size} >>\nstream\n"); out.write(locked); write("\nendstream\nendobj\n")
        start(); write("<< /Filter /Standard /V 1 /R 2 /O <${hex(owner)}> /U <${hex(user)}> /P $permissions >>\nendobj\n")
        val xref = out.size()
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n" + offsets.joinToString("") { "%010d 00000 n \n".format(it) })
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R /Encrypt 6 0 R /ID [<${hex(id)}> <${hex(id)}>] >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    private fun rc4(key: ByteArray, data: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) { j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF; val t = s[i]; s[i] = s[j]; s[j] = t }
        val out = ByteArray(data.size)
        var a = 0
        var b = 0
        for (n in data.indices) {
            a = (a + 1) and 0xFF; b = (b + s[a]) and 0xFF
            val t = s[a]; s[a] = s[b]; s[b] = t
            out[n] = (data[n].toInt() xor s[(s[a] + s[b]) and 0xFF]).toByte()
        }
        return out
    }
}
