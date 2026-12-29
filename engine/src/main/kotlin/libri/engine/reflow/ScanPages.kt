package libri.engine.reflow

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** A page in gray: one byte a pixel (0 black, 255 white), rows from the top. */
class GrayPage(@JvmField val width: Int, @JvmField val height: Int, @JvmField val pixels: ByteArray)

/**
 * A page read from its picture by the platform's text recognizer: its size in points, its lines (their boxes in points,
 * [TextLine.styles] null, or all [TextLine.UNKNOWN] for a line the recognizer was unsure of), and the page in gray.
 * [photo]: a photo or a screenshot, not a scanner's page ([PhotoPages]).
 */
class ScanPage(@JvmField val width: Float, @JvmField val height: Float, @JvmField val lines: List<TextLine>, @JvmField val gray: GrayPage?, @JvmField val photo: Boolean = false)

/** One word of a recognized line: its box in points, and whether the recognizer was sure of it. */
class ScanWord(@JvmField val left: Float, @JvmField val top: Float, @JvmField val right: Float, @JvmField val bottom: Float, @JvmField val text: String, @JvmField val sure: Boolean = true)

/**
 * Scanned pages for reflow. The recognizer gives lines of text; what else is on the page (a drawing, a photograph, a
 * formula it could not read) is found here as ink that no line accounts for, and becomes boxes the layout keeps as
 * pictures, as it does a PDF's figures.
 */
object ScanPages {
    /**
     * One recognized line's words (left to right) as lines of text for the layout: one, or several where wide gaps set
     * its parts apart (a table's cells, a formula and its number, a running head and its page number), as a PDF's own
     * text comes in pieces. A part the recognizer was mostly unsure of is marked unknown, and kept as a picture.
     */
    fun pieces(words: List<ScanWord>, into: MutableList<TextLine>) {
        if (words.isEmpty()) return
        var top = Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        var tall = false
        var tailed = false
        for (w in words) {
            top = minOf(top, w.top); bottom = maxOf(bottom, w.bottom)
            for (c in w.text) { if (c in TAILS) tailed = true; if (c.isUpperCase() || c.isDigit() || c in TALL) tall = true }
        }
        // A line's box is as tall as its letters happen to be: from a tall letter's top (else only the small letters')
        // to a tail's foot (else the baseline). Told from its words, its size and baseline are those of its type.
        val above = if (tall) 0.72f else 0.5f
        val below = if (tailed) 0.22f else 0f
        val size = ((bottom - top) / (above + below)).coerceAtLeast(2f)
        val baseline = bottom - size * below
        var from = 0
        for (i in 1..words.size) {
            if (i < words.size && words[i].left - words[i - 1].right <= size * WORD_GAP) continue
            val text = StringBuilder()
            var unsure = 0
            for (k in from until i) { if (text.isNotEmpty()) text.append(' '); text.append(words[k].text); if (!words[k].sure) unsure++ }
            val t = text.toString()
            val styles = if (unsure * 2 > i - from) ByteArray(t.length) { TextLine.UNKNOWN.toByte() } else null
            into.add(TextLine(words[from].left, baseline - size * 0.75f, words[i - 1].right, baseline + size * 0.25f, baseline, size, t, styles))
            from = i
        }
    }

    fun page(scan: ScanPage): PageText {
        // A photo of something else than words, or nothing read in it: the picture itself, whole.
        if (scan.photo && scan.lines.sumOf { it.text.length } < FEW_LETTERS)
            return PageText(scan.width, scan.height, emptyList(), floatArrayOf(0f, 0f, scan.width, scan.height), byteArrayOf(PageText.IMAGE.toByte()), scan = true)
        // A screenshot's status bar is the phone's, not the page's.
        val from = if (scan.photo) PhotoPages.underStatusBar(scan.width, scan.lines) else 0f
        val lines = sized(if (from > 0f) scan.lines.filter { it.centerY > from } else scan.lines)
        val boxes = scan.gray?.let { figures(scan.width, scan.height, lines, it, scan.photo, from) } ?: FloatArray(0)
        return PageText(scan.width, scan.height, lines, boxes, ByteArray(boxes.size / 4) { kindOf(boxes, it) }, scan = true)
    }

    /**
     * A scan that came with its own text layer: its lines moved onto the picture where the two do not agree, its
     * figures found in the picture.
     */
    fun withFigures(page: PageText, gray: GrayPage): PageText {
        val lines = registered(page, gray)
        val boxes = figures(page.width, page.height, lines, gray)
        return PageText(page.width, page.height, lines, boxes, ByteArray(boxes.size / 4) { kindOf(boxes, it) }, scan = true)
    }

    /**
     * A scan's text layer is not always where its picture is: some files move the picture after the words were placed.
     * The lines are slid, as one, to where the picture's ink best fills them: sideways up to two lines' height, up or
     * down less than half a line (further, one line would fit the next line's ink as well).
     */
    private fun registered(page: PageText, g: GrayPage): List<TextLine> {
        if (page.lines.size < 4 || g.width < 32 || g.height < 32 || g.pixels.size < g.width * g.height) return page.lines
        val dark = threshold(g)
        val kx = g.width / page.width
        val ky = g.height / page.height
        val inkX = FloatArray(g.width)
        val inkY = FloatArray(g.height)
        for (y in 0 until g.height) {
            val row = y * g.width
            for (x in 0 until g.width) if ((g.pixels[row + x].toInt() and 0xFF) < dark) { inkX[x]++; inkY[y]++ }
        }
        val boxX = FloatArray(g.width)
        val boxY = FloatArray(g.height)
        var size = 0f
        for (l in page.lines) {
            size += l.size
            val x0 = (l.left * kx).toInt().coerceIn(0, g.width - 1); val x1 = (l.right * kx).toInt().coerceIn(0, g.width - 1)
            val y0 = (l.top * ky).toInt().coerceIn(0, g.height - 1); val y1 = (l.bottom * ky).toInt().coerceIn(0, g.height - 1)
            for (x in x0..x1) boxX[x] += (y1 - y0 + 1).toFloat()
            for (y in y0..y1) boxY[y] += (x1 - x0 + 1).toFloat()
        }
        size /= page.lines.size
        val dx = slide(inkX, boxX, Math.round(size * 2.4f * kx)) / kx
        val dy = slide(inkY, boxY, Math.round(size * 0.45f * ky)) / ky
        if (Math.abs(dx) < 1.5f && Math.abs(dy) < 1.5f) return page.lines
        return page.lines.map { l ->
            val o = l.objects?.let { o -> FloatArray(o.size) { o[it] + if (it % 2 == 0) dx else dy } }
            TextLine(l.left + dx, l.top + dy, l.right + dx, l.bottom + dy, l.baseline + dy, l.size, l.text, l.styles, o)
        }
    }

    /** How far, in cells, `boxes` must move for the ink to fill them best; 0 unless moving is plainly better than staying. */
    private fun slide(ink: FloatArray, boxes: FloatArray, most: Int): Int {
        var best = 0
        var bestScore = 0.0
        var stay = 0.0
        for (s in -most..most) {
            var score = 0.0
            for (x in ink.indices) { val k = x - s; if (k >= 0 && k < boxes.size) score += ink[x].toDouble() * boxes[k] }
            if (s == 0) stay = score
            if (score > bestScore) { bestScore = score; best = s }
        }
        return if (bestScore > stay * 1.03) best else 0
    }

    /** A thin long box is a rule to the layout; any other is a picture. */
    private fun kindOf(boxes: FloatArray, i: Int): Byte {
        val w = boxes[i * 4 + 2] - boxes[i * 4]
        val h = boxes[i * 4 + 3] - boxes[i * 4 + 1]
        return (if (minOf(w, h) <= 2.4f) PageText.STROKE else PageText.IMAGE).toByte()
    }

    /**
     * A recognizer's line boxes are as tall as the letters in each line happen to be, so two lines of one type come out
     * in two sizes. Each line takes the size most lines near its own have: lines of one type are then of one size.
     */
    private fun sized(lines: List<TextLine>): List<TextLine> {
        if (lines.isEmpty()) return lines
        // Sizes in steps of a twelfth: the commonest step within reach of a line's own is its size.
        val counts = HashMap<Int, Int>()
        fun step(size: Float): Int = Math.round(Math.log(size.toDouble().coerceAtLeast(1.0)) / Math.log(1.08)).toInt()
        for (l in lines) { val k = step(l.size); counts[k] = (counts[k] ?: 0) + l.text.length }
        return lines.map { l ->
            val k = step(l.size)
            var best = k
            for (d in -4..4) if ((counts[k + d] ?: 0) > (counts[best] ?: 0) * 1.5f) best = k + d
            if (best == k) l else {
                val size = Math.pow(1.08, best.toDouble()).toFloat()
                TextLine(l.left, l.baseline - size * 0.75f, l.right, l.baseline + size * 0.25f, l.baseline, size, l.text, l.styles)
            }
        }
    }

    /** Boxes (left, top, right, bottom in points) round the ink no line of text accounts for. */
    private fun figures(width: Float, height: Float, lines: List<TextLine>, g: GrayPage, photo: Boolean = false, from: Float = 0f): FloatArray {
        if (g.width < 32 || g.height < 32 || g.pixels.size < g.width * g.height) return FloatArray(0)
        // A photo's paper is not lit alike all over, and a screenshot's may be dark: ink is told from the paper round it.
        val look = if (photo) PhotoPages.look(width, height, lines, g) else null
        val dark = threshold(g)
        val cell = 4f
        val gw = Math.ceil((width / cell).toDouble()).toInt() + 1
        val gh = Math.ceil((height / cell).toDouble()).toInt() + 1
        val ink = IntArray(gw * gh)
        val all = IntArray(gw * gh)
        val sx = width / g.width
        val sy = height / g.height
        for (y in 0 until g.height) {
            val cy = ((y * sy) / cell).toInt().coerceIn(0, gh - 1)
            val row = y * g.width
            for (x in 0 until g.width) {
                val c = cy * gw + ((x * sx) / cell).toInt().coerceIn(0, gw - 1)
                all[c]++
                if (if (look != null) look.ink[row + x] else (g.pixels[row + x].toInt() and 0xFF) < dark) ink[c]++
            }
        }
        val marked = BooleanArray(gw * gh) { all[it] > 0 && ink[it] >= maxOf(1f, all[it] * INK_SHARE) }
        // What the recognizer read is text: its lines' cells, with a little round them for tails and accents.
        fun unmark(l: TextLine) {
            val pad = l.size * 0.3f
            val x0 = ((l.left - 3f) / cell).toInt().coerceIn(0, gw - 1); val x1 = ((l.right + 3f) / cell).toInt().coerceIn(0, gw - 1)
            val y0 = ((l.top - pad) / cell).toInt().coerceIn(0, gh - 1); val y1 = ((l.bottom + pad) / cell).toInt().coerceIn(0, gh - 1)
            for (y in y0..y1) for (x in x0..x1) marked[y * gw + x] = false
        }
        for (l in lines) if (l.text.length > SHORT) unmark(l)
        val queue = IntArray(gw * gh)
        // A shape in a drawing may be read as a letter (a triangle as an A). It is the drawing's when its strokes go on past
        // it: taken for text, it cut the drawing in two.
        for (l in lines) if (l.text.length <= SHORT && !goesOn(l, marked, gw, gh, cell, queue)) unmark(l)
        // Marked cells that touch are one thing.
        val out = ArrayList<Float>()
        val seen = BooleanArray(gw * gh)
        for (start in marked.indices) {
            if (!marked[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var x0 = gw; var y0 = gh; var x1 = -1; var y1 = -1
            var cells = 0
            var solid = 0f
            while (head < tail) {
                val c = queue[head++]
                val cx = c % gw
                val cy = c / gw
                cells++
                solid += ink[c].toFloat() / all[c]
                if (cx < x0) x0 = cx
                if (cx > x1) x1 = cx
                if (cy < y0) y0 = cy
                if (cy > y1) y1 = cy
                for (dy in -1..1) for (dx in -1..1) {
                    val x = cx + dx
                    val y = cy + dy
                    if (x < 0 || y < 0 || x >= gw || y >= gh) continue
                    val k = y * gw + x
                    if (marked[k] && !seen[k]) { seen[k] = true; queue[tail++] = k }
                }
            }
            val w = (x1 - x0 + 1) * cell
            val h = (y1 - y0 + 1) * cell
            // The dark edge a scanner leaves along a side of the page is not on the page.
            val atEdge = (x0 <= 1 || x1 >= gw - 3) && w < width * 0.06f || (y0 <= 1 || y1 >= gh - 3) && h < height * 0.04f
            if (atEdge) continue
            if (look != null && ((y1 + 1) * cell <= from + cell || PhotoPages.isSurround(x0 * cell, y0 * cell, (x1 + 1) * cell, (y1 + 1) * cell, solid / cells, look.desk, width, height, lines))) continue
            val long = maxOf(w, h)
            val thin = minOf(w, h)
            when {
                // A rule: long and one cell thin. Its true thickness is not known; the layout takes it as a rule.
                thin <= cell && long >= 40f -> if (w > h) { out.add(x0 * cell); out.add(y0 * cell + 1f); out.add((x1 + 1) * cell); out.add(y0 * cell + 2.5f) } else { out.add(x0 * cell + 1f); out.add(y0 * cell); out.add(x0 * cell + 2.5f); out.add((y1 + 1) * cell) }
                // Specks, a stray mark, a letter the recognizer skipped: not worth a picture.
                w < MIN_WIDE || h < MIN_TALL || cells < 6 -> {}
                else -> { out.add(x0 * cell); out.add(y0 * cell); out.add(minOf(width, (x1 + 1) * cell)); out.add(minOf(height, (y1 + 1) * cell)) }
            }
        }
        return out.toFloatArray()
    }

    /** Whether the ink in line `l`'s box goes on well past the box, the other lines' ink being out of `marked`. */
    private fun goesOn(l: TextLine, marked: BooleanArray, gw: Int, gh: Int, cell: Float, queue: IntArray): Boolean {
        val past = maxOf(cell * 2, l.size * 0.35f)
        val seen = BooleanArray(gw * gh)
        var tail = 0
        for (y in (l.top / cell).toInt().coerceIn(0, gh - 1)..(l.bottom / cell).toInt().coerceIn(0, gh - 1))
            for (x in (l.left / cell).toInt().coerceIn(0, gw - 1)..(l.right / cell).toInt().coerceIn(0, gw - 1)) {
                val c = y * gw + x
                if (marked[c]) { seen[c] = true; queue[tail++] = c }
            }
        var head = 0
        while (head < tail) {
            val c = queue[head++]
            val cx = c % gw
            val cy = c / gw
            if (cx * cell < l.left - past || (cx + 1) * cell > l.right + past || cy * cell < l.top - past || (cy + 1) * cell > l.bottom + past) return true
            for (y in maxOf(0, cy - 1)..minOf(gh - 1, cy + 1)) for (x in maxOf(0, cx - 1)..minOf(gw - 1, cx + 1)) {
                val k = y * gw + x
                if (marked[k] && !seen[k]) { seen[k] = true; queue[tail++] = k }
            }
        }
        return false
    }

    /** The gray below which a pixel is ink: between the two humps of the page's grays (Otsu's way), within what paper and print allow. */
    private fun threshold(g: GrayPage): Int {
        val counts = IntArray(256)
        val n = g.width * g.height
        var i = 0
        while (i < n) { counts[g.pixels[i].toInt() and 0xFF]++; i += 3 }
        var total = 0L
        var sum = 0.0
        for (v in 0..255) { total += counts[v]; sum += v.toDouble() * counts[v] }
        var below = 0L
        var sumBelow = 0.0
        var best = 128
        var bestSpread = -1.0
        for (v in 0..255) {
            below += counts[v]
            if (below == 0L) continue
            val above = total - below
            if (above == 0L) break
            sumBelow += v.toDouble() * counts[v]
            val d = sumBelow / below - (sum - sumBelow) / above
            val spread = below.toDouble() * above * d * d
            if (spread > bestSpread) { bestSpread = spread; best = v }
        }
        return best.coerceIn(96, 200)
    }

    // ---- kept between openings ----

    /** A page as bytes for the app's store of made things. */
    fun write(page: PageText): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeInt(MAGIC)
        out.writeFloat(page.width); out.writeFloat(page.height)
        out.writeInt(page.lines.size)
        for (l in page.lines) {
            out.writeFloat(l.left); out.writeFloat(l.top); out.writeFloat(l.right); out.writeFloat(l.bottom); out.writeFloat(l.baseline); out.writeFloat(l.size)
            out.writeUTF(if (l.text.length > 20_000) l.text.substring(0, 20_000) else l.text)
            out.writeBoolean(l.styles != null && l.styles.any { it.toInt() and TextLine.UNKNOWN != 0 })
        }
        out.writeInt(page.boxCount)
        for (v in page.boxes) out.writeFloat(v)
        out.write(page.boxKinds)
        out.flush()
        return bytes.toByteArray()
    }

    /** What [write] wrote; null for bytes that are not it. */
    fun read(bytes: ByteArray): PageText? = try {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        if (input.readInt() != MAGIC) null else {
            val width = input.readFloat()
            val height = input.readFloat()
            val n = input.readInt()
            if (n < 0 || n > 100_000) null else {
                val lines = ArrayList<TextLine>(n)
                repeat(n) {
                    val l = input.readFloat(); val t = input.readFloat(); val r = input.readFloat(); val b = input.readFloat(); val base = input.readFloat(); val size = input.readFloat()
                    val text = input.readUTF()
                    val unsure = input.readBoolean()
                    lines.add(TextLine(l, t, r, b, base, size, text, if (unsure) ByteArray(text.length) { TextLine.UNKNOWN.toByte() } else null))
                }
                val boxes = input.readInt()
                if (boxes < 0 || boxes > 100_000) null else {
                    val places = FloatArray(boxes * 4) { input.readFloat() }
                    val kinds = ByteArray(boxes)
                    input.readFully(kinds)
                    PageText(width, height, lines, places, kinds, scan = true)
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    private const val MAGIC = 0x4C525350 // "LRSP"
    /** Letters and marks that reach under the baseline, and small letters as tall as capitals. */
    private const val TAILS = "gjpqy,;()[]{}/|Q@\u00E7"
    private const val TALL = "bdfhklt()[]{}/|!?'\"\u201C\u201D\u2018\u2019"
    /** Words of one line further apart than this many of its heights are separate pieces. */
    private const val WORD_GAP = 1.5f
    /** A cell is marked when this share of its pixels is ink: a line drawing's strokes count, paper's grain does not. */
    private const val INK_SHARE = 0.04f
    /** A line of this many letters or fewer may be a drawing's shape read as a letter. */
    private const val SHORT = 2
    /** What is left unread must be this wide and tall, in points, to be kept as a picture. */
    private const val MIN_WIDE = 22f
    private const val MIN_TALL = 14f
    /** Under this many letters a photo is no page of text (a sign, a label, specks taken for letters). */
    private const val FEW_LETTERS = 12
}
