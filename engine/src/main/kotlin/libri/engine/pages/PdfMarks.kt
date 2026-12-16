package libri.engine.pages

import java.io.ByteArrayOutputStream

/*
 * What a PDF page marks, read from its content: every glyph with its place, size and font, and a box round every image
 * and painted path. Nothing is drawn: this is for finding the page's lines, columns, figures and tables (reflow), the
 * page itself still being drawn by the platform's PDF code. Written from ISO 32000-1, 8 (graphics) and 9 (text).
 *
 * Places are in points from the page's top left as it is shown (its crop box, turned by its /Rotate), y downward: the
 * same space the platform's renderer draws a part of a page in.
 */

/** One page's marks, in flat arrays that grow. */
internal class PageMarks(@JvmField val width: Float, @JvmField val height: Float) {
    // Glyphs, in the order the content shows them.
    @JvmField var count = 0
    /** Where the glyph starts on its baseline, and how far it moves the pen along it. */
    @JvmField var x = FloatArray(512)
    @JvmField var y = FloatArray(512)
    @JvmField var advance = FloatArray(512)
    /** The font size, in points on the page. */
    @JvmField var size = FloatArray(512)
    @JvmField var font = arrayOfNulls<PdfFont>(512)
    /** Where the glyph's characters start in [text]; they end where the next glyph's start. */
    @JvmField var start = IntArray(513)
    @JvmField var flags = ByteArray(512)
    @JvmField val text = StringBuilder()
    /**
     * Glyphs' own boxes on the page (left, top, right, bottom each), where the font gives them (Type 3); null on a page
     * with none, and four zeros for a glyph without one.
     */
    @JvmField var glyphBox: FloatArray? = null

    // Boxes round what is painted that is not upright text: left, top, right, bottom each.
    @JvmField var boxCount = 0
    @JvmField var boxes = FloatArray(256)
    @JvmField var boxKind = ByteArray(64)

    /** Glyphs whose character is not known, and glyphs shown without marking the page (a scan's text layer). */
    @JvmField var unknown = 0
    @JvmField var hidden = 0
    /** Whether the content was read to its end (false: it ran past what is read of one page). */
    @JvmField var whole = true

    fun glyph(gx: Float, gy: Float, adv: Float, sz: Float, f: PdfFont, chars: String, flag: Int) {
        if (count == x.size) {
            val n = count * 2
            x = x.copyOf(n); y = y.copyOf(n); advance = advance.copyOf(n); size = size.copyOf(n)
            font = font.copyOf(n); start = start.copyOf(n + 1); flags = flags.copyOf(n)
            glyphBox = glyphBox?.copyOf(n * 4)
        }
        x[count] = gx; y[count] = gy; advance[count] = adv; size[count] = sz; font[count] = f
        start[count] = text.length
        flags[count] = flag.toByte()
        text.append(chars)
        count++
        start[count] = text.length
    }

    /** The box of the glyph added last. */
    fun boxOfLast(left: Float, top: Float, right: Float, bottom: Float) {
        val b = glyphBox ?: FloatArray(x.size * 4).also { glyphBox = it }
        val at = (count - 1) * 4
        b[at] = left; b[at + 1] = top; b[at + 2] = right; b[at + 3] = bottom
    }

    fun box(left: Float, top: Float, right: Float, bottom: Float, kind: Int) {
        if (boxCount == boxKind.size) { boxKind = boxKind.copyOf(boxCount * 2); boxes = boxes.copyOf(boxCount * 8) }
        val at = boxCount * 4
        boxes[at] = left; boxes[at + 1] = top; boxes[at + 2] = right; boxes[at + 3] = bottom
        boxKind[boxCount] = kind.toByte()
        boxCount++
    }

    companion object {
        /** Glyph flags. */
        const val HIDDEN = 1
        const val SPACE = 2
        const val UNKNOWN = 4
        /** Inside marked content tagged as an artifact (a running head, a page number), where the file says so. */
        const val ARTIFACT = 8

        /** Box kinds. */
        const val FILL = 0
        const val STROKE = 1
        const val IMAGE = 2
        /** Text that does not run left to right (an axis label, a stamp in the margin). */
        const val TURNED = 3
    }
}

/** Reads pages' marks from one file. Not thread-safe, like the [PdfFile] it reads. */
internal class PdfMarksReader(private val f: PdfFile) {
    private val fonts = PdfFonts(f)

    /** Page `index`'s marks; a page whose content cannot be followed gives what was read up to there. */
    fun read(index: Int): PageMarks {
        val page = f.page(index)
        val box = box(page) ?: doubleArrayOf(0.0, 0.0, 612.0, 792.0)
        val unit = (f.number(page.dict["UserUnit"])?.takeIf { it > 0 } ?: 1.0)
        val w = (box[2] - box[0])
        val h = (box[3] - box[1])
        val turn = ((page.rotate % 360) + 360) % 360
        // User space to the page as shown: its box's corner moved to the origin, turned, y running down.
        val base = when (turn) {
            90 -> doubleArrayOf(0.0, 1.0, 1.0, 0.0, -box[1], -box[0])
            180 -> doubleArrayOf(-1.0, 0.0, 0.0, 1.0, box[2], -box[1])
            270 -> doubleArrayOf(0.0, -1.0, -1.0, 0.0, box[3], box[2])
            else -> doubleArrayOf(1.0, 0.0, 0.0, -1.0, -box[0], box[3])
        }
        for (i in 0 until 6) base[i] *= unit
        val shownW = (if (turn == 90 || turn == 270) h else w) * unit
        val shownH = (if (turn == 90 || turn == 270) w else h) * unit
        val marks = PageMarks(shownW.toFloat(), shownH.toFloat())
        val run = Run(marks)
        try {
            val content = content(page.dict)
            run.state.ctm = base
            run.state.clip = floatArrayOf(0f, 0f, marks.width, marks.height)
            run.interpret(content, page.resources, 0)
        } catch (e: PdfBroken) {
            marks.whole = false
        } catch (e: RuntimeException) {
            marks.whole = false
        } catch (e: StackOverflowError) {
            marks.whole = false
        }
        return marks
    }

    private fun box(page: PdfFile.Page): DoubleArray? {
        val media = rect(page.mediaBox) ?: return null
        val crop = rect(page.cropBox) ?: return media
        val out = doubleArrayOf(maxOf(media[0], crop[0]), maxOf(media[1], crop[1]), minOf(media[2], crop[2]), minOf(media[3], crop[3]))
        return if (out[2] > out[0] && out[3] > out[1]) out else media
    }

    private fun rect(a: List<Any?>?): DoubleArray? {
        if (a == null || a.size != 4) return null
        val v = DoubleArray(4) { f.number(a[it]) ?: return null }
        val out = doubleArrayOf(minOf(v[0], v[2]), minOf(v[1], v[3]), maxOf(v[0], v[2]), maxOf(v[1], v[3]))
        return if (out[2] - out[0] >= 1.0 && out[3] - out[1] >= 1.0) out else null
    }

    private fun content(page: PdfDict): ByteArray {
        val c = f.resolve(page["Contents"]) ?: return ByteArray(0)
        val parts = when (c) {
            is PdfStream -> listOf(c)
            is List<*> -> c.mapNotNull { f.stream(it) }
            else -> return ByteArray(0)
        }
        if (parts.size == 1) return f.decoded(parts[0], MAX_CONTENT, loose = true)
        val out = ByteArrayOutputStream()
        for (s in parts) {
            try { out.write(f.decoded(s, MAX_CONTENT, loose = true)) } catch (e: PdfBroken) { /* the other parts still count */ }
            out.write('\n'.code)
            if (out.size() > MAX_CONTENT) break
        }
        return out.toByteArray()
    }

    /** The graphics state: what q saves and Q brings back. */
    private class State {
        @JvmField var ctm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        @JvmField var clip = FloatArray(4)
        @JvmField var font: PdfFont? = null
        @JvmField var fontSize = 0.0
        @JvmField var charSpace = 0.0
        @JvmField var wordSpace = 0.0
        @JvmField var stretch = 1.0
        @JvmField var leading = 0.0
        @JvmField var rise = 0.0
        @JvmField var mode = 0
        @JvmField var lineWidth = 1.0
        @JvmField var fillWhite = false
        @JvmField var strokeWhite = false

        fun copy(): State {
            val s = State()
            s.ctm = ctm; s.clip = clip; s.font = font; s.fontSize = fontSize; s.charSpace = charSpace; s.wordSpace = wordSpace
            s.stretch = stretch; s.leading = leading; s.rise = rise; s.mode = mode; s.lineWidth = lineWidth
            s.fillWhite = fillWhite; s.strokeWhite = strokeWhite
            return s
        }
    }

    /** One page's reading: its state, and the operators run over it. */
    private inner class Run(private val marks: PageMarks) {
        var state = State()
        private val saved = ArrayList<State>()
        private var steps = 0

        // The text object's matrices (Tm and the line's start), and text space to the page (Tm × CTM).
        private var tm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        private var tlm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

        // The path being built: its box on the page, and its current point in user space.
        private var pathLeft = Float.MAX_VALUE
        private var pathTop = Float.MAX_VALUE
        private var pathRight = -Float.MAX_VALUE
        private var pathBottom = -Float.MAX_VALUE
        private var clipNext = false
        /** How many operators built the path, and whether it is one rectangle and nothing else. */
        private var pathParts = 0
        private var pathIsRect = false
        private var artifact = 0
        private val marked = ArrayList<Boolean>()

        fun interpret(content: ByteArray, resources: PdfDict?, depth: Int) {
            val lx = PdfLexer(ArrayBytes(content), 0)
            val ops = ArrayList<Any?>(8)
            val fontDict = f.dict(resources?.get("Font"))
            val xobjects = f.dict(resources?.get("XObject"))
            val properties = f.dict(resources?.get("Properties"))
            val deep = saved.size
            while (true) {
                if (++steps > MAX_OPERATORS) { marks.whole = false; break }
                val t = try { lx.next() } catch (e: PdfBroken) { marks.whole = false; break }
                if (t === PdfLexer.END) break
                if (t !is PdfWord) { if (ops.size < 64) ops.add(t); continue }
                when (t.word) {
                    "q" -> if (saved.size < MAX_SAVED) saved.add(state.copy())
                    "Q" -> if (saved.size > deep) state = saved.removeAt(saved.size - 1)
                    "cm" -> if (ops.size >= 6) state.ctm = multiply(numbers(ops, 6), state.ctm)
                    "w" -> state.lineWidth = num(ops, 0)

                    // ---- text ----
                    "BT" -> { tm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0); tlm = tm }
                    "ET" -> {}
                    "Tf" -> {
                        val name = (ops.getOrNull(0) as? PdfName)?.name
                        state.font = if (name != null && fontDict != null && fontDict[name] != null) fonts.font(fontDict.map[name]) else null
                        state.fontSize = num(ops, 1)
                    }
                    "Tc" -> state.charSpace = num(ops, 0)
                    "Tw" -> state.wordSpace = num(ops, 0)
                    "Tz" -> state.stretch = num(ops, 0) / 100.0
                    "TL" -> state.leading = num(ops, 0)
                    "Ts" -> state.rise = num(ops, 0)
                    "Tr" -> state.mode = num(ops, 0).toInt()
                    "Td" -> moveLine(num(ops, 0), num(ops, 1))
                    "TD" -> { state.leading = -num(ops, 1); moveLine(num(ops, 0), num(ops, 1)) }
                    "Tm" -> if (ops.size >= 6) { tm = numbers(ops, 6); tlm = tm }
                    "T*" -> moveLine(0.0, -state.leading)
                    "Tj" -> (ops.getOrNull(0) as? PdfString)?.let { show(it.bytes) }
                    "'" -> { moveLine(0.0, -state.leading); (ops.getOrNull(0) as? PdfString)?.let { show(it.bytes) } }
                    "\"" -> {
                        state.wordSpace = num(ops, 0); state.charSpace = num(ops, 1)
                        moveLine(0.0, -state.leading)
                        (ops.getOrNull(2) as? PdfString)?.let { show(it.bytes) }
                    }
                    "TJ" -> (ops.getOrNull(0) as? List<*>)?.let { parts ->
                        for (p in parts) {
                            when (p) {
                                is PdfString -> show(p.bytes)
                                is Number -> { val tx = -p.toDouble() / 1000.0 * state.fontSize * state.stretch; tm = doubleArrayOf(tm[0], tm[1], tm[2], tm[3], tm[4] + tx * tm[0], tm[5] + tx * tm[1]) }
                            }
                        }
                    }

                    // ---- paths ----
                    "m", "l" -> { point(num(ops, 0), num(ops, 1)); pathParts++; pathIsRect = false }
                    "c" -> { point(num(ops, 0), num(ops, 1)); point(num(ops, 2), num(ops, 3)); point(num(ops, 4), num(ops, 5)); pathParts++; pathIsRect = false }
                    "v", "y" -> { point(num(ops, 0), num(ops, 1)); point(num(ops, 2), num(ops, 3)); pathParts++; pathIsRect = false }
                    "re" -> {
                        val x0 = num(ops, 0); val y0 = num(ops, 1); val w = num(ops, 2); val h = num(ops, 3)
                        point(x0, y0); point(x0 + w, y0); point(x0 + w, y0 + h); point(x0, y0 + h)
                        pathIsRect = pathParts == 0
                        pathParts++
                    }
                    "h" -> {}
                    "W", "W*" -> clipNext = true
                    "S", "s" -> paint(stroke = true, fill = false)
                    "f", "F", "f*" -> paint(stroke = false, fill = true)
                    "B", "B*", "b", "b*" -> paint(stroke = true, fill = true)
                    "n" -> paint(stroke = false, fill = false)

                    // ---- color: only whether it is white, which marks nothing on paper ----
                    "g" -> state.fillWhite = num(ops, 0) >= WHITE
                    "G" -> state.strokeWhite = num(ops, 0) >= WHITE
                    "rg" -> state.fillWhite = num(ops, 0) >= WHITE && num(ops, 1) >= WHITE && num(ops, 2) >= WHITE
                    "RG" -> state.strokeWhite = num(ops, 0) >= WHITE && num(ops, 1) >= WHITE && num(ops, 2) >= WHITE
                    "k" -> state.fillWhite = num(ops, 0) + num(ops, 1) + num(ops, 2) + num(ops, 3) <= 1.0 - WHITE
                    "K" -> state.strokeWhite = num(ops, 0) + num(ops, 1) + num(ops, 2) + num(ops, 3) <= 1.0 - WHITE
                    "sc", "scn" -> state.fillWhite = white(ops)
                    "SC", "SCN" -> state.strokeWhite = white(ops)
                    "cs" -> state.fillWhite = false
                    "CS" -> state.strokeWhite = false

                    // ---- pictures and forms ----
                    "Do" -> (ops.getOrNull(0) as? PdfName)?.let { name ->
                        val x = try { f.stream(xobjects?.get(name.name)) } catch (e: PdfBroken) { null }
                        if (x != null) when (f.name(x.dict["Subtype"])) {
                            "Image" -> unitSquare(PageMarks.IMAGE)
                            "Form" -> if (depth < MAX_DEPTH) form(x, resources, depth)
                        }
                    }
                    "BI" -> { inlineImage(lx); unitSquare(PageMarks.IMAGE) }
                    "sh" -> {
                        // A shading fills what the clip leaves: a mark when the clip is narrower than the page.
                        val c = state.clip
                        if ((c[2] - c[0]) * (c[3] - c[1]) < marks.width * marks.height * BACKGROUND) marks.box(c[0], c[1], c[2], c[3], PageMarks.FILL)
                    }

                    // ---- marked content: artifacts are page furniture ----
                    "BMC", "BDC" -> {
                        val tag = (ops.getOrNull(0) as? PdfName)?.name
                        var isArtifact = tag == "Artifact"
                        if (isArtifact && t.word == "BDC") {
                            // Only pagination artifacts (heads, feet, page numbers) and those that do not say what they are.
                            val props = when (val p = ops.getOrNull(1)) { is PdfDict -> p; is PdfName -> f.dict(properties?.get(p.name)); else -> null }
                            val type = f.name(props?.get("Type"))
                            if (type != null && type != "Pagination") isArtifact = false
                        }
                        marked.add(isArtifact)
                        if (isArtifact) artifact++
                    }
                    "EMC" -> if (marked.isNotEmpty() && marked.removeAt(marked.size - 1)) artifact--
                }
                ops.clear()
            }
            // What a form saved and did not bring back does not leak into what called it.
            while (saved.size > deep) state = saved.removeAt(saved.size - 1)
        }

        private fun form(x: PdfStream, outer: PdfDict?, depth: Int) {
            val data = try { f.decoded(x, MAX_CONTENT, loose = true) } catch (e: PdfBroken) { return }
            val keep = state
            state = keep.copy()
            val matrix = f.array(x.dict["Matrix"])
            if (matrix != null && matrix.size == 6) state.ctm = multiply(DoubleArray(6) { f.number(matrix[it]) ?: 0.0 }, state.ctm)
            // Its box clips what it draws.
            f.array(x.dict["BBox"])?.takeIf { it.size == 4 }?.let { b ->
                val v = DoubleArray(4) { f.number(b[it]) ?: 0.0 }
                clearPath()
                point(v[0], v[1]); point(v[2], v[1]); point(v[2], v[3]); point(v[0], v[3])
                clipTo()
                clearPath()
            }
            val savedTm = tm
            val savedTlm = tlm
            interpret(data, f.dict(x.dict["Resources"]) ?: outer, depth + 1)
            tm = savedTm
            tlm = savedTlm
            state = keep
        }

        /** Skips an inline image: its dictionary up to ID, then its data up to an EI that stands alone. */
        private fun inlineImage(lx: PdfLexer) {
            var guard = 0
            while (++guard < 200) {
                val t = lx.next()
                if (t === PdfLexer.END) return
                if (t is PdfWord && t.word == "ID") break
            }
            var p = lx.pos + 1
            val limit = p + MAX_CONTENT
            while (p < limit) {
                val c = at(lx, p)
                if (c < 0) break
                if (c == 'E'.code && at(lx, p + 1) == 'I'.code && PdfLexer.isSpace(at(lx, p - 1)) && (at(lx, p + 2) < 0 || PdfLexer.isSpace(at(lx, p + 2)))) { p += 2; break }
                p++
            }
            lx.pos = p
        }

        private fun at(lx: PdfLexer, p: Long): Int = lx.peek(p)

        // ---- text ----

        private fun moveLine(tx: Double, ty: Double) {
            val m = tlm
            tlm = doubleArrayOf(m[0], m[1], m[2], m[3], tx * m[0] + ty * m[2] + m[4], tx * m[1] + ty * m[3] + m[5])
            tm = tlm
        }

        private fun show(bytes: ByteArray) {
            val font = state.font ?: return
            val s = state
            val size = s.fontSize
            // Text space to the page.
            val c = s.ctm
            val a = tm[0] * c[0] + tm[1] * c[2]
            val b = tm[0] * c[1] + tm[1] * c[3]
            val cc = tm[2] * c[0] + tm[3] * c[2]
            val d = tm[2] * c[1] + tm[3] * c[3]
            var e = tm[4] * c[0] + tm[5] * c[2] + c[4]
            var g = tm[4] * c[1] + tm[5] * c[3] + c[5]
            val along = Math.hypot(a, b)
            val up = Math.hypot(cc, d)
            val em = (Math.abs(size) * up * font.scale).toFloat()
            // Upright: the baseline runs to the right and the glyphs stand on it.
            // (A Type 3 font draws its glyphs either way up and turns them with the text matrix: which, its glyphs alone say.)
            val upright = along > 0 && Math.abs(b) < 0.12 * along && a > 0 && (font.type3 || d < 0)
            val hidden = s.mode == 3 || s.mode == 7
            var flag = if (hidden) PageMarks.HIDDEN else 0
            if (artifact > 0) flag = flag or PageMarks.ARTIFACT
            var moved = 0.0
            var i = 0
            val n = bytes.size
            val clip = s.clip
            while (i < n) {
                var code = bytes[i].toInt() and 0xFF
                var used = 1
                if (font.composite) {
                    val ranges = font.ranges
                    if (ranges == null) {
                        used = font.codeBytes
                        if (i + used > n) break
                        for (k in 1 until used) code = (code shl 8) or (bytes[i + k].toInt() and 0xFF)
                    } else {
                        // The shortest code some codespace range holds; two bytes when none does.
                        var found = false
                        var v = 0
                        for (len in 1..4) {
                            if (i + len > n) break
                            v = (v shl 8) or (bytes[i + len - 1].toInt() and 0xFF)
                            var r = 0
                            while (r < ranges.size) { if (ranges[r] == len && v >= ranges[r + 1] && v <= ranges[r + 2]) { found = true; break }; r += 3 }
                            if (found) { code = v; used = len; break }
                        }
                        if (!found) { used = minOf(2, n - i); code = if (used == 2) (code shl 8) or (bytes[i + 1].toInt() and 0xFF) else code }
                    }
                }
                i += used
                val w0 = font.width(code)
                val gx = (e + s.rise * cc).toFloat()
                val gy = (g + s.rise * d).toFloat()
                val adv = w0 * size * s.stretch
                // A font whose glyphs' meaning is only a guess gives none: each glyph is kept as a picture of itself.
                val text = if (font.guessed) null else font.text(code)
                val space = text == " " || text == "\u00A0" || (text == null && code == 32 && !font.composite && !font.guessed)
                if (em > 0.5f && gx >= clip[0] - em && gx <= clip[2] + em && gy >= clip[1] - em && gy <= clip[3] + em) {
                    if (!upright) {
                        if (!space && !hidden) turned(e + s.rise * cc, g + s.rise * d, adv * a, adv * b, cc / up * em * 0.8, d / up * em * 0.8)
                    } else {
                        val wide = (Math.abs(adv) * along).toFloat()
                        if (space) marks.glyph(gx, gy, wide, em, font, " ", flag or PageMarks.SPACE)
                        else if (text == null || text.isEmpty()) { marks.glyph(gx, gy, wide, em, font, "\uFFFD", flag or PageMarks.UNKNOWN); marks.unknown++ }
                        else marks.glyph(gx, gy, wide, em, font, text, flag)
                        if (hidden) marks.hidden++
                        val boxes = font.glyphBoxes
                        if (boxes != null && !space && code in 0..255 && boxes[code * 4 + 2] > boxes[code * 4]) {
                            // The glyph's own box, through the font size, the text matrix and the page's.
                            val x0 = boxes[code * 4] * size * s.stretch; val x1 = boxes[code * 4 + 2] * size * s.stretch
                            val y0 = boxes[code * 4 + 1] * size + s.rise; val y1 = boxes[code * 4 + 3] * size + s.rise
                            val ax = x0 * a + y0 * cc + e; val ay = x0 * b + y0 * d + g
                            val bx = x1 * a + y1 * cc + e; val by = x1 * b + y1 * d + g
                            marks.boxOfLast(minOf(ax, bx).toFloat(), minOf(ay, by).toFloat(), maxOf(ax, bx).toFloat(), maxOf(ay, by).toFloat())
                        }
                    }
                }
                var tx = adv + s.charSpace * s.stretch
                if (used == 1 && code == 32) tx += s.wordSpace * s.stretch
                e += tx * a
                g += tx * b
                moved += tx
            }
            tm = doubleArrayOf(tm[0], tm[1], tm[2], tm[3], tm[4] + moved * tm[0], tm[5] + moved * tm[1])
        }

        /** A box round a glyph that does not stand upright: from its start along its baseline, and up by its height. */
        private fun turned(x0: Double, y0: Double, dx: Double, dy: Double, ux: Double, uy: Double) {
            val xs = doubleArrayOf(x0, x0 + dx, x0 + ux, x0 + dx + ux)
            val ys = doubleArrayOf(y0, y0 + dy, y0 + uy, y0 + dy + uy)
            clipped(xs.min().toFloat(), ys.min().toFloat(), xs.max().toFloat(), ys.max().toFloat(), PageMarks.TURNED)
        }

        // ---- paths ----

        private fun point(x: Double, y: Double) {
            val c = state.ctm
            val px = (x * c[0] + y * c[2] + c[4]).toFloat()
            val py = (x * c[1] + y * c[3] + c[5]).toFloat()
            if (px < pathLeft) pathLeft = px
            if (px > pathRight) pathRight = px
            if (py < pathTop) pathTop = py
            if (py > pathBottom) pathBottom = py
        }

        private fun clearPath() {
            pathLeft = Float.MAX_VALUE; pathTop = Float.MAX_VALUE; pathRight = -Float.MAX_VALUE; pathBottom = -Float.MAX_VALUE
            pathParts = 0
            pathIsRect = false
        }

        private fun paint(stroke: Boolean, fill: Boolean) {
            if (pathRight >= pathLeft) {
                val marksPaper = (fill && !state.fillWhite) || (stroke && !state.strokeWhite)
                if (marksPaper) {
                    var l = pathLeft; var t = pathTop; var r = pathRight; var b = pathBottom
                    val c = state.ctm
                    val half = if (stroke) maxOf(0.2, state.lineWidth * Math.sqrt(Math.abs(c[0] * c[3] - c[1] * c[2])) / 2).toFloat() else 0f
                    val frame = stroke && !state.strokeWhite && (!fill || state.fillWhite) && pathIsRect && r - l > FRAME && b - t > FRAME
                    if (frame) {
                        // A rectangle only outlined marks its four sides, not what it holds: a box round text, a table's border.
                        clipped(l - half, t - half, r + half, t + half, PageMarks.STROKE)
                        clipped(l - half, b - half, r + half, b + half, PageMarks.STROKE)
                        clipped(l - half, t - half, l + half, b + half, PageMarks.STROKE)
                        clipped(r - half, t - half, r + half, b + half, PageMarks.STROKE)
                    } else {
                        // A stroked line is as wide as its pen.
                        l -= half; t -= half; r += half; b += half
                        clipped(l, t, r, b, if (stroke) PageMarks.STROKE else PageMarks.FILL)
                    }
                }
                if (clipNext) clipTo()
            }
            clipNext = false
            clearPath()
        }

        private fun clipTo() {
            if (pathRight < pathLeft) return
            val c = state.clip
            state.clip = floatArrayOf(maxOf(c[0], pathLeft), maxOf(c[1], pathTop), minOf(c[2], pathRight), minOf(c[3], pathBottom))
        }

        /** An image, drawn in the unit square of user space. */
        private fun unitSquare(kind: Int) {
            clearPath()
            point(0.0, 0.0); point(1.0, 0.0); point(1.0, 1.0); point(0.0, 1.0)
            clipped(pathLeft, pathTop, pathRight, pathBottom, kind)
            clearPath()
        }

        /** Keeps a box's part inside the clip, when any of it is. */
        private fun clipped(left: Float, top: Float, right: Float, bottom: Float, kind: Int) {
            val c = state.clip
            val l = maxOf(left, c[0]); val t = maxOf(top, c[1]); val r = minOf(right, c[2]); val b = minOf(bottom, c[3])
            if (r <= l || b <= t) return
            // A fill over most of the page is its background (a white or tinted sheet), not a mark on it.
            if (kind == PageMarks.FILL && (r - l) * (b - t) >= marks.width * marks.height * BACKGROUND) return
            if (marks.boxCount < MAX_BOXES) marks.box(l, t, r, b, kind)
        }

        private fun white(ops: List<Any?>): Boolean {
            if (ops.isEmpty() || ops.last() is PdfName) return false
            return when (ops.size) {
                1 -> num(ops, 0) >= WHITE
                3 -> num(ops, 0) >= WHITE && num(ops, 1) >= WHITE && num(ops, 2) >= WHITE
                4 -> num(ops, 0) + num(ops, 1) + num(ops, 2) + num(ops, 3) <= 1.0 - WHITE
                else -> false
            }
        }
    }

    private fun num(ops: List<Any?>, i: Int): Double = (ops.getOrNull(i) as? Number)?.toDouble() ?: 0.0

    private fun numbers(ops: List<Any?>, n: Int): DoubleArray = DoubleArray(n) { (ops[it] as? Number)?.toDouble() ?: 0.0 }

    /** A b c d e f: `m` then `n` (the specification's order, row vectors). */
    private fun multiply(m: DoubleArray, n: DoubleArray): DoubleArray = doubleArrayOf(
        m[0] * n[0] + m[1] * n[2],
        m[0] * n[1] + m[1] * n[3],
        m[2] * n[0] + m[3] * n[2],
        m[2] * n[1] + m[3] * n[3],
        m[4] * n[0] + m[5] * n[2] + n[4],
        m[4] * n[1] + m[5] * n[3] + n[5],
    )

    private companion object {
        const val MAX_CONTENT = 48 * 1024 * 1024
        const val MAX_OPERATORS = 4_000_000
        const val MAX_SAVED = 256
        const val MAX_DEPTH = 8
        const val MAX_BOXES = 200_000
        const val WHITE = 0.985
        /** An outlined rectangle at least this large each way (points) is a frame. */
        const val FRAME = 14f
        /** A fill over more of the page than this is its background, not a mark on it. */
        const val BACKGROUND = 0.6
    }
}
