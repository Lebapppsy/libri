package libri.engine.pages

import libri.engine.io.ByteSource
import libri.engine.reflow.PageText
import libri.engine.reflow.TextLine

/**
 * A PDF's pages as lines of text and boxes, for reflow. One file open, pages read as asked; every call under this
 * object's lock, so it may be asked from the reading thread and the page index's threads alike.
 */
class PdfPageText(source: ByteSource) {
    /** Why the file's objects could not be read, for the desk; empty when they were. */
    var why: String = ""
        private set
    private val file: PdfFile? = try { PdfFile(source) } catch (e: Exception) { why = e.toString(); null } catch (e: StackOverflowError) { why = "nested too deep"; null } catch (e: OutOfMemoryError) { why = "too large"; null }
    private val reader: PdfMarksReader? = file?.let { PdfMarksReader(it) }

    /** False for a file whose objects cannot be read, or that asks for a password: no page gives any text. */
    val readable: Boolean get() = synchronized(this) { file != null && !lockedNow() }

    private fun lockedNow(): Boolean = try { file!!.locked } catch (e: Exception) { true }

    /** How well a page's text is known: see [read]. */
    class Read(
        @JvmField val page: PageText,
        /** Characters shown, and how many of them the fonts could not name. */
        @JvmField val chars: Int,
        @JvmField val unknown: Int,
        /** Characters that mark nothing (a text layer under a scan). */
        @JvmField val hidden: Int,
    ) {
        /** The text cannot be trusted: too much of it is unnamed, or there is none though the page is marked. */
        val garbled: Boolean get() = chars > 0 && unknown > chars * 0.2f
    }

    /** Page `index` (from 0), or null when it cannot be read at all. */
    @Synchronized
    fun read(index: Int): Read? {
        val f = file ?: return null
        val r = reader ?: return null
        if (lockedNow()) return null
        f.trim()
        val marks = try {
            r.read(index)
        } catch (e: PdfBroken) {
            return null
        } catch (e: RuntimeException) {
            return null
        } catch (e: StackOverflowError) {
            return null
        } catch (e: OutOfMemoryError) {
            return null
        }
        return lines(marks)
    }

    private companion object {
        /** A run of glyphs in content order on one baseline. */
        class Piece(var left: Float, var right: Float, val baseline: Float, var size: Float) {
            /** Its tallest glyph's size, for its box; [size] is the size most of it is set in (the mean, by glyphs). */
            var tallest = size
            var sizes = 0f
            var glyphs = 0
            val text = StringBuilder()
            var styles = ByteArray(32)
            var n = 0
            /** Where the last glyph started, and what it was: a glyph printed twice for boldness is kept once. */
            var lastX = 0f
            var lastChar = '\u0000'
            /** Where the raised or lowered glyphs now being added began (NaN: the last glyph was neither). */
            var scriptFrom = Float.NaN

            /** Where each run of unnamed glyphs stands: left, top, right, bottom each ([TextLine.objects]). */
            var objects: FloatArray? = null
            var objectCount = 0

            fun add(chars: String, style: Int) {
                if (n + chars.length > styles.size) styles = styles.copyOf(maxOf(styles.size * 2, n + chars.length))
                for (c in chars) { text.append(c); styles[n++] = style.toByte() }
            }

            /** A glyph with no name and the box it stands in: joined to the run of them before it, or a new one. */
            fun unnamed(left: Float, top: Float, right: Float, bottom: Float, style: Int) {
                val o = objects
                if (o != null && n > 0 && text[n - 1] == TextLine.OBJECT && left - o[objectCount * 4 - 2] < size * 0.3f) {
                    val at = objectCount * 4 - 4
                    o[at] = minOf(o[at], left); o[at + 1] = minOf(o[at + 1], top); o[at + 2] = maxOf(o[at + 2], right); o[at + 3] = maxOf(o[at + 3], bottom)
                    return
                }
                var into = o ?: FloatArray(8)
                if (objectCount * 4 == into.size) into = into.copyOf(into.size * 2)
                into[objectCount * 4] = left; into[objectCount * 4 + 1] = top; into[objectCount * 4 + 2] = right; into[objectCount * 4 + 3] = bottom
                objects = into
                objectCount++
                add(TextLine.OBJECT.toString(), style or TextLine.UNKNOWN)
            }

            /** Another piece's words after this one's. */
            fun append(next: Piece) {
                add(next.text.toString(), 0)
                System.arraycopy(next.styles, 0, styles, n - next.n, next.n)
                val more = next.objects ?: return
                var into = objects ?: FloatArray(maxOf(8, next.objectCount * 4))
                if ((objectCount + next.objectCount) * 4 > into.size) into = into.copyOf((objectCount + next.objectCount) * 4)
                System.arraycopy(more, 0, into, objectCount * 4, next.objectCount * 4)
                objects = into
                objectCount += next.objectCount
            }
        }

        fun lines(m: PageMarks): Read {
            // Hidden text counts only when it is the page's text (a layer under a scan); stray hidden words do not.
            var shown = 0
            var artifacts = 0
            for (i in 0 until m.count) {
                val fl = m.flags[i].toInt()
                if (fl and PageMarks.SPACE != 0) continue
                if (fl and PageMarks.HIDDEN == 0) shown++
                if (fl and PageMarks.ARTIFACT != 0) artifacts++
            }
            val useHidden = m.hidden > 0 && shown < m.hidden / 4
            val dropArtifacts = artifacts > 0 && artifacts < (shown + m.hidden) * 0.2f
            val pieces = ArrayList<Piece>()
            var p: Piece? = null
            var chars = 0
            var unknown = 0
            // Mathematics set among the words: large symbols put on the line they belong to, and what is stacked (a
            // fraction, a root with its bar) kept whole as a picture in its place.
            val ys = baselines(m)
            val covered = stacked(m, ys, pieces)
            chars += pieces.size
            for (i in 0 until m.count) {
                val fl = m.flags[i].toInt()
                if (fl and PageMarks.HIDDEN != 0 && !useHidden) continue
                if (dropArtifacts && fl and PageMarks.ARTIFACT != 0) continue
                // Part of a picture made above: the words after it are a piece of their own, so it stands between them.
                if (covered != null && covered[i]) { p = null; continue }
                val x = m.x[i]
                val y = ys[i]
                val size = m.size[i]
                val font = m.font[i]!!
                val space = fl and PageMarks.SPACE != 0
                val cur = p
                var joins = false
                // A smaller glyph just after the piece, raised or lowered: a superscript or subscript of it (a note's mark,
                // an exponent, an index). It stays in the piece, where it stands among the words.
                var script = 0
                if (cur != null) {
                    val em = maxOf(size, cur.size)
                    val gap = x - cur.right
                    val shift = y - cur.baseline
                    // (An index under an exponent starts where the exponent did, not after it.)
                    val back = if (cur.scriptFrom.isNaN()) gap else x - cur.scriptFrom
                    if (!space && size <= cur.size * 0.86f && back > -cur.size * 0.3f && gap < cur.size * 0.35f && Math.abs(shift) <= cur.size * 0.65f && Math.abs(shift) > cur.size * 0.07f) {
                        script = if (shift < 0) TextLine.SUPER else TextLine.SUB
                    }
                    joins = script != 0 || Math.abs(y - cur.baseline) <= em * SAME_BASELINE && gap > -em * BACK && gap < em * NEXT_WORD &&
                        size > cur.size * 0.8f && size < cur.size * 1.25f
                    if (joins && !space && script == 0) {
                        // The same glyph again at almost the same place: bold made by printing twice.
                        val first = m.text[m.start[i]]
                        if (first == cur.lastChar && Math.abs(x - cur.lastX) < em * 0.12f) continue
                        if (gap > em * spaceGap(font) && cur.text.isNotEmpty() && cur.text[cur.text.length - 1] != ' ') cur.add(" ", 0)
                    }
                }
                if (space) {
                    if (cur != null && joins) {
                        if (cur.text.isNotEmpty() && cur.text[cur.text.length - 1] != ' ') cur.add(" ", 0)
                        cur.right = maxOf(cur.right, x + m.advance[i])
                    } else p = null
                    continue
                }
                val piece = if (cur != null && joins) cur else Piece(x, x, y, size).also { pieces.add(it); p = it }
                if (script == 0) piece.scriptFrom = Float.NaN else if (piece.scriptFrom.isNaN()) piece.scriptFrom = piece.right
                var style = script
                if (font.bold) style = style or TextLine.BOLD
                if (font.italic) style = style or TextLine.ITALIC
                if (font.mono) style = style or TextLine.MONO
                if (font.math) style = style or TextLine.MATH
                if (fl and PageMarks.UNKNOWN != 0) {
                    // No name for it: a picture of it stands among the words in its place.
                    unknown++
                    chars++
                    val wide = maxOf(m.advance[i], size * 0.25f)
                    // Its own box where the font gives one (with a hair round it); else the line's height from where it starts.
                    val gb = m.glyphBox
                    val own = gb != null && gb[i * 4 + 2] > gb[i * 4]
                    val line = maxOf(piece.size, size * 0.5f)
                    val l = if (own) gb!![i * 4] - 0.4f else x
                    val r = if (own) gb!![i * 4 + 2] + 0.4f else x + wide
                    val t = minOf(if (own) gb!![i * 4 + 1] - 0.4f else Float.MAX_VALUE, y - line * OBJECT_ASCENT)
                    val bt = maxOf(if (own) gb!![i * 4 + 3] + 0.4f else -Float.MAX_VALUE, y + line * OBJECT_DESCENT)
                    piece.unnamed(l, t, r, bt, style)
                    piece.lastX = x
                    piece.lastChar = TextLine.OBJECT
                    piece.right = maxOf(piece.right, r)
                    if (script == 0 && piece.glyphs == 0) { piece.sizes += size; piece.glyphs++ }
                    continue
                }
                var text = m.text.substring(m.start[i], m.start[i + 1])
                if (text.length > 1 && PdfGlyphs.hangOf(text[text.length - 1]) > 0f) text = text.substring(0, text.length - 1)
                // A ligature is its letters: the reader's own font joins them again, and a search finds the word.
                if (text.length == 1 && text[0] in '\uFB00'..'\uFB06') text = LIGATURES[text[0] - '\uFB00']
                // An accent printed on its own with its letter over it (TeX's way) is the accented letter.
                val accent = if (piece.n > 0 && piece === cur && text.length == 1 && Character.isLetter(text[0]) && x < cur.right - size * 0.08f) ACCENTS.indexOf(piece.text[piece.n - 1]) else -1
                if (accent >= 0) {
                    val base = if (text[0] == '\u0131') 'i' else if (text[0] == '\u0237') 'j' else text[0]
                    val made = java.text.Normalizer.normalize(base.toString() + COMBINING[accent], java.text.Normalizer.Form.NFC)
                    piece.text.setLength(piece.n - 1)
                    piece.n--
                    piece.add(made, style)
                } else piece.add(text, style)
                piece.lastX = x
                piece.lastChar = text[0]
                piece.right = maxOf(piece.right, x + maxOf(m.advance[i], size * 0.2f))
                if (script == 0) {
                    if (size > piece.tallest) piece.tallest = size
                    piece.sizes += size
                    piece.glyphs++
                    piece.size = piece.sizes / piece.glyphs
                }
                chars++
            }
            // Pieces on one baseline that nearly touch are one line, whatever order the content showed them in.
            for (piece in pieces) trim(piece)
            pieces.removeAll { it.n == 0 }
            pieces.sortWith(compareBy<Piece> { it.baseline }.thenBy { it.left })
            val lines = ArrayList<TextLine>(pieces.size)
            var i = 0
            while (i < pieces.size) {
                // The pieces whose baselines lie within a little of the first one's, left to right.
                var j = i + 1
                while (j < pieces.size && pieces[j].baseline - pieces[i].baseline <= maxOf(pieces[i].size, pieces[j].size) * SAME_BASELINE) j++
                val group = pieces.subList(i, j).sortedBy { it.left }
                var cur = group[0]
                for (k in 1 until group.size) {
                    val next = group[k]
                    val em = maxOf(cur.size, next.size)
                    val gap = next.left - cur.right
                    val alike = next.size > cur.size * 0.8f && next.size < cur.size * 1.25f
                    if (alike && gap > -em * BACK && gap < em * SAME_LINE) {
                        if (gap > em * 0.14f && cur.text[cur.text.length - 1] != ' ') cur.add(" ", 0)
                        cur.append(next)
                        cur.right = maxOf(cur.right, next.right)
                        cur.tallest = maxOf(cur.tallest, next.tallest)
                        cur.sizes += next.sizes
                        cur.glyphs += next.glyphs
                        if (cur.glyphs > 0) cur.size = cur.sizes / cur.glyphs
                    } else {
                        lines.add(line(cur))
                        cur = next
                    }
                }
                lines.add(line(cur))
                i = j
            }
            // Boxes: as the marks have them. One picture over the whole page is what a scan is.
            var covers = false
            for (b in 0 until m.boxCount) {
                if (m.boxKind[b].toInt() != PageMarks.IMAGE) continue
                val w = m.boxes[b * 4 + 2] - m.boxes[b * 4]
                val h = m.boxes[b * 4 + 3] - m.boxes[b * 4 + 1]
                if (w * h >= m.width * m.height * 0.7f) covers = true
            }
            val page = PageText(m.width, m.height, lines, m.boxes.copyOf(m.boxCount * 4), m.boxKind.copyOf(m.boxCount), scan = covers && (useHidden || chars == 0))
            return Read(page, chars, unknown, m.hidden)
        }

        /** How far, in ems, glyph `i` hangs below where it is set: by its name, else by what it is in a font of TeX's large symbols. */
        private fun hang(m: PageMarks, i: Int): Float {
            val from = m.start[i]
            val to = m.start[i + 1]
            if (to <= from || m.flags[i].toInt() and (PageMarks.SPACE or PageMarks.UNKNOWN) != 0) return 0f
            val named = PdfGlyphs.hangOf(m.text[to - 1])
            if (named > 0f) return named
            val font = m.font[i]!!
            if (to - from == 1 && font.extension) {
                val c = m.text[from]
                if (c == '\u221A') return 1.2f
                if (c in LARGE) return 1.0f
            }
            // The small root sign of TeX's symbol font hangs as the large ones do.
            if (to - from == 1 && font.texSymbols && m.text[from] == '\u221A') return 1.0f
            return 0f
        }

        /**
         * Each glyph's baseline. A large symbol of TeX's (a sum, a root, a tall bracket) is set from its top and centered on
         * the line's axis, a quarter em over the baseline: its baseline is worked out from how far it hangs, and is that of
         * the words beside it when there are some.
         */
        private fun baselines(m: PageMarks): FloatArray {
            val ys = m.y.copyOf(m.count)
            for (i in 0 until m.count) {
                val depth = hang(m, i)
                if (depth <= 0f) continue
                val size = m.size[i]
                val about = m.y[i] + (depth / 2f + AXIS) * size
                var best = -1
                var nearest = Float.MAX_VALUE
                for (j in maxOf(0, i - NEAR)..minOf(m.count - 1, i + NEAR)) {
                    if (j == i || m.flags[j].toInt() and PageMarks.SPACE != 0 || m.size[j] < size * 0.9f || m.size[j] > size * 1.25f) continue
                    if (Math.abs(m.y[j] - about) > size * 0.45f || hang(m, j) > 0f) continue
                    val d = Math.abs(m.x[j] - m.x[i])
                    if (d < nearest) { nearest = d; best = j }
                }
                ys[i] = if (best >= 0 && nearest < size * 12f) m.y[best] else about
            }
            return ys
        }

        /**
         * What is stacked among the words: a fraction (a short rule with glyphs right over it and right under it, and no
         * words going on beside them on their lines) and a root (the sign, its bar, what stands under the bar). Read glyph
         * by glyph these come out in the wrong order or lose their meaning, so each is one picture standing in the line,
         * centered on the line's axis. The pieces are added to `pieces`; the glyphs they cover are marked in what is returned
         * (null: none).
         */
        private fun stacked(m: PageMarks, ys: FloatArray, pieces: ArrayList<Piece>): BooleanArray? {
            var rules = 0
            for (b in 0 until m.boxCount) if (bar(m, b)) rules++
            // A page of many rules is ruled paper or a drawing: its bars are not looked into.
            if (rules == 0 || rules > MOST_BARS || m.count == 0) return null
            var covered: BooleanArray? = null
            val over = ArrayList<Int>()
            val under = ArrayList<Int>()
            for (b in 0 until m.boxCount) {
                if (!bar(m, b)) continue
                val l = m.boxes[b * 4]
                val r = m.boxes[b * 4 + 2]
                val ry = (m.boxes[b * 4 + 1] + m.boxes[b * 4 + 3]) / 2f
                over.clear(); under.clear()
                var radical = -1
                var big = 0f
                for (i in 0 until m.count) {
                    if (m.flags[i].toInt() and (PageMarks.SPACE or PageMarks.HIDDEN) != 0 || covered?.get(i) == true) continue
                    val s = m.size[i]
                    val mid = m.x[i] + m.advance[i] / 2f
                    // The root's sign ends where its bar starts, its top at the bar.
                    if (m.start[i + 1] > m.start[i] && m.text[m.start[i]] == '\u221A' && Math.abs(m.x[i] + m.advance[i] - l) < s * 0.3f &&
                        (Math.abs(m.y[i] - ry) < s * 0.3f || (ys[i] - ry > s * 0.4f && ys[i] - ry < s * 1.3f))) radical = i
                    if (mid < l - 0.5f || mid > r + 0.5f) continue
                    val d = ys[i] - ry
                    // A fraction's rows stand close to its rule; the lines of text over and under one in a line are farther.
                    if (d < -s * 0.05f && d > -s * 0.75f) { over.add(i); big = maxOf(big, s) }
                    else if (d > s * 0.35f && d < s * 1.3f) { under.add(i); big = maxOf(big, s) }
                }
                val fraction = over.isNotEmpty() && under.isNotEmpty() && over.size <= MOST_STACKED && under.size <= MOST_STACKED &&
                    r - l <= big * 9f && alone(m, ys, over, l, r) && alone(m, ys, under, l, r)
                // (Over a root's bar there may be the line above; under it there must be what the root is of.)
                val root = radical >= 0 && under.isNotEmpty() && under.size <= MOST_STACKED
                if (!fraction && !root) continue
                val marks = covered ?: BooleanArray(m.count).also { covered = it }
                var left = l - 0.6f
                var right = r + 0.6f
                var top = ry - 1f
                var bottom = ry + 1f
                var base = Float.NaN
                var em = big
                if (fraction && !root) {
                    // Everything between the rule's ends from its upper row to its lower: the rows and what is raised or lowered on them.
                    val from = over.minOf { ys[it] } - big * 0.5f
                    val to = under.maxOf { ys[it] } + big * 0.35f
                    for (i in 0 until m.count) {
                        if (m.flags[i].toInt() and (PageMarks.SPACE or PageMarks.HIDDEN) != 0 || marks[i]) continue
                        val mid = m.x[i] + m.advance[i] / 2f
                        if (mid < l - 0.5f || mid > r + 0.5f || ys[i] < from || ys[i] > to) continue
                        marks[i] = true
                        top = minOf(top, ys[i] - m.size[i] * ASCENT); bottom = maxOf(bottom, ys[i] + m.size[i] * DESCENT)
                    }
                    // The line it stands in: the nearest words beside it whose axis the rule is on.
                    var nearest = Float.MAX_VALUE
                    for (i in 0 until m.count) {
                        if (m.flags[i].toInt() and (PageMarks.SPACE or PageMarks.HIDDEN) != 0 || marks[i]) continue
                        val s = m.size[i]
                        val d = ys[i] - ry
                        if (d < s * 0.08f || d > s * 0.45f || s < big * 0.9f) continue
                        val gap = if (m.x[i] > r) m.x[i] - r else if (m.x[i] + m.advance[i] < l) l - m.x[i] - m.advance[i] else continue
                        if (gap < nearest && gap < s * 4f) { nearest = gap; base = ys[i]; em = s }
                    }
                    if (base.isNaN()) base = ry + big * AXIS
                } else {
                    val s = m.size[radical]
                    em = s
                    marks[radical] = true
                    left = m.x[radical] - 0.4f
                    for (i in under) {
                        marks[i] = true
                        bottom = maxOf(bottom, ys[i] + m.size[i] * DESCENT)
                        // The root's own letters are on the line; what is lowered among them is smaller.
                        if (m.size[i] >= s * 0.9f && (base.isNaN() || ys[i] > base)) base = ys[i]
                    }
                    if (base.isNaN()) base = under.maxOf { ys[it] }
                    top = ry - s * 0.1f
                    bottom = maxOf(bottom, base + s * DESCENT)
                }
                // Centered on the line's axis, as it was set: the reader's page stands it so again.
                val axis = base - em * OBJECT_AXIS
                val half = maxOf(axis - top, bottom - axis) + 0.4f
                val piece = Piece(left, right, base, em)
                piece.unnamed(left, axis - half, right, axis + half, TextLine.MATH)
                piece.sizes = em
                piece.glyphs = 1
                piece.lastChar = TextLine.OBJECT
                pieces.add(piece)
            }
            return covered
        }

        /** A thin level rule no longer than a formula's bar. */
        private fun bar(m: PageMarks, b: Int): Boolean {
            // (Filled, stroked, or a picture one dot high: old converters draw a rule so.)
            if (m.boxKind[b].toInt() == PageMarks.TURNED) return false
            val w = m.boxes[b * 4 + 2] - m.boxes[b * 4]
            val h = m.boxes[b * 4 + 3] - m.boxes[b * 4 + 1]
            return h <= 1.6f && w >= 2.5f && w <= 130f
        }

        /** Whether the glyphs `of`, between `l` and `r`, have no words going on beside them on their line: a row of a fraction, not a line of text with a rule by it. */
        private fun alone(m: PageMarks, ys: FloatArray, of: List<Int>, l: Float, r: Float): Boolean {
            for (g in 0 until m.count) {
                if (m.flags[g].toInt() and (PageMarks.SPACE or PageMarks.HIDDEN) != 0) continue
                val x0 = m.x[g]
                val x1 = x0 + m.advance[g]
                val mid = (x0 + x1) / 2f
                if (mid >= l - 0.5f && mid <= r + 0.5f) continue
                for (a in of) {
                    val s = m.size[a]
                    if (Math.abs(ys[g] - ys[a]) > s * 0.12f || m.size[g] < s * 0.8f || m.size[g] > s * 1.25f) continue
                    // (No farther than a word is from the next: an exponent a little way on may be level with a numerator.)
                    if ((x1 > l - s * 0.45f && x1 <= l + s * 0.1f) || (x0 >= r - s * 0.1f && x0 < r + s * 0.45f)) return false
                }
            }
            return true
        }

        private fun trim(p: Piece) {
            var end = p.n
            while (end > 0 && p.text[end - 1] == ' ') end--
            if (end != p.n) { p.text.setLength(end); p.n = end }
        }

        private fun line(p: Piece): TextLine {
            trim(p)
            var top = p.baseline - p.tallest * ASCENT
            var bottom = p.baseline + p.tallest * DESCENT
            var left = p.left
            // A piece that is only pictures of glyphs is as large as they are: its own size is not known.
            val o = p.objects
            if (o != null) for (k in 0 until p.objectCount) { left = minOf(left, o[k * 4]); top = minOf(top, o[k * 4 + 1]); bottom = maxOf(bottom, o[k * 4 + 3]) }
            return TextLine(left, top, p.right, bottom, p.baseline, p.size, p.text.toString(), p.styles.copyOf(p.n), o?.copyOf(p.objectCount * 4))
        }

        /** The gap, in ems, from which two glyphs are two words: half the font's space, within what type allows. */
        private fun spaceGap(font: PdfFont): Float = (font.spaceWidth * 0.5f).coerceIn(0.11f, 0.2f)

        val LIGATURES = arrayOf("ff", "fi", "fl", "ffi", "ffl", "st", "st")
        /** Accents that stand alone, and the combining mark each is. */
        const val ACCENTS = "\u00A8\u00B4`\u02C6\u02DC\u02C7\u02D8\u00AF\u02D9\u02DA\u00B8\u02DD\u02DB^~"
        const val COMBINING = "\u0308\u0301\u0300\u0302\u0303\u030C\u0306\u0304\u0307\u030A\u0327\u030B\u0328\u0302\u0303"

        /** Baselines this near (in ems) are one line. */
        const val SAME_BASELINE = 0.1f
        /** How far back the next glyph may start (an accent over its letter, a kern). */
        const val BACK = 0.62f
        /** The widest gap, in ems, between a glyph and the next shown after it for both to be one piece. */
        const val NEXT_WORD = 1.2f
        /** The widest gap between two pieces of one line that the content did not show one after the other. */
        const val SAME_LINE = 0.75f
        /** A picture of unnamed glyphs reaches this far above and below their baseline, in ems: room for a tall letter and a tail. */
        const val OBJECT_ASCENT = 0.86f
        const val OBJECT_DESCENT = 0.3f
        /** A line's box above and below its baseline, in ems. */
        const val ASCENT = 0.75f
        const val DESCENT = 0.25f
        /** The line's axis over its baseline, in ems: where a fraction's rule is, and what a large symbol is centered on. */
        const val AXIS = 0.25f
        /** Where the middle of a picture standing in a line is, over the baseline, in ems ([OBJECT_ASCENT] and [OBJECT_DESCENT]). */
        const val OBJECT_AXIS = (OBJECT_ASCENT - OBJECT_DESCENT) / 2f
        /** How many glyphs each side of a large symbol are asked for the line it is on. */
        const val NEAR = 24
        /** A page with more thin rules than this is not searched for fractions; a fraction's row has no more glyphs than [MOST_STACKED]. */
        const val MOST_BARS = 400
        const val MOST_STACKED = 28
        /** TeX's large operators, as their characters. */
        const val LARGE = "\u2211\u220F\u2210\u222B\u222E\u22C3\u22C2\u2A04\u2A06\u22C1\u22C0\u2A01\u2A02\u2A00"
    }
}
