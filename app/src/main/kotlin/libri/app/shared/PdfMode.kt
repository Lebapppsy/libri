package libri.app.shared

import android.content.Context

/**
 * How each PDF is read: with its text reflowed to the screen (the way a PDF opens unless the reader chose otherwise), or
 * as its own pages. The reader switches from either view's menu; the choice is kept per book.
 */
object PdfMode {
    /** Whether the PDF `bookId` opens reflowed. */
    fun reflows(context: Context, bookId: String): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PAGES + bookId, false)

    /** Keeps the reader's choice for `bookId`: `reflow` true for flowing text, false for its own pages. */
    fun set(context: Context, bookId: String, reflow: Boolean) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (reflow) edit.remove(PAGES + bookId) else edit.putBoolean(PAGES + bookId, true)
        edit.apply()
    }

    private const val PREFS = "libri-pdf"
    private const val PAGES = "pages:"
}
