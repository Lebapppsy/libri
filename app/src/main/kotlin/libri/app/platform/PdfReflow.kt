package libri.app.platform

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import libri.app.shell.CrashLog
import libri.engine.reflow.GrayPage
import libri.engine.reflow.ReflowBook
import libri.engine.reflow.ReflowPlatform
import libri.engine.reflow.ScanPage
import libri.engine.reflow.ScanPages
import libri.engine.reflow.ScanWord
import libri.engine.reflow.TextLine
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The phone's part in a reflowed PDF (engine ReflowBook): parts of pages drawn by Android's PDF renderer, as the
 * pictures the text is set round (figures, tables, formulas), and scanned pages read by ML Kit's text recognizer. Both on
 * the phone: no page and no word leaves it, and the recognizer's model ships in the app (nothing is downloaded).
 *
 * Called from the reading thread, the pictures' thread and the thread that reads scans ahead; never from the main
 * thread (recognizing waits for its answer). The renderer is behind [PdfDoc]'s lock; recognizing is one page at a time.
 * Closing never waits for a page being recognized: that page's reader lets the recognizer go when it is done.
 */
class PdfReflow(
    private val doc: PdfDoc,
    /** The PDF is one made of a photo or a screenshot (PictureBooks): its pages are read as such. */
    val photo: Boolean = false,
) : ReflowPlatform, PictureDrawer {
    private var recognizer: TextRecognizer? = null
    @Volatile private var closed = false
    private val working = AtomicBoolean(false)
    /** One page recognized at a time. */
    private val one = Any()
    /** The recognizer made and let go under this. */
    private val state = Any()

    /** A part of a page as a PNG, `width` px wide: what the book's picture decoder is handed for a crop. */
    override fun picture(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int): ByteArray? {
        if (right <= left || bottom <= top) return null
        var w = width.coerceIn(8, MAX_SIDE)
        var h = (w * (bottom - top) / (right - left)).roundToInt().coerceAtLeast(1)
        // A tall part (a figure a page high) is kept within what a picture may hold.
        val over = max(h.toFloat() / MAX_SIDE, (w.toLong() * h).toFloat() / MAX_PIXELS)
        if (over > 1f) { w = max(8, (w / over).toInt()); h = max(1, (h / over).toInt()) }
        var bitmap: Bitmap? = null
        return try {
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            doc.render(page, left, top, right, bottom, bitmap)
            val out = ByteArrayOutputStream(w * h / 3 + 256)
            if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
        } catch (e: Exception) {
            // The book closed under a page still asking, or the renderer cannot draw the page: no picture.
            null
        } catch (e: OutOfMemoryError) {
            CrashLog.step("a PDF's picture not made (memory)")
            null
        } finally {
            bitmap?.recycle()
        }
    }

    /**
     * A picture of the book drawn straight into a bitmap `width` x `height` px, with no file made of it between: what a
     * page shows. Null for a path that is no part of a page, or when it cannot be drawn. The pictures' thread.
     */
    override fun draw(path: String, width: Int, height: Int): Bitmap? {
        if (closed) return null
        val c = ReflowBook.Crop.parse(path) ?: return null
        var w = width.coerceIn(1, MAX_SIDE)
        var h = height.coerceIn(1, MAX_SIDE)
        val over = (w.toLong() * h).toFloat() / MAX_PIXELS
        if (over > 1f) { val k = Math.sqrt(over.toDouble()).toFloat(); w = max(1, (w / k).toInt()); h = max(1, (h / k).toInt()) }
        var bitmap: Bitmap? = null
        return try {
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            doc.render(c.page, c.left, c.top, c.right, c.bottom, bitmap)
            bitmap
        } catch (e: Exception) {
            bitmap?.recycle()
            null
        } catch (e: OutOfMemoryError) {
            bitmap?.recycle()
            CrashLog.step("a PDF's picture not drawn (memory)")
            null
        }
    }

    /** A picture of the book for looking at closely: up to `most` px on its longer side, as its part of the page is shaped. */
    fun drawLarge(path: String, most: Int): Bitmap? {
        val c = ReflowBook.Crop.parse(path) ?: return null
        val wide = c.right - c.left
        val tall = c.bottom - c.top
        if (wide <= 0f || tall <= 0f) return null
        val k = most / max(wide, tall)
        return draw(path, (wide * k).roundToInt().coerceAtLeast(1), (tall * k).roundToInt().coerceAtLeast(1))
    }

    override fun gray(page: Int, width: Int): GrayPage? {
        var bitmap: Bitmap? = null
        return try {
            val size = doc.size(page)
            if (size[0] <= 0f || size[1] <= 0f) return null
            val w = width.coerceIn(32, MAX_SIDE)
            val h = (w * size[1] / size[0]).roundToInt().coerceIn(1, MAX_SIDE)
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            doc.render(page, 0f, 0f, size[0], size[1], bitmap)
            grayOf(bitmap)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        } finally {
            bitmap?.recycle()
        }
    }

    /**
     * A page read from its picture: drawn at about 170 dots an inch, its words found by ML Kit (lines, each word with its
     * box), and the same picture made small and gray for the engine to find the page's figures in.
     */
    override fun recognize(page: Int): ScanPage? {
        synchronized(one) { return recognizeNow(page) }
    }

    private fun recognizeNow(page: Int): ScanPage? {
        if (closed) return null
        working.set(true)
        var bitmap: Bitmap? = null
        var small: Bitmap? = null
        var reading: Task<Text>? = null
        return try {
            // Closed between the two lines above: nothing is made that nobody would let go.
            if (closed) return null
            val size = doc.size(page)
            if (size[0] <= 0f || size[1] <= 0f) return null
            val scale = min(SCAN_SCALE, SCAN_SIDE / max(size[0], size[1]))
            val w = (size[0] * scale).roundToInt().coerceAtLeast(32)
            val h = (size[1] * scale).roundToInt().coerceAtLeast(32)
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            doc.render(page, 0f, 0f, size[0], size[1], bitmap)
            val client = synchronized(state) {
                if (closed) return null
                recognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { recognizer = it }
            }
            val asked = client.process(InputImage.fromBitmap(bitmap, 0)).also { reading = it }
            val text = Tasks.await(asked, SCAN_SECONDS, TimeUnit.SECONDS)
            // The book closed while this page was read: what was read is not handed on.
            if (closed) return null
            val kx = size[0] / w
            val ky = size[1] / h
            val lines = ArrayList<TextLine>()
            val words = ArrayList<ScanWord>()
            for (block in text.textBlocks) {
                for (line in block.lines) {
                    words.clear()
                    for (word in line.elements) {
                        val box = word.boundingBox ?: continue
                        if (word.text.isBlank()) continue
                        words.add(ScanWord(box.left * kx, box.top * ky, box.right * kx, box.bottom * ky, word.text))
                    }
                    words.sortBy { it.left }
                    ScanPages.pieces(words, lines)
                }
            }
            val gw = GRAY_WIDTH
            val gh = (gw * size[1] / size[0]).roundToInt().coerceAtLeast(1)
            small = Bitmap.createScaledBitmap(bitmap, gw, gh, true)
            ScanPage(size[0], size[1], lines, grayOf(small), photo)
        } catch (e: Exception) {
            // No recognizer on this phone, the wait ran out, or the book closed: the page is shown as its picture.
            if (!closed) CrashLog.step("a scanned page not read")
            null
        } catch (e: OutOfMemoryError) {
            CrashLog.step("a scanned page not read (memory)")
            null
        } finally {
            if (small != null && small !== bitmap) small.recycle()
            // After a wait that ran out the recognizer may still be reading it: then it goes by itself, once let go.
            if (reading?.isComplete != false) bitmap?.recycle()
            working.set(false)
            // Closed meanwhile: the recognizer was left for this page to let go.
            if (closed) release()
        }
    }

    /**
     * Lets the recognizer go (the book closed), at once: a page being recognized just now is not waited for, it lets the
     * recognizer go itself when it is done. The renderer is closed by who opened it.
     */
    fun close() {
        closed = true
        if (!working.get()) release()
    }

    private fun release() = synchronized(state) {
        try { recognizer?.close() } catch (e: Exception) { /* gone either way */ }
        recognizer = null
    }

    companion object {
        /** A bitmap's pixels as gray, one byte each: what the engine looks for ink in. */
        fun grayOf(bitmap: Bitmap): GrayPage {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val gray = ByteArray(w * h)
            for (i in pixels.indices) {
                val p = pixels[i]
                gray[i] = ((((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8).toByte()
            }
            return GrayPage(w, h, gray)
        }

        /** The longest side of a picture made here, and the most pixels it may have (16 MB as a bitmap). */
        private const val MAX_SIDE = 4096
        private const val MAX_PIXELS = 4_000_000f
        /** A scanned page is drawn at this many px a point for reading (about 170 dots an inch), its long side within SCAN_SIDE px. */
        private const val SCAN_SCALE = 2.4f
        private const val SCAN_SIDE = 2400f
        private const val SCAN_SECONDS = 30L
        private const val GRAY_WIDTH = 480
    }
}
