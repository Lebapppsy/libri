package libri.app.platform

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.ParcelFileDescriptor
import libri.engine.book.ContentsEntry
import libri.engine.io.ByteSource
import libri.engine.pages.PdfOutline
import java.io.IOException

/**
 * A PDF through Android's own PdfRenderer (PDFium), which gives page text, search and some links; the contents list and
 * most links come from the engine's own readers (PdfOutline, PdfLinks), as the platform gives none for many files. The
 * renderer opens one page at a time, so every call is made on the reading thread and holds this object's lock; the page
 * last opened stays open for the next call, so what it decoded is kept. `descriptor` is owned from here on. A file that
 * asks for a password opens with [locked] true; [unlock] opens it with one.
 */
class PdfDoc(private val descriptor: ParcelFileDescriptor) {
    private var renderer: PdfRenderer? = null
    private var shown: PdfRenderer.Page? = null
    private val sizes = HashMap<Int, FloatArray>()

    /** True when the file asks for a password; [unlock] must then succeed before anything else. */
    var locked: Boolean = false
        private set

    init {
        try {
            renderer = PdfRenderer(descriptor)
        } catch (e: SecurityException) {
            locked = true
        }
    }

    val pageCount: Int @Synchronized get() = renderer?.pageCount ?: 0

    @Synchronized
    fun unlock(password: String): Boolean {
        if (!locked) return true
        return try {
            renderer = PdfRenderer(descriptor, LoadParams.Builder().setPassword(password).build())
            locked = false
            true
        } catch (e: SecurityException) {
            false
        }
    }

    /** A page's size in points (1/72 inch): width, height, as the renderer shows it (its crop box, turned by its rotation). */
    @Synchronized
    fun size(page: Int): FloatArray = sizes.getOrPut(page) { open(page).let { floatArrayOf(it.width.toFloat(), it.height.toFloat()) } }

    /**
     * Renders a rectangle of a page (page points, from its top left) into `into`, white under it as on paper. A night look
     * is a color filter applied when the picture is drawn (PicturePages), so switching it renders nothing again.
     */
    @Synchronized
    fun render(page: Int, left: Float, top: Float, right: Float, bottom: Float, into: Bitmap) {
        val p = open(page)
        into.eraseColor(Color.WHITE)
        val m = Matrix()
        m.setTranslate(-left, -top)
        m.postScale(into.width / (right - left), into.height / (bottom - top))
        p.render(into, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    }

    /** The page's words, as the renderer reads them. */
    @Synchronized
    fun text(page: Int): String = open(page).textContents.joinToString("") { it.text }

    /**
     * Every match of `query` on a page, in the page's order (the renderer's search, which ignores case): where each starts
     * in the page's text ([text]) and its rectangles, four numbers each, in page points.
     */
    @Synchronized
    fun matches(page: Int, query: String): List<PdfMatch> = open(page).searchText(query).map { m -> PdfMatch(m.textStartIndex, boxesOf(m.bounds)) }

    /**
     * The words between two points of a page (page points), or the word at a point when both are the same: their text
     * and rectangles. Null where there is no text (a scanned page) or nothing under the points.
     */
    @Synchronized
    fun select(page: Int, x0: Float, y0: Float, x1: Float, y1: Float): PdfMatch? {
        val p = open(page)
        val s = p.selectContent(
            SelectionBoundary(Point(x0.toInt(), y0.toInt())),
            SelectionBoundary(Point(x1.toInt(), y1.toInt())),
        ) ?: return null
        val parts = s.selectedTextContents
        val text = parts.joinToString("") { it.text }
        if (text.isBlank()) return null
        return PdfMatch(0, boxesOf(parts.flatMap { it.bounds }), text)
    }

    /** Rectangles as four numbers each: left, top, right, bottom. */
    private fun boxesOf(rects: List<RectF>): FloatArray {
        val boxes = FloatArray(rects.size * 4)
        rects.forEachIndexed { i, r -> boxes[i * 4] = r.left; boxes[i * 4 + 1] = r.top; boxes[i * 4 + 2] = r.right; boxes[i * 4 + 3] = r.bottom }
        return boxes
    }

    /** The page's links: where each lies (rectangles in page points) and where it goes. */
    @Synchronized
    fun links(page: Int): List<PdfLink> {
        val p = open(page)
        val out = ArrayList<PdfLink>()
        for (l in p.gotoLinks) out += PdfLink(l.destination.pageNumber, null, l.bounds.map { RectF(it) })
        for (l in p.linkContents) out += PdfLink(-1, l.uri.toString(), l.bounds.map { RectF(it) })
        return out
    }

    /** The contents list, read from the file by the engine (it does not pass through the renderer). */
    fun contents(source: ByteSource): List<ContentsEntry> = PdfOutline.read(source)

    @Synchronized
    fun close() {
        shown?.close()
        shown = null
        renderer?.close()
        renderer = null
        try { descriptor.close() } catch (e: IOException) { /* let go either way */ }
    }

    private fun open(page: Int): PdfRenderer.Page {
        val r = renderer ?: throw IOException("the PDF is not open")
        shown?.let { if (it.index == page) return it else it.close() }
        shown = null
        return r.openPage(page).also { shown = it }
    }
}

/**
 * A search's match on a PDF page, or a selection's words: where it starts in the page's text, its rectangles (left, top,
 * right, bottom in page points), and for a selection its words.
 */
class PdfMatch(val start: Int, val boxes: FloatArray, val text: String = "")

/** A link on a PDF page: to page `page` of the book (0 or more), or out to `url` (page -1); `bounds` in page points. */
class PdfLink(val page: Int, val url: String?, val bounds: List<RectF> = emptyList())
