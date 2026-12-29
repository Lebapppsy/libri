package libri.engine.reflow

/**
 * What a photo or a screenshot of a page needs that a scanner's page does not: a photo is held a little askew, lit from
 * one side and shows the desk round the paper; a screenshot may be light words on a dark page.
 */
object PhotoPages {
    /**
     * How far the picture's lines of text lean, in degrees (above 0: they go down to the right), to be turned back before
     * anything is read; 0 when they are level, when they cannot be told, or past [MOST_LEAN]. Taken from where rows go from
     * light to dark: at the right lean those places stand in rows, sharp between empty ones.
     */
    fun lean(g: GrayPage): Float {
        val w = g.width
        val h = g.height
        if (w < 64 || h < 64 || g.pixels.size < w * h) return 0f
        val step = if (w.toLong() * h > 500_000) 2 else 1
        val xs = IntArray(w * h / step + 1)
        val ys = IntArray(xs.size)
        var n = 0
        for (y in 1 until h) {
            var x = y % step
            while (x < w) {
                val i = y * w + x
                if ((g.pixels[i - w].toInt() and 0xFF) - (g.pixels[i].toInt() and 0xFF) > EDGE) { xs[n] = x; ys[n] = y; n++ }
                x += step
            }
        }
        if (n < 400) return 0f
        val reach = (w * Math.tan(Math.toRadians(MOST_LEAN + 1.0))).toInt() + 2
        val rows = IntArray(h + reach * 2)
        fun sharp(degrees: Double): Double {
            java.util.Arrays.fill(rows, 0)
            val t = Math.tan(Math.toRadians(degrees))
            for (i in 0 until n) rows[(ys[i] - xs[i] * t).toInt() + reach]++
            var sum = 0.0
            for (r in rows) sum += r.toDouble() * r
            return sum
        }
        val level = sharp(0.0)
        var best = 0.0
        var most = level
        var a = -MOST_LEAN
        while (a <= MOST_LEAN) { val s = sharp(a); if (s > most) { most = s; best = a }; a += 0.5 }
        val near = best
        a = near - 0.4
        while (a <= near + 0.41) { val s = sharp(a); if (s > most) { most = s; best = a }; a += 0.1 }
        return if (Math.abs(best) < LEAST_LEAN || Math.abs(best) >= MOST_LEAN || most < level * SURE) 0f else best.toFloat()
    }

    /** What a photo's grays say: which pixels are ink (one for each), and whether a desk shows round the paper. */
    class Seen(@JvmField val ink: BooleanArray, @JvmField val desk: Boolean)

    /**
     * Which pixels are ink. Where the paper is one gray under all the `lines` (a screenshot), ink is what is not of that
     * gray, a picture's smooth sky included. Where it is lit unevenly, ink is darker than the paper round it (or, on a dark
     * page, told from what lies round the letters, lighter).
     */
    fun look(width: Float, height: Float, lines: List<TextLine>, g: GrayPage): Seen {
        val w = g.width
        val h = g.height
        val gray = IntArray(w * h) { g.pixels[it].toInt() and 0xFF }
        // The paper under each line: the gray most of the line's box has.
        val under = ArrayList<Int>(lines.size)
        val counts = IntArray(32)
        for (l in lines) {
            java.util.Arrays.fill(counts, 0)
            val x0 = (l.left * w / width).toInt().coerceIn(0, w - 1); val x1 = (l.right * w / width).toInt().coerceIn(0, w - 1)
            val y0 = (l.top * h / height).toInt().coerceIn(0, h - 1); val y1 = (l.bottom * h / height).toInt().coerceIn(0, h - 1)
            for (y in y0..y1) for (x in x0..x1) counts[gray[y * w + x] shr 3]++
            var most = 0
            for (k in 1 until 32) if (counts[k] > counts[most]) most = k
            under.add(most * 8 + 4)
        }
        under.sort()
        val paper = if (under.isEmpty()) 255 else under[under.size / 2]
        // The picture's sides: a desk shows along two or more of them, and is not of the paper's gray.
        fun away(n: Int, at: (Int) -> Int): Boolean { var c = 0; for (i in 0 until n) if (Math.abs(gray[at(i)] - paper) > OTHER) c++; return c * 10 > n * 6 }
        var sides = 0
        if (away(w) { 2 * w + it }) sides++
        if (away(w) { (h - 3) * w + it }) sides++
        if (away(h) { it * w + 2 }) sides++
        if (away(h) { it * w + w - 3 }) sides++
        val even = under.isNotEmpty() && under[under.size * 9 / 10] - under[under.size / 10] <= EVEN
        val ink = if (even) BooleanArray(w * h) { Math.abs(gray[it] - paper) > OTHER } else {
            if (paper < 110) for (i in gray.indices) gray[i] = 255 - gray[i]
            unevenInk(w, h, gray)
        }
        return Seen(ink, sides >= 2)
    }

    private fun unevenInk(w: Int, h: Int, gray: IntArray): BooleanArray {
        // The paper's gray, a tile at a time: the light end of what is in it, then the lightest of the tiles round it.
        val tw = (w + TILE - 1) / TILE
        val th = (h + TILE - 1) / TILE
        val light = IntArray(tw * th)
        val counts = IntArray(256)
        for (ty in 0 until th) for (tx in 0 until tw) {
            java.util.Arrays.fill(counts, 0)
            var n = 0
            for (y in ty * TILE until minOf(h, (ty + 1) * TILE)) for (x in tx * TILE until minOf(w, (tx + 1) * TILE)) { counts[gray[y * w + x]]++; n++ }
            var left = n / 5
            var v = 255
            while (v > 0 && left - counts[v] >= 0) { left -= counts[v]; v-- }
            light[ty * tw + tx] = v
        }
        val paper = IntArray(tw * th) { t ->
            var most = 0
            for (dy in -NEAR..NEAR) for (dx in -NEAR..NEAR) {
                val x = t % tw + dx
                val y = t / tw + dy
                if (x in 0 until tw && y in 0 until th) most = maxOf(most, light[y * tw + x])
            }
            most
        }
        return BooleanArray(w * h) { gray[it] < paper[(it / w / TILE) * tw + (it % w) / TILE] * INK - 8 }
    }

    /**
     * Where a screenshot's own page begins, in points: under the phone's status bar, known by its clock at the very top;
     * 0 when there is none.
     */
    fun underStatusBar(width: Float, lines: List<TextLine>): Float {
        val clock = lines.firstOrNull { it.bottom < width * 0.13f && CLOCK.containsMatchIn(it.text) } ?: return 0f
        // Something else above it: no status bar.
        if (lines.any { it.bottom < clock.top }) return 0f
        return clock.bottom + clock.size * 0.5f
    }

    /**
     * Whether a thing found on a photo is the desk's edge round the paper, or a shadow's: it goes round most of the page's
     * words and is solid where it is (a table's rules are thin). `solid` is how much of its own cells is ink. Or it is at the
     * picture's very edge with all the words to one side of it: at the left or right always, at the top or foot where the
     * [Seen.desk] shows on other sides too (alone it may be an article's own picture).
     */
    fun isSurround(left: Float, top: Float, right: Float, bottom: Float, solid: Float, desk: Boolean, width: Float, height: Float, lines: List<TextLine>): Boolean {
        if (lines.isEmpty()) return false
        var inside = 0
        var all = 0
        var first = Float.MAX_VALUE
        var last = 0f
        var over = Float.MAX_VALUE
        var foot = 0f
        for (l in lines) {
            val n = l.text.length
            all += n
            if (l.centerX > left && l.centerX < right && l.centerY > top && l.centerY < bottom) inside += n
            first = minOf(first, l.left); last = maxOf(last, l.right)
            over = minOf(over, l.top); foot = maxOf(foot, l.bottom)
        }
        if (inside * 2 > all && solid > 0.45f) return true
        if (desk && (top <= 8f && bottom <= over + 4f || bottom >= height - 8f && top >= foot - 4f)) return true
        return left <= 8f && right <= first + 4f || right >= width - 8f && left >= last - 4f
    }

    private const val MOST_LEAN = 12.0
    private const val LEAST_LEAN = 0.35
    /** The rows must be this much sharper turned than level: a photo with no text in it is left as it was taken. */
    private const val SURE = 1.15
    private const val EDGE = 24
    private const val TILE = 12
    private const val NEAR = 2
    /** Ink is under this share of its paper's gray. */
    private const val INK = 0.74f
    /** Further than this from the paper's gray is something else; papers this near each other are one, evenly lit. */
    private const val OTHER = 40
    private const val EVEN = 24
    private val CLOCK = Regex("^\\D{0,3}\\d{1,2}[:.]\\d{2}\\b")
}
