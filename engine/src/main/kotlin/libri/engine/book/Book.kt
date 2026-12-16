package libri.engine.book

import libri.engine.io.Decode
import libri.engine.place.Cfi
import libri.engine.text.TextLanguage
import libri.engine.util.Interner
import libri.engine.xml.Dom
import libri.engine.xml.HtmlParser
import libri.engine.xml.Name
import libri.engine.xml.XmlParser

/** One entry of a book's contents list. `depth` 0 is the top level; `fragment` is the id it points at inside the chapter, or null for the chapter's start. */
class ContentsEntry(@JvmField val title: String, @JvmField val chapter: Int, @JvmField val fragment: String?, @JvmField val depth: Int)

/** What the shelf shows of a book, read without laying anything out. */
class BookDetails(
    @JvmField val title: String,
    @JvmField val authors: List<String>,
    @JvmField val language: String,
    @JvmField val identifier: String,
    /** The cover picture's path inside the book, or null. */
    @JvmField val coverPath: String?,
)

/** The title to show: the book's own, else its file's name without the extension, else "Untitled". */
fun shownTitle(title: String, fileName: String): String {
    val own = title.trim()
    if (own.isNotEmpty()) return own
    return fileName.replace(EXTENSION, "").replace(GAPS, " ").trim().ifEmpty { "Untitled" }
}

private val EXTENSION = Regex("\\.(fb2\\.zip|[a-z0-9]+)$", RegexOption.IGNORE_CASE)
private val GAPS = Regex("[_\\s]+")

/** A book of flowing text, whatever its file format: an ordered list of chapters, each a document with its resources. */
interface TextBook {
    val details: BookDetails

    /** About how many bytes the book holds in memory while it is open. */
    val heldBytes: Long

    /** How many chapters the reading order has. */
    val chapterCount: Int

    /** A chapter's path inside the book (what its links and pictures resolve against). */
    fun chapterPath(index: Int): String

    /** A chapter's size in bytes as stored: what progress is counted in, so a percentage never needs a layout. */
    fun chapterSize(index: Int): Long

    /** Whether turning pages passes through this chapter (a `linear="no"` one is reached only by links). */
    fun chapterIsLinear(index: Int): Boolean

    fun chapterBytes(index: Int): ByteArray

    /** A resource (a sheet, a picture, a font) by its path inside the book, or null. */
    fun resource(path: String): ByteArray?

    /** The chapter whose path is `path`, or -1. */
    fun chapterOf(path: String): Int

    /** The contents list: the book's own, else one made from the reading order. Read on the reading thread. */
    fun contents(): List<ContentsEntry>

    /** A chapter's step in the package's reading order, as a CFI names it (`/6/14`): (n + 1) × 2, and its id if any. */
    fun spineStep(index: Int): Cfi.Step = Cfi.Step((index + 1) * 2, null)

    /** Whether a chapter is HTML rather than XHTML: it is read as tag soup. */
    fun chapterIsHtml(index: Int): Boolean = false

    /**
     * A picture's size in pixels without its file, when the book knows it so (a reflowed PDF's pictures are parts of its
     * pages, drawn only when a page shows them): written into `into`, true. False for a book whose pictures are files:
     * the size is then read from the file's first bytes.
     */
    fun pictureSize(path: String, into: IntArray): Boolean = false

    /**
     * How many pages the book numbers itself, when it does (a reflowed PDF: the PDF's own pages); 0 for a book whose
     * pages are counted by laying it out. A book that numbers its own pages gets no page index: nothing of it is laid out
     * before the reader comes to it.
     */
    val ownPages: Int get() = 0

    /** For a book with [ownPages]: the page (from 0) that node `node` of chapter `chapter` is on; `dom` is the chapter's tree. */
    fun ownPageOf(chapter: Int, dom: Dom?, node: Int): Int = -1

    /** For a book with [ownPages]: the chapter page `page` starts in. */
    fun ownPageChapter(page: Int): Int = -1

    /** For a book with [ownPages]: the id of the element page `page` starts at, in its chapter. */
    fun ownPageAnchor(page: Int): String? = null

    /**
     * Whether chapter `index` can be read now without long work. A scanned page not yet recognized cannot: what goes
     * through a whole book unasked (a search, the list of pictures) passes over it, and only the reader coming to it
     * has it made.
     */
    fun chapterReady(index: Int): Boolean = true
}

/** A chapter's tree, as XHTML or else HTML: every reader of a chapter's tree comes here, so all count the same nodes. */
fun TextBook.chapterTree(index: Int, names: Interner): Dom {
    val text = Decode.text(chapterBytes(index))
    if (!chapterIsHtml(index)) {
        val xml = XmlParser(names)
        val dom = xml.parse(text.chars, text.length)
        if (xml.wellFormed) return dom
    }
    return HtmlParser(names).parse(text.chars, text.length)
}

/** Up to `chars` of the body text of the book's largest chapters, to tell its language by. */
fun TextBook.languageSample(chars: Int = LANGUAGE_SAMPLE): String {
    val out = StringBuilder()
    val largest = (0 until chapterCount).filter { chapterIsLinear(it) }.sortedByDescending { chapterSize(it) }.take(3)
    for (i in largest) {
        if (out.length >= chars) break
        val dom = try { chapterTree(i, Name.interner()) } catch (_: Exception) { continue }
        val html = dom.child(0, Name.HTML)
        val body = if (html > 0) dom.child(html, Name.BODY) else -1
        if (body > 0) out.append(dom.textOf(body)).append(' ')
    }
    return if (out.length > chars) out.substring(0, chars) else out.toString()
}

const val LANGUAGE_SAMPLE = 20_000

/** The book's stated language unless its text plainly disagrees ([TextLanguage.checked]). */
fun TextBook.checkedLanguage(): String = TextLanguage.checked(details.language, languageSample())
