package libri.app.page

import android.content.Context
import android.graphics.Bitmap
import libri.app.platform.Pictures
import libri.app.shell.Threads
import libri.engine.cache.MadeStore
import libri.engine.pages.Comic
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * A comic's pages, each a picture in the zip decoded in the background to its on-screen size; zoomed in, the part in
 * view is decoded sharp (Pictures.region). Page sizes come from picture headers, read once and kept (MadeStore), so the
 * next opening lays out the whole book at once.
 */
class ComicPages(
    val comic: Comic,
    private val pictures: Pictures,
    tiles: TileCache,
    threads: Threads,
    context: Context,
    private val made: MadeStore,
    private val sizesKey: String,
) : PicturePages(tiles, threads, context) {
    override val pageCount: Int get() = comic.pages.size

    /** Width and height of each page's picture; 0 while not read. Written in the background, read on the main thread. */
    @Volatile private var sizes = IntArray(pageCount * 2)
    private val regions = LinkedHashMap<Int, Pictures.Region>()

    override fun naturalWidth(i: Int): Int = sizes.getOrElse(i * 2) { 0 }
    override fun naturalHeight(i: Int): Int = sizes.getOrElse(i * 2 + 1) { 0 }

    /**
     * Reads the page sizes from the kept file, else those round `near` here and the rest later on two background threads
     * (re-laying out the book when done). Blocks; called off the main thread before the pages are shown.
     */
    fun readSizes(near: Int) {
        val kept = made.get(KIND, sizesKey)
        if (kept != null && kept.size == pageCount * 8) {
            val b = ByteBuffer.wrap(kept).order(ByteOrder.LITTLE_ENDIAN)
            sizes = IntArray(pageCount * 2) { b.int }
            return
        }
        val next = IntArray(pageCount * 2)
        for (i in (near - 2).coerceAtLeast(0)..(near + 3).coerceAtMost(pageCount - 1)) readSize(i, next)
        sizes = next.copyOf()
        val parts = 2
        val left = AtomicInteger(parts)
        for (p in 0 until parts) threads.later(SIZES_AFTER_MS) { threads.background {
            var i = p
            while (i < pageCount && !closedNow) {
                if (next[i * 2] == 0) readSize(i, next)
                i += parts
            }
            if (left.decrementAndGet() == 0 && !closedNow) {
                val out = ByteBuffer.allocate(pageCount * 8).order(ByteOrder.LITTLE_ENDIAN)
                for (v in next) out.putInt(v)
                made.put(KIND, sizesKey, out.array())
                threads.main {
                    val changed = !next.contentEquals(sizes)
                    sizes = next
                    if (changed && !closedNow) sizesChanged()
                }
            }
        } }
    }

    @Volatile private var closedNow = false

    private fun readSize(i: Int, into: IntArray) {
        val s = try {
            pictures.size(comic.head(i, HEAD)) ?: pictures.size(comic.bytes(i))
        } catch (e: Exception) {
            null
        }
        if (s != null) { into[i * 2] = s[0]; into[i * 2 + 1] = s[1] }
    }

    override fun makeWhole(i: Int, w: Int, h: Int): Bitmap? = pictures.decode(comic.bytes(i), w, h)

    override fun makePart(i: Int, x0: Float, y0: Float, x1: Float, y1: Float, w: Int, h: Int): Bitmap? {
        val r = region(i)
        // The region decoder ignores EXIF rotation, so a rotated picture's parts would come out the wrong way.
        if (r == null || (naturalWidth(i) > 0 && (r.width != naturalWidth(i) || r.height != naturalHeight(i)))) return partOfWhole(i, x0, y0, x1, y1, w, h)
        return r.part(x0, y0, x1, y1, w, h)
    }

    /**
     * A part cut from the whole page decoded at the part's scale (capped at the picture's size and [WHOLE_FOR_PART] px),
     * for pages the region decoder cannot read, which would otherwise stay soft however far zoomed.
     */
    private fun partOfWhole(i: Int, x0: Float, y0: Float, x1: Float, y1: Float, w: Int, h: Int): Bitmap? {
        val fw = x1 - x0
        val fh = y1 - y0
        if (fw <= 0f || fh <= 0f) return null
        var tw = w / fw
        var th = h / fh
        val nw = naturalWidth(i).toFloat()
        val nh = naturalHeight(i).toFloat()
        if (nw > 0f && nh > 0f && (tw > nw || th > nh)) { val k = minOf(nw / tw, nh / th); tw *= k; th *= k }
        if (tw * th > WHOLE_FOR_PART) { val k = sqrt(WHOLE_FOR_PART / (tw * th)); tw *= k; th *= k }
        val whole = pictures.decode(comic.bytes(i), maxOf(1, tw.toInt()), maxOf(1, th.toInt())) ?: return null
        val left = (x0 * whole.width).toInt().coerceIn(0, whole.width - 1)
        val top = (y0 * whole.height).toInt().coerceIn(0, whole.height - 1)
        val right = ceil(x1 * whole.width).toInt().coerceIn(left + 1, whole.width)
        val bottom = ceil(y1 * whole.height).toInt().coerceIn(top + 1, whole.height)
        val part = Bitmap.createBitmap(whole, left, top, right - left, bottom - top)
        if (part !== whole) whole.recycle()
        return part
    }

    private fun region(i: Int): Pictures.Region? {
        synchronized(regions) { regions[i]?.let { return it } }
        val made = pictures.region(comic.bytes(i)) ?: return null
        synchronized(regions) {
            // Closed meanwhile: nobody is left to let it go.
            if (closedNow) { made.close(); return null }
            regions[i]?.let { made.close(); return it }
            regions[i] = made
            // Only the last two zoomed pages keep their decoders (each holds its picture's bytes).
            while (regions.size > 2) {
                val first = regions.keys.first()
                regions.remove(first)?.close()
            }
        }
        return made
    }

    override fun work(task: Runnable) = threads.background(task)

    override fun close() {
        closedNow = true
        super.close()
        // Off the main thread: a region's close waits for a decode under way in it.
        threads.background { synchronized(regions) { regions.values.forEach { it.close() }; regions.clear() } }
    }

    private companion object {
        const val KIND = "comic-sizes"
        const val SIZES_AFTER_MS = 400L
        /** A picture's header is read from this much of its start (a JPEG's EXIF thumbnail can sit before its size). */
        const val HEAD = 64 * 1024
        /** Pixels at most of a whole page decoded for partOfWhole: 32 MB. */
        const val WHOLE_FOR_PART = 8_000_000f
    }
}
