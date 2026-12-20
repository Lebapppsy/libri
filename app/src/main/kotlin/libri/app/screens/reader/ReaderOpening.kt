package libri.app.screens.reader

import android.graphics.Color
import android.os.SystemClock
import android.os.Trace
import libri.app.ink.FirstBakes
import libri.app.kit.Confirm
import libri.app.kit.Strings
import libri.app.page.TextPages
import libri.app.platform.AndroidPen
import libri.app.shared.KeptBooks
import libri.app.shared.PdfMode
import libri.app.shell.CrashLog
import libri.app.shell.Timings
import libri.app.shell.said
import libri.core.library.OpenStep
import libri.core.reader.customFamily
import libri.core.reader.themeOf
import libri.engine.book.ContentsEntry
import libri.engine.book.Page
import libri.engine.book.Reader
import libri.engine.book.ReaderListener
import libri.engine.book.ShapedWords
import libri.engine.book.TextBook
import libri.engine.book.TextBooks
import libri.engine.book.checkedLanguage
import libri.app.platform.PdfDoc
import libri.app.platform.PdfReflow
import libri.engine.book.BookDetails
import libri.engine.io.BookError
import libri.engine.io.ChannelSource
import libri.engine.pages.PdfOutline
import libri.engine.pages.PdfPageText
import libri.engine.place.Cfi
import libri.engine.reflow.ReflowBook
import libri.engine.text.TextLanguage
import java.io.IOException

/* Opening a book of text: its file from the library, its package read on the reading thread, the engine's Reader made. */

internal fun ReaderScreen.open() {
    val format = book.format
    if (format == "pdf") { openPdf(); return }
    if (format !in TEXT_FORMATS) {
        host.toast(Strings.Reader.FORMAT_NOT_READ)
        root.post { if (!closed) host.screens.pop() }
        return
    }
    // A book still open from its last reading opens from what was kept: no file to open, no package to read.
    val kept = if (visiting) null else KeptBooks.take(app, book)
    CrashLog.step(if (kept != null) "book opened from what was kept" else "book opened from its file")
    FirstBakes.arm()
    opening = Timings.opening(askedAt, fromFile = kept == null).also { run ->
        // What hyphenation cost the opening, told on its line: the counts now, against those when its line is kept.
        val h = app.hyphens
        val asked = h.asked.get()
        val fresh = h.fresh.get()
        val nanos = h.freshNanos.get()
        run.also = { Strings.Settings.hyphenated(h.asked.get() - asked, h.fresh.get() - fresh, (h.freshNanos.get() - nanos) / 1_000_000L) }
    }
    if (kept != null) openKept(kept) else openFile()
}

/** A step of the library's opening, marked on the opening's timeline where it is done. */
private fun ReaderScreen.told(step: OpenStep) {
    opening?.mark(when (step) { OpenStep.RECORD -> Strings.Settings.STEP_RECORD; OpenStep.FILE -> Strings.Settings.STEP_FILE; OpenStep.PLACE -> Strings.Settings.STEP_PLACE })
}

private fun ReaderScreen.openFile() {
    app.threads.load({
        val r = runCatching { if (visiting) app.library.openVisitor(book) else app.library.open(book.id) { told(it) } }
        // Not opened: whether Android took back the file's permission, to ask for its folder again.
        r to (r.isFailure && !visiting && BookAccess.lost(app, book))
    }) { (result, lost) ->
        // Left before the file came: close it on the reading thread.
        if (closed) { result.getOrNull()?.file?.let { f -> app.threads.reading { runCatching { f.close() } } }; return@load }
        val got = result.getOrElse { e ->
            if (lost) { fail(null); BookAccess.ask(host, book) } else fail(said(e, Strings.Errors.MISSING))
            return@load
        }
        channel = got.file
        saved = got.position
        // A fonts-folder font is declared first so the book opens in it; one that fails must not stop the book.
        val folderFont = customFamily(app.settings.font)
        // Its language checked against its text at its first opening only (its largest chapters parsed): then kept.
        val known = knownLanguage()
        app.threads.reading {
            if (folderFont != null) runCatching { app.fonts.declare(folderFont) }
            Trace.beginSection("Libri package read")
            val parsed = try {
                runCatching {
                    val s = ChannelSource(got.file)
                    val b = TextBooks.open(s, names)
                    Opened(s, b, b.contents(), known ?: b.checkedLanguage())
                }
            } finally {
                Trace.endSection()
            }
            val readAt = SystemClock.uptimeMillis()
            app.threads.main {
                opening?.mark(Strings.Settings.STEP_PACKAGE, readAt)
                if (closed) { parsed.getOrNull()?.source?.let { s -> app.threads.reading { runCatching { s.close() } } }; return@main }
                parsed.onSuccess { o -> ready(o.source, o.book, o.contents, o.language) }.onFailure { e -> fail(errorWords(e)) }
            }
        }
    }
}

/** A book kept open from its last reading: its place from the library, then the reader made at once. */
private fun ReaderScreen.openKept(k: KeptBooks.Kept) {
    // A file written over in place since it was kept (a sync tool) is opened afresh, not through its old zip directory.
    app.threads.load({ if (k.source.sizeNow() != k.source.size) null else runCatching { app.library.reopen(book.id) { told(it) } } }) { result ->
        if (result == null) {
            CrashLog.step("its file changed since it was kept: opened from its file")
            KeptBooks.stale(app, k)
            if (!closed) openFile()
            return@load
        }
        if (closed) { KeptBooks.putBack(app, k); return@load }
        saved = result.getOrElse { e ->
            KeptBooks.discard(app, k)
            fail(said(e, Strings.Errors.MISSING))
            return@load
        }
        names = k.names
        val folderFont = customFamily(app.settings.font)
        val known = knownLanguage() ?: k.language
        app.threads.reading {
            if (folderFont != null) runCatching { app.fonts.declare(folderFont) }
            val language = known ?: runCatching { k.book.checkedLanguage() }.getOrDefault(k.book.details.language)
            app.threads.main {
                if (closed) { KeptBooks.putBack(app, k); return@main }
                ready(k.source, k.book, k.contents, language, k.words)
            }
        }
    }
}

private class Opened(val source: ChannelSource, val book: TextBook, val contents: List<ContentsEntry>, val language: String)

/**
 * A PDF opened reflowed: Android's renderer for its pictures, the engine's reader of its text, and the two as a book of
 * flowing text (ReflowBook) the reader sets like any other. A PDF that asks for a password goes to the page view, which
 * asks for it.
 */
private fun ReaderScreen.openPdf() {
    CrashLog.step("PDF opened reflowed")
    val context = root.context
    // A picture as wide as the column is drawn about as wide as the screen.
    val pictureWidth = root.resources.displayMetrics.widthPixels.coerceIn(480, 1600)
    app.threads.load({
        val r = runCatching { if (visiting) app.library.openVisitor(book) else app.library.open(book.id) { told(it) } }
        r to (r.isFailure && !visiting && BookAccess.lost(app, book))
    }) { (result, lost) ->
        if (closed) { result.getOrNull()?.file?.let { f -> app.threads.reading { runCatching { f.close() } } }; return@load }
        val got = result.getOrElse { e ->
            if (lost) { fail(null); BookAccess.ask(host, book) } else fail(said(e, Strings.Errors.MISSING))
            return@load
        }
        channel = got.file
        saved = got.position
        val folderFont = customFamily(app.settings.font)
        // Its language told from its words at its first opening only: then the record keeps it.
        val known = knownLanguage()
        val paper = PdfMode.paper(context, book.id)
        app.threads.reading {
            if (folderFont != null) runCatching { app.fonts.declare(folderFont) }
            val parsed = runCatching {
                val descriptor = pdfDescriptor(context, book.file.uri) ?: throw IOException(Strings.Errors.MISSING)
                val s = ChannelSource(got.file)
                val d = try {
                    PdfDoc(descriptor, s)
                } catch (e: Exception) {
                    runCatching { descriptor.close() }
                    throw if (e is SecurityException) BookError(BookError.Kind.Locked, "asks for a password") else BookError(BookError.Kind.Damaged, "the renderer cannot read it")
                }
                try {
                    if (d.locked) throw BookError(BookError.Kind.Locked, "asks for a password")
                    val n = d.pageCount
                    if (n <= 0) throw BookError(BookError.Kind.Damaged, "no pages")
                    val platform = PdfReflow(d)
                    val outline = runCatching { PdfOutline.read(s) }.getOrDefault(emptyList())
                    // Scanned pages are recognized ahead of the reader on the app's quietest thread, a few at a time ([ReflowBook.near]).
                    val b = ReflowBook(PdfPageText(s), n, platform, BookDetails(book.title, listOf(book.author), book.language, "", null), outline, app.made, book.fileKey, pictureWidth, ahead = { task -> app.threads.scans(task) }, paper = paper)
                    // Its language, when the record does not know it yet, from its first pages' words (kept by `ready`).
                    val language = known ?: if (book.language.isNotEmpty()) book.language else runCatching { TextLanguage.checked("", plainText(b.chapterBytes(0))) }.getOrDefault("")
                    OpenedReflow(s, b, b.contents(), language, d, platform)
                } catch (e: Throwable) {
                    runCatching { d.close() }
                    throw e
                }
            }
            app.threads.main {
                if (closed) {
                    parsed.getOrNull()?.let { o -> app.threads.reading { runCatching { o.platform.close() }; runCatching { o.doc.close() }; runCatching { o.source.close() } } }
                    return@main
                }
                parsed.onSuccess { o ->
                    pdf = o.doc
                    pdfReflow = o.platform
                    ready(o.source, o.book, o.contents, o.language)
                }.onFailure { e ->
                    if ((e as? BookError)?.kind == BookError.Kind.Locked && host.screens.top === this) host.screens.replace(PagedScreen(book, visiting))
                    else fail(if (e is BookError) errorWords(e) else said(e, Strings.Errors.MISSING))
                }
            }
        }
    }
}

private class OpenedReflow(val source: ChannelSource, val book: ReflowBook, val contents: List<ContentsEntry>, val language: String, val doc: PdfDoc, val platform: PdfReflow)

/** A chapter's words without its markup, the first 20,000 characters: enough to tell its language by. */
private fun plainText(chapter: ByteArray): String {
    val text = String(chapter, 0, minOf(chapter.size, 200_000), Charsets.UTF_8)
    val out = StringBuilder()
    var inTag = false
    for (c in text) {
        if (c == '<') { inTag = true; if (out.isNotEmpty() && out[out.length - 1] != ' ') out.append(' ') }
        else if (c == '>') inTag = false
        else if (!inTag) out.append(c)
        if (out.length >= 20_000) break
    }
    return out.toString()
}

/**
 * The book's language as its record keeps it once checked against its text ("" when its text could not tell); null
 * before its first opening.
 */
private fun ReaderScreen.knownLanguage(): String? = book.language.takeIf { book.languageChecked }

private fun ReaderScreen.ready(s: ChannelSource, b: TextBook, own: List<ContentsEntry>, language: String, words: ShapedWords? = null) {
    source = s
    text = b
    textLanguage = language
    // The record keeps the language the text bears out (a package naming it wrongly overruled), and that it was checked.
    // One whose text cannot tell is marked checked too, or its check would run at every opening (1.5 of the review).
    val kept = language.ifEmpty { book.language }
    if (!visiting && (kept != book.language || !book.languageChecked)) {
        val id = book.id
        app.threads.store { app.library.setLanguage(id, kept) }
    }
    ownContents = own
    val c = withStart(own)
    contents = c
    val key = book.fileKey
    val pen = AndroidPen(app.text, app.pictures)
    val theme = themeOf(app.settings)
    pen.pageDark = theme.dark
    pen.paperColor = colorOf(theme.theme.bg, Color.WHITE)
    this.pen = pen
    lateinit var tp: TextPages
    val r = Reader(b, key, names, app.text, app.text, readingFamily(), app.made, app.threads, object : ReaderListener {
        override fun onPages(previous: Page?, current: Page, next: Page?) {
            // Uncovered by the wait before the page came: the page ends the timeline.
            opening?.markLast(Strings.Settings.STEP_HANDED, Strings.Settings.STEP_UNCOVERED)
            // The opened time (a write) once the first page is here, not on its way.
            if (!openedMarked) {
                openedMarked = true
                if (!visiting) { val id = book.id; app.threads.store { app.library.markOpened(id) } }
            }
            marks.onPages(previous, current, next)
            tp.onPages(previous, current, next)
            refreshBookmark()
            outlineNext?.let { cfi -> outlineNext = null; marks.outline(cfi) }
        }
        // Scrolled text: the saved line, found as its page was laid out, stands at the top before the page is first drawn.
        override fun onLine(page: Page, top: Float) = landAt(page, top)
        override fun onIndexed(known: Int, total: Int) = tp.onIndexed(known, total)
        override fun onError(error: BookError) = tp.onError(error)
        // Chapters that cannot be laid out are passed over; told once while the book is open.
        override fun onPassedOver(count: Int) {
            if (toldPassedOver || closed) return
            toldPassedOver = true
            host.toast(Strings.Reader.PASSED_OVER)
        }
    }, app.hyphens, contents = c, words = words)
    tp = TextPages(r, pen, app.pictures, this)
    // A reflowed PDF's pictures are parts of its pages: drawn at the size shown, with no file between.
    if (b is ReflowBook) tp.drawer = pdfReflow
    reader = r
    app.whenShortOfMemory(trim)
    untilDestroyed { app.notShortOfMemory(trim) }
    pages = tp
    page.source = tp
    marks.attach(r, tp, b)
    start()
}

/** Lays out the first page once the view's size and the book are both known. */
internal fun ReaderScreen.start() {
    val r = reader ?: return
    if (viewW == 0 || viewH == 0 || opened) return
    val next = specNow()
    spec = next
    opened = true
    // Opened from the paired audiobook: at the place heard; else where it was left.
    val at = arriving
    arriving = null
    // Scrolled text lands with the line it was left at on top, not its page's first (landOnLine).
    val place = at ?: reflowPlace() ?: saved?.cfi
    lineTarget = place
    r.open(next, place, saved?.fraction ?: book.progress, land = app.settings.scrollText)
}

/**
 * A reflowed PDF's place when it is a page: the one its page view sent the reader from, or a place saved by the page
 * view (`epubcfi(/6/N)`, with no place inside a chapter). Null for a place saved in the reflowed text, and for other books.
 */
private fun ReaderScreen.reflowPlace(): String? {
    val b = text as? ReflowBook ?: return null
    if (startPage >= 0) return b.cfiOfPage(startPage)
    val cfi = saved?.cfi ?: return null
    if ('!' in cfi) return null
    val page = Cfi.pageOf(cfi)
    return if (page >= 0) b.cfiOfPage(page) else null
}

/** Not opened: `words` said (null when something else is asked instead), and back to where it was opened. */
internal fun ReaderScreen.fail(words: String?) {
    if (closed) return
    if (host.screens.all().lastOrNull() === this) {
        host.sheets.close()
        if (words != null) Confirm.tell(host, words) { if (!closed) host.screens.pop() } else host.screens.pop()
    } else {
        if (words != null) host.toast(words)
        failed = true
    }
}

internal fun ReaderScreen.errorWords(e: Throwable): String = when ((e as? BookError)?.kind) {
    BookError.Kind.Protected -> Strings.Errors.PROTECTED
    // A MOBI holding only its KF8 copy is an AZW3 by another name; in any other book it is damage.
    BookError.Kind.Unsupported -> if (book.format == "mobi") Strings.Errors.notRead("azw3") else Strings.Errors.DAMAGED
    else -> Strings.Errors.DAMAGED
}

/** The books of text the engine opens here (MOBI stands for AZW too). */
private val TEXT_FORMATS = setOf("epub", "fb2", "fbz", "mobi")

/**
 * Paper mode turned on or off for a reflowed PDF: the book is opened again the other way, at the page the words shown
 * were read from; the choice is kept for this book.
 */
internal fun ReaderScreen.togglePaper() {
    val b = text as? ReflowBook ?: return
    val r = reader ?: return
    val shown = shownPage ?: return
    val on = !b.paper
    app.threads.reading {
        val page = runCatching { b.pageAt(shown.chapter, r.session.tree(shown.chapter), shown.place.node) }.getOrDefault(b.firstPage(shown.chapter))
        app.threads.main {
            if (closed || host.screens.top !== this) return@main
            PdfMode.setPaper(host, book.id, on)
            host.screens.replace(ReaderScreen(book, visiting, startPage = page))
        }
    }
}

/**
 * From a reflowed PDF to its own pages, at the page the words shown were read from; the choice is kept for this book.
 * The page is found on the reading thread (the chapter's tree is the engine's).
 */
internal fun ReaderScreen.toPdfPages() {
    val b = text as? ReflowBook ?: return
    val r = reader ?: return
    val shown = shownPage ?: return
    PdfMode.set(host, book.id, false)
    app.threads.reading {
        val page = runCatching { b.pageAt(shown.chapter, r.session.tree(shown.chapter), shown.place.node) }.getOrDefault(b.firstPage(shown.chapter))
        app.threads.main { if (!closed && host.screens.top === this) host.screens.replace(PagedScreen(book, visiting, startPage = page)) }
    }
}
