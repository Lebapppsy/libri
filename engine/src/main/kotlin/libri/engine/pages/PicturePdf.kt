package libri.engine.pages

import libri.engine.io.ByteSource
import java.io.OutputStream
import java.util.Locale

/**
 * A picture (a photo of a page, a screenshot) as a PDF whose pages are that picture and nothing else, as a scanner makes
 * them: so a picture is read by everything that reads a scanned PDF, and needs no way of its own. The platform decodes
 * the picture and hands over JPEGs; what is worked out here is their places and the file round them.
 */
object PicturePdf {
    /** One page's picture: a baseline or progressive JPEG, gray (1 component) or color (3), and its size in pixels. */
    class Leaf(@JvmField val jpeg: ByteArray, @JvmField val width: Int, @JvmField val height: Int, @JvmField val components: Int = 3)

    /**
     * The size to decode a picture of `width` x `height` at, written into a pair: never larger than it is. A page's worth
     * is kept to [MOST_SIDE] on its long side (what recognizing and looking closer can use); a long screenshot, which is
     * cut into pages, to [MOST_WIDE] across and [MOST_PIXELS] in all.
     */
    fun decodeSize(width: Int, height: Int): Pair<Int, Int> {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val k = if (tall(w, h)) minOf(1.0, MOST_WIDE / w.toDouble(), Math.sqrt(MOST_PIXELS / (w.toDouble() * h)))
            else minOf(1.0, MOST_SIDE / maxOf(w, h).toDouble())
        return Pair(maxOf(1, (w * k).toInt()), maxOf(1, (h * k).toInt()))
    }

    /** Whether a picture is a long screenshot, several screens in one: no phone's own screen is this tall. */
    fun tall(width: Int, height: Int): Boolean = height > width * 2.6f

    /**
     * Where a long screenshot is cut into pages: each page's end, the last being the picture's own. `edges` has for each
     * row of pixels how many times it goes from light to dark or back; a cut is made in the middle of the longest run of
     * quiet rows a page can end in, so between two paragraphs rather than through a line. No page is over `most` rows.
     */
    fun cuts(edges: IntArray, most: Int): IntArray {
        val ends = ArrayList<Int>()
        var from = 0
        while (edges.size - from > most) {
            val first = from + most * 55 / 100
            val last = from + most
            var least = Int.MAX_VALUE
            for (y in first until last) least = minOf(least, edges[y])
            var best = last
            var longest = 0
            var y = first
            while (y < last) {
                if (edges[y] > least + 1) { y++; continue }
                val start = y
                while (y < last && edges[y] <= least + 1) y++
                // Of runs alike, the later: fewer pages.
                if (y - start >= longest) { longest = y - start; best = (start + y + 1) / 2 }
            }
            ends.add(best)
            from = best
        }
        ends.add(edges.size)
        return ends.toIntArray()
    }

    /** How many times a row of `width` colors (0xRRGGBB, from `from`) goes from light to dark or back: what [cuts] is given. */
    fun edges(colors: IntArray, from: Int, width: Int): Int {
        var n = 0
        var before = colors[from] shr 8 and 0xFF
        var x = 3
        // Green alone, every third pixel: enough to tell words from none.
        while (x < width) {
            val v = colors[from + x] shr 8 and 0xFF
            if (Math.abs(v - before) > 24) n++
            before = v
            x += 3
        }
        return n
    }

    /** The PDF of `leaves`, a page each, all to one scale. `out` is not closed. */
    fun write(leaves: List<Leaf>, out: OutputStream) {
        var at = 0L
        val offsets = ArrayList<Long>()
        fun put(bytes: ByteArray) { out.write(bytes); at += bytes.size }
        fun put(s: String) = put(s.toByteArray(Charsets.ISO_8859_1))
        fun start() { offsets.add(at); put("${offsets.size} 0 obj\n") }
        // A point is so many pixels that a page is recognized at the picture's own size, or as near as recognizing goes.
        val long = leaves.maxOf { maxOf(it.width, it.height) }
        val k = minOf(1f / PIXELS_A_POINT, LONG_POINTS / long)
        fun n(v: Float) = String.format(Locale.ROOT, "%.2f", v)
        put(HEAD)
        start(); put("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        start(); put("<< /Type /Pages /Count ${leaves.size} /Kids [${leaves.indices.joinToString(" ") { "${3 + it * 3} 0 R" }}] >>\nendobj\n")
        for ((i, leaf) in leaves.withIndex()) {
            val w = n(leaf.width * k)
            val h = n(leaf.height * k)
            val own = 3 + i * 3
            start(); put("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Resources << /XObject << /Im0 ${own + 2} 0 R >> >> /Contents ${own + 1} 0 R >>\nendobj\n")
            val content = "q $w 0 0 $h 0 0 cm /Im0 Do Q"
            start(); put("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n")
            start(); put("<< /Type /XObject /Subtype /Image /Width ${leaf.width} /Height ${leaf.height} /ColorSpace /Device${if (leaf.components == 1) "Gray" else "RGB"} /BitsPerComponent 8 /Filter /DCTDecode /Length ${leaf.jpeg.size} >>\nstream\n")
            put(leaf.jpeg)
            put("\nendstream\nendobj\n")
        }
        val xref = at
        put("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) put(String.format(Locale.ROOT, "%010d 00000 n \n", o))
        put("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
    }

    /** Whether a PDF is one [write] made: its pages are then read as photos and screenshots are, not as a scanner's. */
    fun isOne(source: ByteSource): Boolean {
        val head = HEAD.toByteArray(Charsets.ISO_8859_1)
        val got = ByteArray(head.size)
        var n = 0
        try {
            while (n < got.size) {
                val r = source.read(n.toLong(), got, n, got.size - n)
                if (r <= 0) return false
                n += r
            }
        } catch (e: java.io.IOException) {
            return false
        }
        return got.contentEquals(head)
    }

    /** No page of a long screenshot is over this many rows: what is recognized at once, at the picture's own size. */
    const val MOST_ROWS = 2400
    private const val HEAD = "%PDF-1.4\n%Libri picture\n"
    private const val PIXELS_A_POINT = 2.4f
    private const val LONG_POINTS = 1000f
    private const val MOST_SIDE = 3200
    private const val MOST_WIDE = 1440
    private const val MOST_PIXELS = 20_000_000.0
}
