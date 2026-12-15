package libri.core.sync

import kotlin.math.abs
/**
 * The places known so far: (characters into the book, seconds into the sound). Stored with the pair.
 * [aim], a pairing's only, is the guess by chapters (Chapters.second), moved to pass through the places known. While
 * every place found stands within the narrow look of the aim's guess for it, no look goes wider: the aim has been right
 * to the minute. [front], with no aim, is the characters of the front matter (SyncFront): with fewer than two places
 * known, the book's body, not the whole, is laid over the sound (TRIAL-guesses.md).
 */
class Known(val chars: Double, val dur: Double, places: List<Place> = emptyList(), var aim: ((Double) -> Double)? = null, val front: Double = 0.0) {
    class Place(val ch: Double, val t: Double)

    var a: List<Place> = sorted(places)

    fun add(ch: Double, t: Double) {
        a = sorted(a.filter { abs(it.t - t) > 5.0 } + Place(ch, t))
    }

    /** Whether the places run in order: each later in the book is later in the sound. */
    fun inOrder(): Boolean = a.zipWithNext().all { (p, q) -> q.t > p.t }

    /** Seconds of sound a character. */
    fun pace(): Double {
        if (a.size >= 2 && a.last().ch > a.first().ch) return (a.last().t - a.first().t) / (a.last().ch - a.first().ch)
        return if (front == 0.0) dur / chars else dur / maxOf(1.0, chars - front)
    }

    fun tOf(ch: Double): Double {
        aim?.let { g -> return g(ch) + if (a.isEmpty()) 0.0 else flat(ch, a.map { it.ch }, a.map { it.t - g(it.ch) }) }
        if (a.isEmpty()) return if (front == 0.0) ch * dur / chars else maxOf(0.0, ch - front) * pace()
        val x0 = a.first().ch
        val xn = a.last().ch
        if (ch <= x0) return a.first().t + (ch - x0) * pace()
        if (ch >= xn) return a.last().t + (ch - xn) * pace()
        return interp(ch, a.map { it.ch }, a.map { it.t })
    }

    fun chOf(t: Double): Double {
        if (a.isEmpty()) return if (front == 0.0) t * chars / dur else front + t / pace()
        val x0 = a.first().t
        val xn = a.last().t
        if (t <= x0) return a.first().ch + (t - x0) / pace()
        if (t >= xn) return a.last().ch + (t - xn) / pace()
        return interp(t, a.map { it.t }, a.map { it.ch })
    }

    fun span(t: Double): Double {
        if (a.isEmpty()) return WIDE
        aim?.let { g -> if (a.all { abs(it.t - g(it.ch)) <= NARROW }) return NARROW }
        return minOf(WIDE, maxOf(NARROW, SHARE * a.minOf { abs(t - it.t) }))
    }

    private companion object {
        fun sorted(p: List<Place>) = p.sortedWith(compareBy<Place> { it.ch }.thenBy { it.t })

        /** numpy's interp: the straight line between the points round x (xs rising). */
        fun interp(x: Double, xs: List<Double>, ys: List<Double>): Double {
            var j = 0
            while (j < xs.size - 2 && xs[j + 1] <= x) j++
            if (x == xs.last()) return ys.last()
            return (ys[j + 1] - ys[j]) / (xs[j + 1] - xs[j]) * (x - xs[j]) + ys[j]
        }

        /** numpy's interp, held flat past the ends; one point is enough. */
        fun flat(x: Double, xs: List<Double>, ys: List<Double>): Double =
            if (x <= xs.first()) ys.first() else if (x >= xs.last()) ys.last() else interp(x, xs, ys)
    }
}
