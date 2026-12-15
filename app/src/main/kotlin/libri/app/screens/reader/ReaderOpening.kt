package libri.app.screens.reader

import android.graphics.Color
import libri.app.kit.Confirm
import libri.app.kit.Strings
import libri.app.page.TextPages
import libri.app.platform.AndroidPen
import libri.app.shared.KeptBooks
import libri.app.shell.CrashLog
import libri.app.shell.said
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
import libri.engine.io.BookError
import libri.engine.io.ChannelSource

/* Opening a book of text: its file from the library, its package read on the reading thread, the engine's Reader made. */

internal fun ReaderScreen.open() {
    val format = book.format
    if (format !in TEXT_FORMATS) {
        host.toast(Strings.Reader.FORMAT_NOT_READ)
        root.post { if (!closed) host.screens.pop() }
        return
    }
    // A book still open from its last reading opens from what was kept: no file to open, no package to read.
    val kept = if (visiting) null else KeptBooks.take(app, book)
    CrashLog.step(if (kept != null) "book opened from what was kept" else "book opened from its file")
    if (kept != null) openKept(kept) else openFile()
}

private fun ReaderScreen.openFile() {
    app.threads.load({
        val r = runCatching { if (visiting) app.library.openVisitor(book) else app.library.open(book.id) }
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
        app.threads.reading {
            if (folderFont != null) runCatching { app.fonts.declare(folderFont) }
            val parsed = runCatching {
                val s = ChannelSource(got.file)
                val b = TextBooks.open(s, names)
                Opened(s, b, b.contents(), b.checkedLanguage())
            }
            app.threads.main {
                if (closed) { parsed.getOrNull()?.source?.let { s -> app.threads.reading { runCatching { s.close() } } }; return@main }
                parsed.onSuccess { o -> ready(o.source, o.book, o.contents, o.language) }.onFailure { e -> fail(errorWords(e)) }
            }
        }
    }
}

/** A book kept open from its last reading: its place from the library, then the reader made at once. */
private fun ReaderScreen.openKept(k: KeptBooks.Kept) {
    // A file written over in place since it was kept (a sync tool) is opened afresh, not through its old zip directory.
    app.threads.load({ if (k.source.sizeNow() != k.source.size) null else runCatching { app.library.reopen(book.id) } }) { result ->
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
        app.threads.reading {
            if (folderFont != null) runCatching { app.fonts.declare(folderFont) }
            val language = runCatching { k.book.checkedLanguage() }.getOrDefault(k.book.details.language)
            app.threads.main {
                if (closed) { KeptBooks.putBack(app, k); return@main }
                ready(k.source, k.book, k.contents, language, k.words)
            }
        }
    }
}

private class Opened(val source: ChannelSource, val book: TextBook, val contents: List<ContentsEntry>, val language: String)

private fun ReaderScreen.ready(s: ChannelSource, b: TextBook, own: List<ContentsEntry>, language: String, words: ShapedWords? = null) {
    source = s
    text = b
    textLanguage = language
    // A shelf record whose package named the language wrongly takes the text's.
    if (language.isNotEmpty() && language != book.language) { val id = book.id; app.threads.load({ app.library.setLanguage(id, language) }) {} }
    ownContents = own
    val c = withStart(own)
    contents = c
    val key = book.fileKey
    val pen = AndroidPen(app.text, app.pictures)
    pen.pageDark = themeOf(app.settings).dark
    pen.paperColor = parse(themeOf(app.settings).theme.bg, Color.WHITE)
    this.pen = pen
    lateinit var tp: TextPages
    val r = Reader(b, key, names, app.text, app.text, readingFamily(), app.made, app.threads, object : ReaderListener {
        override fun onPages(previous: Page?, current: Page, next: Page?) {
            marks.onPages(previous, current, next)
            tp.onPages(previous, current, next)
            refreshBookmark()
            outlineNext?.let { cfi -> outlineNext = null; marks.outline(cfi) }
        }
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
    r.open(next, at ?: saved?.cfi, saved?.fraction ?: book.progress)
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
