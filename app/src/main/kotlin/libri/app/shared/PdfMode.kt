package libri.app.shared

import android.content.Context

/**
 * How each PDF is read: with its text reflowed to the screen (the way a PDF opens unless the reader chose otherwise), or
 * as its own pages. The reader switches from either view's menu; the choice is kept per book. Reflowed, a PDF can also
 * be read in paper mode, chosen the same way.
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

    /**
     * Whether the PDF `bookId` is read reflowed in paper mode: a scientific paper's text without its references, the marks
     * that point into them, its publisher's lines and a margin's line numbers (the engine's PaperClean).
     */
    fun paper(context: Context, bookId: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PAPER + bookId, false)

    /** Keeps the reader's choice of paper mode for `bookId`. */
    fun setPaper(context: Context, bookId: String, on: Boolean) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (on) edit.putBoolean(PAPER + bookId, true) else edit.remove(PAPER + bookId)
        edit.apply()
    }

    private const val PREFS = "libri-pdf"
    private const val PAGES = "pages:"
    private const val PAPER = "paper:"
}
