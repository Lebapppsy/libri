package libri.desk

import libri.engine.book.BookDetails
import libri.engine.book.BookSession
import libri.engine.io.ChannelSource
import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import libri.engine.pages.PdfOutline
import libri.engine.pages.PdfPageText
import libri.engine.pages.PicturePdf
import libri.engine.reflow.Block
import libri.engine.reflow.GrayPage
import libri.engine.reflow.LayoutDebug
import libri.engine.reflow.PageLayout
import libri.engine.reflow.PhotoPages
import libri.engine.reflow.ReflowBook
import libri.engine.reflow.ReflowPlatform
import libri.engine.reflow.ScanPage
import libri.engine.reflow.TextLine
import libri.engine.render.DisplayList
import libri.engine.text.Hyphenator
import libri.engine.xml.Name
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * The desk's PDF commands, for working on reflow without a phone:
 *
 *   pdftext   <file.pdf> [first] [last]         the lines read from each page, with how well they were read
 *   pdflayout <file.pdf> [first] [last]         how each page was read: every box found, then its blocks in order
 *   pdfreflow <file.pdf> [chapter]              a chapter of the reflowed book, as the engine is given it
 *   pdfpages  <file.pdf> <folder> [chapter] [most]   the reflowed chapter's pages as PNGs, as the phone would show them
 *   pdfpicture <picture> <file.pdf>              a photo or a screenshot as the PDF the phone makes of it
 *   pdfbook   <file.pdf>                        the whole book reflowed and laid out: chapters, pages, times
 *
 * The phone's part is stood in for by poppler's pdftoppm (a part of a page as a picture) and tesseract (a scanned
 * page read), which must be installed for `pdfpages` and for scans.
 */
object PdfDesk {
    fun run(args: Array<String>, font: File, spec: LayoutSpec, page: List<Float>) {
        when (args[0]) {
            "pdftext" -> {
                val pdf = PdfPageText(ChannelSource.of(File(args[1])))
                if (!pdf.readable) { println("not readable: " + pdf.why); return }
                val first = args.getOrNull(2)?.toInt() ?: 0
                val last = args.getOrNull(3)?.toInt() ?: first
                for (p in first..last) {
                    val t = System.nanoTime()
                    val r = pdf.read(p) ?: run { println("page $p: not read"); return }
                    val ms = (System.nanoTime() - t) / 1e6
                    println("== page $p: %.0f x %.0f, %d lines, %d chars (%d unknown, %d hidden), %d boxes, scan=%s, %.1f ms".format(r.page.width, r.page.height, r.page.lines.size, r.chars, r.unknown, r.hidden, r.page.boxCount, r.page.scan, ms))
                    if (System.getenv("BOXES") != null) for (b in 0 until r.page.boxCount) println("box %d: %.1f %.1f %.1f %.1f".format(r.page.boxKinds[b].toInt(), r.page.boxes[b * 4], r.page.boxes[b * 4 + 1], r.page.boxes[b * 4 + 2], r.page.boxes[b * 4 + 3]))
                    if (System.getenv("QUIET") == null) for (l in r.page.lines.sortedWith(compareBy({ it.baseline }, { it.left }))) {
                        println("%6.1f %6.1f %6.1f %5.1f %s%s| %s".format(l.left, l.baseline, l.right, l.size, if (l.share(TextLine.MATH) > 0.3f) "M" else " ", if (l.share(TextLine.BOLD) > 0.5f) "B" else " ", l.text))
                    }
                }
            }
            "pdflayout" -> {
                val pdf = PdfPageText(ChannelSource.of(File(args[1])))
                val first = args.getOrNull(2)?.toInt() ?: 0
                val last = args.getOrNull(3)?.toInt() ?: first
                val platform = DeskPlatform(File(args[1]))
                // As the book reads a page: its own text, on its picture when it is a scan with a text layer; else recognized.
                val reads = (first..last).map { p ->
                    val own = pdf.read(p)?.takeIf { it.chars >= 12 && !it.garbled }?.page
                    if (own != null && own.scan) platform.gray(p, 480)?.let { libri.engine.reflow.ScanPages.withFigures(own, it) } ?: own
                    else own ?: platform.recognize(p)?.let { libri.engine.reflow.ScanPages.page(it) }
                }
                val stats = PageLayout.stats(reads.filterNotNull())
                println("# body %.2f pitch %.2f".format(stats.body, stats.pitch))
                for ((k, r) in reads.withIndex()) {
                    r ?: continue
                    val debug = LayoutDebug()
                    val t = System.nanoTime()
                    val blocks = PageLayout.analyze(r, first + k, stats, emptySet(), emptySet(), debug)
                    println("# page ${first + k}: ${blocks.size} blocks in %.1f ms".format((System.nanoTime() - t) / 1e6))
                    for (i in debug.boxes.indices) { val b = debug.boxes[i]; println("${first + k} ${debug.labels[i]} %.1f %.1f %.1f %.1f".format(b[0], b[1], b[2], b[3])) }
                    for (b in blocks) println("# ${"PHCcF"[b.kind]}${if (b.kind == Block.CROP) "FTMO"[b.cropKind].toString() + " %.0fem".format(b.ems) + (if (b.number.isNotEmpty()) " " + b.number else "") else if (b.kind == Block.HEADING) b.level.toString() else ""}${if (b.opensFlush) " flush" else ""}${if (b.endsFull) " full" else ""} | ${b.text.take(110)}")
                }
            }
            "pdfpicture" -> picture(File(args[1]), File(args[2]))
            "pdfreflow" -> {
                val book = open(File(args[1]))
                println("<!-- ${book.pageCount} pages, ${book.chapterCount} chapters of ${book.span}, scanned=${book.scanned} -->")
                println(String(book.chapterBytes(args.getOrNull(2)?.toInt() ?: 0), Charsets.UTF_8))
            }
            "pdfbook" -> {
                val t0 = System.nanoTime()
                val book = open(File(args[1]))
                val opened = (System.nanoTime() - t0) / 1e6
                val text = AwtText(font)
                val names = Name.interner()
                val session = BookSession(book, names, text, text, "serif", Hyphenator.None)
                val layout = ChapterLayout()
                var pages = 0
                var bytes = 0L
                var made = 0.0
                var laid = 0.0
                for (c in 0 until book.chapterCount) {
                    var t = System.nanoTime()
                    bytes += book.chapterBytes(c).size
                    made += (System.nanoTime() - t) / 1e6
                    t = System.nanoTime()
                    session.layout(c, spec, layout)
                    laid += (System.nanoTime() - t) / 1e6
                    pages += layout.pageCount
                }
                println("${book.pageCount} pages -> ${book.chapterCount} chapters, $pages screens, ${bytes / 1024} KB of text; opened in %.0f ms, reflowed in %.0f ms (%.1f a page), laid out in %.0f ms".format(opened, made, made / maxOf(1, book.pageCount), laid))
            }
            "pdfpages" -> {
                val file = File(args[1])
                val folder = File(args[2]).also { it.mkdirs() }
                val chapter = args.getOrNull(3)?.toInt() ?: 0
                val most = args.getOrNull(4)?.toInt() ?: 8
                val from = args.getOrNull(5)?.toInt() ?: 0
                val book = open(file)
                val text = AwtText(font)
                val names = Name.interner()
                val session = BookSession(book, names, text, text, "serif", Hyphenator.None)
                val layout = ChapterLayout()
                session.layout(chapter, spec, layout)
                val left = (page[0] - page[2]) / 2f
                val top = (page[1] - page[3]) / 2f
                println("chapter $chapter of ${book.chapterCount}: ${layout.pageCount} screens")
                for (n in from until minOf(layout.pageCount, from + most)) {
                    val list = DisplayList()
                    session.page(layout, n, left, top, list)
                    val image = BufferedImage((page[0] * page[4]).toInt(), (page[1] * page[4]).toInt(), BufferedImage.TYPE_INT_RGB)
                    val g = image.createGraphics()
                    g.color = Color(0xFB, 0xF8, 0xF1)
                    g.fillRect(0, 0, image.width, image.height)
                    list.draw(AwtPen(g, text, page[4], Color(0x22, 0x22, 0x22)) { node -> session.pictureBytes(chapter, node)?.let { ImageIO.read(ByteArrayInputStream(it)) } })
                    g.dispose()
                    ImageIO.write(image, "png", File(folder, "s%03d.png".format(n)))
                }
            }
            else -> println("pdftext | pdflayout <file.pdf> [first] [last] | pdfreflow <file.pdf> [chapter] | pdfpages <file.pdf> <folder> [chapter] [most] [from] | pdfbook <file.pdf>")
        }
    }

    private fun open(file: File): ReflowBook {
        val source = ChannelSource.of(file)
        val pdf = PdfPageText(source)
        val count = pageCount(file)
        val outline = try { PdfOutline.read(source) } catch (e: Exception) { emptyList() }
        return ReflowBook(pdf, count, DeskPlatform(file), BookDetails(file.nameWithoutExtension, emptyList(), "en", "", null), outline, pictureWidth = (System.getenv("LIBRI_CROP") ?: "1200").toInt(), paper = System.getenv("LIBRI_PAPER") != null)
    }

    private fun pageCount(file: File): Int {
        val out = exec("pdfinfo", file.path)
        return Regex("Pages:\\s+(\\d+)").find(String(out))?.groupValues?.get(1)?.toInt() ?: 0
    }

    /** The phone's PictureBooks, with the computer's picture decoder: made smaller, straightened, cut when it is long. */
    private fun picture(from: File, to: File) {
        val read = ImageIO.read(from)
        val (w, h) = PicturePdf.decodeSize(read.width, read.height)
        fun drawn(w: Int, h: Int, type: Int, image: BufferedImage, lean: Double = 0.0) = BufferedImage(w, h, type).also { b ->
            val g = b.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.color = Color.WHITE
            g.fillRect(0, 0, w, h)
            if (lean != 0.0) g.rotate(Math.toRadians(-lean), w / 2.0, h / 2.0)
            g.drawImage(image, 0, 0, w, h, null)
            g.dispose()
        }
        var image = drawn(w, h, BufferedImage.TYPE_INT_RGB, read)
        val tall = PicturePdf.tall(w, h)
        if (!tall) {
            val sw = minOf(600, w)
            val small = drawn(sw, maxOf(1, sw * h / w), BufferedImage.TYPE_BYTE_GRAY, image)
            val lean = PhotoPages.lean(GrayPage(small.width, small.height, (small.raster.dataBuffer as java.awt.image.DataBufferByte).data))
            println("leans %.1f degrees".format(lean))
            if (lean != 0f) image = drawn(w, h, BufferedImage.TYPE_INT_RGB, image, lean.toDouble())
        }
        val row = IntArray(w)
        val ends = if (!tall) intArrayOf(h) else PicturePdf.cuts(IntArray(h) { y -> image.getRGB(0, y, w, 1, row, 0, w); PicturePdf.edges(row, 0, w) }, PicturePdf.MOST_ROWS)
        println("${w}x$h, pages end at ${ends.joinToString()}")
        var top = 0
        val leaves = ends.map { end ->
            val out = java.io.ByteArrayOutputStream()
            ImageIO.write(image.getSubimage(0, top, w, end - top), "jpg", out)
            PicturePdf.Leaf(out.toByteArray(), w, end - top).also { top = end }
        }
        to.outputStream().use { PicturePdf.write(leaves, it) }
    }

    fun exec(vararg command: String): ByteArray {
        val p = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val out = p.inputStream.readBytes()
        p.waitFor()
        return out
    }
}

/** The phone's part in reflow, stood in for on a computer: pdftoppm draws, tesseract reads. */
class DeskPlatform(private val file: File) : ReflowPlatform {
    override fun picture(page: Int, left: Float, top: Float, right: Float, bottom: Float, width: Int): ByteArray? {
        val dpi = (width / ((right - left) / 72f)).coerceIn(36f, 600f)
        val k = dpi / 72f
        val out = PdfDesk.exec("pdftoppm", "-f", "${page + 1}", "-l", "${page + 1}", "-r", "%.2f".format(dpi), "-x", "${(left * k).toInt()}", "-y", "${(top * k).toInt()}",
            "-W", "${maxOf(1, ((right - left) * k).toInt())}", "-H", "${maxOf(1, ((bottom - top) * k).toInt())}", "-png", file.path)
        return out.takeIf { it.size > 8 }
    }

    override fun gray(page: Int, width: Int): GrayPage? {
        val out = PdfDesk.exec("pdftoppm", "-f", "${page + 1}", "-l", "${page + 1}", "-scale-to-x", "$width", "-scale-to-y", "-1", "-gray", file.path)
        return pgm(out)
    }

    /** A page read by tesseract at 200 dots an inch: its TSV's words gathered into lines. */
    override fun recognize(page: Int): ScanPage? {
        val dpi = 200
        val tmp = File.createTempFile("libri-scan", ".png")
        try {
            tmp.writeBytes(PdfDesk.exec("pdftoppm", "-f", "${page + 1}", "-l", "${page + 1}", "-r", "$dpi", "-gray", "-png", file.path))
            val image = ImageIO.read(tmp) ?: return null
            val tsv = String(PdfDesk.exec("tesseract", tmp.path, "-", "-l", System.getenv("LIBRI_OCR") ?: "eng", "--psm", "3", "tsv"), Charsets.UTF_8)
            val k = 72f / dpi
            val lines = LinkedHashMap<String, ArrayList<libri.engine.reflow.ScanWord>>()
            for (row in tsv.split('\n').drop(1)) {
                val c = row.split('\t')
                if (c.size < 12 || c[0] != "5" || c[11].isBlank()) continue
                val key = c[1] + "/" + c[2] + "/" + c[3] + "/" + c[4]
                val x = c[6].toInt(); val y = c[7].toInt(); val w = c[8].toInt(); val h = c[9].toInt()
                lines.getOrPut(key) { ArrayList() }.add(libri.engine.reflow.ScanWord(x * k, y * k, (x + w) * k, (y + h) * k, c[11], (c[10].toFloatOrNull() ?: 0f) >= 55f))
            }
            val out = ArrayList<TextLine>()
            for (words in lines.values) libri.engine.reflow.ScanPages.pieces(words.sortedBy { it.left }, out)
            // The page in gray at a quarter of that, for finding what is not text.
            val gw = image.width / 4
            val gh = image.height / 4
            val small = BufferedImage(gw, gh, BufferedImage.TYPE_BYTE_GRAY)
            val g = small.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(image, 0, 0, gw, gh, null)
            g.dispose()
            val pixels = (small.raster.dataBuffer as java.awt.image.DataBufferByte).data
            return ScanPage(image.width * k, image.height * k, out, GrayPage(gw, gh, pixels), libri.engine.pages.PicturePdf.isOne(ChannelSource.of(file)))
        } finally {
            tmp.delete()
        }
    }

    /** A binary PGM ("P5 width height 255" and the pixels). */
    private fun pgm(b: ByteArray): GrayPage? {
        if (b.size < 16 || b[0] != 'P'.code.toByte() || b[1] != '5'.code.toByte()) return null
        var p = 2
        val numbers = IntArray(3)
        for (i in 0 until 3) {
            while (p < b.size && (b[p].toInt().toChar().isWhitespace())) p++
            var v = 0
            while (p < b.size && b[p].toInt().toChar().isDigit()) { v = v * 10 + (b[p] - '0'.code.toByte()); p++ }
            numbers[i] = v
        }
        p++
        if (numbers[0] <= 0 || numbers[1] <= 0 || p + numbers[0] * numbers[1] > b.size) return null
        return GrayPage(numbers[0], numbers[1], b.copyOfRange(p, p + numbers[0] * numbers[1]))
    }
}
