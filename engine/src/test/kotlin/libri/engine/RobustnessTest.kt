package libri.engine

import libri.engine.book.Page
import libri.engine.book.Reader
import libri.engine.book.ReaderListener
import libri.engine.book.SearchHit
import libri.engine.book.Work
import libri.engine.cache.MadeStore
import libri.engine.epub.EpubBook
import libri.engine.io.ArraySource
import libri.engine.io.BookError
import libri.engine.io.ByteSource
import libri.engine.io.Limits
import libri.engine.io.Zip
import libri.engine.layout.ChapterLayout
import libri.engine.layout.HitTest
import libri.engine.layout.LayoutSpec
import libri.engine.layout.LayoutStopped
import libri.engine.place.Place
import libri.engine.place.Search
import libri.engine.xml.Dom
import libri.engine.xml.HtmlParser
import libri.engine.xml.Name
import libri.engine.xml.XmlParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/** State left over from one paragraph or chapter to the next, faults that escape, and books built to break the engine. */
class RobustnessTest {
    private class Seen : ReaderListener {
        val pages = ArrayList<Page>()
        var indexed = 0
        var error: BookError? = null
        val passedOver = ArrayList<Int>()
        val current: Page get() = pages.last()
        override fun onPages(previous: Page?, current: Page, next: Page?) { pages.add(current) }
        override fun onIndexed(known: Int, total: Int) { indexed = known }
        override fun onError(error: BookError) { this.error = error }
        override fun onPassedOver(count: Int) { passedOver.add(count) }
    }

    private class Kept : MadeStore {
        val files = HashMap<String, ByteArray>()
        override fun get(kind: String, key: String): ByteArray? = files["$kind/$key"]
        override fun put(kind: String, key: String, bytes: ByteArray) { files["$kind/$key"] = bytes }
        override fun drop(bookId: String) { files.clear() }
    }

    /** A file that can be taken away while the book is open, as a card is taken out. */
    private class Unplugged(bytes: ByteArray) : ByteSource {
        private val inner = ArraySource(bytes)
        @Volatile var gone = false
        override val size: Long get() = inner.size
        override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
            if (gone) throw IOException("the card was taken out")
            return inner.read(position, into, offset, length)
        }
    }

    private fun words(n: Int, from: Int) = (from until from + n).joinToString(" ") { "w$it" }
    private fun paragraphs(n: Int, from: Int) = (0 until n).joinToString("") { "<p>${words(8, from + it * 8)}</p>" }
    private val spec = LayoutSpec(80f, 100f, 16f, "serif", "p{line-height:20px}")

    private fun reader(source: ByteSource, seen: Seen, made: MadeStore = Kept(), work: Work = InlineWork): Reader {
        val names = Name.interner()
        val text = FakeText()
        return Reader(EpubBook(Zip(source), names), "book", names, text, text, "serif", made, work, seen)
    }

    /** Sets the compression method of `entry` to one no reader knows (99), in its local header and in the directory. */
    private fun unpackable(zip: ByteArray, entry: String): ByteArray {
        val out = zip.copyOf()
        val name = entry.toByteArray()
        for (p in 0..out.size - name.size) {
            if ((name.indices).any { out[p + it] != name[it] }) continue
            if (p >= 30 && Zip.u32(out, p - 30) == 0x04034b50L) { out[p - 30 + 8] = 99; out[p - 30 + 9] = 0 }
            if (p >= 46 && Zip.u32(out, p - 46) == 0x02014b50L) { out[p - 46 + 10] = 99; out[p - 46 + 11] = 0 }
        }
        return out
    }

    // ---- 1. a paragraph with no text ----

    @Test fun aParagraphOfOnlyALineBreakBelongsToItsOwnTree() {
        // Chapter 0's tree is large, chapter 1's small; chapter 1 opens with paragraphs that hold only a <br>, as MOBIs and
        // some EPUBs have them.
        val book = Books.epub(listOf(paragraphs(60, 0), "<p><br/></p><div><br/></div>" + paragraphs(1, 1000) + "<br/>" + paragraphs(6, 2000)))
        val session = Books.session(book)
        val l = ChapterLayout()
        session.layout(0, spec, l)
        session.layout(1, spec, l)
        val dom = l.dom!!
        for (s in 0 until l.segCount) {
            assertTrue("segment $s names node ${l.segNode[s]} of a tree of ${dom.size}", l.segNode[s] in 1 until dom.size)
            if (s > 0) assertTrue("segments run in the book's order", l.segNode[s] >= l.segNode[s - 1])
        }
        val first = HitTest.firstPlace(l, 1, 0)
        assertTrue(first.node < dom.size)
        // The chapter's last word is on its last page.
        val last = (1 until dom.size).last { dom.isText(it) && dom.textOf(it).contains("w2047") }
        assertEquals(l.pageCount - 1, l.pageOfRow(HitTest.rowOf(l, Place(1, last, dom.textOf(last).indexOf("w2047")))))
    }

    // ---- 2. a chapter that cannot be laid out ----

    /** Short of memory, the reader lets go of the words it shaped and goes on: the next pages are made, shaped again. */
    @Test fun shortOfMemoryTheWordsGoAndTheBookGoesOn() {
        val seen = Seen()
        val r = reader(ArraySource(Books.epub(listOf(paragraphs(30, 0), paragraphs(30, 1000)))), seen)
        r.open(spec, null, 0.0)
        val first = seen.current
        r.trimMemory()
        assertTrue(r.next())
        assertNull(seen.error)
        assertEquals("the next page comes after the words were let go", first.index + 1, seen.current.index)
        assertEquals("page numbers known", 2, seen.indexed)
    }

    // A chapter that cannot be laid out is filed as a chapter of no pages: were it to keep the index from completing, the
    // index would be made again at every opening and page numbers would never come.
    @Test fun aChapterThatCannotBeReadIsIndexedAsNoPages() {
        val good = Books.epub(listOf(paragraphs(10, 0), paragraphs(10, 100), paragraphs(10, 200)))
        val seen = Seen()
        val made = Kept()
        reader(ArraySource(unpackable(good, "OEBPS/text/c1.xhtml")), seen, made).open(spec, null, 0.0)
        assertNull("the book opens: ${seen.error}", seen.error)
        assertEquals(0, seen.current.chapter)
        assertEquals("every chapter known", 3, seen.indexed)
        assertEquals("page numbers come", 0, seen.current.number)
        assertTrue("the index is saved, not made again at the next opening", made.files.keys.any { it.startsWith("index/") })
    }

    // A jump into a chapter that cannot be laid out (a contents entry, a search hit, the slider) leaves the book open.
    @Test fun aJumpIntoAChapterThatCannotBeLaidOutGoesToTheNextPage() {
        val good = Books.epub(listOf(paragraphs(10, 0), paragraphs(10, 100), paragraphs(10, 200)))
        val seen = Seen()
        val r = reader(ArraySource(unpackable(good, "OEBPS/text/c1.xhtml")), seen)
        r.open(spec, null, 0.0)
        r.goToChapter(1, null)
        assertNull("the book stays open: ${seen.error}", seen.error)
        assertEquals("the nearest page after it", 2, seen.current.chapter)
        r.goToFraction(0.5)
        assertNull(seen.error)
    }

    // A chapter that cannot be laid out is not passed over in silence: each is told as it is found, and counted.
    // A font picked while a turn lays a chapter out stops that layout as no longer wanted: no fault of the book, so the
    // chapter is not passed over as a damaged one (it was, and the reader jumped on to the next chapter).
    @Test fun aLayoutNoLongerWantedIsNoFaultOfTheBookAndOnePastItsTimeIsDamaged() {
        assertNull(BookError.from(LayoutStopped(tooLong = false)))
        assertEquals(BookError.Kind.Damaged, BookError.from(LayoutStopped(tooLong = true))?.kind)
    }

    @Test fun aChapterPassedOverIsToldAndCounted() {
        val good = Books.epub(listOf(paragraphs(10, 0), paragraphs(10, 100), paragraphs(10, 200), paragraphs(10, 300)))
        val seen = Seen()
        val r = reader(ArraySource(unpackable(unpackable(good, "OEBPS/text/c1.xhtml"), "OEBPS/text/c2.xhtml")), seen)
        r.open(spec, null, 0.0)
        var guard = 0
        while (r.next() && guard++ < 200) { /* turn */ }
        assertEquals("still passed over", 3, seen.current.chapter)
        assertEquals("told as each is found, the count so far", listOf(1, 2), seen.passedOver)
        assertEquals(2, r.passedOver)
    }

    @Test fun anEarlyBadChapterDoesNotFailTheBookOpenedPastIt() {
        val good = Books.epub(listOf(paragraphs(10, 0), paragraphs(10, 100), paragraphs(10, 200)))
        val seen = Seen()
        reader(ArraySource(unpackable(good, "OEBPS/text/c0.xhtml")), seen).open(spec, null, 0.9)
        assertNull("the book opens past the chapter it cannot read: ${seen.error}", seen.error)
        assertEquals(2, seen.current.chapter)
        assertTrue("page numbers come", seen.current.number >= 0)
    }

    // ---- 3. a file that goes away, a tree too deep ----

    @Test fun aFileThatGoesAwayIsADamagedBookNotACrash() {
        val source = Unplugged(Books.epub((0 until 6).map { paragraphs(4, it * 100) }))
        val seen = Seen()
        val r = reader(source, seen)
        r.open(spec, null, 0.0)
        assertNull(seen.error)
        source.gone = true
        var total = -1
        r.search("w101", { _: SearchHit -> }) { total = it }
        assertEquals("the search finishes, finding nothing in what it cannot read", 0, total)
        var answered = false
        r.pictureFile("OEBPS/css/book.css") { answered = it == null }
        assertTrue(answered)
        r.goToChapter(5, null)
        assertEquals(BookError.Kind.Damaged, seen.error?.kind)
        assertTrue(seen.error?.cause is IOException)
    }

    private fun deep(levels: Int, close: Boolean): String =
        "<div>".repeat(levels) + "<p>bottom word</p>" + (if (close) "</div>".repeat(levels) else "") + "<p>after</p>"

    private fun depthOf(dom: Dom): Int {
        var most = 0
        for (n in 1 until dom.size) { var d = 0; var p = n; while (p != 0) { d++; p = dom.parent[p] }; most = maxOf(most, d) }
        return most
    }

    /** Runs `work` on a thread with a small stack, as a phone's are, and hands back what it threw. */
    private fun onSmallStack(work: () -> Unit): Throwable? {
        val thrown = AtomicReference<Throwable?>()
        val t = Thread(null, { try { work() } catch (e: Throwable) { thrown.set(e) } }, "small-stack", 256L * 1024)
        t.start()
        t.join()
        return thrown.get()
    }

    @Test fun aBookNestedTenThousandDeepIsLaidOutAndSearched() {
        for (close in listOf(true, false)) { // well-formed XHTML, and tag soup that never closes
            val book = Books.epub(listOf(deep(10_000, close)))
            val thrown = onSmallStack {
                val session = Books.session(book)
                val dom = session.tree(0)
                assertTrue("the tree is ${depthOf(dom)} deep", depthOf(dom) <= Limits.NESTING + 2)
                val l = ChapterLayout()
                session.layout(0, spec, l)
                assertTrue(l.rowCount >= 2)
                var found = 0
                Search(session.book).find("bottom word", 10) { found += it.size; true }
                assertEquals(1, found)
            }
            assertNull("close=$close: $thrown", thrown)
        }
    }

    @Test(timeout = 20_000) fun tagSoupOpenedAHundredThousandDeepIsReadInTime() {
        val soup = ("<div>".repeat(100_000) + "x").toCharArray()
        val dom = HtmlParser(Name.interner()).parse(soup, soup.size)
        assertTrue(depthOf(dom) <= Limits.NESTING + 2)
        assertEquals("x", dom.textOf(0).trim())
    }

    @Test fun xmlNestedPastTheLimitKeepsItsWordsInOrder() {
        val xml = ("<html><body>" + "<i>".repeat(300) + "a<b>b</b>c" + "</i>".repeat(300) + "d</body></html>").toCharArray()
        val parser = XmlParser(Name.interner())
        val dom = parser.parse(xml, xml.size)
        assertTrue("still well-formed", parser.wellFormed)
        assertEquals("abcd", dom.textOf(0))
        assertTrue(depthOf(dom) <= Limits.NESTING + 2)
        var last = 0
        for (n in 1 until dom.size) if (dom.isText(n)) { assertTrue("text nodes in document order", n > last); last = n }
    }

    // ---- 4. the cascade's order belongs to each chapter ----

    @Test fun aSheetSharedByTwoChaptersKeepsEachChaptersOrder() {
        fun file(name: String, links: String) = "OEBPS/text/$name.xhtml" to Books.chapter("<p>word</p>", head = links).toByteArray()
        val a = "<link rel=\"stylesheet\" href=\"../css/a.css\"/>"
        val b = "<link rel=\"stylesheet\" href=\"../css/b.css\"/>"
        val extra = mapOf(
            file("x0", a + b), file("x1", b + a),
            "OEBPS/css/a.css" to "p{color:#ff0000}".toByteArray(), "OEBPS/css/b.css" to "p{color:#00ff00}".toByteArray(),
        )
        val items = "<item id=\"x0\" href=\"text/x0.xhtml\" media-type=\"application/xhtml+xml\"/><item id=\"x1\" href=\"text/x1.xhtml\" media-type=\"application/xhtml+xml\"/>" +
            "<item id=\"a\" href=\"css/a.css\" media-type=\"text/css\"/><item id=\"b\" href=\"css/b.css\" media-type=\"text/css\"/>"
        val session = Books.session(Books.epub(emptyList(), extra = extra, items = items, spine = "<itemref idref=\"x0\"/><itemref idref=\"x1\"/>"))
        val l = ChapterLayout()
        val green = 0xFF00FF00.toInt()
        val red = 0xFFFF0000.toInt()
        session.layout(0, spec, l)
        assertEquals("the sheet linked last wins", green, l.segColor[0])
        session.layout(1, spec, l)
        assertEquals(red, l.segColor[0])
        session.layout(0, spec, l)
        assertEquals("and still does after another chapter linked them the other way", green, l.segColor[0])
    }

    // ---- 5. the zip's limit is each entry's, read as often as need be ----

    @Test fun anEntryReadOverAndOverIsNeverRefused() {
        val big = ByteArray(16 * 1024 * 1024) { (it % 251).toByte() }
        val zip = Zip(ArraySource(Books.zip(mapOf("big.bin" to big), stored = setOf("big.bin"))))
        val entry = zip.find("big.bin")!!
        // 260 reads of 16 MB, 4.1 GB in all: the limit is each read's, not counted across every read of an open book.
        repeat(260) { assertEquals(big.size, zip.read(entry).size) }
        assertEquals(BookError.Kind.TooLarge, try { zip.read(entry, limit = 1024); null } catch (e: BookError) { e.kind })
    }

    // ---- 7. a part laid out from a paragraph keeps a float from before it ----

    private fun sameRows(full: ChapterLayout, part: ChapterLayout, paragraph: Int) {
        val a = (0 until full.rowCount).filter { full.rowParagraph[it] == paragraph }
        val b = (0 until part.rowCount).filter { part.rowParagraph[it] == paragraph }
        assertEquals("rows of paragraph $paragraph", a.size, b.size)
        for (k in a.indices) {
            assertEquals("row $k's x", full.rowX[a[k]], part.rowX[b[k]], 0.01f)
            assertArrayEquals("row $k's words", full.segWord.copyOfRange(full.rowSeg0[a[k]], full.rowSeg1[a[k]]), part.segWord.copyOfRange(part.rowSeg0[b[k]], part.rowSeg1[b[k]]))
        }
    }

    @Test fun aPartLaidOutBesideAFloatSetsItsLinesAsTheWholeChapter() {
        val extra = mapOf("OEBPS/pic.png" to OtherBooks.png(40, 200))
        val body = "<p>intro</p><p><img src=\"../pic.png\" style=\"float:left;width:40px;height:200px\"/>${words(6, 0)}</p><p>${words(40, 100)}</p>" +
            "<p><span style=\"float:left;font-size:48px\">D</span>${words(30, 300)}</p>"
        val session = Books.session(Books.epub(listOf(body), extra = extra))
        val wide = LayoutSpec(200f, 1000f, 16f, "serif", "p{line-height:20px}")
        val full = ChapterLayout()
        session.layout(0, wide, full)
        // Paragraphs: 0 intro, 1 the picture, 2 the words after it, 3 the long one beside it, 4 the drop cap, 5 its words.
        assertTrue("the long paragraph starts beside the picture", (0 until full.rowCount).first { full.rowParagraph[it] == 3 }.let { full.rowX[it] > 0f })
        for (from in listOf(3, 5)) {
            val part = ChapterLayout()
            session.layout(0, wide, part, from, 2000f)
            sameRows(full, part, from)
        }
    }

    @Test(timeout = 10_000) fun tablesInsideTablesAreMeasuredOncePerLevel() {
        val levels = 24
        val body = "<table><tr><td>".repeat(levels) + "deepest" + "</td></tr></table>".repeat(levels) + "<p>after</p>"
        val session = Books.session(Books.epub(listOf(body)))
        val l = ChapterLayout()
        session.layout(0, LayoutSpec(400f, 600f, 16f, "serif", ""), l)
        val dom = l.dom!!
        val words = (0 until l.segCount).map { dom.textOf(l.segNode[it]).trim() }
        assertTrue(words.contains("deepest") && words.contains("after"))
    }

    @Test fun aTableInACellIsGivenItsColumnsWidth() {
        // Beside a long cell, the inner table's column may not be squeezed below its two words side by side (80 px each).
        val body = "<table><tr><td>${words(30, 0)}</td><td><table><tr><td>aaaaaaaaaa</td><td>bbbbbbbbbb</td></tr></table></td></tr></table>"
        val session = Books.session(Books.epub(listOf(body), css = "td{padding:0}"))
        val l = ChapterLayout()
        session.layout(0, LayoutSpec(300f, 600f, 16f, "serif", ""), l)
        val dom = l.dom!!
        val a = (0 until l.segCount).first { dom.textOf(l.segNode[it]) == "aaaaaaaaaa" }
        val b = (0 until l.segCount).first { dom.textOf(l.segNode[it]) == "bbbbbbbbbb" }
        val rowOf = { s: Int -> (0 until l.rowCount).first { s >= l.rowSeg0[it] && s < l.rowSeg1[it] } }
        assertTrue("the inner cells stand side by side: ${l.rowX[rowOf(a)]} ${l.rowX[rowOf(b)]}", l.rowX[rowOf(b)] >= l.rowX[rowOf(a)] + 80f)
    }
}
