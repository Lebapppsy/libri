package libri.core.sync

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The book's sections (characters each) laid against the audiobook's chapter marks or files (seconds each), so a
 * pairing can aim inside a chapter where the share of the whole is minutes off (front matter, credits, pace drift).
 *
 * One mark takes a run of sections, or one section a run of marks, where their lengths agree at one pace for the whole
 * book; the rest is skipped. [trusted]: much is laid, and one pace alone lays it. Marks far finer or coarser than the
 * sections lay as much at any pace, and marks mostly of one length are files cut by clock or size: neither is trusted.
 *
 * This only says where a search looks first. It believes no place, and must never be asked to.
 * A port of the reference's Chapters (docs/sync/reference/phone_search.py), the same sums in the same order.
 */
class Chapters(sections: List<Double>, marks: List<Double>) {
    /** Characters [ch0] to [ch1] of the book are seconds [t0] to [t1] of the sound. */
    class Run(val ch0: Double, val t0: Double, val ch1: Double, val t1: Double)

    /** When false, [second] must not be used: the share of the whole stands. */
    val trusted: Boolean

    /** Seconds of sound a character; the share of the whole's when nothing was laid. */
    val pace: Double

    val runs: List<Run>

    /** How much the best pace lays: the laid share of the characters plus that of the seconds, 2 at most. */
    val laid: Double

    /** The most any pace far from the best lays. */
    val rival: Double

    init {
        val a = sections.toDoubleArray()
        val b = marks.toDoubleArray()
        var allA = 0.0
        for (x in a) allA += x
        var allB = 0.0
        for (y in b) allB += y
        if (allA <= 0 || allB <= 0 || a.size < RUNS || b.size < RUNS) {
            trusted = false
            pace = if (allA > 0) allB / allA else 0.0
            runs = emptyList()
            laid = 0.0
            rival = 0.0
        } else {
            val table = Table(a.size, b.size)
            val paces = DoubleArray(2 * GRID + 1)
            val counts = DoubleArray(2 * GRID + 1)
            for (k in -GRID..GRID) {
                var p = allB / allA
                repeat(abs(k)) { p = if (k > 0) p * STEP else p / STEP }
                paces[k + GRID] = p
                counts[k + GRID] = table.lay(a, b, p, 1.0 / allA, 1.0 / allB)
            }
            // Of equals, the pace nearest the share's, the lesser first.
            var best = GRID
            for (d in 1..GRID) for (k in intArrayOf(GRID - d, GRID + d)) if (counts[k] > counts[best] + 1e-9) best = k
            pace = paces[best]
            laid = table.lay(a, b, pace, 1.0 / allA, 1.0 / allB)
            var most = 0.0
            for (k in counts.indices) if (abs(k - best) > FAR && counts[k] > most) most = counts[k]
            rival = most
            val x = DoubleArray(a.size + 1)
            for (i in a.indices) x[i + 1] = x[i] + a[i]
            val y = DoubleArray(b.size + 1)
            for (j in b.indices) y[j + 1] = y[j] + b[j]
            runs = table.runs().map { Run(x[it[0]], y[it[2]], x[it[1]], y[it[3]]) }
            val mid = b.sorted()[b.size / 2]
            val even = b.count { abs(it - mid) <= EVEN * mid }
            trusted = runs.size >= RUNS && laid >= FILL && rival <= CLEAR * laid && 2 * even <= b.size
        }
    }

    /** Inside a run by its own pace, between runs on the line joining them, outside them by the laying's pace. */
    fun second(ch: Double): Double {
        if (runs.isEmpty()) return ch * pace
        val first = runs.first()
        val last = runs.last()
        if (ch <= first.ch0) return first.t0 + (ch - first.ch0) * pace
        if (ch >= last.ch1) return last.t1 + (ch - last.ch1) * pace
        for (k in runs.indices) {
            val r = runs[k]
            if (ch <= r.ch1) return if (r.ch1 > r.ch0) r.t0 + (ch - r.ch0) * (r.t1 - r.t0) / (r.ch1 - r.ch0) else r.t0
            val next = runs[k + 1]
            if (ch < next.ch0) return r.t1 + (ch - r.ch1) * (next.t0 - r.t1) / (next.ch0 - r.ch1)
        }
        return last.t1
    }

    /**
     * The laying at one pace, its table kept between paces. A run within the slack counts its characters and seconds;
     * one within [LOOSE] slacks keeps its edges and counts nothing (a chapter read at its own pace); a length skipped
     * counts against, so only what lies outside the first and last runs is skipped for nothing.
     */
    private class Table(val n: Int, val m: Int) {
        private val w = m + 1
        private val f = DoubleArray((n + 1) * w)
        private val from = IntArray((n + 1) * w)
        private val hit = BooleanArray((n + 1) * w)
        private var top = 0

        /** Lays sections [a] against marks [b] at pace [p]; a character counts [ua], a second [ub]. Returns the count. */
        fun lay(a: DoubleArray, b: DoubleArray, p: Double, ua: Double, ub: Double): Double {
            f.fill(0.0)
            from.fill(-1)
            top = 0
            var most = 0.0
            for (i in 0..n) for (j in 0..m) {
                val at = i * w + j
                val v = f[at]
                if (v > most) {
                    most = v
                    top = at
                }
                if (i < n && f[at + w] < v - a[i] * ua) put(at + w, v - a[i] * ua, at, false)
                if (j < m && f[at + 1] < v - b[j] * ub) put(at + 1, v - b[j] * ub, at, false)
                if (i == n || j == m) continue
                // Sections i to i2 against mark j.
                var sb = b[j]
                var sl = SLACK * sqrt(sb * UNIT)
                var ca = 0.0
                for (i2 in i until n) {
                    ca += a[i2]
                    val sa = ca * p
                    if (sa > sb + LOOSE * sl) break
                    if (sa >= sb - LOOSE * sl) {
                        val count = if (abs(sa - sb) <= sl) v + ca * ua + sb * ub else v
                        val to = (i2 + 1) * w + j + 1
                        if (f[to] < count) put(to, count, at, true)
                    }
                }
                // Section i against marks j to j2.
                val sa = a[i] * p
                if (sa <= 0.0) continue
                for (j2 in j + 1 until m) {
                    sb += b[j2]
                    sl = SLACK * sqrt(sb * UNIT)
                    if (sb > sa + LOOSE * sl) break
                    if (sb >= sa - LOOSE * sl) {
                        val count = if (abs(sa - sb) <= sl) v + a[i] * ua + sb * ub else v
                        val to = (i + 1) * w + j2 + 1
                        if (f[to] < count) put(to, count, at, true)
                    }
                }
            }
            return most
        }

        private fun put(to: Int, count: Double, at: Int, run: Boolean) {
            f[to] = count
            from[to] = at
            hit[to] = run
        }

        /** The last laying's runs, in order: sections it[0] until it[1] against marks it[2] until it[3]. */
        fun runs(): List<IntArray> {
            val out = ArrayList<IntArray>()
            var at = top
            while (from[at] >= 0) {
                val before = from[at]
                if (hit[at]) out.add(intArrayOf(before / w, at / w, before % w, at % w))
                at = before
            }
            return out.reversed()
        }
    }

    private companion object {
        /** Paces tried: the share of the whole's times [STEP] to the power -GRID to GRID (0.67 to 1.49 of it). */
        const val GRID = 40
        const val STEP = 1.01

        /** A run's two lengths may differ by SLACK * sqrt(seconds * UNIT): 80 s in 1,000, 196 s in 6,000. */
        const val SLACK = 0.08
        const val UNIT = 1000.0

        const val LOOSE = 3.0

        /** A rival pace stands more than this many steps from the best. */
        const val FAR = 10

        /**
         * Trusted: laid shares come to FILL, no rival lays more than CLEAR of that, RUNS runs or more, and at most half
         * the marks within EVEN of the median mark's length.
         */
        const val FILL = 1.5
        const val CLEAR = 0.8
        const val RUNS = 3
        const val EVEN = 0.01
    }
}
