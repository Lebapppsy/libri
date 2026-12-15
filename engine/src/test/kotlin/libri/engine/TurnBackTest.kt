package libri.engine

import libri.engine.book.BookSession
import libri.engine.book.Page
import libri.engine.book.Reader
import libri.engine.book.ReaderListener
import libri.engine.book.Work
import libri.engine.cache.MadeStore
import libri.engine.epub.EpubBook
import libri.engine.io.ArraySource
import libri.engine.io.BookError
import libri.engine.io.Zip
import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import libri.engine.render.DisplayList
import libri.engine.xml.Name
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/**
 * No page vanishes after turning back. The reader's work is held in queues and run in an order picked at random between
 * turns, as a phone's threads may run it at their worst; the screen's side is the app's own logic, copied: TextPages's
 * three pages and its turn, and PageView's wait for a page that is not here yet (made anyway after a while, as its four
 * seconds run out). Whenever all the work is done, the page shown must be the one the turns lead to, drawn as the book's
 * own layout draws it, with the right pages either side.
 */
class TurnBackTest {
    /** Work held in queues until the test runs it: the reading thread's in order, the main thread's in order. */
    private class Queued : Work {
        val reading = ArrayDeque<Runnable>()
        val background = ArrayDeque<Runnable>()
        val main = ArrayDeque<Runnable>()
        override val spare: Int get() = 2
        override fun reading(task: Runnable) { reading.addLast(task) }
        override fun background(task: Runnable) { background.addLast(task) }
        override fun main(task: Runnable) { main.addLast(task) }
        val idle: Boolean get() = reading.isEmpty() && background.isEmpty() && main.isEmpty()

        /** Runs one waiting task, from a queue picked at random. */
        fun runOne(r: Random): Boolean {
            val queues = listOf(reading, background, main).filter { it.isNotEmpty() }
            if (queues.isEmpty()) return false
            queues[r.nextInt(queues.size)].removeFirst().run()
            return true
        }

        fun drain(r: Random) { var n = 0; while (runOne(r)) if (++n > 100_000) error("the work never ends") }
    }

    /** TextPages's pages and turn, as the app has them. */
    private class Screen : ReaderListener {
        lateinit var reader: Reader
        var before: Page? = null
        var shown: Page? = null
        var after: Page? = null
        var error: BookError? = null
        override fun onPages(previous: Page?, current: Page, next: Page?) { before = previous; shown = current; after = next }
        override fun onIndexed(known: Int, total: Int) {}
        override fun onError(error: BookError) { this.error = error }
        fun has(d: Int) = if (d > 0) after != null || reader.canNext else before != null || reader.canPrevious
        fun ready(d: Int) = (if (d > 0) after else before) != null
        fun turn(d: Int) {
            if (d > 0) { before = shown; shown = after; after = null; reader.next() }
            else { after = shown; shown = before; before = null; reader.previous() }
        }
    }

    private object Nothing : MadeStore {
        override fun get(kind: String, key: String): ByteArray? = null
        override fun put(kind: String, key: String, bytes: ByteArray) {}
        override fun drop(bookId: String) {}
    }

    private fun drawn(d: DisplayList): String = "${d.glyphCount} ${d.glyphIds.take(d.glyphCount).hashCode()} ${d.pictureCount} ${d.ruleCount}"

    private fun paragraphs(n: Int, tag: String) = (1..n).joinToString("") { "<p>$tag line $it of words to fill the page.</p>" }

    @Test fun turningBackAndForthWhileTheReaderIsBusyAlwaysEndsOnTheRightPage() {
        // Long and short chapters, one of a single page, one with nothing to draw (it has no pages), one that starts the
        // book blank but for a heading.
        val chapters = listOf(
            "<h1>One</h1>" + paragraphs(25, "a"),
            "<div><br/></div>",
            paragraphs(3, "b"),
            paragraphs(60, "c"),
            "<h2>Five</h2>",
            paragraphs(14, "d"),
        )
        val epub = Books.epub(chapters)
        val spec = LayoutSpec(200f, 200f, 16f, "serif", "p{line-height:20px}")
        // The book's own pages, in order, and what each draws.
        val names = Name.interner()
        val text = FakeText()
        val session = BookSession(EpubBook(Zip(ArraySource(epub)), names), names, text, text, "serif")
        val order = ArrayList<Pair<Int, Int>>()
        val truth = HashMap<Pair<Int, Int>, String>()
        val l = ChapterLayout()
        for (c in chapters.indices) {
            session.layout(c, spec, l)
            for (p in 0 until l.pageCount) {
                order += c to p
                truth[c to p] = drawn(DisplayList().also { session.page(l, p, 0f, 0f, it) })
            }
        }
        val faults = ArrayList<String>()
        // 40 runs by default; -Dlibri.turns=400 for a longer one.
        for (seed in 1..(System.getProperty("libri.turns")?.toIntOrNull() ?: 40)) {
            val r = Random(seed)
            val work = Queued()
            val screen = Screen()
            val readerNames = Name.interner()
            screen.reader = Reader(EpubBook(Zip(ArraySource(epub)), readerNames), "turns-$seed", readerNames, text, text, "serif", Nothing, work, screen)
            screen.reader.open(spec, null, 0.0)
            work.drain(r)
            assertNull(screen.error)
            var at = 0 // where the turns lead, in the book's own pages
            var waiting = 0 // a turn waiting for its page (PageView's waitingTurn)
            var waited = 0
            val log = ArrayList<String>()
            fun check(when_: String) {
                val s = screen.shown
                val want = order[at]
                val got = s?.let { it.chapter to it.index }
                if (s == null || got != want || truth[want] != drawn(s.list)) {
                    faults += "seed $seed, $when_: shown ${got ?: "nothing"}, the turns lead to $want; turns ${log.takeLast(12)}"
                    return
                }
                val b = screen.before
                if (at > 0 && b != null && (b.chapter to b.index) != order[at - 1]) faults += "seed $seed, $when_: the page before is ${b.chapter to b.index}, not ${order[at - 1]}"
                val a = screen.after
                if (at < order.size - 1 && a != null && (a.chapter to a.index) != order[at + 1]) faults += "seed $seed, $when_: the page after is ${a.chapter to a.index}, not ${order[at + 1]}"
                if (at == 0 && screen.reader.canPrevious) faults += "seed $seed, $when_: a page before the first"
                if (at == order.size - 1 && screen.reader.canNext) faults += "seed $seed, $when_: a page after the last"
            }
            fun turn(d: Int) {
                screen.turn(d)
                at = (at + d).coerceIn(0, order.size - 1)
                log += if (d > 0) "+" else "-"
            }
            for (step in 0 until 3000) {
                if (faults.size > 5) break
                // The reader: back or on, often two or three back in a row, now and then a burst of quick turns.
                val user = waiting == 0 && r.nextInt(100) < 30
                if (user) {
                    val d = if (r.nextInt(100) < 45) -1 else 1
                    repeat(if (r.nextInt(5) == 0) 2 + r.nextInt(2) else 1) {
                        if (waiting != 0 || !screen.has(d)) return@repeat
                        if (screen.ready(d)) turn(d) else { waiting = d; waited = 0 }
                    }
                } else if (!work.runOne(r) && waiting == 0) {
                    check("at rest after step $step")
                }
                if (waiting != 0) {
                    // The page came: the turn is made (PageView.onReady). Waited too long: made anyway if there is still a page
                    // that way (its giveUp, then turnNow's own look).
                    if (screen.ready(waiting)) { turn(waiting); waiting = 0 }
                    else if (++waited > 60) { log += "(gave up)"; if (screen.has(waiting)) turn(waiting); waiting = 0 }
                }
            }
            if (waiting != 0) { if (screen.has(waiting)) turn(waiting); waiting = 0 }
            work.drain(r)
            check("at the end")
            screen.reader.close()
        }
        if (faults.isNotEmpty()) fail(faults.take(6).joinToString("\n"))
    }
}
