package libri.engine.reflow

import libri.engine.book.BookDetails
import libri.engine.book.ContentsEntry
import libri.engine.book.TextBook
import libri.engine.cache.MadeStore
import libri.engine.pages.PdfPageText
import libri.engine.xml.Dom
import libri.engine.xml.Name
import java.util.concurrent.ConcurrentHashMap

/** What the platform does for a reflowed PDF: it draws parts of pages, and reads pages that are pictures. */
interface ReflowPlatform {
    /**
     * A part of a page (points from the page's top left) drawn `width` px wide, as a picture file the platform's own
     * decoder reads; null when it cannot be drawn. Called when a page of the book shows the picture, from any thread.
     */
    fun picture(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int): ByteArray?

    /**
     * A page that has no text of its own, read from its picture: its lines, and the page in gray for finding its
     * figures. Null when the platform has no recognizer or the page cannot be drawn. Slow (a second a page): the book
     * keeps what it gets.
     */
    fun recognize(page: Int): ScanPage? = null

    /** A page in gray alone, about `width` px wide: for a scan that carries its own text layer. Null when it cannot be drawn. */
    fun gray(page: Int, width: Int): GrayPage? = null
}

/**
 * A PDF as a book of flowing text: its pages read ([PdfPageText]), laid out again ([PageLayout]) and written as
 * chapters the engine sets like any other book's ([ReflowWriter]); what is not prose stays a picture of its part of the
 * page, drawn by the platform when a page shows it.
 *
 * A chapter is a run of pages, [span] of them: nothing is read before a chapter is asked for, so a long book opens at
 * once. A paragraph that runs over a chapter's last page is finished in that chapter and left out of the next.
 *
 * Any thread may ask; pages read are kept, so one page is read once.
 */
class ReflowBook(
    private val pdf: PdfPageText,
    val pageCount: Int,
    private val platform: ReflowPlatform,
    override val details: BookDetails,
    private val outline: List<ContentsEntry> = emptyList(),
    /** Where what was made is kept between openings (recognized pages above all), and the key it is kept under. */
    private val made: MadeStore? = null,
    private val key: String = "",
    /** About how many px wide a picture as wide as the column is drawn. */
    private val pictureWidth: Int = 1200,
    /**
     * Runs the reading ahead of scanned pages ([near]), away from the reading thread: the app's quietest thread. Null:
     * nothing is read ahead, and a scanned page is recognized when the reader comes to it.
     */
    private val ahead: ((Runnable) -> Unit)? = null,
    /**
     * A paper read for its text ([PaperClean]): its references and the marks that point into them, its publisher's lines
     * and a margin's line numbers are left out. Kept apart from the same PDF read whole.
     */
    val paper: Boolean = false,
) : TextBook {
    /** How many pages a chapter holds. */
    val span: Int
    /** Whether most pages are pictures of pages: each is recognized, which takes a second or so a page. */
    val scanned: Boolean
    /** Whether any page looked at when the book was opened is a picture of a page: only then is anything read ahead. */
    private val someScans: Boolean
    private val stats: ReflowStats

    private val pages = ConcurrentHashMap<Int, PageText>()
    private val flows = ConcurrentHashMap<Int, List<Block>>()
    /** Pages paper mode left nothing of (a page of references): they are passed over, not shown as pictures of themselves. */
    private val emptied: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val chapters = object : LinkedHashMap<Int, ByteArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean = size > KEPT_CHAPTERS
    }

    /** What is known of each page ([UNKNOWN], [OWN], [SCAN], [DONE]). Under `lock`. */
    private val state = ByteArray(pageCount.coerceAtLeast(0))
    /** Pages whose recognizing failed since the book was opened: not tried again ahead of the reader. Under `lock`. */
    private val tried = java.util.BitSet()
    private val lock = Any()
    @Volatile private var closed = false
    private val gates = ConcurrentHashMap<Int, Any>()
    /** The chapter last made ready ahead of the reader. Under `lock`. */
    private var readied = -1

    // Reading ahead, under `lock`: where the reader is (-1: nowhere, nothing is read ahead), the pages its opening
    // asked for (from `openFrom` to before `openEnd`), and whether a run is under way.
    private var target = -1
    private var openFrom = -1
    private var openEnd = -1
    private var working = false

    /** What went short while a chapter was made: it is then shown, and made again the next time, not kept. */
    private class Note { var whole = true }

    init {
        // A few pages through the book say what its body type is and whether it is a scan: read the first time the book is
        // opened, and kept, so that it opens the next time with no page read but the one it shows.
        val name = "$key-r$VERSION-book"
        val kept = made?.get(KIND, name)?.takeIf { it.size == FACTS }?.let { java.nio.ByteBuffer.wrap(it) }
        if (kept != null) {
            scanned = kept.get().toInt() == 1
            someScans = kept.get().toInt() == 1
            val body = kept.getFloat().coerceIn(4f, 40f)
            stats = ReflowStats(body, kept.getFloat().coerceIn(4f, 104f), kept.getFloat().coerceIn(body, 40f), kept.getFloat().coerceIn(0f, 4000f))
        } else {
            val sample = if (pageCount <= SAMPLE) (0 until pageCount).toList() else (0 until SAMPLE).map { (it.toLong() * (pageCount - 1) / (SAMPLE - 1)).toInt() }.distinct()
            val read = ArrayList<PageText>()
            var scans = 0
            for (p in sample) {
                val r = pdf.read(p)
                if (r == null || !usable(r)) scans++ else read.add(r.page)
            }
            scanned = scans > sample.size / 2
            someScans = scans > 0
            stats = if (read.any { it.lines.isNotEmpty() }) PageLayout.stats(read) else ReflowStats(10f, 12f)
            made?.put(KIND, name, java.nio.ByteBuffer.allocate(FACTS).put((if (scanned) 1 else 0).toByte()).put((if (someScans) 1 else 0).toByte()).putFloat(stats.body).putFloat(stats.pitch).putFloat(stats.text).putFloat(stats.measure).array())
        }
        span = if (scanned) 1 else if (pageCount <= WHOLE) pageCount.coerceAtLeast(1) else SPAN
    }

    override val heldBytes: Long get() = 64L * 1024 * (pages.size + flows.size)

    // The PDF's own pages are the book's: no page of it is laid out before the reader comes to it.
    override val ownPages: Int get() = pageCount
    override fun ownPageOf(chapter: Int, dom: Dom?, node: Int): Int =
        if (span == 1 || dom == null) firstPage(chapter).coerceIn(0, maxOf(0, pageCount - 1)) else pageAt(chapter, dom, node)
    override fun ownPageChapter(page: Int): Int = chapterOfPage(page)
    override fun ownPageAnchor(page: Int): String = anchor(page.coerceIn(0, maxOf(0, pageCount - 1)))

    /** Every page of the chapter has its text, or has been recognized: reading it takes no recognizing. */
    override fun chapterReady(index: Int): Boolean {
        for (p in firstPage(index) until lastPage(index)) if (!ready(p)) return false
        return true
    }
    override val chapterCount: Int get() = maxOf(1, (pageCount + span - 1) / span)
    override fun chapterPath(index: Int): String = "c$index.xhtml"
    /** Every page counts alike: how far along a place is never needs a page read. */
    override fun chapterSize(index: Int): Long = (lastPage(index) - firstPage(index)) * 4096L
    override fun chapterIsLinear(index: Int): Boolean = true
    override fun chapterOf(path: String): Int = if (path.startsWith("c") && path.endsWith(".xhtml")) path.substring(1, path.length - 6).toIntOrNull()?.takeIf { it in 0 until chapterCount } ?: -1 else -1

    fun firstPage(chapter: Int): Int = chapter * span
    /** One past the chapter's last page. */
    fun lastPage(chapter: Int): Int = minOf(pageCount, (chapter + 1) * span)
    fun chapterOfPage(page: Int): Int = (page.coerceIn(0, maxOf(0, pageCount - 1)) / span).coerceIn(0, chapterCount - 1)

    /** No place of its contents is a chapter's opening to dress (a drop cap): they are a PDF's outline, by page. */
    override val contentsOwn: Boolean get() = false

    override fun contents(): List<ContentsEntry> {
        val own = outline.filter { it.chapter in 0 until pageCount }.map { ContentsEntry(it.title, chapterOfPage(it.chapter), anchor(it.chapter), it.depth) }
        if (own.isNotEmpty()) return own
        // No outline: the chapters by their pages.
        if (chapterCount == 1) return emptyList()
        return (0 until chapterCount).map { c -> ContentsEntry(if (span == 1) "Page ${c + 1}" else "Pages ${firstPage(c) + 1}\u2013${lastPage(c)}", c, null, 0) }
    }

    override fun chapterBytes(index: Int): ByteArray {
        synchronized(chapters) { chapters[index]?.let { return it } }
        // One maker a chapter: who asks for it meanwhile (the reader, come to a chapter being made ahead) waits and is
        // given the same. Other chapters are not held up.
        val gate = gates.computeIfAbsent(index) { Any() }
        synchronized(gate) {
            try {
                synchronized(chapters) { chapters[index]?.let { return it } }
                val name = "$key-r$VERSION${if (paper) PAPER else ""}-$pictureWidth-c$index"
                var bytes = made?.get(KIND, name)
                if (bytes == null) {
                    val note = Note()
                    bytes = compose(index, note)
                    // A chapter with a page that could not be read just now (the recognizer failed, the book was closing) or
                    // made before its neighbors were known is shown as it is and made again the next time: only a whole one is kept.
                    if (note.whole && !closed) made?.put(KIND, name, bytes)
                }
                synchronized(chapters) { chapters[index] = bytes }
                return bytes
            } finally {
                gates.remove(index, gate)
            }
        }
    }

    // ---- reading ahead ----

    /**
     * The reader is at page `page` of the PDF. In a book with scanned pages, the pages round it are recognized ahead of
     * the reader, the nearest first and one at a time: a tenth of the book on from where it was opened, then a twentieth
     * each side of where the reader is (at least [MIN_AHEAD] pages, at most [MAX_AHEAD]). Never the whole book: nobody
     * reads one at a sitting, and recognizing is what costs the battery. In a book of text, only the next chapter is
     * made ready. Any thread; returns at once.
     */
    fun near(page: Int) {
        val run = ahead ?: return
        if (closed || pageCount <= 0) return
        val p = page.coerceIn(0, pageCount - 1)
        synchronized(lock) { target = p }
        // The chapter after the reader's is made ready meanwhile (a third of a second's work, once): the turn into it
        // does not wait. A scan's chapters are single pages, quick to make once recognized.
        if (span > 1) readyNext(chapterOfPage(p) + 1, run)
        if (!someScans) return
        synchronized(lock) {
            if (openFrom < 0) { openFrom = p; openEnd = minOf(pageCount, p + 1 + reach(OPEN_SHARE)) }
            // Gone from the pages the opening asked for: they are no longer wanted.
            else if (openEnd > 0 && (p < openFrom || p >= openEnd)) openEnd = 0
            target = p
            if (working) return
            working = true
        }
        run(Runnable { readAhead() })
    }

    private fun readyNext(chapter: Int, run: (Runnable) -> Unit) {
        if (chapter >= chapterCount) return
        synchronized(lock) { if (readied == chapter) return; readied = chapter }
        if (synchronized(chapters) { chapters.containsKey(chapter) }) return
        run(Runnable {
            // The reader gone elsewhere meanwhile: not this chapter any more.
            if (closed || synchronized(lock) { readied != chapter || target < 0 }) return@Runnable
            try { chapterBytes(chapter) } catch (e: RuntimeException) { /* made when the reader comes to it, and said then */ }
        })
    }

    /** Nothing is read ahead until [near] is told a place again (the book is not on the screen). */
    fun rest() {
        synchronized(lock) { target = -1 }
    }

    /** The book is closed: nothing more is read ahead, and nothing made from now on is kept. */
    fun close() {
        closed = true
        rest()
    }

    private fun reach(share: Double): Int = Math.ceil(pageCount * share).toInt().coerceIn(MIN_AHEAD, MAX_AHEAD)

    /** One run of reading ahead: pages wanted, the nearest first, until none is or two in a row fail. */
    private fun readAhead() {
        var failed = 0
        var done = false
        try {
            while (!closed) {
                val p = synchronized(lock) { nextWanted().also { if (it < 0) { working = false; done = true } } }
                if (p < 0) return
                val t0 = System.nanoTime()
                val got = page(p, true, null)
                if (got == null) {
                    synchronized(lock) { tried.set(p) }
                    // The recognizer is not there, or the book is closing: not page after page.
                    if (++failed >= 2) return
                    continue
                }
                failed = 0
                keepNear()
                // A breath after each page recognized, a quarter of what it took: the phone stays cool.
                val took = (System.nanoTime() - t0) / 1_000_000
                if (took > 50) try { Thread.sleep(minOf(400L, took / 4)) } catch (e: InterruptedException) { return }
            }
        } finally {
            if (!done) synchronized(lock) { working = false }
        }
    }

    /** The nearest page still to be read round the reader, or -1. Under `lock`. */
    private fun nextWanted(): Int {
        val at = target
        if (at < 0) return -1
        val step = reach(STEP_SHARE)
        val last = minOf(pageCount - 1, maxOf(at + step, if (at < openEnd) openEnd - 1 else 0))
        val first = maxOf(0, at - step)
        // Where the reader is, the page after, the page before (a turn either way finds its page), then on, then back.
        if (wanted(at)) return at
        if (at + 1 <= last && wanted(at + 1)) return at + 1
        if (at - 1 >= first && wanted(at - 1)) return at - 1
        for (p in at + 2..last) if (wanted(p)) return p
        for (p in at - 2 downTo first) if (wanted(p)) return p
        return -1
    }

    private fun wanted(p: Int): Boolean = (state[p] == UNKNOWN || state[p] == SCAN) && !tried.get(p)

    override fun resource(path: String): ByteArray? {
        val c = Crop.parse(path) ?: return null
        return platform.picture(c.page, c.left, c.top, c.right, c.bottom, c.width)
    }

    override fun pictureSize(path: String, into: IntArray): Boolean {
        val c = Crop.parse(path) ?: return false
        into[0] = c.width
        into[1] = maxOf(1, Math.round(c.width * (c.bottom - c.top) / maxOf(1f, c.right - c.left)))
        return true
    }

    /**
     * The page of the PDF that node `node` of `chapter`'s tree (as [libri.engine.book.BookSession.tree] gives it) was
     * read from: the last page whose first words or picture are at or before it. So the reader can go from a place in
     * the text to the page itself, and a page of the book is numbered by the last PDF page begun on it.
     */
    fun pageAt(chapter: Int, dom: Dom, node: Int): Int {
        var page = firstPage(chapter)
        // A page's mark stands before its words: the page has begun where they are.
        var marked = -1
        val last = minOf(node, dom.size - 1)
        for (n in 1..last) {
            if (dom.isText(n)) { if (marked >= 0) { page = marked; marked = -1 }; continue }
            if (!dom.isElement(n)) continue
            val id = dom.attrText(n, Name.ID)
            if (id != null && id.startsWith(ANCHOR)) id.substring(ANCHOR.length).toIntOrNull()?.let { marked = it }
            else if (marked >= 0 && dom.tag[n] == Name.IMG) { page = marked; marked = -1 }
        }
        return page.coerceIn(0, maxOf(0, pageCount - 1))
    }

    /** Where page `page`'s first words are, as a CFI the reader opens at: the chapter, and the element with the page's id. */
    fun cfiOfPage(page: Int): String {
        val p = page.coerceIn(0, maxOf(0, pageCount - 1))
        return "epubcfi(/6/${(chapterOfPage(p) + 1) * 2}!/4/2[${anchor(p)}])"
    }

    /** A picture's place in its page, as its path names it. */
    class Crop(val page: Int, val left: Float, val top: Float, val right: Float, val bottom: Float, val width: Int) {
        companion object {
            /** "crop/p<page>_<left>_<top>_<right>_<bottom>_<width>.png", the four sides in tenths of a point. */
            fun path(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int): String =
                "crop/p${page}_${Math.round(left * 10)}_${Math.round(top * 10)}_${Math.round(right * 10)}_${Math.round(bottom * 10)}_$width.png"

            fun parse(path: String): Crop? {
                if (!path.startsWith("crop/p") || !path.endsWith(".png")) return null
                val n = path.substring(6, path.length - 4).split('_')
                if (n.size != 6) return null
                val v = IntArray(6) { n[it].toIntOrNull() ?: return null }
                if (v[3] <= v[1] || v[4] <= v[2] || v[5] <= 0) return null
                return Crop(v[0], v[1] / 10f, v[2] / 10f, v[3] / 10f, v[4] / 10f, v[5])
            }
        }
    }

    // ---- pages ----

    private fun usable(r: PdfPageText.Read): Boolean = r.chars >= MIN_CHARS && !r.garbled

    /**
     * A page as lines and boxes: from the file, or read from its picture when the file has no text for it that can be
     * trusted. `recognize`: a page not read from its picture yet is read now (a second or so); without it null is given
     * for such a page. Null too when reading it failed. A page that came out short is noted in `note`.
     */
    private fun page(p: Int, recognize: Boolean, note: Note?): PageText? {
        pages[p]?.let { return it }
        val r = pdf.read(p)
        var page: PageText?
        var whole = true
        if (r != null && usable(r)) {
            page = r.page
            // A scan with its own text layer: the words are there, the figures must be found in the picture.
            if (r.page.scan) {
                val g = platform.gray(p, GRAY_WIDTH)
                if (g != null) page = ScanPages.withFigures(r.page, g) else whole = false
            }
            mark(p, OWN)
        } else if (r == null || r.page.boxCount > 0 || r.chars > 0) {
            mark(p, SCAN)
            page = kept(p) ?: if (recognize && !closed) recognized(p) else null
            if (page == null) return null
            mark(p, DONE)
        } else {
            // Nothing on it.
            page = r.page
            mark(p, OWN)
        }
        // A page whose figures could not be looked for is used this once and read again the next time.
        if (whole) pages[p] = page else note?.whole = false
        return page
    }

    private fun mark(p: Int, what: Byte) {
        if (p in state.indices) synchronized(lock) { state[p] = what }
    }

    /** Whether page `p` is read without recognizing: it has its own text, or was recognized before. */
    private fun ready(p: Int): Boolean {
        if (pages.containsKey(p)) return true
        val known = synchronized(lock) { state.getOrElse(p) { OWN } }
        if (known == OWN || (known == DONE && made != null)) return true
        return page(p, false, null) != null
    }

    /** A recognized page kept from before, or null. */
    private fun kept(p: Int): PageText? {
        val bytes = made?.get(SCAN_KIND, scanName(p)) ?: return null
        return ScanPages.read(bytes)
    }

    private fun scanName(p: Int): String = "$key-r$SCAN_VERSION-s$p"

    /** A page read from its picture now, and kept between openings: recognizing is the slowest thing reflow does. */
    private fun recognized(p: Int): PageText? {
        val scan = platform.recognize(p) ?: return null
        // Recognized while the book was closing: the platform may have been let go half-way.
        if (closed) return null
        val page = ScanPages.page(scan)
        made?.put(SCAN_KIND, scanName(p), ScanPages.write(page))
        return page
    }

    /** Pages are kept in memory only near where they are asked for; a recognized one is on disk as well. */
    private fun keepNear() {
        if (pages.size <= KEPT_PAGES) return
        val at = synchronized(lock) { target }
        if (at < 0) return
        for (q in pages.keys) if (Math.abs(q - at) > KEPT_PAGES / 2) drop(q)
    }

    private fun drop(q: Int) {
        pages.remove(q)
        flows.remove(q)
        // With nowhere to keep it, a recognized page let go must be recognized again.
        if (made == null) synchronized(lock) { if (q in state.indices && state[q] == DONE) state[q] = SCAN }
    }

    /** A page's blocks in reading order. */
    private fun flow(p: Int, note: Note): List<Block> {
        flows[p]?.let { return it }
        var settled = true
        val got = page(p, true, note)
        if (got == null) { note.whole = false; return emptyList() }
        // What this page's head and foot share with a neighbor's is a running head or foot.
        val mine = PageLayout.edges(got).toHashSet()
        val furniture = HashSet<String>()
        // The words of the pages each side, for telling a compound's hyphen from a line break's.
        val vocabulary = HashSet<String>()
        // A page read from its picture has no type's size, only its lines' heights, in whatever scale the scan was saved
        // at (a point of it may be a dot of the picture): what its text's size is, its own lines and its neighbors' say,
        // not the book's pages of real text, of which there may be none. Measured against those every line of a scan
        // saved large was a heading.
        val read = synchronized(lock) { state.getOrElse(p) { OWN } } == DONE
        val alike = ArrayList<PageText>()
        if (read) alike.add(got)
        for (q in maxOf(0, p - 2)..minOf(pageCount - 1, p + 2)) {
            if (q == p) continue
            // A neighbor is never recognized for this: one not read yet is done without, and the page made again later.
            val other = page(q, false, note)
            if (other == null) { if (Math.abs(q - p) == 1) settled = false; continue }
            if (mine.isNotEmpty()) for (k in PageLayout.edges(other)) if (k in mine && k.length >= 2) furniture.add(k)
            if (Math.abs(q - p) == 1) for (l in other.lines) PageLayout.addWords(l.text, vocabulary)
            if (read && synchronized(lock) { state.getOrElse(q) { OWN } } == DONE) alike.add(other)
        }
        val measured = if (read && got.lines.isNotEmpty()) PageLayout.stats(alike) else stats
        val whole = PageLayout.analyze(if (paper) PaperClean.withoutLineNumbers(got) else got, p, measured, furniture, vocabulary)
        val blocks = if (paper) PaperClean.page(whole, p, got.height, measured) else whole
        if (paper && whole.isNotEmpty() && blocks.isEmpty()) emptied.add(p)
        if (settled && pages.containsKey(p)) flows[p] = blocks else note.whole = false
        // Pages are kept only while their neighbors may ask for them.
        if (pages.size > KEPT_PAGES) for (q in pages.keys) if (Math.abs(q - p) > KEPT_PAGES / 2) drop(q)
        return blocks
    }

    // ---- chapters ----

    private fun compose(chapter: Int, note: Note): ByteArray {
        val first = firstPage(chapter)
        val last = lastPage(chapter)
        val w = ReflowWriter(pictureWidth)
        // The paragraph the chapter before finished for this one is not said twice.
        // The chapter's own pages first, so that each is laid out knowing its neighbors.
        if (span > 1) for (p in first until last) page(p, true, note)
        var skip = if (first > 0 && span > 1) runsOn(first - 1, note) else false
        for (p in first until last) {
            val blocks = flow(p, note)
            // A page that could not be read is shown whole, as its picture; one paper mode left nothing of, not at all.
            if (p in emptied) w.passed(p) else w.page(p, page(p, false, note) ?: unread(p), blocks, skip)
            skip = false
        }
        // A paragraph left open at the last page's end is finished from the next page's start.
        if (last < pageCount && span > 1 && runsOn(last - 1, note)) w.finish(flow(last, note))
        return w.bytes(details.title)
    }

    /** A page that could not be read, as far as the file tells of it: its size, and that something is on it. */
    private fun unread(p: Int): PageText {
        val own = try { pdf.read(p)?.page } catch (e: RuntimeException) { null }
        return if (own != null) PageText(own.width, own.height, emptyList(), floatArrayOf(0f, 0f, own.width, own.height), byteArrayOf(PageText.IMAGE.toByte()), scan = true)
        else PageText(612f, 792f, emptyList(), floatArrayOf(0f, 0f, 612f, 792f), byteArrayOf(PageText.IMAGE.toByte()), scan = true)
    }

    /** Whether page `p`'s last paragraph goes on in page `p + 1`'s first: the one test both chapters at a boundary use. */
    private fun runsOn(p: Int, note: Note): Boolean {
        if (p + 1 >= pageCount) return false
        val here = flow(p, note)
        val next = flow(p + 1, note)
        val end = ReflowWriter.openEnd(here) ?: return false
        val start = ReflowWriter.goesOnWith(next) ?: return false
        return ReflowWriter.continues(end, end.text, start, sameLeaf = false, indents = ReflowWriter.indents(here, next))
    }

    companion object {
        const val ANCHOR = "pg"
        fun anchor(page: Int): String = "$ANCHOR$page"

        /**
         * Changes when what a chapter is made of changes, so chapters kept from an older Libri are made again. (2: text set
         * larger than most of a book's is told from headings.)
         */
        const val VERSION = 2
        /** In a chapter's name when it was made in paper mode; its number changes when what paper mode leaves out does. */
        private const val PAPER = "p1"
        /** The same for a page read from its picture, the slowest thing to make again: it changes only with what is read. */
        private const val SCAN_VERSION = 1
        private const val KIND = "reflow"
        private const val SCAN_KIND = "reflow-scan"
        private const val SAMPLE = 8
        /** What is kept of the sample: two bytes and four numbers. */
        private const val FACTS = 18
        /** A book of this many pages or fewer is one chapter: a paper reads without a break. */
        private const val WHOLE = 14
        private const val SPAN = 8
        private const val KEPT_CHAPTERS = 3
        private const val KEPT_PAGES = 48
        // What is known of a page: nothing yet; it has its own text (or nothing on it); it must be read from its picture;
        // it has been, and is kept.
        private const val UNKNOWN: Byte = 0
        private const val OWN: Byte = 1
        private const val SCAN: Byte = 2
        private const val DONE: Byte = 3
        /** How much of the book is read ahead from where it is opened, and each side of the reader after. */
        private const val OPEN_SHARE = 0.10
        private const val STEP_SHARE = 0.05
        private const val MIN_AHEAD = 4
        private const val MAX_AHEAD = 40
        /** Fewer characters than this on a marked page: its text is in its picture. */
        private const val MIN_CHARS = 12
        private const val GRAY_WIDTH = 480
    }
}
