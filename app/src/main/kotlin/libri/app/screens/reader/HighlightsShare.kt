package libri.app.screens.reader

import android.content.ActivityNotFoundException
import android.content.Intent
import libri.app.kit.Strings
import libri.app.shell.MainActivity
import libri.core.model.BookRecord
import libri.core.model.Highlight
import libri.core.reader.ExportedHighlight
import libri.core.reader.exportFileName
import libri.core.reader.highlightsMarkdown

/** A book's highlights shared all at once as Markdown. */
internal object HighlightsShare {
    fun open(host: MainActivity, book: BookRecord, highlights: List<Highlight>) {
        val list = highlights.map { ExportedHighlight(it.text, it.chapter, it.fraction, it.created) }
        if (list.isEmpty()) return
        val markdown = highlightsMarkdown(book.title, book.author, list, System.currentTimeMillis())
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, exportFileName(book.title, "highlights").removeSuffix(".md"))
            .putExtra(Intent.EXTRA_TEXT, markdown)
        try {
            host.startActivity(Intent.createChooser(send, null))
        } catch (e: ActivityNotFoundException) {
            host.toast(Strings.Marks.NO_SHARE)
        }
    }
}
