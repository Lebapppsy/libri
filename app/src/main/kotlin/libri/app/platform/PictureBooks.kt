package libri.app.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.net.Uri
import libri.app.kit.Strings
import libri.core.platform.FileRef
import libri.core.util.Hash
import libri.engine.pages.PicturePdf
import libri.engine.reflow.PhotoPages
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Photos and screenshots of text, read as books: a picture shared to Libri or added to the shelf is made into a PDF of its
 * own ([PicturePdf]), upright, straightened and no larger than reading needs, and from there on it is a scanned PDF:
 * recognized on the phone when its page is shown, and reflowed. The picture itself is not touched, nor needed again.
 *
 * One from the share menu is made in the cache and goes a week later; one on the shelf is in the app's own files until its
 * book is removed (AndroidFiles.forget). A picture is known by its bytes, so the same one is never made twice. All of it
 * blocks: the import thread.
 */
class PictureBooks(private val context: Context) {
    private val shelf = File(context.filesDir, FOLDER)
    private val visits = File(context.cacheDir, FOLDER)

    /** Whether a file sent or picked is a picture, by what its app calls it or by its name. */
    fun isPicture(ref: FileRef): Boolean =
        ref.mime.startsWith("image/") || ref.name.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** A picture sent to Libri as the PDF to read; any other file as it is. Throws, with words to show, when it cannot be opened. */
    fun toVisit(ref: FileRef): FileRef {
        if (!isPicture(ref)) return ref
        val old = System.currentTimeMillis() - KEPT_MS
        visits.listFiles()?.forEach { if (it.lastModified() < old) it.deleteRecursively() }
        val made = made(ref, visits)
        // Its week starts again.
        made.parentFile?.setLastModified(System.currentTimeMillis())
        return refOf(made, Uri.fromFile(made).toString())
    }

    /** A picture as the PDF its book on the shelf is; any other file as it is. Throws as [toVisit]. */
    fun toShelf(ref: FileRef): FileRef = if (isPicture(ref)) shelved(made(ref, shelf)) else ref

    /** The PDF of a picture being read without being on the shelf, copied to where the shelf's are; null for any other file. */
    fun visitToShelf(ref: FileRef): FileRef? {
        val from = Uri.parse(ref.uri).takeIf { it.scheme == "file" }?.path?.let { File(it) } ?: return null
        if (from.parentFile?.parentFile != visits) return null
        val to = File(File(shelf, from.parentFile!!.name), from.name)
        to.parentFile!!.listFiles()?.firstOrNull { it.name.endsWith(".pdf") }?.let { return shelved(it) }
        whole(to) { part -> from.copyTo(part, overwrite = true) }
        return shelved(to)
    }

    private fun shelved(file: File) = refOf(file, "${AndroidFiles.APP}$FOLDER/${file.parentFile!!.name}/${file.name}")

    private fun refOf(file: File, uri: String) = FileRef(Hash.of(uri), uri, file.name, file.length(), "application/pdf", file.lastModified())

    /** `folder`/<the picture's bytes, hashed>/<its name>.pdf, made now unless it is there. */
    private fun made(ref: FileRef, folder: File): File {
        val bytes = try {
            context.contentResolver.openInputStream(Uri.parse(ref.uri))?.use { read(it) }
        } catch (e: IOException) { null } catch (e: SecurityException) { null } ?: error(Strings.Errors.PICTURE_NOT_OPENED)
        val key = MessageDigest.getInstance("SHA-256").digest(bytes).take(12).joinToString("") { "%02x".format(it) }
        val own = File(folder, key)
        own.listFiles()?.firstOrNull { it.name.endsWith(".pdf") }?.let { return it }
        val to = File(own, "${plainName(ref.name)}.pdf")
        try {
            val leaves = leaves(bytes)
            whole(to) { part -> part.outputStream().buffered().use { PicturePdf.write(leaves, it) } }
        } catch (e: IOException) {
            // Not a picture Android reads (an SVG), or one cut short; or nowhere to write.
            error(Strings.Errors.PICTURE_NOT_OPENED)
        } catch (e: OutOfMemoryError) {
            error(Strings.Errors.PICTURE_NOT_OPENED)
        }
        return to
    }

    private fun read(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream(1 shl 20)
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > MOST_BYTES) throw IOException("too large a picture")
        }
    }

    /** Written under another name and renamed once whole: one stopped midway is never taken for a book. */
    private fun whole(to: File, write: (File) -> Unit) {
        to.parentFile!!.mkdirs()
        val part = File(to.parentFile, "part")
        write(part)
        if (!part.renameTo(to)) throw IOException("not renamed")
    }

    /** The picture decoded (turned as its camera noted), straightened, and cut into pages when it is a long screenshot. */
    private fun leaves(bytes: ByteArray): List<PicturePdf.Leaf> {
        var picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val (w, h) = PicturePdf.decodeSize(info.size.width, info.size.height)
            decoder.setTargetSize(w, h)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            // What is see-through is white, as on paper: a JPEG would have it black.
            decoder.setPostProcessor { canvas -> canvas.drawColor(Color.WHITE, BlendMode.DST_OVER); PixelFormat.OPAQUE }
        }
        try {
            val tall = PicturePdf.tall(picture.width, picture.height)
            if (!tall) {
                val lean = leanOf(picture)
                if (lean != 0f) picture = turned(picture, -lean).also { picture.recycle() }
            }
            val w = picture.width
            val ends = if (tall) PicturePdf.cuts(edges(picture), PicturePdf.MOST_ROWS) else intArrayOf(picture.height)
            var top = 0
            return ends.map { end ->
                val part = if (ends.size == 1) picture else Bitmap.createBitmap(picture, 0, top, w, end - top)
                val out = ByteArrayOutputStream(w * (end - top) / 4)
                val done = part.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
                if (part !== picture) part.recycle()
                if (!done) throw IOException("not compressed")
                PicturePdf.Leaf(out.toByteArray(), w, end - top).also { top = end }
            }
        } finally {
            picture.recycle()
        }
    }

    private fun leanOf(picture: Bitmap): Float {
        val w = minOf(LEAN_WIDE, picture.width)
        val h = maxOf(1, (w.toLong() * picture.height / picture.width).toInt())
        val small = Bitmap.createScaledBitmap(picture, w, h, true)
        try {
            return PhotoPages.lean(PdfReflow.grayOf(small))
        } finally {
            if (small !== picture) small.recycle()
        }
    }

    private fun turned(picture: Bitmap, degrees: Float): Bitmap {
        val out = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.WHITE)
        val m = Matrix().apply { setRotate(degrees, picture.width / 2f, picture.height / 2f) }
        Canvas(out).drawBitmap(picture, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /** Each row's going from light to dark and back, a band of rows at a time. */
    private fun edges(picture: Bitmap): IntArray {
        val w = picture.width
        val h = picture.height
        val band = IntArray(w * BAND)
        val out = IntArray(h)
        var y = 0
        while (y < h) {
            val n = minOf(BAND, h - y)
            picture.getPixels(band, 0, w, 0, y, w, n)
            for (k in 0 until n) out[y + k] = PicturePdf.edges(band, k * w, w)
            y += n
        }
        return out
    }

    /** A picture's name without its ending, with only what is safe in a file's name and an address. */
    private fun plainName(name: String): String =
        name.substringBeforeLast('.').map { if (it.isLetterOrDigit() || it in " -_") it else ' ' }.joinToString("").trim().replace(Regex(" +"), " ").take(60).trim()
            .ifEmpty { Strings.Library.PICTURE }

    companion object {
        const val FOLDER = "pictures"
        private val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif", "gif", "bmp")
        private const val KEPT_MS = 7L * 24 * 60 * 60 * 1000
        private const val MOST_BYTES = 100 * 1024 * 1024
        private const val QUALITY = 90
        private const val LEAN_WIDE = 600
        private const val BAND = 64
    }
}
