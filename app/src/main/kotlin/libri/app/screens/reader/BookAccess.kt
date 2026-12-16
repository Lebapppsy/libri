package libri.app.screens.reader

import android.net.Uri
import libri.app.kit.Confirm
import libri.app.kit.Strings
import libri.app.shared.PdfMode
import libri.app.shell.App
import libri.app.shell.MainActivity
import libri.core.model.BookRecord

/** A book whose file Android no longer lets Libri read: its folder (or the file) is asked for again, then the book opens. */
internal object BookAccess {
    /** Whether the book's content: file cannot be read now. Off the main thread. */
    fun lost(app: App, book: BookRecord): Boolean {
        val uri = book.file.uri
        if (!uri.startsWith("content:")) return false
        return app.platform.files.canRead(listOf(uri)).firstOrNull() == false
    }

    fun ask(host: MainActivity, book: BookRecord) {
        val app = host.app
        val inFolder = book.file.uri.contains("/tree/")
        val question = "${Strings.Errors.CANNOT_OPEN_BOOK}\n\n${Strings.Errors.cannotOpenBook(inFolder, folderName(book.file.uri))}"
        Confirm(host, question, Strings.Player.chooseAgain(inFolder), Strings.Player.NOT_NOW).show { yes ->
            if (!yes) return@show
            val after = {
                app.threads.load({ !lost(app, book) }) { readable ->
                    if (!readable) host.toast(Strings.Errors.bookNotThere(inFolder))
                    else host.screens.push(if (book.format == "cbz" || (book.format == "pdf" && !PdfMode.reflows(host, book.id))) PagedScreen(book) else ReaderScreen(book))
                }
            }
            if (inFolder) app.platform.files.pickFolder { folder -> if (folder != null) after() }
            else app.platform.files.pickFiles(false, listOf("*/*")) { refs -> if (refs.isNotEmpty()) after() }
        }
    }

    /** The chosen folder's name as Android shows it ("Documents/Books"); "" when it cannot tell. */
    private fun folderName(uri: String): String = try {
        val segments = Uri.parse(uri).pathSegments
        val i = segments.indexOf("tree")
        if (i >= 0 && i + 1 < segments.size) segments[i + 1].substringAfter(':') else ""
    } catch (e: Exception) {
        ""
    }
}
