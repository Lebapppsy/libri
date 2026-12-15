package libri.desk

import libri.engine.book.BookSession
import libri.engine.book.TextBooks
import libri.engine.io.BookError
import libri.engine.io.ChannelSource
import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import libri.engine.text.Hyphenator
import libri.engine.xml.Name
import java.io.File

/**
 * `sweep <folder>`: opens every book of text in a folder and the folders in it, lays out every chapter at two page
 * sizes (a phone's, and a wide e-reader's at a larger type), and prints what failed, what timed out and the ten slowest
 * chapters. For running over a library of one's own: no book goes into the repository.
 *
 * Books go one at a time, so the times are a chapter's alone, after the first few books are laid out once untimed (the
 * JVM compiles the engine as it first runs, which would make the first chapter of a sweep the slowest by far). A chapter
 * still laying out after LIBRI_SWEEP_LIMIT seconds (30 unless set) is reported as timed out and its book left behind
 * on its own thread.
 */
object Sweep {
    private class Size(val name: String, val spec: LayoutSpec)
    private class Timed(val book: String, val chapter: Int, val size: String, val ms: Double, val pages: Int)
    /** An empty band between two lines of text on one page, in lines of the reader's type: where a book's spacing went odd. */
    private class Gap(val book: String, val chapter: Int, val size: String, val page: Int, val lines: Float)

    /**
     * The widest empty band between two lines of text on one page of a laid-out chapter, with its page; null when none. A
     * band a picture or a rule stands in is not empty.
     */
    private fun widestGap(l: ChapterLayout, fontSize: Float): Pair<Int, Float>? {
        var best: Pair<Int, Float>? = null
        for (page in 0 until l.pageCount) {
            val first = l.pageRow[page]
            val end = l.pageRow[page + 1]
            fun filled(top: Float, bottom: Float) = (first until end).any { r ->
                l.rowFlags[r] and ChapterLayout.BOX != 0 && l.rowY[r] < bottom && l.rowY[r] + l.rowHeight[r] > top
            }
            val text = (first until end).filter { l.rowFlags[it] and ChapterLayout.BOX == 0 && l.rowSeg1[it] > l.rowSeg0[it] }.sortedBy { l.rowY[it] }
            var below = Float.NaN
            for (row in text) {
                if (!below.isNaN() && l.rowY[row] > below && !filled(below, l.rowY[row])) {
                    val gap = (l.rowY[row] - below) / fontSize
                    if (best == null || gap > best.second) best = page to gap
                }
                below = maxOf(if (below.isNaN()) 0f else below, l.rowY[row] + l.rowHeight[row])
            }
        }
        return best
    }

    private val EXTENSIONS = listOf(".epub", ".kepub", ".fb2", ".fbz", ".fb2.zip", ".mobi", ".azw", ".azw3", ".prc")

    fun run(folder: File, font: File, readerCss: String, hyphens: Hyphenator) {
        if (!folder.isDirectory) { println("sweep: $folder is not a folder"); return }
        val sizes = listOf(
            Size("phone", LayoutSpec(335.4375f, 748f, 16f, "serif", readerCss, "en")),
            Size("wide", LayoutSpec(680f, 1160f, 20f, "serif", readerCss, "en")),
        )
        val limitMs = ((System.getenv("LIBRI_SWEEP_LIMIT")?.toDoubleOrNull() ?: 30.0) * 1000).toLong()
        val books = folder.walkTopDown().filter { f -> f.isFile && EXTENSIONS.any { f.name.lowercase().endsWith(it) } }.sortedBy { it.path }.toList()
        println("sweep: ${books.size} books under $folder, at ${sizes.joinToString { "${it.name} ${it.spec.width.toInt()} x ${it.spec.height.toInt()} at ${it.spec.fontSize.toInt()} px" }}")

        // Warming up: the first books at the phone size, untimed, for at most ten seconds.
        val warm = Thread({
            for (file in books.take(3)) try {
                val names = Name.interner()
                val text = AwtText(font)
                val session = BookSession(TextBooks.open(ChannelSource.of(file), names), names, text, text, "serif", hyphens)
                val layout = ChapterLayout()
                for (c in 0 until session.book.chapterCount) session.layout(c, sizes[0].spec, layout)
            } catch (e: Throwable) {}
        }, "sweep warm").apply { isDaemon = true }
        warm.start()
        warm.join(10_000)

        val notRead = ArrayList<String>()
        val unopened = ArrayList<String>()
        val failed = ArrayList<String>()
        val timedOut = ArrayList<String>()
        val times = ArrayList<Timed>()
        val gaps = ArrayList<Gap>()
        var chapters = 0
        var pages = 0L
        val started = System.nanoTime()

        for ((n, file) in books.withIndex()) {
            val name = file.relativeTo(folder).path
            // The book's work on a thread of its own, so a chapter that never ends can be left behind.
            val state = object {
                @Volatile var chapter = -1
                @Volatile var size = ""
                @Volatile var since = System.nanoTime()
                @Volatile var done = false
            }
            val found = ArrayList<Timed>()
            val problems = ArrayList<String>()
            val worker = Thread({
                try {
                    val names = Name.interner()
                    val text = AwtText(font)
                    val session = try {
                        BookSession(TextBooks.open(ChannelSource.of(file), names), names, text, text, "serif", hyphens)
                    } catch (e: BookError) {
                        synchronized(problems) { problems.add("open:${e.kind}: ${e.message}") }
                        return@Thread
                    }
                    val layout = ChapterLayout()
                    for (size in sizes) for (c in 0 until session.book.chapterCount) {
                        state.chapter = c; state.size = size.name; state.since = System.nanoTime()
                        try {
                            session.layout(c, size.spec, layout)
                            val ms = (System.nanoTime() - state.since) / 1e6
                            synchronized(found) { found.add(Timed(name, c, size.name, ms, layout.pageCount)) }
                            widestGap(layout, size.spec.fontSize)?.let { (page, lines) -> synchronized(gaps) { gaps.add(Gap(name, c, size.name, page, lines)) } }
                        } catch (e: Throwable) {
                            if (e is OutOfMemoryError) System.gc()
                            synchronized(problems) { problems.add("chapter $c, ${size.name}: ${describe(e)}") }
                        }
                    }
                } catch (e: Throwable) {
                    synchronized(problems) { problems.add("book: ${describe(e)}") }
                } finally {
                    state.done = true
                }
            }, "sweep")
            worker.isDaemon = true
            worker.start()
            while (!state.done) {
                worker.join(100)
                if (!state.done && state.chapter >= 0 && (System.nanoTime() - state.since) / 1_000_000 > limitMs) {
                    timedOut.add("$name, chapter ${state.chapter}, ${state.size}: still laying out after ${"%.1f".format(limitMs / 1000.0)} s")
                    break
                }
            }
            synchronized(found) { times.addAll(found); chapters += found.size; pages += found.sumOf { it.pages.toLong() } }
            synchronized(problems) {
                for (p in problems) when {
                    p.startsWith("open:Unsupported") || p.startsWith("open:Protected") -> notRead.add("$name: ${p.removePrefix("open:")}")
                    p.startsWith("open:") -> unopened.add("$name: ${p.removePrefix("open:")}")
                    else -> failed.add("$name, $p")
                }
            }
            if ((n + 1) % 50 == 0) println("  ${n + 1} of ${books.size}...")
        }

        println("${books.size} books, $chapters chapters laid out ($pages pages) in %.0f s".format((System.nanoTime() - started) / 1e9))
        fun list(title: String, items: List<String>) {
            println("$title: ${items.size}")
            for (i in items) println("  $i")
        }
        list("not read, as decided (AZW3, protected)", notRead)
        list("failed to open", unopened)
        list("chapters that failed", failed)
        list("timed out", timedOut)
        println("the ten widest empty bands between lines (in lines of type; a picture between them does not count):")
        for (g in gaps.sortedByDescending { it.lines }.take(10)) println("  %6.1f  %s, chapter %d, %s, page %d".format(g.lines, g.book, g.chapter, g.size, g.page))
        println("the ten slowest chapters:")
        for (t in times.sortedByDescending { it.ms }.take(10)) println("  %8.1f ms  %s, chapter %d, %s (%d pages)".format(t.ms, t.book, t.chapter, t.size, t.pages))
    }

    private fun describe(e: Throwable): String {
        val cause = if (e is BookError && e.cause != null) e.cause!! else e
        val at = cause.stackTrace.firstOrNull { it.className.startsWith("libri.") }
        return "${cause.javaClass.simpleName}: ${cause.message}" + (at?.let { " at ${it.fileName}:${it.lineNumber}" } ?: "")
    }
}
