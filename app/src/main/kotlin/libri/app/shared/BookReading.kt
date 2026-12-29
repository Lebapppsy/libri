package libri.app.shared

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import libri.app.platform.AndroidFiles
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.engine.book.TextBooks
import libri.engine.book.checkedLanguage
import libri.engine.book.shownTitle
import libri.engine.epub.EpubBook
import libri.engine.io.BookError
import libri.engine.io.ChannelSource
import libri.engine.io.Zip
import libri.engine.xml.Name
import libri.engine.util.NaturalOrder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * What the shelf shows of a book just added, read without laying anything out: its title, authors, language and cover
 * (a comic's first picture, a PDF's first page). Called on a background thread; a locked or damaged book throws
 * [BookError]. Each book is read with a names table of its own (Name.interner): imports run several at once, and a
 * table is not safe to share between threads.
 */
class BookReading(private val context: Context, private val files: Files) {
    class Info(val title: String, val authors: List<String>, val language: String, val cover: ByteArray?)

    fun read(file: FileRef, format: String): Info {
        val info = when (format) {
            "epub" -> epub(file)
            "fb2", "fbz", "mobi" -> text(file)
            "cbz" -> comic(file)
            "pdf" -> pdf(file)
            else -> Info("", emptyList(), "", null)
        }
        return Info(shownTitle(info.title, file.name), info.authors, info.language, info.cover)
    }

    private fun epub(file: FileRef): Info {
        val channel = files.open(file.uri) ?: throw BookError(BookError.Kind.Damaged, "cannot be read")
        ChannelSource(channel).use { source ->
            val zip = Zip(source)
            val book = EpubBook(zip, Name.interner())
            val d = book.details
            val cover = d.coverPath?.let { zip.read(it) } ?: coverByName(zip)
            // The language its text bears out: a package that names another is overruled (TextLanguage).
            return Info(d.title, d.authors, book.checkedLanguage(), cover)
        }
    }

    /** An FB2, FBZ, MOBI or AZW: its details and the cover its file names (an FB2's coverpage, a MOBI's EXTH cover). */
    private fun text(file: FileRef): Info {
        val channel = files.open(file.uri) ?: throw BookError(BookError.Kind.Damaged, "cannot be read")
        ChannelSource(channel).use { source ->
            val book = TextBooks.open(source, Name.interner())
            val d = book.details
            return Info(d.title, d.authors, book.checkedLanguage(), d.coverPath?.let { book.resource(it) })
        }
    }

    /** No cover named by the package: a picture whose name says cover, else none. */
    private fun coverByName(zip: Zip): ByteArray? {
        val pictures = zip.entries.filter { isPicture(it.name) }
        val named = pictures.firstOrNull { it.name.substringAfterLast('/').lowercase().contains("cover") } ?: return null
        return zip.read(named)
    }

    private fun comic(file: FileRef): Info {
        val channel = files.open(file.uri) ?: throw BookError(BookError.Kind.Damaged, "cannot be read")
        ChannelSource(channel).use { source ->
            val zip = Zip(source)
            val first = zip.entries.filter { isPicture(it.name) && !it.name.substringAfterLast('/').startsWith('.') }
                .sortedWith { a, b -> NaturalOrder.compare(a.name, b.name) }.firstOrNull()
            return Info("", emptyList(), "", first?.let { zip.read(it) })
        }
    }

    /** A PDF's first page at cover size, white behind it as on paper. */
    private fun pdf(file: FileRef): Info {
        val fd = open(file.uri) ?: throw BookError(BookError.Kind.Damaged, "cannot be read")
        fd.use {
            val renderer = try {
                PdfRenderer(it)
            } catch (_: SecurityException) {
                throw BookError(BookError.Kind.Locked, "asks for a password")
            }
            renderer.use { r ->
                if (r.pageCount == 0) return Info("", emptyList(), "", null)
                r.openPage(0).use { page ->
                    val width = COVER_WIDTH
                    val height = (width.toFloat() * page.height / page.width).toInt().coerceIn(1, width * 3)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val out = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    bitmap.recycle()
                    return Info("", emptyList(), "", out.toByteArray())
                }
            }
        }
    }

    private fun open(uri: String): ParcelFileDescriptor? = try {
        if (uri.startsWith("/") || uri.startsWith("file:")) ParcelFileDescriptor.open(File(Uri.parse(uri).path ?: uri), ParcelFileDescriptor.MODE_READ_ONLY)
        else if (uri.startsWith(AndroidFiles.APP)) ParcelFileDescriptor.open(File(context.filesDir, uri.removePrefix(AndroidFiles.APP)), ParcelFileDescriptor.MODE_READ_ONLY)
        else context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")
    } catch (_: Exception) {
        null
    }

    private fun isPicture(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".gif")
    }

    private companion object {
        /** A PDF's first page is drawn this many px wide for its cover. */
        const val COVER_WIDTH = 400
    }
}
