package libri.engine.reflow

/*
 * A page read for reflow: which of its lines are prose and in what order they are read, and which parts are kept as
 * pictures of the page (figures, tables, formulas: anything whose meaning is in where its pieces stand).
 *
 * The rule throughout: text is reflowed only when it is plainly prose. Whatever is in doubt is kept as a picture, where
 * nothing can be garbled.
 *
 * The steps, each a function below:
 *   1. marks     boxes that are not text become figure regions, rules, or nothing (a tint behind text)
 *   2. order     white strips between columns cut the page into leaves, each read top to bottom
 *   3. rows      a leaf's lines on one band are a row; a row is prose, a heading, or not text to reflow
 *   4. blocks    prose rows become paragraphs; the rest, with the figures between them, become crops
 */

/**
 * The size of a document's body type and the usual distance between its baselines, in points; the largest size it sets
 * text in (`text`, the body's unless a larger one carries text too): what is a heading by its size is larger than that;
 * and how wide its lines of text run (`measure`, a column's width; 0 when not known): a line much shorter fills no column.
 */
class ReflowStats(@JvmField val body: Float, @JvmField val pitch: Float, @JvmField val text: Float = body, @JvmField val measure: Float = 0f)

/** One piece of a page in reading order: a paragraph of some kind, or a part of the page kept as a picture. */
class Block(@JvmField var kind: Int, @JvmField val page: Int) {
    @JvmField var left = 0f
    @JvmField var top = 0f
    @JvmField var right = 0f
    @JvmField var bottom = 0f

    /** Text blocks: the words, hyphens at line ends taken out, and each character's look ([TextLine.BOLD]…). */
    @JvmField var text = ""
    @JvmField var styles = ByteArray(0)
    /** Where each [TextLine.OBJECT] of the text stands on the page: four numbers each, in the text's order. */
    @JvmField var objects = FloatArray(0)
    /** A heading's level, 1 to 3. */
    @JvmField var level = 0
    /** The size of its type, in points. */
    @JvmField var size = 0f
    /** Set in type smaller than the body's. */
    @JvmField var small = false
    @JvmField var centered = false

    /**
     * Crops: what it is, and how wide it is in ems of the body type. Shown that wide in ems of the reader's type (and
     * never wider than the page), a formula's letters come out the size of the text round it.
     */
    @JvmField var cropKind = OTHER
    @JvmField var ems = 20f
    /** A formula's number, when it had one at the column's edge: left out of the picture and set under it, so the formula itself can be shown large. */
    @JvmField var number = ""

    /** Paragraphs: whether the first line starts at the column's edge, and whether the last line reaches the other. */
    @JvmField var opensFlush = false
    @JvmField var endsFull = false
    /** Whether the last line ended in a hyphen that was taken out, the word going on in the next block. */
    @JvmField var endsHyphen = false
    /** The paragraph right over it in its column that its lines were told apart from: it does not go on from that one. */
    @JvmField var cutFrom: Block? = null
    /** The leaf (column) of the page it came from, in reading order. */
    @JvmField var leaf = 0

    companion object {
        const val PARA = 0
        const val HEADING = 1
        const val CROP = 2
        const val CAPTION = 3
        const val FOOTNOTE = 4

        const val FIGURE = 0
        const val TABLE = 1
        const val FORMULA = 2
        const val OTHER = 3
    }
}

/** What the desk draws over a page to show how it was read: boxes with a label each. */
class LayoutDebug {
    @JvmField val boxes = ArrayList<FloatArray>()
    @JvmField val labels = ArrayList<String>()
    fun add(label: String, l: Float, t: Float, r: Float, b: Float) { labels.add(label); boxes.add(floatArrayOf(l, t, r, b)) }
}

object PageLayout {
    /** The body size and line pitch of the pages given: the size most characters are set in, and the commonest step between its lines. */
    fun stats(pages: List<PageText>): ReflowStats {
        val bySize = HashMap<Int, Int>()
        for (p in pages) for (l in p.lines) { val k = Math.round(l.size * 4f); bySize[k] = (bySize[k] ?: 0) + l.text.length }
        val body = (bySize.maxByOrNull { it.value }?.key ?: 40) / 4f
        val steps = HashMap<Int, Int>()
        for (p in pages) {
            val lines = p.lines.filter { Math.abs(it.size - body) <= body * 0.06f }.sortedBy { it.baseline }
            for (i in lines.indices) {
                // The nearest line below that stands under this one.
                var best = Float.MAX_VALUE
                for (j in i + 1 until minOf(lines.size, i + 12)) {
                    val d = lines[j].baseline - lines[i].baseline
                    if (d < body * 0.7f) continue
                    if (d > body * 3f) break
                    if (lines[j].left < lines[i].right && lines[j].right > lines[i].left) { best = d; break }
                }
                if (best < Float.MAX_VALUE) { val k = Math.round(best * 4f); steps[k] = (steps[k] ?: 0) + 1 }
            }
        }
        val pitch = (steps.maxByOrNull { it.value }?.key ?: Math.round(body * 4.8f)) / 4f
        val size = body.coerceIn(4f, 40f)
        val text = textSize(pages, bySize, body).coerceIn(size, 40f)
        // How wide text's lines run: most are full, so the width four in five are no wider than.
        val widths = ArrayList<Float>()
        for (p in pages) for (l in p.lines) if (l.size >= body * (1f - SAME_SIZE) && l.size <= text * (1f + SAME_SIZE) && l.text.length >= 12) widths.add(l.right - l.left)
        widths.sort()
        val measure = if (widths.size >= 12) widths[widths.size * 4 / 5] else 0f
        return ReflowStats(size, pitch.coerceIn(body * 0.9f, body * 2.6f), text, measure)
    }

    /**
     * The largest size the pages set text in. A book may tell its story in one size and set what is said in another,
     * smaller and the commoner of the two: the telling is no heading for being the larger. A size is text's when a good
     * share of the letters are in it and its lines stand one under another, as a paragraph's do and a heading's do not.
     * (A recognized line's size is its box's height, no type's: those are left out.)
     */
    private fun textSize(pages: List<PageText>, bySize: Map<Int, Int>, body: Float): Float {
        var all = 0
        for (v in bySize.values) all += v
        for (k in bySize.keys.sortedDescending()) {
            val size = k / 4f
            if (size <= body * (1f + SAME_SIZE)) break
            var chars = 0
            var lines = 0
            var inner = 0
            for (p in pages) {
                val alike = p.lines.filter { it.styles != null && Math.abs(it.size - size) <= size * SAME_SIZE }
                for (l in alike) {
                    chars += l.text.length
                    lines++
                    var above = false
                    var below = false
                    for (o in alike) {
                        if (o === l || o.left >= l.right || o.right <= l.left) continue
                        val d = o.baseline - l.baseline
                        if (d > size * 0.7f && d < size * STACKED) below = true else if (-d > size * 0.7f && -d < size * STACKED) above = true
                    }
                    if (above && below) inner++
                }
            }
            if (chars < all * TEXT_SHARE || lines < TEXT_LINES || inner < lines * TEXT_INNER) continue
            // The commonest size among those alike.
            var best = k
            for ((o, n) in bySize) if (Math.abs(o - k) <= k * SAME_SIZE && n > (bySize[best] ?: 0)) best = o
            return best / 4f
        }
        return body
    }

    /**
     * The words in the head and foot of a page with their digits made alike: what several pages share there is a running
     * head or foot. The caller counts them over neighboring pages and hands [analyze] the ones met more than once.
     */
    fun edges(page: PageText): List<String> {
        val out = ArrayList<String>()
        for (l in edgeLines(page)) out.add(edgeKey(l.text))
        return out
    }

    /**
     * The lines that may be a running head or foot: those in the page's top and bottom shares, and the page's first and
     * last line wherever they stand (a page with wide margins has its number well inside).
     */
    private fun edgeLines(page: PageText): List<TextLine> {
        if (page.lines.isEmpty()) return emptyList()
        var first = page.lines[0]
        var last = page.lines[0]
        for (l in page.lines) { if (l.baseline < first.baseline) first = l; if (l.baseline > last.baseline) last = l }
        // The first and last line count only when they stand apart from the text: two lines' height from the next line.
        var underFirst = Float.MAX_VALUE
        var overLast = Float.MAX_VALUE
        for (l in page.lines) {
            if (l.baseline - first.baseline > first.size * 0.5f) underFirst = minOf(underFirst, l.baseline - first.baseline)
            if (last.baseline - l.baseline > last.size * 0.5f) overLast = minOf(overLast, last.baseline - l.baseline)
        }
        val out = ArrayList<TextLine>()
        for (l in page.lines) {
            if (l.text.length >= EDGE_CHARS) continue
            val zone = l.bottom < page.height * EDGE || l.top > page.height * (1f - EDGE)
            val end = (underFirst >= first.size * 2f && Math.abs(l.baseline - first.baseline) < l.size * 0.5f) ||
                (overLast >= last.size * 2f && Math.abs(l.baseline - last.baseline) < l.size * 0.5f)
            if (zone || end) out.add(l)
        }
        return out
    }

    private fun edgeKey(text: String): String {
        val sb = StringBuilder()
        for (c in text) if (c.isDigit()) { if (sb.isEmpty() || sb[sb.length - 1] != '#') sb.append('#') } else if (!c.isWhitespace()) sb.append(c.lowercaseChar())
        return sb.toString()
    }

    /**
     * Page `index` in reading order. `furniture` are the [edges] met on other pages too; `vocabulary` the words of the
     * pages beside it ([addWords]), which with its own tell a compound's hyphen from a line break's; `debug`, when given,
     * is filled.
     */
    fun analyze(page: PageText, index: Int, stats: ReflowStats, furniture: Set<String> = emptySet(), vocabulary: Set<String> = emptySet(), debug: LayoutDebug? = null): List<Block> =
        Analysis(page, index, stats, furniture, vocabulary, debug).run()

    /**
     * The words of a line (runs of letters, in small letters), but not half a word cut at the line's end, and not the
     * line's first: that may be the other half of a word cut at the end of the line before ("ing", "tion"), and a word
     * that is one is met inside a line somewhere too.
     */
    fun addWords(text: String, into: MutableSet<String>) {
        var i = 0
        val n = text.length
        var first = true
        while (i < n) {
            if (!Character.isLetter(text[i])) { i++; continue }
            var j = i
            while (j < n && Character.isLetter(text[j])) j++
            val half = j == n - 1 && (text[j] == '-' || text[j] == '\u2010')
            if (j - i >= 3 && !half && !first) into.add(text.substring(i, j).lowercase())
            first = false
            i = j
        }
    }

    // ---- measures, in ems of the body size unless said ----

    /** The top and bottom shares of a page where running heads, feet and page numbers stand. */
    private const val EDGE = 0.085f
    private const val EDGE_CHARS = 90
    /** A box this thin (points) and at least [RULE_LONG] long is a rule. */
    private const val RULE_THICK = 2.4f
    private const val RULE_LONG = 14f
    /** The grid marks are gathered on, in points, and how many empty cells two marks may have between them and be one figure. */
    private const val CELL = 4f
    private const val REACH = 2
    /** The grid white strips are looked for on, in points; a strip is at least [STRIP_CELLS] wide. */
    private const val FINE = 2f
    private const val STRIP_CELLS = 3
    /** A gap this wide between two pieces of a row sets them apart as cells, not words. */
    private const val CELL_GAP = 1.6f

    /** Rows that are not prose, this near each other (in line pitches), are kept as one picture. */
    private const val CROP_JOIN = 1.8f
    /** A figure's label is no longer than this. */
    private const val LABEL_CHARS = 48
    /** A paragraph's last line fills its column only in a column this share of the text's measure wide. */
    private const val FULL_SHARE = 0.6f
    /** Sizes this near each other (a share of the size) are one size. */
    private const val SAME_SIZE = 0.06f
    /** A line this near under another (in its size) stands under it as a paragraph's next line does. */
    private const val STACKED = 1.8f
    /** A size is text's with this share of the letters looked at, this many lines, and this share of them between two others. */
    private const val TEXT_SHARE = 0.12f
    private const val TEXT_LINES = 8
    private const val TEXT_INNER = 0.3f
    /**
     * A heading is no more than [HEAD_RUN] lines one under another (and under [HEAD_CHARS] letters when it is that many),
     * and a column has fewer than [HEAD_ROWS] lines of headings of one size.
     */
    private const val HEAD_RUN = 4
    private const val HEAD_CHARS = 300
    private const val HEAD_ROWS = 8
    /** A block taken into another, to be dropped. */
    private const val GONE = -1

    private const val PROSE = 0
    private const val HEAD = 1
    private const val MATH = 2
    private const val TAB = 3
    private const val ODD = 4

    private val CAPTION = Regex("^(Fig(ure|\\.)?|Table|Tab\\.|Algorithm|Listing|Scheme|Chart|Plate|Exhibit|Box|Figura|Tabla|Abbildung|Abb\\.|Tabelle|Tableau)\\s*\\.?\\s*(\\d+|[IVXLC]+\\b|[A-Z]\\.?\\d+)", RegexOption.IGNORE_CASE)
    private val TABLE_WORD = Regex("^(Table|Tab\\.|Tabla|Tabelle|Tableau)", RegexOption.IGNORE_CASE)
    private val EQ_NUMBER = Regex("^[\\[(]?\\s*(\\d{1,3}|[A-Z])([.\\-]\\d{1,3}){0,2}[a-z]?\\s*[\\])]$")
    private val PAGE_NUMBER = Regex("^[\\W_]*(page\\s*)?(\\d{1,4}|[ivxlc]{1,7})([\\s/]*(of|/)\\s*\\d{1,4})?[\\W_]*$", RegexOption.IGNORE_CASE)
    private val SECTION_NUMBER = Regex("^((\\d{1,2}|[IVX]{1,4}|[A-Z])(\\.\\d{1,2}){0,3}\\.?)\\s+\\p{Lu}")
    /** A line that ends as an index's entry does: a comma and a page's number, or the last of several. */
    private val INDEX_END = Regex(",\\s*\\d{1,4}([\u2013-]\\d{1,4})?n?[.,;]?\\s*$")
    /** A line's first word with a number after it: "Chapter 12", "Part IV". */
    private val COUNTED = Regex("^\\s*(\\p{Lu}\\p{L}{2,})\\s+(\\d{1,3}|[IVXLC]{1,6})\\b")
    private val LIST_MARK = Regex("^(\\[\\w{1,12}\\]|\\(?\\d{1,3}[.)]|\\(?[a-zA-Z][.)]|[\\u2022\\u2023\\u25E6\\u2043\\u2219\\u25AA\\u25CF\\u25CB\\u2013\\u2014*\\u00B7-])\\s")

    /** A figure or table region: its box and the lines it holds. */
    private class Region(val kind: Int, var left: Float, var top: Float, var right: Float, var bottom: Float)

    /** Something a leaf holds: a line of text or a region. */
    private class Item(val line: TextLine?, val region: Region?) {
        val left: Float get() = line?.left ?: region!!.left
        val top: Float get() = line?.top ?: region!!.top
        val right: Float get() = line?.right ?: region!!.right
        val bottom: Float get() = line?.bottom ?: region!!.bottom
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
    }

    /** A leaf's lines on one band. */
    private class Row {
        val pieces = ArrayList<TextLine>()
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        var baseline = 0f
        var size = 0f
        var text = ""
        var styles = ByteArray(0)
        var objects = FloatArray(0)
        /** Gaps between its pieces wide enough to be cells'. */
        var cells = 0
        var kind = PROSE
        var level = 0
        /** A heading for its size alone. */
        var bySize = false
        /** Set aside only for having few letters or none ("2007)."). */
        var fewLetters = false
        var centered = false
        /** Ends with an equation's number at the column's right edge: the number, and where the row ends without it. */
        var numbered = false
        var number = ""
        var bodyRight = 0f
        /** Set aside only for being in fixed-width type: code, unless it is the end of a paragraph. */
        var code = false
    }

    private class Analysis(val page: PageText, val index: Int, val stats: ReflowStats, val furniture: Set<String>, val vocabulary: Set<String>, val debug: LayoutDebug?) {
        val em = stats.body
        /** The size a heading is larger than. */
        val head = stats.text
        val lines = page.lines
        val regions = ArrayList<Region>()
        /** Lines a region holds are its own: not read as text. */
        val held = BooleanArray(lines.size)
        /** Horizontal rules that stand alone (left, y, right each): a footnote's rule is one. */
        val loneRules = ArrayList<FloatArray>()
        /** Small marks that are no figure by themselves (a fraction's bar, a root's roof): they join the row they touch. */
        val specks = ArrayList<FloatArray>()
        val out = ArrayList<Block>()

        fun run(): List<Block> {
            marks()
            val items = ArrayList<Item>()
            for ((i, l) in lines.withIndex()) if (!held[i] && !isFurniture(l)) items.add(Item(l, null))
            for (r in regions) if (!furnished(r)) items.add(Item(null, r))
            val leaves = ArrayList<List<Item>>()
            order(items, 0, leaves)
            for ((n, leaf) in leaves.withIndex()) leaf(leaf, n)
            labels()
            captions()
            // The book's first page: its largest heading, in its upper half, is the title.
            if (index == 0) out.filter { it.kind == Block.HEADING && it.top < page.height * 0.5f }.maxByOrNull { it.size }?.let { if (it.size >= em * 1.15f) it.level = 1 }
            return out
        }

        private val edgeSet: Set<TextLine> by lazy { edgeLines(page).toHashSet() }

        /** The baselines of the page numbers at the page's head and foot. */
        private val numberLines: List<Float> by lazy { edgeSet.filter { PAGE_NUMBER.matches(it.text.trim()) }.map { it.baseline } }

        /** A page number, what stands on its line apart from it (the running head), or a line the neighboring pages have too, at the page's head or foot. */
        private fun isFurniture(l: TextLine): Boolean {
            if (l !in edgeSet) return false
            if (PAGE_NUMBER.matches(l.text.trim())) return true
            if (numberLines.any { Math.abs(it - l.baseline) < l.size * 0.5f }) return true
            return edgeKey(l.text) in furniture
        }

        /**
         * A running head or foot in a frame or beside a mark (a boxed "To appear in...", a journal's emblem by its name):
         * a low region at the page's head or foot whose every line is one the neighboring pages have too.
         */
        private fun furnished(r: Region): Boolean {
            if (r.bottom - r.top > em * 4f) return false
            var own = 0
            for (l in lines) {
                if (l.centerX <= r.left - 1f || l.centerX >= r.right + 1f || l.centerY <= r.top - 1f || l.centerY >= r.bottom + 1f) continue
                if (!isFurniture(l)) return false
                own++
            }
            return own > 0
        }

        // ---- 1. marks ----

        fun marks() {
            val n = page.boxCount
            if (n == 0) return
            val b = page.boxes
            val gw = Math.ceil((page.width / CELL).toDouble()).toInt() + 1
            val gh = Math.ceil((page.height / CELL).toDouble()).toInt() + 1
            // Each cell: 1 where something that is not a rule marks it, 2 where a rule does.
            val cells = ByteArray(gw * gh)
            val rule = BooleanArray(n)
            val dropped = BooleanArray(n)
            val pageArea = page.width * page.height
            for (i in 0 until n) {
                val l = b[i * 4]; val t = b[i * 4 + 1]; val r = b[i * 4 + 2]; val bt = b[i * 4 + 3]
                val w = r - l
                val h = bt - t
                val kind = page.boxKinds[i].toInt()
                // The page's own picture (a scan) is the page, not a figure on it.
                if (kind == PageText.IMAGE && w * h >= pageArea * 0.7f) { dropped[i] = true; continue }
                // (A rule may be drawn as a picture one dot high: old converters do so.)
                if (kind != PageText.TURNED && minOf(w, h) <= RULE_THICK && maxOf(w, h) >= RULE_LONG) rule[i] = true
                // A tint behind text (a highlight, a shaded box of prose) is not a figure: the text over it is read.
                else if (kind == PageText.FILL && w >= 20f && h >= em * 0.8f && textShare(l, t, r, bt) >= 0.3f) { dropped[i] = true; continue }
                val x0 = (l / CELL).toInt().coerceIn(0, gw - 1); val x1 = (r / CELL).toInt().coerceIn(0, gw - 1)
                val y0 = (t / CELL).toInt().coerceIn(0, gh - 1); val y1 = (bt / CELL).toInt().coerceIn(0, gh - 1)
                val v = if (rule[i]) 2 else 1
                for (y in y0..y1) for (x in x0..x1) cells[y * gw + x] = (cells[y * gw + x].toInt() or v).toByte()
            }
            // Marks that touch, or nearly, are one thing.
            val label = IntArray(gw * gh)
            var count = 0
            val queue = IntArray(gw * gh)
            for (start in cells.indices) {
                if (cells[start].toInt() == 0 || label[start] != 0) continue
                count++
                var head = 0
                var tail = 0
                queue[tail++] = start
                label[start] = count
                while (head < tail) {
                    val c = queue[head++]
                    val cx = c % gw
                    val cy = c / gw
                    for (dy in -REACH..REACH) for (dx in -REACH..REACH) {
                        val x = cx + dx
                        val y = cy + dy
                        if (x < 0 || y < 0 || x >= gw || y >= gh) continue
                        val k = y * gw + x
                        if (cells[k].toInt() != 0 && label[k] == 0) { label[k] = count; queue[tail++] = k }
                    }
                }
            }
            // Each thing's box from the boxes in it, and what it is made of.
            val box = Array(count + 1) { floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE) }
            val plain = IntArray(count + 1)
            val rules = IntArray(count + 1)
            val turned = IntArray(count + 1)
            val picture = FloatArray(count + 1)
            val of = IntArray(n)
            for (i in 0 until n) {
                if (dropped[i]) continue
                val l = b[i * 4]; val t = b[i * 4 + 1]; val r = b[i * 4 + 2]; val bt = b[i * 4 + 3]
                val k = label[(((t + bt) / 2f) / CELL).toInt().coerceIn(0, gh - 1) * gw + (((l + r) / 2f) / CELL).toInt().coerceIn(0, gw - 1)]
                of[i] = k
                if (k == 0) continue
                val bx = box[k]
                if (l < bx[0]) bx[0] = l
                if (t < bx[1]) bx[1] = t
                if (r > bx[2]) bx[2] = r
                if (bt > bx[3]) bx[3] = bt
                when {
                    rule[i] -> rules[k]++
                    page.boxKinds[i].toInt() == PageText.TURNED -> turned[k]++
                    else -> { plain[k]++; if (page.boxKinds[i].toInt() == PageText.IMAGE) picture[k] += (r - l) * (bt - t) }
                }
            }
            for (k in 1..count) {
                val bx = box[k]
                if (bx[2] < bx[0]) continue
                val w = bx[2] - bx[0]
                val h = bx[3] - bx[1]
                // Turned text alone is a stamp in the margin.
                if (plain[k] == 0 && rules[k] == 0) continue
                if (plain[k] == 0) {
                    // Rules alone. One horizontal rule is a separator (or a footnote's rule); several that touch are a frame or a grid.
                    if (rules[k] == 1) { if (w > h) loneRules.add(floatArrayOf(bx[0], (bx[1] + bx[3]) / 2f, bx[2])); continue }
                    // A frame round most of the page is decoration.
                    if (w * h > pageArea * 0.35f) continue
                    if (h < em * 1.5f || w < em * 3f) { if (w > h) loneRules.add(floatArrayOf(bx[0], (bx[1] + bx[3]) / 2f, bx[2])); continue }
                    regions.add(Region(Block.TABLE, bx[0], bx[1], bx[2], bx[3]))
                    continue
                }
                if ((w < em * 1.8f && h < em * 1.8f) || h < em * 0.9f) { specks.add(bx); continue }
                // A frame round a great part of the page's text is its border, not a figure.
                if (picture[k] < w * h * 0.5f && w * h > pageArea * 0.3f && textShare(bx[0], bx[1], bx[2], bx[3]) > 0.3f) continue
                regions.add(Region(Block.FIGURE, bx[0], bx[1], bx[2], bx[3]))
            }
            ruledTables()
            // Regions that overlap are one; then each takes the lines inside it.
            var merged = true
            while (merged) {
                merged = false
                outer@ for (i in regions.indices) for (j in i + 1 until regions.size) {
                    val a = regions[i]
                    val c = regions[j]
                    if (a.left < c.right + 2f && c.left < a.right + 2f && a.top < c.bottom + 2f && c.top < a.bottom + 2f) {
                        regions[i] = Region(if (a.kind == Block.FIGURE || c.kind == Block.FIGURE) Block.FIGURE else Block.TABLE, minOf(a.left, c.left), minOf(a.top, c.top), maxOf(a.right, c.right), maxOf(a.bottom, c.bottom))
                        regions.removeAt(j)
                        merged = true
                        break@outer
                    }
                }
            }
            for ((i, l) in lines.withIndex()) for (r in regions) {
                if (l.centerX > r.left - 1f && l.centerX < r.right + 1f && l.centerY > r.top - 1f && l.centerY < r.bottom + 1f) { held[i] = true; break }
            }
            if (debug != null) {
                for (r in regions) debug.add(if (r.kind == Block.FIGURE) "region:figure" else "region:table", r.left, r.top, r.right, r.bottom)
                for (r in loneRules) debug.add("rule", r[0], r[1] - 1f, r[2], r[1] + 1f)
                for (s in specks) debug.add("speck", s[0], s[1], s[2], s[3])
            }
        }

        /** How much of a box the lines centered in it cover. */
        private fun textShare(l: Float, t: Float, r: Float, b: Float): Float {
            var covered = 0f
            for (line in lines) if (line.centerX > l && line.centerX < r && line.centerY > t && line.centerY < b) covered += line.width * line.height
            return covered / maxOf(1f, (r - l) * (b - t))
        }

        /**
         * Tables drawn with a rule above, one under the header and one below (and no sides): lone rules of one width, one
         * under the other, with rows of cells between them, are one table from the first to the last.
         */
        private fun ruledTables() {
            if (loneRules.size < 2) return
            val sorted = loneRules.sortedBy { it[1] }
            val used = HashSet<FloatArray>()
            for (i in sorted.indices) {
                val first = sorted[i]
                if (first in used) continue
                val group = arrayListOf(first)
                for (j in i + 1 until sorted.size) {
                    val next = sorted[j]
                    val last = group[group.size - 1]
                    val alike = Math.abs(next[0] - first[0]) < 6f && Math.abs(next[2] - first[2]) < 6f
                    // A shorter rule inside the table's width (under a group of columns) belongs too.
                    val inside = next[0] > first[0] - 2f && next[2] < first[2] + 2f
                    if (!alike && !inside) continue
                    if (next[1] - last[1] > page.height * 0.5f) break
                    if (alike && !tableBetween(first[0], last[1], first[2], next[1])) { if (group.size > 1) break else continue }
                    group.add(next)
                }
                val ends = group.filter { Math.abs(it[0] - first[0]) < 6f && Math.abs(it[2] - first[2]) < 6f }
                if (ends.size < 2) continue
                val top = ends.first()[1]
                val bottom = ends.last()[1]
                if (bottom - top < em * 1.6f) continue
                regions.add(Region(Block.TABLE, first[0], top - 1f, first[2], bottom + 1f))
                used.addAll(group)
            }
            loneRules.removeAll { it in used }
        }

        /** Whether what lies between two rules reads as rows of cells (or is the one or two rows of a table's head), not as prose. */
        private fun tableBetween(left: Float, top: Float, right: Float, bottom: Float): Boolean {
            val inside = lines.filter { it.centerY > top && it.centerY < bottom && it.centerX > left && it.centerX < right }.sortedBy { it.baseline }
            if (inside.isEmpty()) return false
            var rows = 0
            var cellRows = 0
            var i = 0
            while (i < inside.size) {
                var j = i + 1
                while (j < inside.size && inside[j].baseline - inside[i].baseline < inside[i].size * 0.4f) j++
                rows++
                if (j - i > 1) cellRows++
                i = j
            }
            if (rows <= 2) return (bottom - top) < em * 4.5f
            return cellRows >= rows * 0.4f
        }

        // ---- 2. order ----

        /** Cuts `items` at the tallest white strip that has a column each side, the parts above and below it apart; a part with none is a leaf. */
        fun order(items: List<Item>, depth: Int, leaves: MutableList<List<Item>>) {
            if (items.isEmpty()) return
            val strip = if (items.size >= 6 && depth < 7) strip(items) else null
            if (strip == null) { leaves.add(items.sortedBy { it.top }); return }
            val above = ArrayList<Item>()
            val below = ArrayList<Item>()
            val left = ArrayList<Item>()
            val right = ArrayList<Item>()
            for (it in items) {
                when {
                    it.centerY < strip[1] -> above.add(it)
                    it.centerY >= strip[2] -> below.add(it)
                    it.centerX < strip[0] -> left.add(it)
                    else -> right.add(it)
                }
            }
            debug?.add("strip", strip[0] - 1f, strip[1], strip[0] + 1f, strip[2])
            order(above, depth + 1, leaves)
            order(left, depth + 1, leaves)
            order(right, depth + 1, leaves)
            order(below, depth + 1, leaves)
        }

        /** The tallest white strip between two columns of `items`: its middle x, its top and its bottom; null when there is none. */
        private fun strip(items: List<Item>): FloatArray? {
            var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (it in items) { x0 = minOf(x0, it.left); y0 = minOf(y0, it.top); x1 = maxOf(x1, it.right); y1 = maxOf(y1, it.bottom) }
            val cols = ((x1 - x0) / FINE).toInt() + 2
            val rows = ((y1 - y0) / FINE).toInt() + 2
            if (cols < 60 || rows < 20) return null
            val taken = BooleanArray(cols * rows)
            for (it in items) {
                val a = ((it.left - x0) / FINE).toInt().coerceIn(0, cols - 1)
                val b = ((it.right - x0) / FINE - 0.01f).toInt().coerceIn(a, cols - 1)
                val c = ((it.top - y0) / FINE).toInt().coerceIn(0, rows - 1)
                val d = ((it.bottom - y0) / FINE - 0.01f).toInt().coerceIn(c, rows - 1)
                for (y in c..d) java.util.Arrays.fill(taken, y * cols + a, y * cols + b + 1, true)
            }
            // For each x: the longest run of rows in which the cells from x on are free.
            val side = (em * 5f / FINE).toInt()
            val best = IntArray(cols)
            val from = IntArray(cols)
            for (x in side until cols - side - STRIP_CELLS) {
                var run = 0
                var longest = 0
                var start = 0
                for (y in 0 until rows) {
                    var free = true
                    for (k in 0 until STRIP_CELLS) if (taken[y * cols + x + k]) { free = false; break }
                    if (free) { run++; if (run > longest) { longest = run; start = y - run + 1 } } else run = 0
                }
                best[x] = longest
                from[x] = start
            }
            val least = (maxOf(em * 6f, stats.pitch * 4.5f) / FINE).toInt()
            // The tallest first; a strip with no column to one side is passed over and the next tried.
            val tried = BooleanArray(cols)
            repeat(4) {
                var at = -1
                for (x in 0 until cols) if (!tried[x] && best[x] >= least && (at < 0 || best[x] > best[at])) at = x
                if (at < 0) return null
                // The strip's width: the xs beside it whose own run is nearly as tall.
                var a = at
                var b = at
                while (a > 0 && best[a - 1] >= best[at] * 0.9f && Math.abs(from[a - 1] - from[at]) <= best[at] * 0.1f) a--
                while (b < cols - 1 && best[b + 1] >= best[at] * 0.9f && Math.abs(from[b + 1] - from[at]) <= best[at] * 0.1f) b++
                for (x in maxOf(0, a - STRIP_CELLS)..minOf(cols - 1, b + STRIP_CELLS)) tried[x] = true
                val middle = x0 + ((a + b + STRIP_CELLS) / 2f) * FINE
                val top = y0 + from[at] * FINE
                val bottom = y0 + (from[at] + best[at]) * FINE
                if (columnsBeside(items, middle, top, bottom)) return floatArrayOf(middle, top, bottom)
            }
            return null
        }

        /** Whether text stands in a column on both sides of a strip: lines long enough to be prose, not a table's cells. */
        private fun columnsBeside(items: List<Item>, x: Float, top: Float, bottom: Float): Boolean {
            var left = 0
            var right = 0
            var leftAny = 0
            var rightAny = 0
            for (it in items) {
                if (it.centerY < top || it.centerY >= bottom) continue
                val wide = it.right - it.left >= em * 10f
                if (it.centerX < x) { leftAny++; if (wide) left++ } else { rightAny++; if (wide) right++ }
            }
            return left >= 1 && right >= 1 && left + right >= 6 && left >= leftAny * 0.3f && right >= rightAny * 0.3f
        }

        // ---- 3. rows ----

        fun leaf(items: List<Item>, n: Int) {
            val rows = ArrayList<Row>()
            val textLines = items.mapNotNull { it.line }.sortedBy { it.baseline }
            for (l in textLines) {
                var into: Row? = null
                var k = rows.size - 1
                while (k >= 0 && k >= rows.size - 6) {
                    val r = rows[k]
                    val overlap = minOf(r.bottom, l.bottom) - maxOf(r.top, l.top)
                    if (overlap >= minOf(r.bottom - r.top, l.height) * 0.5f) { into = r; break }
                    k--
                }
                val r = into ?: Row().also { rows.add(it) }
                r.pieces.add(l)
                // Only its full-size pieces make its band: a raised figure does not pull the next line in.
                if (r.pieces.size == 1 || l.size >= r.size * 0.85f) {
                    r.top = minOf(r.top, l.top); r.bottom = maxOf(r.bottom, l.bottom)
                    if (l.size > r.size) { r.size = l.size }
                }
                r.left = minOf(r.left, l.left); r.right = maxOf(r.right, l.right)
            }
            if (rows.isEmpty() && items.none { it.region != null }) return
            // The column's edges: where its longer rows start and end.
            var colLeft = Float.MAX_VALUE
            var colRight = -Float.MAX_VALUE
            val widest = rows.maxOfOrNull { it.right - it.left } ?: 0f
            for (r in rows) if (r.right - r.left >= widest * 0.6f) { colLeft = minOf(colLeft, r.left); colRight = maxOf(colRight, r.right) }
            for (it in items) it.region?.let { r -> if (rows.isEmpty()) { colLeft = minOf(colLeft, r.left); colRight = maxOf(colRight, r.right) } }
            if (colRight <= colLeft) { colLeft = items.minOf { it.left }; colRight = items.maxOf { it.right } }
            for (r in rows) compose(r, colLeft, colRight)
            rows.sortBy { it.baseline }
            for (r in rows) classify(r, colLeft, colRight)
            smooth(rows)
            if (debug != null) {
                debug.add("leaf:$n", colLeft, items.minOf { it.top }, colRight, items.maxOf { it.bottom })
                for (r in rows) debug.add("row:" + "PHMTO"[r.kind], r.left, r.top, r.right, r.bottom)
            }
            blocks(rows, items.mapNotNull { it.region }, colLeft, colRight, n)
        }

        /** A row's words from its pieces, left to right: raised and lowered pieces marked, wide gaps counted as cells'. */
        private fun compose(r: Row, colLeft: Float, colRight: Float) {
            r.pieces.sortBy { it.left }
            val main = r.pieces.maxByOrNull { it.text.length * (if (it.size >= r.size * 0.85f) 4 else 1) }!!
            r.baseline = main.baseline
            r.size = main.size
            // An equation's number: the last piece, at the column's right edge, apart from the rest.
            if (r.pieces.size >= 2) {
                val last = r.pieces[r.pieces.size - 1]
                var before = -Float.MAX_VALUE
                for (k in 0 until r.pieces.size - 1) before = maxOf(before, r.pieces[k].right)
                if (EQ_NUMBER.matches(last.text.trim()) && last.left - before > em * 1.2f && last.right > colRight - em * 2.5f) { r.numbered = true; r.number = last.text.trim(); r.bodyRight = before }
            }
            val text = StringBuilder()
            var styles = ByteArray(64)
            var n = 0
            var previous: TextLine? = null
            var reached = -Float.MAX_VALUE
            for (p in r.pieces) {
                var script = 0
                if (p !== main && p.size <= main.size * 0.86f) {
                    if (p.baseline < main.baseline - main.size * 0.12f) script = TextLine.SUPER
                    else if (p.baseline > main.baseline + main.size * 0.06f) script = TextLine.SUB
                }
                if (previous != null) {
                    // From where the pieces so far end: a small piece may stand inside a longer one's width.
                    val gap = p.left - reached
                    if (gap > em * CELL_GAP) r.cells++
                    if (gap > main.size * (if (script != 0) 0.3f else 0.12f) && text.isNotEmpty() && text[text.length - 1] != ' ') {
                        if (n == styles.size) styles = styles.copyOf(n * 2)
                        text.append(' '); styles[n++] = 0
                    }
                }
                if (n + p.text.length > styles.size) styles = styles.copyOf(maxOf(styles.size * 2, n + p.text.length))
                for (i in p.text.indices) { text.append(p.text[i]); styles[n++] = ((p.styles?.get(i)?.toInt() ?: 0) or script).toByte() }
                p.objects?.let { r.objects = if (r.objects.isEmpty()) it else r.objects + it }
                previous = p
                reached = maxOf(reached, p.right)
            }
            // Pictures of glyphs that stand one right after the other, their boxes touching, are one picture.
            if (r.objects.size > 4) {
                val o = r.objects
                var count = 0
                var k = 0
                var i = 0
                while (i < text.length) {
                    if (text[i] != TextLine.OBJECT) { i++; continue }
                    val at = count * 4
                    val before = (k - 1) * 4
                    if (k > 0 && i > 0 && text[i - 1] == TextLine.OBJECT && at + 3 < o.size && o[at] < o[before + 2] + main.size * 0.3f && o[at + 2] > o[before] - main.size * 0.3f) {
                        o[before] = minOf(o[before], o[at]); o[before + 1] = minOf(o[before + 1], o[at + 1]); o[before + 2] = maxOf(o[before + 2], o[at + 2]); o[before + 3] = maxOf(o[before + 3], o[at + 3])
                        text.deleteCharAt(i)
                        System.arraycopy(styles, i + 1, styles, i, n - i - 1)
                        n--
                    } else {
                        if (at + 3 < o.size && k != count) System.arraycopy(o, at, o, k * 4, 4)
                        k++
                        i++
                    }
                    count++
                }
                if (k * 4 != o.size) r.objects = o.copyOf(k * 4)
            }
            r.text = text.toString()
            r.styles = styles.copyOf(n)
        }

        private fun classify(r: Row, colLeft: Float, colRight: Float) {
            val text = r.text
            var letters = 0
            var marks = 0
            var math = 0
            var unknown = 0
            var mono = 0
            var bold = 0
            var solid = 0
            for (i in text.indices) {
                val c = text[i]
                if (c == ' ') continue
                solid++
                val s = r.styles[i].toInt()
                if (c == TextLine.OBJECT) { marks++; continue }
                if (s and TextLine.UNKNOWN != 0 || c == '\uFFFD') unknown++
                if (s and TextLine.MONO != 0) mono++
                if (s and TextLine.BOLD != 0) bold++
                if (s and TextLine.MATH != 0 || mathChar(c)) math++
                if (Character.isLetter(c)) letters++ else if (!Character.isDigit(c)) marks++
            }
            if (solid == 0) { r.kind = ODD; return }
            // Glyphs with no name stand in the text as pictures of themselves; a row that is mostly such is a picture whole.
            var unnamed = 0f
            var k = 0
            while (k + 3 < r.objects.size) { unnamed += r.objects[k + 2] - r.objects[k]; k += 4 }
            if (unnamed > (r.right - r.left) * 0.3f) { r.kind = ODD; return }
            var words = 0
            var longWords = 0
            for (w in text.split(' ')) {
                var run = 0
                for (c in w) if (Character.isLetter(c)) run++
                if (run >= 2 && run >= w.length * 0.6f) { words++; if (run >= 4) longWords++ }
            }
            val leftOff = (r.left - colLeft) / em
            val rightOff = (colRight - r.right) / em
            val mathShare = math.toFloat() / solid
            // Set well in from both edges by about as much. (A paragraph's first line, set in on the left alone, is not.)
            r.centered = leftOff > 2.5f && rightOff > 2.5f && Math.abs(leftOff - rightOff) < maxOf(1.2f, (leftOff + rightOff) * 0.2f)
            r.kind = when {
                unknown > solid * 0.3f -> ODD
                r.numbered -> MATH
                r.cells > 0 -> TAB
                mono > solid * 0.7f && !bodyIsMono -> { r.code = true; ODD }
                mathShare >= 0.45f -> MATH
                mathShare >= 0.2f && (words <= 3 || (leftOff > 1.5f && rightOff > 1.5f)) -> MATH
                // Set apart from the column's edges, short, with an operator in it: a formula in text type.
                leftOff > 2f && rightOff > 2f && words <= 5 && text.any { it == '=' || it == '\u2264' || it == '\u2265' || it == '\u2248' || it == '\u2261' || it == '<' || it == '>' } -> MATH
                letters < solid * 0.5f && longWords == 0 -> { r.fewLetters = true; ODD }
                words == 0 -> { r.fewLetters = true; ODD }
                else -> PROSE
            }
            if (r.kind == PROSE) heading(r, solid, bold)
        }

        /** Whether a row of prose is a heading: larger than the text, or a short bold row. `solid`: its characters but spaces; `bold`: the bold ones. */
        private fun heading(r: Row, solid: Int, bold: Int) {
            val text = r.text
            val boldRow = bold > solid * 0.85f
            // (A recognized line's size is its box's height, taller for one raised figure: only plainly larger type is a heading.)
            val measured = r.pieces.all { it.styles == null }
            if (measured) { if (r.size >= em * 1.45f && solid < 120) { r.kind = HEAD; r.level = if (r.size >= em * 1.9f) 1 else 2; r.bySize = true }; return }
            if (r.size >= head * 1.6f) { r.kind = HEAD; r.level = 1; r.bySize = true }
            else if (r.size >= head * 1.28f) { r.kind = HEAD; r.level = 2; r.bySize = true }
            else if (r.size >= head * 1.1f && solid < 120 && boldRow) { r.kind = HEAD; r.level = 2 }
            else if (boldRow && solid < 90 && !text.trimEnd().endsWith('.') && !bodyIsBold) {
                // "2 Method" is a section, "2.1 Setup" and an unnumbered bold line a part of one.
                val number = SECTION_NUMBER.find(text)?.groupValues?.get(1)?.trimEnd('.')
                r.kind = HEAD
                r.level = if (number != null && '.' !in number) 2 else 3
            }
        }

        private val bodyIsMono: Boolean by lazy { shareOfBody(TextLine.MONO) > 0.5f }
        private val bodyIsBold: Boolean by lazy { shareOfBody(TextLine.BOLD) > 0.5f }

        private fun shareOfBody(bit: Int): Float {
            var all = 0
            var with = 0
            for (l in lines) { val s = l.styles ?: continue; if (Math.abs(l.size - em) > em * 0.1f) continue; for (i in l.text.indices) { if (l.text[i] == ' ') continue; all++; if (s[i].toInt() and bit != 0) with++ } }
            return if (all == 0) 0f else with.toFloat() / all
        }

        private fun mathChar(c: Char): Boolean = c in '\u2200'..'\u22FF' || c in '\u2190'..'\u21FF' || c in '\u27C0'..'\u27EF' || c in '\u2980'..'\u2AFF' ||
            c in '\u0391'..'\u03F5' || c == '=' || c == '+' || c == '\u00D7' || c == '\u00F7' || c == '\u00B1' || c == '<' || c == '>' || c == '|' || c == '^' || c == '\u2032' || c == '\u221A'

        /** A row between rows that are not prose, as near them as lines of one thing, is of it too: a table's row of one cell, a formula's line of words. */
        private fun smooth(rows: List<Row>) {
            for (i in rows.indices) {
                val r = rows[i]
                val before = rows.getOrNull(i - 1)
                val after = rows.getOrNull(i + 1)
                // A paragraph's last line that happens to be all code words is still its last line.
                if (r.code && before != null && before.kind == PROSE && r.baseline - before.baseline < stats.pitch * 1.25f &&
                    before.right > r.right + em * 2f && (after == null || !after.code || after.baseline - r.baseline > stats.pitch * 1.25f)) r.kind = PROSE
                // One row of a few words set apart (authors' names side by side), no row of cells above or under it: words.
                if (r.kind == TAB && r.cells <= 3 && wordsOnly(r.text) &&
                    (before == null || before.kind != TAB || r.baseline - before.baseline > stats.pitch * 1.6f) &&
                    (after == null || after.kind != TAB || after.baseline - r.baseline > stats.pitch * 1.6f)) { r.kind = PROSE; r.centered = true }
                if (r.kind != PROSE) continue
                val tight = stats.pitch * 0.72f
                // Closer to a formula's line than lines of text ever are: a part of it (what stands over or under a fraction's bar).
                if (before != null && before.kind == MATH && r.baseline - before.baseline < tight) { r.kind = MATH; continue }
                if (after != null && after.kind == MATH && after.baseline - r.baseline < tight) { r.kind = MATH; continue }
                if (before != null && after != null && before.kind == TAB && after.kind == TAB &&
                    r.baseline - before.baseline < stats.pitch * 1.5f && after.baseline - r.baseline < stats.pitch * 1.5f && r.right - r.left < (after.right - after.left) * 0.9f) r.kind = TAB
            }
        }

        /** Letters, spaces and the marks names carry, and nothing else: no digit, no operator. */
        private fun wordsOnly(t: String): Boolean {
            var letters = 0
            for (c in t) {
                if (Character.isLetter(c)) letters++
                else if (c != ' ' && c != '.' && c != ',' && c != '-' && c != '\u2019' && c != '\'' && c != '&') return false
            }
            return letters >= 6
        }

        // ---- 4. blocks ----

        private fun blocks(rows: List<Row>, held: List<Region>, colLeft: Float, colRight: Float, leaf: Int) {
            // Rows and regions in one list, top to bottom.
            val units = ArrayList<Any>(rows.size + held.size)
            units.addAll(rows)
            units.addAll(held)
            units.sortBy { if (it is Row) it.top else (it as Region).top }
            val colWidth = maxOf(em * 4f, colRight - colLeft)
            largeText(rows)
            // A paragraph's last line may be all figures ("2007)." after a line full to the edge): it is the paragraph's
            // still, and no picture.
            val down = rows.sortedBy { it.baseline }
            for (i in 1 until down.size) {
                val r = down[i]
                val p = down[i - 1]
                if (r.kind != ODD || !r.fewLetters || p.kind != PROSE || r.objects.isNotEmpty() || r.cells > 0) continue
                if (Math.abs(r.size - p.size) > p.size * SAME_SIZE || r.baseline - p.baseline > stats.pitch * 1.3f * (p.size / em).coerceAtLeast(1f)) continue
                if (r.left > p.left + em * 8f || r.left >= p.right || roomFor(p, r, colRight)) continue
                r.kind = PROSE
            }
            // And one standing alone among the text in type of its own, by no figure and no other such row (an index's
            // "A", a printing's "10 9 8 7 6"): read as text, a heading if its size says so. It needs no picture.
            val reach = stats.pitch * CROP_JOIN
            for (i in down.indices) {
                val r = down[i]
                if (r.kind != ODD || !r.fewLetters || r.objects.isNotEmpty() || r.cells > 0 || r.pieces.any { it.styles == null }) continue
                val above = down.getOrNull(i - 1)
                val below = down.getOrNull(i + 1)
                if (above != null && above.kind != PROSE && above.kind != HEAD && r.baseline - above.baseline < reach * 1.5f) continue
                if (below != null && below.kind != PROSE && below.kind != HEAD && below.baseline - r.baseline < reach * 1.5f) continue
                if (held.any { r.top < it.bottom + reach && r.bottom > it.top - reach }) continue
                var solid = 0
                var bold = 0
                for (k in r.text.indices) if (r.text[k] != ' ') { solid++; if (r.styles[k].toInt() and TextLine.BOLD != 0) bold++ }
                r.kind = PROSE
                heading(r, solid, bold)
            }
            // A short row beside a figure is a label of it (a row's name, an axis's), not a paragraph.
            for (row in rows) {
                if (row.kind != PROSE && row.kind != HEAD) continue
                if (row.right - row.left >= colWidth * 0.5f) continue
                val middle = (row.top + row.bottom) / 2f
                if (held.any { middle > it.top && middle < it.bottom && row.left < it.right + em * 2f && row.right > it.left - em * 2f }) row.kind = ODD
            }
            var crop: Block? = null
            var cropKinds = IntArray(4)
            // The rows of the crop being gathered that end in a formula's number, and where the crop ends without them.
            var numbered = 0
            var number = ""
            var bodyRight = -Float.MAX_VALUE
            val prose = ArrayList<Row>()
            val first = out.size
            fun endCrop() {
                val c = crop ?: return
                c.cropKind = when {
                    cropKinds[Block.FIGURE] > 0 -> Block.FIGURE
                    cropKinds[Block.TABLE] > 0 -> Block.TABLE
                    cropKinds[Block.FORMULA] > 0 -> Block.FORMULA
                    else -> Block.OTHER
                }
                // One formula with one number: the number is set under the picture, not in it.
                if (numbered == 1 && c.cropKind == Block.FORMULA && bodyRight > c.left) { c.right = bodyRight; c.number = number }
                out.add(c)
                crop = null
                cropKinds = IntArray(4)
                numbered = 0
                number = ""
                bodyRight = -Float.MAX_VALUE
            }
            fun endProse() {
                if (prose.isEmpty()) return
                paragraphs(prose, colLeft, colRight, leaf)
                prose.clear()
            }
            for (u in units) {
                val row = u as? Row
                if (row != null && (row.kind == PROSE || row.kind == HEAD)) {
                    endCrop()
                    // A heading, and a row unlike the last (its size, a wide gap above it), end the run of prose before them.
                    val last = prose.lastOrNull()
                    // (A recognized line's size is only its box's height: lines of one type differ by a fifth.)
                    val alike = if (row.pieces.all { it.styles == null }) 0.25f else 0.07f
                    if (last != null && (last.kind != row.kind || Math.abs(last.size - row.size) > row.size * alike || row.baseline - last.baseline > stats.pitch * 2.2f * (row.size / em).coerceAtLeast(1f))) endProse()
                    prose.add(row)
                    continue
                }
                endProse()
                val l: Float; val t: Float; val r: Float; val b: Float; val kind: Int
                if (row != null) {
                    l = row.left; t = row.top; r = row.right; b = row.bottom
                    kind = when (row.kind) { MATH -> Block.FORMULA; TAB -> Block.TABLE; else -> Block.OTHER }
                } else {
                    val g = u as Region
                    l = g.left; t = g.top; r = g.right; b = g.bottom; kind = g.kind
                }
                val c = crop
                if (c != null && t - c.bottom <= stats.pitch * CROP_JOIN && l < c.right + em * 4f && r > c.left - em * 4f) {
                    c.left = minOf(c.left, l); c.top = minOf(c.top, t); c.right = maxOf(c.right, r); c.bottom = maxOf(c.bottom, b)
                } else {
                    endCrop()
                    crop = Block(Block.CROP, index).also { it.left = l; it.top = t; it.right = r; it.bottom = b; it.leaf = leaf }
                }
                cropKinds[kind]++
                if (row != null && row.numbered) { numbered++; number = row.number; bodyRight = maxOf(bodyRight, row.bodyRight) } else bodyRight = maxOf(bodyRight, r)
            }
            endCrop()
            endProse()
            // Blocks in the order met; each crop then takes the room up to its neighbors, so nothing of it is cut off
            // (a tall bracket, a sum's limits: their boxes are not known), and the marks that touch it.
            out.subList(first, out.size).sortBy { it.top }
            // Small print under a short rule at the column's left edge: footnotes.
            for (rule in loneRules) {
                if (rule[0] < colLeft - 3f || rule[0] > colLeft + em * 2f || rule[2] - rule[0] > colWidth * 0.62f) continue
                // A rule with words beside it is a dash in a line; one with no body text over it on the page is not under any.
                if (rows.any { it.top < rule[1] && it.bottom > rule[1] }) continue
                if (out.none { it.kind == Block.PARA && !it.small && it.bottom < rule[1] + 2f }) continue
                val under = (first until out.size).filter { out[it].top > rule[1] - 2f }
                if (under.isEmpty() || under.any { out[it].kind != Block.PARA || !out[it].small } || out[under[0]].top - rule[1] > stats.pitch * 1.5f) continue
                for (i in under) out[i].kind = Block.FOOTNOTE
                break
            }
            for (i in first until out.size) {
                val c = out[i]
                if (c.kind != Block.CROP) continue
                val above = if (i > first) out[i - 1].bottom else c.top - em
                val below = if (i + 1 < out.size) out[i + 1].top else c.bottom + em
                val reach = if (c.cropKind == Block.FORMULA || c.cropKind == Block.OTHER) stats.pitch * 1.1f else em * 0.4f
                for (s in specks) if (s[0] < c.right + em && s[2] > c.left - em && s[1] < c.bottom + reach && s[3] > c.top - reach) {
                    c.left = minOf(c.left, s[0]); c.right = maxOf(c.right, s[2]); c.top = minOf(c.top, s[1]); c.bottom = maxOf(c.bottom, s[3])
                }
                c.top = maxOf(minOf(c.top, above + 0.5f), c.top - reach, 0f)
                c.bottom = minOf(maxOf(c.bottom, below - 0.5f), c.bottom + reach, page.height)
                c.left = maxOf(0f, c.left - 3f); c.right = minOf(page.width, c.right + 3f)
                c.ems = ((c.right - c.left) / em).coerceIn(1f, 200f)
                debug?.add("crop:" + "FTMO"[c.cropKind], c.left, c.top, c.right, c.bottom)
            }
        }

        /**
         * Text set large or bold is text still. Rows taken for headings that stand one under another as a paragraph's
         * lines do, more of them than a heading has, are prose (a summary set in bold, a book's text in a size its few
         * pages looked at missed); and so are rows taken for headings by their size alone, of one size, when there are
         * more of them than a column has of headings.
         */
        private fun largeText(rows: List<Row>) {
            val heads = rows.filter { it.kind == HEAD }.sortedBy { it.baseline }
            if (heads.size < HEAD_RUN) return
            var from = 0
            for (i in 1..heads.size) {
                if (i < heads.size && Math.abs(heads[i].size - heads[i - 1].size) <= heads[i - 1].size * SAME_SIZE &&
                    heads[i].baseline - heads[i - 1].baseline < heads[i - 1].size * STACKED) continue
                // One run of lines, each under the last.
                var chars = 0
                for (k in from until i) chars += heads[k].text.length
                if (i - from > HEAD_RUN || (i - from == HEAD_RUN && chars >= HEAD_CHARS)) for (k in from until i) heads[k].kind = PROSE
                from = i
            }
            val sized = heads.filter { it.kind == HEAD && it.bySize }
            for (h in sized) {
                if (h.kind != HEAD) continue
                val alike = sized.filter { it.kind == HEAD && Math.abs(it.size - h.size) <= h.size * SAME_SIZE }
                if (alike.size < HEAD_ROWS) continue
                // Among them a short bold line, when most are not bold, is a heading still.
                val bold = alike.map { a -> a.text.indices.count { a.text[it] != ' ' && a.styles[it].toInt() and TextLine.BOLD != 0 } }
                val solid = alike.map { a -> a.text.count { it != ' ' } }
                val mostlyBold = alike.indices.count { bold[it] > solid[it] * 0.85f } * 2 > alike.size
                for ((k, a) in alike.withIndex()) {
                    a.kind = PROSE
                    if (!mostlyBold && bold[k] > solid[k] * 0.85f && solid[k] < 120) { a.kind = HEAD; a.bySize = false }
                }
            }
        }

        /** Rows of prose (or of one heading) as paragraphs: where each starts is told from the space above it and where its first line stands. */
        private fun paragraphs(rows: List<Row>, colLeft: Float, colRight: Float, leaf: Int) {
            if (rows[0].kind == HEAD) { text(rows, Block.HEADING, colLeft, colRight, leaf).also { it.level = rows.minOf { r -> r.level } }; return }
            // A line that looks centered alone (as far from one edge as from the other) is not when it starts near where
            // the line over or under it does and that one is not: both are set in from the left (a quotation, a name under it).
            var again = true
            while (again) {
                again = false
                for (i in rows.indices) {
                    if (!rows[i].centered) continue
                    for (k in intArrayOf(i - 1, i + 1)) {
                        val o = rows.getOrNull(k) ?: continue
                        if (!o.centered && Math.abs(o.left - rows[i].left) < em * 2.5f && Math.abs(o.baseline - rows[i].baseline) < stats.pitch * 1.6f * (rows[i].size / em).coerceAtLeast(1f)) { rows[i].centered = false; again = true; break }
                    }
                }
            }
            // Lines of unlike lengths about one middle are centered, the longest of them too (which reaches both edges).
            // Not lines that mostly start at one place: those are a block set in from both sides, under a centered line.
            if (rows.size >= 2 && rows.size <= 12) {
                var middle = 0f
                for (r in rows) middle += (r.left + r.right) / 2f
                middle /= rows.size
                val aligned = rows.count { r -> rows.any { it !== r && Math.abs(it.left - r.left) < em * 0.3f } }
                if (aligned * 2 <= rows.size && rows.all { Math.abs((it.left + it.right) / 2f - middle) < em * 1.2f } && rows.maxOf { it.left } - rows.minOf { it.left } > em * 2f) for (r in rows) r.centered = true
            }
            // The usual step between these rows' baselines.
            val steps = ArrayList<Float>()
            for (i in 1 until rows.size) steps.add(rows[i].baseline - rows[i - 1].baseline)
            val pitch = if (steps.size >= 3) steps.sorted()[steps.size / 2] else stats.pitch * (rows[0].size / em)
            // Where lines start: at the edge, with first lines set in (the usual way), or first lines at the edge with the rest set in (a list of references).
            val edge = rows.filter { !it.centered }.minOfOrNull { it.left } ?: colLeft
            var atEdge = 0
            var setIn = 0
            for (r in rows) if (!r.centered) { if (r.left - edge < em * 0.5f) atEdge++ else if (r.left - edge < em * 5f) setIn++ }
            val right = rows.maxOf { it.right }
            // The same told from where lines were broken, when most start at the edge (a dialogue, each speaker's turn
            // starting there): in a hanging paragraph a line set in follows a full line, and a line at the edge a line
            // stopped short of the room its first word needed; set the usual way it is the other way round.
            var hung = 0
            var usual = 0
            var wrappedIn = 0
            for (i in 1 until rows.size) {
                val r = rows[i]
                val p = rows[i - 1]
                if (r.centered || p.centered || r.baseline - p.baseline > pitch * 1.3f) continue
                val off = r.left - edge
                val full = !roomFor(p, r, right)
                if (off < em * 0.5f) { if (full) usual++ else hung++ }
                else if (off < em * 5f && p.left - edge < em * 0.5f) { if (full) { hung++; wrappedIn++ } else usual++ }
            }
            // (More lines set in than at the edge says it too, where the breaks do not say otherwise: a summary set in
            // over text set the usual way is not a list.)
            // An index says it by its lines' ends: most stop at a page's number after a comma. Each line at its edge is
            // an entry, and each set in under a line that was ended one of its own.
            val index = rows.size >= 6 && rows.count { INDEX_END.containsMatchIn(it.text) } * 5 >= rows.size * 3
            val hanging = index || (setIn > atEdge && atEdge > 0 && hung >= usual) || (wrappedIn >= 2 && hung >= usual * 2 + 1)
            // Lines that start with one word and a number each ("Chapter 1", "Chapter 2"; a table of contents) are each
            // an entry, whatever their lengths say: three or more of them, and a good share of the lines (two lines of
            // prose may start "Figure 2" and "Figure 3" by chance).
            val counted = HashMap<String, Int>()
            val counts = arrayOfNulls<String>(rows.size)
            for ((i, r) in rows.withIndex()) COUNTED.find(r.text)?.let { counts[i] = it.groupValues[1]; counted[it.groupValues[1]] = (counted[it.groupValues[1]] ?: 0) + 1 }
            var start = 0
            // The paragraph made last, and whether the cut that ended it was sure (not hanging lines' every line at the edge).
            var last: Block? = null
            var sure = false
            for (i in 1..rows.size) {
                var cut = i == rows.size
                var entry = false
                if (!cut) {
                    val r = rows[i]
                    val p = rows[i - 1]
                    val off = r.left - edge
                    val pOff = p.left - edge
                    val markHere = LIST_MARK.containsMatchIn(r.text)
                    entry = counts[i] != null && !r.centered && (counted[counts[i]!!] ?: 0).let { it >= 3 && it * 5 >= rows.size * 2 }
                    cut = when {
                        entry -> true
                        // Centered lines one under the other are one centered block; next to other lines they stand apart.
                        r.centered != p.centered -> true
                        r.baseline - p.baseline > pitch * 1.3f -> true
                        r.centered -> false
                        // A word cut at the line's end goes on in this one, wherever this one starts.
                        cutWord(p.text) && r.text.firstOrNull()?.isLowerCase() == true -> false
                        // A list's next item: its mark, after a finished sentence or further out than the line before.
                        markHere && (endsSentence(p.text) || r.left < p.left - em * 0.4f) -> true
                        // Hanging: a line at the edge starts one, and a line set in after a line ended short (an entry
                        // under another in an index) is one of its own.
                        hanging -> off < em * 0.5f || ended(rows, i, colLeft)
                        // An item's own lines stand further in than its mark.
                        off > em * 0.7f && i - 1 == start && LIST_MARK.containsMatchIn(p.text) -> false
                        // Set in after a line at the edge: a new paragraph, unless it goes on in small letters or figures
                        // from a line that was filled (an index's entry gone over the line).
                        off > em * 0.7f && off < em * 5f && pOff < em * 0.5f -> !(goesOn(r.text) && !roomFor(p, r, right))
                        // The line before stops short, with room for this one's first word, and ends a sentence; this one starts one.
                        p.right < right - em * 3f && endsSentence(p.text) && startsSentence(r.text) && roomFor(p, r, right) -> true
                        // The line before was ended with room to spare (an entry in a list, a line of verse).
                        else -> ended(rows, i, colLeft)
                    }
                }
                if (cut) {
                    val part = rows.subList(start, i)
                    val b = text(part, Block.PARA, colLeft, colRight, leaf)
                    b.opensFlush = !hanging && part[0].left - edge < em * 0.5f && !part[0].centered
                    // Its last line reaches the column's edge, in a column as wide as text's are: on a page of a few
                    // short lines the longest of them is the edge, and fills nothing.
                    b.endsFull = part[part.size - 1].right > colRight - em * 1.5f && part[part.size - 1].right - colLeft > stats.measure * FULL_SHARE
                    b.centered = part.all { it.centered }
                    if (sure) b.cutFrom = last
                    last = b
                    sure = !hanging || entry || index
                    start = i
                }
            }
        }

        /**
         * Whether the row before row `i` was ended, not filled: the rows near it run on well past where it stops, by more
         * than this row's first word and half as much again (a word's width is only guessed from its row's). Rows that
         * all stop short together are a narrow measure (text beside a picture), not ended lines.
         */
        private fun ended(rows: List<Row>, i: Int, colLeft: Float): Boolean {
            val p = rows[i - 1]
            val r = rows[i]
            var near = -Float.MAX_VALUE
            var others = 0
            for (k in maxOf(0, i - 4) until minOf(rows.size, i + 3)) if (k != i - 1) {
                near = maxOf(near, rows[k].right)
                if (Math.abs(rows[k].right - p.right) < em) others++
            }
            val t = r.text.trimStart()
            if (t.isEmpty() || r.right <= r.left) return false
            var word = 0
            while (word < t.length && t[word] != ' ') word++
            val reach = p.right + (word + 1) * (r.right - r.left) / t.length * 1.5f + em
            if (reach < near) return true
            // Or it stops well short of where the book's lines of text run to, with nothing standing in its way there
            // and no line near it stopping where it does (a list of short lines: a table of contents, an address).
            val edge = colLeft + stats.measure * 0.9f
            if (stats.measure <= 0f || others > 0 || reach >= edge) return false
            for (l in lines) if (l.left > p.right - 1f && l.left < edge && l.bottom > p.top && l.top < p.bottom) return false
            for (g in regions) if (g.left > p.right - 1f && g.left < edge && g.bottom > p.top && g.top < p.bottom) return false
            return true
        }

        /** Whether a line reads as going on from the one before: it starts with a small letter or a figure, and is no list's item. */
        private fun goesOn(text: String): Boolean {
            val c = text.trimStart().firstOrNull() ?: return false
            return (c.isLowerCase() || c.isDigit()) && !LIST_MARK.containsMatchIn(text)
        }

        /** Whether row `p` had room at its end for the first word of `r`, the row under it: then the line was ended, not filled. */
        private fun roomFor(p: Row, r: Row, right: Float): Boolean {
            val t = r.text.trimStart()
            if (t.isEmpty() || r.right <= r.left) return true
            var word = 0
            while (word < t.length && t[word] != ' ') word++
            return p.right + (word + 1) * (r.right - r.left) / t.length < right - em * 0.3f
        }

        /** Whether a line ends in a hyphen after a letter: a word cut in two. */
        private fun cutWord(t: String): Boolean {
            val s = t.trimEnd()
            return s.length >= 2 && (s[s.length - 1] == '-' || s[s.length - 1] == '\u2010' || s[s.length - 1] == '\u00AD') && Character.isLetter(s[s.length - 2])
        }

        private fun endsSentence(t: String): Boolean {
            val s = t.trimEnd()
            if (s.isEmpty()) return false
            val c = s[s.length - 1]
            return c == '.' || c == '!' || c == '?' || c == ':' || c == '\u201D' || c == '"' || (c == ')' || c == ']') && s.length > 1 && (s[s.length - 2] == '.')
        }

        private fun startsSentence(t: String): Boolean {
            val c = t.trimStart().firstOrNull() ?: return false
            return c.isUpperCase() || c.isDigit() || c == '\u201C' || c == '"' || c == '(' || c == '[' || c == '\u2022'
        }

        /** One block of text from rows: joined with spaces, a word split over two lines put together again. */
        private fun text(rows: List<Row>, kind: Int, colLeft: Float, colRight: Float, leaf: Int): Block {
            val b = Block(kind, index)
            b.leaf = leaf
            b.left = rows.minOf { it.left }; b.top = rows.minOf { it.top }; b.right = rows.maxOf { it.right }; b.bottom = rows.maxOf { it.bottom }
            val sb = StringBuilder()
            var styles = ByteArray(256)
            var n = 0
            for ((i, r) in rows.withIndex()) {
                var t = r.text
                var s = r.styles
                var end = t.length
                while (end > 0 && t[end - 1] == ' ') end--
                // A hyphen at a line's end, after a letter, with a small letter starting the next line: one word.
                val next = rows.getOrNull(i + 1)?.text?.trimStart()
                val hyphen = end >= 2 && (t[end - 1] == '-' || t[end - 1] == '\u2010' || t[end - 1] == '\u00AD') && Character.isLetter(t[end - 2])
                var glue = false
                if (hyphen && next != null && next.isNotEmpty() && next[0].isLowerCase()) {
                    glue = true
                    // The hyphen goes, unless the two halves are words of their own hereabouts and the whole is not:
                    // "state-" / "machine" stays "state-machine", "veri-" / "fication" becomes "verification".
                    if (!(t[end - 1] == '-' && compound(t, end - 1, next))) end--
                }
                if (hyphen && next == null && kind == Block.PARA) { end--; b.endsHyphen = true }
                if (n + end + 1 > styles.size) styles = styles.copyOf(maxOf(styles.size * 2, n + end + 1))
                for (k in 0 until end) { sb.append(t[k]); styles[n++] = s[k] }
                if (r.objects.isNotEmpty()) b.objects = b.objects + r.objects
                // Centered lines keep their ends (names one line, where they work the next): a line break, not a space.
                if (!glue && next != null) { sb.append(if (rows[i].centered && rows[i + 1].centered) '\n' else ' '); styles[n++] = 0 }
            }
            b.text = sb.toString()
            b.styles = styles.copyOf(n)
            b.size = rows[0].size
            // (A recognized line's size is its box's height, a tenth out either way: only plainly smaller is small.)
            b.small = rows[0].size < em * (if (rows[0].pieces.all { it.styles == null }) 0.8f else 0.93f)
            b.centered = rows.all { it.centered }
            out.add(b)
            debug?.add(if (kind == Block.HEADING) "head" else "para", b.left, b.top, b.right, b.bottom)
            return b
        }

        /** Every word of the page and of the pages beside it, in small letters: what tells a compound's hyphen from a line break's. */
        private val words: Set<String> by lazy {
            val set = HashSet<String>(vocabulary)
            for (l in lines) addWords(l.text, set)
            set
        }

        /** Whether the letters before the hyphen at `at` and those that start `next` are two words joined by a hyphen, not one word cut. */
        private fun compound(t: String, at: Int, next: String): Boolean {
            var a = at
            while (a > 0 && Character.isLetter(t[a - 1])) a--
            var b = 0
            while (b < next.length && Character.isLetter(next[b])) b++
            // A word already joined by hyphens goes on being so: "soon-to-be-" / "presented".
            if (a >= 2 && t[a - 1] == '-' && Character.isLetter(t[a - 2]) && b >= 3) return true
            if (at - a < 3 || b < 3) return false
            val first = t.substring(a, at).lowercase()
            val second = next.substring(0, b).lowercase()
            if (first + second in words) return false
            return first in words && second in words
        }

        /**
         * A figure's own words that stand outside its drawing (an axis's name under a plot, a legend between its two
         * halves) are part of the picture, not paragraphs: a short line in small type between two crops, or between a crop
         * and the caption under it, is taken into the crop, and crops so joined are one.
         */
        private fun labels() {
            var i = 1
            while (i < out.size) {
                val b = out[i]
                val before = out[i - 1]
                // An axis's name set bold under a plot, over the figure's caption: no heading stands there.
                if (b.kind == Block.HEADING && before.kind == Block.CROP && before.cropKind != Block.FORMULA && before.leaf == b.leaf && underPlot(i)) {
                    take(before, b)
                    out.removeAt(i)
                    if (before.cropKind == Block.OTHER) before.cropKind = Block.FIGURE
                    continue
                }
                if (!label(b) || before.kind != Block.CROP || before.cropKind == Block.FORMULA || before.leaf != b.leaf ||
                    !beside(before, b) || b.top - before.bottom > stats.pitch * 2f) { i++; continue }
                val next = out.getOrNull(i + 1)?.takeIf { it.leaf == b.leaf }
                val after = next?.takeIf { it.kind == Block.CROP && it.cropKind != Block.FORMULA && beside(it, b) && it.top - b.bottom < stats.pitch * 2f }
                val captioned = next != null && next.kind == Block.PARA && CAPTION.find(next.text)?.range?.first == 0 && next.top - b.bottom < stats.pitch * 3f
                // Another label after this one, before the caption or the crop: this one is taken, and the next looked at in its turn.
                val more = next != null && label(next) && next.top - b.bottom < stats.pitch * 2f && follows(i + 1)
                if (after == null && !captioned && !more) { i++; continue }
                take(before, b)
                out.removeAt(i)
                if (after != null) { take(before, after); out.removeAt(i) }
                if (before.cropKind == Block.OTHER) before.cropKind = Block.FIGURE
                debug?.add("crop:L", before.left, before.top, before.right, before.bottom)
            }
            // A label that stands over its figure (a box's name above a drawing): into the crop under it, when a caption
            // says that crop is a figure.
            i = 0
            while (i + 2 < out.size) {
                val b = out[i]
                val crop = out[i + 1]
                val cap = out[i + 2]
                if (label(b) && crop.kind == Block.CROP && crop.cropKind != Block.FORMULA && crop.leaf == b.leaf && cap.leaf == b.leaf && beside(crop, b) &&
                    crop.top - b.bottom < stats.pitch * 1.5f && cap.kind == Block.PARA && CAPTION.find(cap.text)?.range?.first == 0 &&
                    !TABLE_WORD.containsMatchIn(cap.text) && cap.top - crop.bottom < stats.pitch * 3f && (i == 0 || out[i - 1].kind != Block.CROP || out[i - 1].leaf != b.leaf)) {
                    take(crop, b)
                    out.removeAt(i)
                    if (crop.cropKind == Block.OTHER) crop.cropKind = Block.FIGURE
                    continue
                }
                i++
            }
        }

        /** Whether the heading at `i` stands close under a crop and close over a figure's caption, unnumbered and no larger than the text. */
        private fun underPlot(i: Int): Boolean {
            val b = out[i]
            val crop = out[i - 1]
            val cap = out.getOrNull(i + 1)?.takeIf { it.leaf == b.leaf } ?: return false
            if (b.text.length > LABEL_CHARS || b.size > em * 1.05f || b.text.firstOrNull()?.isDigit() == true || !beside(crop, b)) return false
            if (b.top - crop.bottom > stats.pitch * 1.5f || cap.top - b.bottom > stats.pitch * 2f) return false
            return cap.kind == Block.PARA && CAPTION.find(cap.text)?.range?.first == 0 && !TABLE_WORD.containsMatchIn(cap.text)
        }

        /** Whether the labels from block `i` on end at a crop or a caption: they are then all the figure's. */
        private fun follows(i: Int): Boolean {
            var k = i
            while (k < out.size && label(out[k]) && out[k].leaf == out[i].leaf) k++
            val end = out.getOrNull(k)?.takeIf { it.leaf == out[i].leaf } ?: return false
            if (k == i || end.top - out[k - 1].bottom > stats.pitch * 3f) return false
            return (end.kind == Block.CROP && end.cropKind != Block.FORMULA) || (end.kind == Block.PARA && CAPTION.find(end.text)?.range?.first == 0)
        }

        /** A short line of small type that is not a caption: what a figure is labeled with. */
        private fun label(b: Block): Boolean = b.kind == Block.PARA && b.small && b.text.length <= LABEL_CHARS && b.bottom - b.top <= b.size * 1.8f &&
            '\n' !in b.text && CAPTION.find(b.text)?.range?.first != 0

        private fun beside(crop: Block, b: Block): Boolean = b.left < crop.right + em * 2f && b.right > crop.left - em * 2f

        private fun take(crop: Block, b: Block) {
            crop.left = minOf(crop.left, b.left - 1f).coerceAtLeast(0f); crop.top = minOf(crop.top, b.top - 1f).coerceAtLeast(0f)
            crop.right = maxOf(crop.right, b.right + 1f).coerceAtMost(page.width); crop.bottom = maxOf(crop.bottom, b.bottom + 1f).coerceAtMost(page.height)
            crop.ems = ((crop.right - crop.left) / em).coerceIn(1f, 200f)
            if (b.kind == Block.CROP && b.cropKind == Block.FIGURE) crop.cropKind = Block.FIGURE
        }

        /** A paragraph that names a figure or a table and stands by a crop is its caption; a crop under a table's caption is a table. */
        private fun captions() {
            for (i in out.indices) {
                val b = out[i]
                if (b.kind != Block.PARA) continue
                val m = CAPTION.find(b.text) ?: continue
                if (m.range.first != 0) continue
                val before = out.getOrNull(i - 1)?.takeIf { it.kind == Block.CROP && it.leaf == b.leaf && b.top - it.bottom < stats.pitch * 3f }
                val after = out.getOrNull(i + 1)?.takeIf { it.kind == Block.CROP && it.leaf == b.leaf && it.top - b.bottom < stats.pitch * 3f }
                if (before == null && after == null && !b.small) continue
                b.kind = Block.CAPTION
                // Its last line, set apart from the first (centered under it): the caption goes on in it.
                val rest = out.getOrNull(i + 1)
                // (A caption across two columns has its last line down in the first column: another leaf, right under it.)
                if (rest != null && rest.kind == Block.PARA && rest.small == b.small && Math.abs(rest.size - b.size) <= b.size * 0.07f &&
                    rest.top >= b.bottom - 1f && rest.top - b.bottom < stats.pitch * 0.9f && rest.left > b.left - em && rest.right < b.right + em &&
                    rest.text.length <= 90 && !endsSentence(b.text) && CAPTION.find(rest.text)?.range?.first != 0 && rest.text.firstOrNull()?.isUpperCase() != true) {
                    b.styles = b.styles + byteArrayOf(0) + rest.styles
                    b.text = b.text + " " + rest.text
                    b.objects = b.objects + rest.objects
                    b.bottom = rest.bottom; b.left = minOf(b.left, rest.left); b.right = maxOf(b.right, rest.right)
                    rest.kind = GONE
                }
                val table = TABLE_WORD.containsMatchIn(b.text)
                val crop = if (table) after ?: before else before ?: after
                if (crop != null && crop.cropKind != Block.FIGURE) crop.cropKind = if (table) Block.TABLE else Block.FIGURE
            }
            out.removeAll { it.kind == GONE }
        }
    }
}
