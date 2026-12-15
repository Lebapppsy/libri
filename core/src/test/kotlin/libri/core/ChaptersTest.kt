package libri.core

import libri.core.sync.Chapters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/**
 * A book's sections laid against an audiobook's marks, on books made in code: 18 to 60 chapters over 7 to 24 hours,
 * each read at its own pace within 4%, three pieces of front matter and one of back matter never read, credits at both
 * ends of the sound. Where the marks follow the book the laying is trusted and its guesses stand inside their chapter;
 * where they are cut by the clock it is not trusted.
 */
class ChaptersTest {
    /** A made book: its sections' characters, its audiobook's marks' seconds, and the true second of a character. */
    private class Made(val sections: List<Double>, val marks: List<Double>, private val chs: DoubleArray, private val ts: DoubleArray) {
        val chars: Double get() = sections.sum()
        val seconds: Double get() = marks.sum()

        /** The first and last character that is read. */
        val read: ClosedFloatingPointRange<Double> get() = chs.first()..chs.last()

        fun trueSecond(ch: Double): Double {
            var k = 0
            while (k + 2 < chs.size && chs[k + 1] <= ch) k++
            return ts[k] + (ch - chs[k]) * (ts[k + 1] - ts[k]) / (chs[k + 1] - chs[k])
        }
    }

    private fun Random.between(lo: Double, hi: Double) = lo + (hi - lo) * nextDouble()

    /**
     * [backShare]: back matter of this share of the book, never read. [bonus]: seconds more at the sound's end.
     * [joined]: one mark in five holds two chapters, and one chapter in five is two sections. [cut]: the sound's marks
     * are files of this many seconds, whatever the chapters.
     */
    private fun made(seed: Long, backShare: Double = 0.0, bonus: Double = 0.0, joined: Boolean = false, cut: Double = 0.0): Made {
        val r = Random(seed)
        val n = 18 + r.nextInt(43)
        val hours = r.between(7.0, 24.0)
        val raw = DoubleArray(n) { r.between(0.4, 1.6) }
        val secs = raw.map { it / raw.sum() * hours * 3600 }
        val pace = 0.075 * r.between(0.9, 1.1)
        val chars = secs.map { it / (pace * r.between(0.96, 1.04)) }
        val front = List(3) { r.between(100.0, 3000.0) }
        val back = if (backShare > 0) chars.sum() * backShare else r.between(1000.0, 5000.0)
        val opening = r.between(15.0, 60.0)
        val closing = r.between(30.0, 90.0)
        val chs = DoubleArray(n + 1)
        val ts = DoubleArray(n + 1)
        chs[0] = front.sum()
        ts[0] = opening
        for (i in 0 until n) {
            chs[i + 1] = chs[i] + chars[i]
            ts[i + 1] = ts[i] + secs[i]
        }
        val sections = ArrayList(front)
        for (c in chars) {
            if (joined && r.nextDouble() < 0.2) {
                val u = r.between(0.3, 0.7)
                sections += c * u
                sections += c * (1 - u)
            } else sections += c
        }
        sections += back
        var marks = ArrayList<Double>()
        marks += opening
        var k = 0
        while (k < n) {
            if (joined && k + 1 < n && r.nextDouble() < 0.2) {
                marks += secs[k] + secs[k + 1]
                k += 2
            } else {
                marks += secs[k]
                k++
            }
        }
        marks += closing
        if (bonus > 0) marks += bonus
        if (cut > 0) {
            val all = marks.sum()
            marks = ArrayList(List((all / cut).toInt()) { cut })
            marks += all % cut
        }
        return Made(sections, marks, chs, ts)
    }

    private val shares = listOf(0.1, 0.3, 0.5, 0.7, 0.9)

    /** Over [books] made books: how many are trusted, and the farthest a trusted one guesses from the true second. */
    private fun tried(books: Int, make: (Long) -> Made): Pair<Int, Double> {
        var trusted = 0
        var worst = 0.0
        for (seed in 1L..books) {
            val m = make(seed)
            val c = Chapters(m.sections, m.marks)
            if (!c.trusted) continue
            trusted++
            for (fr in shares) {
                val ch = m.read.start + fr * (m.read.endInclusive - m.read.start)
                worst = maxOf(worst, abs(c.second(ch) - m.trueSecond(ch)))
            }
        }
        return trusted to worst
    }

    /** The farthest the share of the whole guesses from the true second, over the same books and places. */
    private fun byShare(books: Int, make: (Long) -> Made): Double {
        var worst = 0.0
        for (seed in 1L..books) {
            val m = make(seed)
            for (fr in shares) {
                val ch = m.read.start + fr * (m.read.endInclusive - m.read.start)
                worst = maxOf(worst, abs(ch * m.seconds / m.chars - m.trueSecond(ch)))
            }
        }
        return worst
    }

    @Test fun marksThatFollowTheBookAreTrustedAndGuessInsideTheChapter() {
        val (trusted, worst) = tried(40) { made(it) }
        assertTrue("trusted $trusted of 40", trusted >= 36)
        assertTrue("the worst guess $worst s", worst < 60.0)
    }

    @Test fun backMatterNeverRead() {
        val make = { seed: Long -> made(seed, backShare = 0.05 + 0.13 * (seed % 10) / 9.0) }
        val (trusted, worst) = tried(40, make)
        assertTrue("trusted $trusted of 40", trusted >= 36)
        assertTrue("the worst guess $worst s", worst < 60.0)
        assertTrue("the share of the whole is a quarter of an hour off somewhere", byShare(40, make) > 900.0)
    }

    @Test fun aBonusAtTheEnd() {
        val make = { seed: Long -> made(seed, bonus = 600.0 + 1800.0 * (seed % 10) / 9.0) }
        val (trusted, worst) = tried(40, make)
        assertTrue("trusted $trusted of 40", trusted >= 36)
        assertTrue("the worst guess $worst s", worst < 60.0)
        assertTrue("the share of the whole is ten minutes off somewhere", byShare(40, make) > 600.0)
    }

    @Test fun marksJoinedAndChaptersSplit() {
        val (trusted, worst) = tried(40) { made(it, joined = true) }
        assertTrue("trusted $trusted of 40", trusted >= 36)
        assertTrue("the worst guess $worst s", worst < 60.0)
    }

    @Test fun filesCutEveryTwentyMinutesAreNotTrusted() {
        for (minutes in listOf(20, 5, 10, 15, 30, 60)) for (seed in 1L..40) {
            val m = made(seed, cut = minutes * 60.0)
            assertFalse("book $seed, files of $minutes minutes", Chapters(m.sections, m.marks).trusted)
        }
    }

    /** One book's sections against another book's marks, of about the same length: they follow nothing. */
    @Test fun marksOfAnotherBookAreNotTrusted() {
        var trusted = 0
        for (seed in 1L..40) {
            val book = made(seed)
            val other = made(seed + 1000)
            val scale = book.seconds / other.seconds
            if (Chapters(book.sections, other.marks.map { it * scale }).trusted) trusted++
        }
        assertEquals(0, trusted)
    }

    @Test fun tooLittleToLayIsNotTrusted() {
        val one = Chapters(listOf(1000.0, 250000.0, 2000.0), listOf(19000.0))
        assertFalse(one.trusted)
        assertEquals("the share of the whole's pace", 19000.0 / 253000.0, one.pace, 1e-12)
        assertEquals(19000.0 / 253000.0 * 100000.0, one.second(100000.0), 1e-9)
        assertFalse(Chapters(emptyList(), listOf(600.0, 600.0, 600.0)).trusted)
        assertFalse(Chapters(listOf(0.0, 0.0, 0.0), listOf(600.0, 600.0, 600.0)).trusted)
    }

    @Test fun oneSectionOverSeveralMarksAndOneMarkOverSeveralSections() {
        // Ten chapters of 12,000 to 30,000 characters at 0.075 s a character; the third is two marks, and the sixth and
        // seventh are one mark. Front matter of 2,500 characters never read, an introduction of 400 s that is not in the
        // book: each too long to be taken for a part of the first chapter.
        val chapters = listOf(14000.0, 22000.0, 30000.0, 12000.0, 26000.0, 18000.0, 16000.0, 24000.0, 20000.0, 28000.0)
        val sections = listOf(2500.0) + chapters
        val s = chapters.map { it * 0.075 }
        val marks = listOf(400.0, s[0], s[1], s[2] * 0.4, s[2] * 0.6, s[3], s[4], s[5] + s[6], s[7], s[8], s[9])
        val c = Chapters(sections, marks)
        assertTrue(c.trusted)
        assertEquals(9, c.runs.size)
        assertEquals("every character but the front matter's, every second but the introduction's", 2.0 - 2500.0 / 212500.0 - 400.0 / (400.0 + 210000.0 * 0.075), c.laid, 1e-9)
        assertTrue("a rival pace lays ${c.rival}", c.rival <= 0.8 * c.laid)
        assertEquals("in the first chapter", 400.0 + 7000.0 * 0.075, c.second(2500.0 + 7000.0), 1e-6)
        assertEquals("in the section of two marks", 400.0 + (36000.0 + 15000.0) * 0.075, c.second(2500.0 + 36000.0 + 15000.0), 1e-6)
        assertEquals("in the mark of two sections", 400.0 + (104000.0 + 20000.0) * 0.075, c.second(2500.0 + 104000.0 + 20000.0), 1e-6)
        assertEquals("in the front matter, by the laying's pace", 400.0 - 1000.0 * c.pace, c.second(1500.0), 1e-6)
    }

    /**
     * The reference's search_check, THE CHAPTERS and THE AIM's first line: front matter, ten chapters and back matter
     * against credits, the chapters' marks (one chapter in two marks, two in one), credits and a bonus.
     */
    @Test fun theReferencesNumbers() {
        val sections = listOf(900, 14000, 22000, 30000, 12000, 26000, 18000, 16000, 24000, 20000, 28000, 5200).map { it.toDouble() }
        val marks = listOf(40, 1071, 1632, 905, 1370, 921, 1930, 2583, 1764, 1533, 2079, 75, 1500).map { it.toDouble() }
        val c = Chapters(sections, marks)
        assertTrue(c.trusted)
        assertEquals(9, c.runs.size)
        assertEquals(1.887, c.laid, 0.0005)
        assertEquals(1.196, c.rival, 0.0005)
        assertEquals(0.077390, c.pace, 0.0000005)
        val want = mapOf(500 to 75.94, 7900 to 607.85, 51900 to 3880.50, 124900 to 9388.41, 200000 to 15064.48, 215000 to 16220.30)
        for ((ch, t) in want) assertEquals("character $ch", t, c.second(ch.toDouble()), 0.005)
        val files = List(14) { 1200.0 } + 603.0
        val cut = Chapters(sections, files)
        assertFalse(cut.trusted)
        assertEquals(4, cut.runs.size)
        assertEquals(0.670, cut.laid, 0.0005)
        assertEquals(0.670, cut.rival, 0.0005)
        assertEquals(0.095375, cut.pace, 0.0000005)
    }
}
