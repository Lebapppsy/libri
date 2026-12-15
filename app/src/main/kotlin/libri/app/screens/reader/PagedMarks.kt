package libri.app.screens.reader

import libri.app.shell.App
import libri.app.shell.CrashLog
import libri.core.model.Bookmark
import libri.core.model.Highlight
import libri.core.reader.Annotations
import libri.core.reader.annotationId

/**
 * A PDF's or a comic's bookmarks and a PDF's highlights while it is read, stored on the database thread. A bookmark's
 * place is its page's, `epubcfi(/6/N)` for page N / 2 - 1, and it belongs to the page it names whatever its fraction says.
 * A highlight's place is its page and boxes (core PdfMark). Changes show at once; a failed write calls `notSaved`.
 * Main thread.
 */
class PagedMarks(private val app: App, bookId: String, private val notSaved: () -> Unit) {
    private val annotations = Annotations(app.platform.storage, bookId)

    var bookmarks: List<Bookmark> = emptyList()
        private set
    var highlights: List<Highlight> = emptyList()
        private set

    var onChanged: (() -> Unit)? = null

    fun load() {
        // Not read: the pages keep the marks they show.
        app.threads.load({
            runCatching { annotations.bookmarks() to annotations.highlights() }
                .onFailure { e -> CrashLog.step("bookmarks and highlights not read (${e.javaClass.simpleName})") }
        }) { result ->
            result.onSuccess { (marks, lights) ->
                bookmarks = marks
                highlights = lights
                onChanged?.invoke()
            }
        }
    }

    private fun write(work: () -> Unit) {
        app.threads.load({ runCatching(work).isSuccess }) { ok ->
            if (!ok) notSaved()
            load()
        }
    }

    fun add(cfi: String, fraction: Double, chapter: String, excerpt: String) {
        val now = System.currentTimeMillis()
        write { annotations.addBookmark(cfi, fraction, chapter, excerpt, now) }
    }

    fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        bookmarks = bookmarks.filter { it.id !in ids }
        onChanged?.invoke()
        write { for (id in ids) annotations.removeBookmark(id) }
    }

    fun removeHighlight(id: String) {
        highlights = highlights.filter { it.id != id }
        onChanged?.invoke()
        write { annotations.removeHighlight(id) }
    }

    fun addHighlight(place: String, text: String, color: String, chapter: String, fraction: Double) {
        val now = System.currentTimeMillis()
        val made = Highlight(annotationId(place), place, text, color, chapter, fraction, now)
        highlights = highlights.filter { it.id != made.id } + made
        onChanged?.invoke()
        write { annotations.saveHighlight(place, text, color, chapter, fraction, now) }
    }

    fun recolor(h: Highlight, color: String) {
        val next = Highlight(h.id, h.cfi, h.text, color, h.chapter, h.fraction, h.created)
        highlights = highlights.map { if (it.id == h.id) next else it }
        onChanged?.invoke()
        write { annotations.saveHighlight(h.cfi, h.text, color, h.chapter, h.fraction, h.created, h.id) }
    }
}
