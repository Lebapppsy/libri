package libri.engine.pages

/*
 * A PDF's fonts as far as reading a page's words needs them: which characters a code stands for and how far it moves
 * the pen. Nothing is drawn with them. Written from ISO 32000-1, 9.5 to 9.10, Adobe's Type 1 format and Technical
 * Note 5176 (CFF) for a font's own encoding, and Technical Note 5014 (CMaps).
 */

/** One font of a page. [text] and [width] are asked once per glyph shown, so both are array reads for a simple font. */
internal class PdfFont {
    @JvmField var name = ""
    @JvmField var bold = false
    @JvmField var italic = false
    @JvmField var mono = false
    /** A font of mathematical symbols or letters (TeX's math italic, a symbol font): its runs are not prose. */
    @JvmField var math = false
    @JvmField var type3 = false
    /** A font of TeX's large symbols (sums, roots, tall brackets): each hangs below where it is set. */
    @JvmField var extension = false
    @JvmField var texSymbols = false

    /** A composite font: codes of [codeBytes] bytes (or as [ranges] say), widths by CID. */
    @JvmField var composite = false
    @JvmField var codeBytes = 1
    /** Codespace ranges of a CMap with codes of mixed lengths: (bytes, low, high) each; null when every code is [codeBytes] long. */
    @JvmField var ranges: IntArray? = null
    /** A two-byte code is its own UTF-16 unit (the predefined UCS2 and UTF16 CMaps). */
    @JvmField var codeIsUnicode = false

    /** How much of the font's text is a guess (no ToUnicode map, no encoding that names its glyphs). */
    @JvmField var guessed = false

    /** Simple fonts: what each code is and how wide, in ems. */
    @JvmField val simpleText = arrayOfNulls<String>(256)
    @JvmField val simpleWidth = FloatArray(256)

    /** Composite fonts: ToUnicode by code, widths by CID (a code is its CID unless [cidOf] says otherwise). */
    @JvmField var cidText: HashMap<Int, String>? = null
    /** Long runs of a ToUnicode map kept as (low, high, first character) rather than one entry a code. */
    @JvmField var cidTextRuns: IntArray? = null
    @JvmField var cidWidth: HashMap<Int, Float>? = null
    @JvmField var cidWidthRuns: FloatArray? = null
    @JvmField var cidOf: HashMap<Int, Int>? = null
    @JvmField var defaultWidth = 1f

    /**
     * A Type 3 font's glyphs' own boxes, by code: left, bottom, right, top in text units at size 1, as each glyph's
     * procedure states them (d1). Such fonts are often set glyph by glyph with no advance at all, so the box is the only
     * word on where a glyph is. Null for other fonts; a glyph with no box has four zeros.
     */
    @JvmField var glyphBoxes: FloatArray? = null

    /** A size 1 glyph's height against the font size: 1 but for a Type 3 font whose glyphs are not drawn 1000 to the em. */
    @JvmField var scale = 1f


    /** The width of a space, in ems, to tell a gap between words from one between letters. */
    @JvmField var spaceWidth = 0.28f

    fun text(code: Int): String? {
        if (!composite) return if (code in 0..255) simpleText[code] else null
        cidText?.get(code)?.let { return it }
        cidTextRuns?.let { r ->
            var i = 0
            while (i < r.size) {
                if (code >= r[i] && code <= r[i + 1]) return String(Character.toChars(r[i + 2] + (code - r[i])))
                i += 3
            }
        }
        if (codeIsUnicode && code in 0x20..0xFFFF && (code < 0xD800 || code > 0xDFFF)) return code.toChar().toString()
        return null
    }

    fun width(code: Int): Float {
        if (!composite) return if (code in 0..255) simpleWidth[code] else defaultWidth
        val cid = cidOf?.get(code) ?: code
        cidWidth?.get(cid)?.let { return it }
        cidWidthRuns?.let { r ->
            var i = 0
            while (i < r.size) {
                if (cid >= r[i] && cid <= r[i + 1]) return r[i + 2]
                i += 3
            }
        }
        return defaultWidth
    }
}

/** Reads a file's fonts, each once. Not thread-safe, like the [PdfFile] it reads. */
internal class PdfFonts(private val f: PdfFile) {
    /** The fonts read last, by their object: a book of a thousand pages may have thousands, a page uses a handful. */
    private val byObject = object : LinkedHashMap<Int, PdfFont>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PdfFont>?): Boolean = size > KEPT_FONTS
    }

    /** The font a page's resources name; never null: a font that cannot be read is one whose text is a guess. */
    fun font(entry: Any?): PdfFont {
        val num = (entry as? PdfRef)?.num ?: -1
        if (num >= 0) byObject[num]?.let { return it }
        val font = try {
            read(f.dict(entry) ?: throw PdfBroken("a font that is not a dictionary"))
        } catch (e: PdfBroken) {
            broken()
        } catch (e: RuntimeException) {
            broken()
        }
        if (num >= 0) byObject[num] = font
        return font
    }

    private fun broken(): PdfFont = PdfFont().also { font ->
        font.guessed = true
        for (c in 32..255) { font.simpleText[c] = PdfGlyphs.WIN_ANSI[c].takeIf { it != '\u0000' }?.toString(); font.simpleWidth[c] = 0.5f }
    }

    private fun read(d: PdfDict): PdfFont {
        val font = PdfFont()
        val subtype = f.name(d["Subtype"]) ?: ""
        font.name = (f.name(d["BaseFont"]) ?: f.name(d["Name"]) ?: "").let { if (it.length > 7 && it[6] == '+') it.substring(7) else it }
        if (subtype == "Type0") composite(d, font) else simple(d, subtype, font)
        look(font)
        return font
    }

    // ---- simple fonts ----

    private fun simple(d: PdfDict, subtype: String, font: PdfFont) {
        val descriptor = f.dict(d["FontDescriptor"])
        flags(descriptor, font)
        font.type3 = subtype == "Type3"
        val symbolic = ((f.number(descriptor?.get("Flags"))?.toInt() ?: 0) and 4) != 0
        val standard = standardFont(font.name)

        // What each code is: the encoding's own table, then its differences, then the ToUnicode map over both.
        val encoding = f.resolve(d["Encoding"])
        val encodingDict = encoding as? PdfDict
        val baseName = (encoding as? PdfName)?.name ?: f.name(encodingDict?.get("BaseEncoding"))
        var named = true
        var base: Array<String?>? = when (baseName) {
            "WinAnsiEncoding" -> strings(PdfGlyphs.WIN_ANSI)
            "MacRomanEncoding" -> strings(PdfGlyphs.MAC_ROMAN)
            "StandardEncoding" -> strings(PdfGlyphs.STANDARD)
            else -> null
        }
        if (base == null) {
            base = when {
                font.type3 -> arrayOfNulls(256)
                standard == SYMBOL -> strings(PdfGlyphs.SYMBOL)
                standard == DINGBATS -> arrayOfNulls(256)
                else -> ownEncoding(descriptor)
            }
            if (base == null) {
                named = false
                // No font file to ask: a symbolic font's codes are its own; any other is taken as Windows text.
                base = if (subtype == "TrueType" || !symbolic) strings(PdfGlyphs.WIN_ANSI) else strings(PdfGlyphs.STANDARD)
                if (symbolic && looksLikeSymbol(font.name)) base = strings(PdfGlyphs.SYMBOL)
            }
        }
        var unknown = 0
        var differences = 0
        val glyphNames = if (font.type3) arrayOfNulls<String>(256) else null
        (f.array(encodingDict?.get("Differences")))?.let { list ->
            var code = 0
            for (item in list) {
                when (val v = f.resolve(item)) {
                    is Number -> code = v.toInt()
                    is PdfName -> {
                        if (code in 0..255) {
                            differences++
                            glyphNames?.set(code, v.name)
                            // A name of one character is that character: what converters call the glyphs of a font whose
                            // own names are lost. In a bitmap font it is the code in TeX's encoding.
                            val one = if (v.name.length == 1) v.name[0] else '\u0000'
                            val t = when {
                                one == '\u0000' -> PdfGlyphs.text(v.name)
                                font.type3 && one.code < 128 -> PdfGlyphs.TEX_TEXT[one.code].takeIf { it != '\u0000' }?.toString()
                                one.code >= 32 -> one.toString()
                                else -> null
                            }
                            if (t != null) base[code] = t
                            else if (v.name != ".notdef") {
                                // "a97", "g97", "char97": the code in the font's own encoding, which for a bitmap font is TeX's.
                                val n = numbered(v.name)
                                base[code] = if (n in 0..255) (if (font.type3) PdfGlyphs.TEX_TEXT[n] else PdfGlyphs.WIN_ANSI[n]).takeIf { it != '\u0000' }?.toString() else null
                                unknown++
                            }
                        }
                        code++
                    }
                }
            }
        }
        if (font.type3 && differences == 0) {
            // A Type 3 font with no names at all: its codes taken as TeX's text encoding, a guess.
            for (c in 0..255) base[c] = PdfGlyphs.TEX_TEXT[c].takeIf { it != '\u0000' }?.toString()
            unknown = 1
        }
        val toUnicode = f.stream(d["ToUnicode"])?.let { cmap(it) }
        var mapped = 0
        if (toUnicode != null) {
            for ((code, text) in toUnicode.text) if (code in 0..255 && usable(text)) { base[code] = text; mapped++ }
            toUnicode.runs?.let { r ->
                var i = 0
                while (i < r.size) {
                    for (code in maxOf(0, r[i])..minOf(255, r[i + 1])) { base[code] = String(Character.toChars(r[i + 2] + (code - r[i]))); mapped++ }
                    i += 3
                }
            }
        }
        for (c in 0..255) font.simpleText[c] = base[c]
        // A guess: glyph names that say nothing. (A symbolic font with no encoding at all is most often plain text in a
        // subset font, read rightly as Windows text; where it is not, the page's text reads as garbled and is recognized.)
        font.guessed = mapped == 0 && unknown > 0 && unknown > differences / 4

        // How wide each code is.
        val first = f.number(d["FirstChar"])?.toInt() ?: 0
        val widths = f.array(d["Widths"])
        val missing = (f.number(descriptor?.get("MissingWidth")) ?: 0.0).toFloat() / 1000f
        var unit = 0.001f
        if (font.type3) {
            val m = f.array(d["FontMatrix"])?.map { f.number(it) ?: 0.0 }
            if (m != null && m.size == 6 && m[0] != 0.0) {
                unit = Math.abs(m[0]).toFloat()
                // Glyphs drawn 1000 to the em need nothing. A bitmap font's are drawn in dots: its em is taken from its
                // widths (text type is about half an em wide on average), its box being as often wrong as right.
                if (Math.abs(unit - 0.001f) > 1e-5f && widths0(d) > 0f) font.scale = (widths0(d) * unit / 0.5f).coerceIn(0.02f, 2000f)
            }
        }
        if (glyphNames != null) type3Boxes(d, glyphNames, font)
        if (widths != null) {
            for (c in 0..255) font.simpleWidth[c] = missing
            for (i in widths.indices) {
                val c = first + i
                if (c in 0..255) font.simpleWidth[c] = ((f.number(widths[i]) ?: 0.0) * unit).toFloat()
            }
            font.defaultWidth = if (missing > 0f) missing else 0.5f
        } else {
            val table = STANDARD_WIDTHS[standard]
            for (c in 0..255) {
                val ch = base[c]?.firstOrNull() ?: ' '
                font.simpleWidth[c] = when {
                    table == null -> 0.6f
                    ch.code in 32..126 -> table[ch.code - 32] / 1000f
                    ch == '\u2019' || ch == '\u2018' -> table['\''.code - 32] / 1000f + 0.05f
                    else -> table['n'.code - 32] / 1000f
                }
            }
            font.defaultWidth = 0.5f
        }
        // The space's width, for telling word gaps: the code that is a space, when it has a width.
        for (c in 0..255) if (base[c] == " " && font.simpleWidth[c] > 0.05f) { font.spaceWidth = font.simpleWidth[c] / font.scale; break }
    }

    /** Each glyph's box from the start of its procedure: "wx wy llx lly urx ury d1". */
    private fun type3Boxes(d: PdfDict, names: Array<String?>, font: PdfFont) {
        val procs = f.dict(d["CharProcs"]) ?: return
        val m = f.array(d["FontMatrix"])?.map { f.number(it) ?: 0.0 }?.takeIf { it.size == 6 } ?: return
        val boxes = FloatArray(256 * 4)
        var any = false
        for (c in 0..255) {
            val name = names[c] ?: continue
            val proc = try { f.stream(procs[name]) } catch (e: PdfBroken) { null } ?: continue
            val data = try { f.decoded(proc, MAX_GLYPH, loose = true) } catch (e: PdfBroken) { continue }
            val lx = PdfLexer(ArrayBytes(if (data.size > 256) data.copyOf(256) else data), 0)
            val v = DoubleArray(6)
            var n = 0
            try {
                while (n <= 6) {
                    val t = lx.next()
                    if (t is Number && n < 6) { v[n++] = t.toDouble(); continue }
                    if (t is PdfWord && t.word == "d1" && n == 6 && v[4] > v[2] && v[5] > v[3]) {
                        // Glyph space to text space, by the font's matrix: its scale each way (and which way up).
                        val x0 = v[2] * m[0]; val x1 = v[4] * m[0]; val y0 = v[3] * m[3]; val y1 = v[5] * m[3]
                        boxes[c * 4] = minOf(x0, x1).toFloat(); boxes[c * 4 + 1] = minOf(y0, y1).toFloat()
                        boxes[c * 4 + 2] = maxOf(x0, x1).toFloat(); boxes[c * 4 + 3] = maxOf(y0, y1).toFloat()
                        any = true
                    }
                    break
                }
            } catch (e: PdfBroken) {
                // a glyph that does not say has no box
            }
        }
        if (!any) return
        font.glyphBoxes = boxes
        // A font set with no advances gives no widths to tell its size by: its tallest glyph is about three quarters of an em.
        if (font.scale == 1f && Math.abs(Math.abs(m[0]) - 0.001) > 1e-5 && widths0(d) == 0f) {
            var tall = 0f
            for (c in 0..255) tall = maxOf(tall, boxes[c * 4 + 3] - boxes[c * 4 + 1])
            if (tall > 0f) font.scale = (tall / 0.75f).coerceIn(0.02f, 2000f)
        }
    }

    /** The mean of a font's widths that are not 0, in its own units; 0 when it has none. */
    private fun widths0(d: PdfDict): Float {
        val widths = f.array(d["Widths"]) ?: return 0f
        var sum = 0.0
        var n = 0
        for (w in widths) { val v = f.number(w) ?: 0.0; if (v > 0) { sum += v; n++ } }
        return if (n == 0) 0f else (sum / n).toFloat()
    }

    private fun strings(e: CharArray): Array<String?> = Array(256) { if (e[it] == '\u0000') null else e[it].toString() }

    private fun usable(text: String): Boolean = text.isNotEmpty() && text[0] != '\u0000' && text[0] != '\uFFFD'

    /** The number in a glyph name that is only a number with a letter or a word before it ("a97", "char97"), or -1. */
    private fun numbered(name: String): Int {
        var i = 0
        while (i < name.length && !name[i].isDigit()) i++
        if (i == 0 && name.length > 3 || i > 6 || i == name.length || name.length - i > 3) return -1
        return name.substring(i).toIntOrNull() ?: -1
    }

    private fun looksLikeSymbol(name: String): Boolean = name.equals("Symbol", true) || name.startsWith("Symbol", true) && !name.contains("Neu", true) || name.contains("SymbolMT", true)

    /** The font program's own encoding: a Type 1 font's /Encoding array, or a CFF font's encoding and charset. */
    private fun ownEncoding(descriptor: PdfDict?): Array<String?>? {
        descriptor ?: return null
        try {
            f.stream(descriptor["FontFile"])?.let { s ->
                val bytes = f.decoded(s, MAX_FONT, loose = true)
                val clear = (f.number(s.dict["Length1"])?.toInt() ?: bytes.size).coerceIn(0, bytes.size)
                return type1Encoding(String(bytes, 0, minOf(clear, MAX_CLEAR), Charsets.ISO_8859_1))
            }
            f.stream(descriptor["FontFile3"])?.let { s ->
                val kind = f.name(s.dict["Subtype"])
                if (kind == "Type1C") return Cff(f.decoded(s, MAX_FONT, loose = true)).encoding()
            }
        } catch (e: PdfBroken) {
            // a font file that cannot be read says nothing
        } catch (e: RuntimeException) {
        }
        return null
    }

    /** A Type 1 font's encoding from its clear part: "/Encoding StandardEncoding def", or an array filled by "dup 65 /A put". */
    private fun type1Encoding(clear: String): Array<String?>? {
        val at = clear.indexOf("/Encoding")
        if (at < 0) return null
        val rest = clear.substring(at + 9, minOf(clear.length, at + 9 + 24_000))
        if (rest.trimStart().startsWith("StandardEncoding")) return strings(PdfGlyphs.STANDARD)
        val out = arrayOfNulls<String>(256)
        var found = 0
        for (m in DUP_PUT.findAll(rest)) {
            val code = m.groupValues[1].toIntOrNull() ?: continue
            if (code in 0..255) { out[code] = PdfGlyphs.text(m.groupValues[2]); found++ }
        }
        return if (found > 0) out else null
    }

    // ---- composite fonts ----

    private fun composite(d: PdfDict, font: PdfFont) {
        font.composite = true
        font.codeBytes = 2
        val descendant = f.dict(f.array(d["DescendantFonts"])?.firstOrNull())
        val descriptor = f.dict(descendant?.get("FontDescriptor"))
        flags(descriptor, font)
        when (val encoding = f.resolve(d["Encoding"])) {
            is PdfName -> {
                val n = encoding.name
                if (!n.startsWith("Identity")) {
                    if (n.contains("UCS2") || n.contains("UTF16")) font.codeIsUnicode = true else font.guessed = true
                }
            }
            is PdfStream -> {
                val map = cmap(encoding)
                map.ranges?.let { r ->
                    val lengths = (0 until r.size / 3).map { r[it * 3] }.distinct()
                    if (lengths.size == 1) font.codeBytes = lengths[0].coerceIn(1, 4) else font.ranges = r
                }
                if (map.cids.isNotEmpty()) font.cidOf = map.cids
            }
        }
        val toUnicode = f.stream(d["ToUnicode"])?.let { cmap(it) }
        if (toUnicode != null && (toUnicode.text.isNotEmpty() || toUnicode.runs != null)) {
            font.cidText = toUnicode.text
            font.cidTextRuns = toUnicode.runs
            font.guessed = false
        } else if (!font.codeIsUnicode) {
            font.guessed = true
        }
        // Widths by CID: "c [w1 w2 …]" and "first last w".
        font.defaultWidth = ((f.number(descendant?.get("DW")) ?: 1000.0) / 1000.0).toFloat()
        f.array(descendant?.get("W"))?.let { w ->
            val each = HashMap<Int, Float>()
            val runs = ArrayList<Float>()
            var i = 0
            while (i < w.size) {
                val first = f.number(w[i])?.toInt() ?: break
                val next = f.resolve(w.getOrNull(i + 1))
                if (next is List<*>) {
                    for ((k, v) in next.withIndex()) each[first + k] = ((f.number(v) ?: 0.0) / 1000.0).toFloat()
                    i += 2
                } else {
                    val last = (next as? Number)?.toInt() ?: break
                    val width = ((f.number(w.getOrNull(i + 2)) ?: break) / 1000.0).toFloat()
                    if (last - first < 64) for (c in first..last) each[c] = width else { runs.add(first.toFloat()); runs.add(last.toFloat()); runs.add(width) }
                    i += 3
                }
            }
            font.cidWidth = each
            if (runs.isNotEmpty()) font.cidWidthRuns = runs.toFloatArray()
        }
        // A space is code 32 in most composite fonts made from text; its width when the font gives one.
        font.cidText?.let { t -> for ((code, text) in t) if (text == " ") { val sw = font.width(code); if (sw > 0.05f) font.spaceWidth = sw; break } }
    }

    // ---- CMaps ----

    class CMap {
        val text = HashMap<Int, String>()
        var runs: IntArray? = null
        var ranges: IntArray? = null
        val cids = HashMap<Int, Int>()
    }

    /** A CMap stream: its codespace ranges, its bfchar and bfrange entries (ToUnicode) and its cidchar and cidrange ones. */
    private fun cmap(s: PdfStream): CMap {
        val map = CMap()
        val data = try { f.decoded(s, MAX_CMAP, loose = true) } catch (e: PdfBroken) { return map }
        val lx = PdfLexer(ArrayBytes(data), 0)
        val runs = ArrayList<Int>()
        val ranges = ArrayList<Int>()
        var steps = 0
        try {
            while (++steps < 2_000_000) {
                val t = lx.next()
                if (t === PdfLexer.END) break
                if (t !is PdfWord) continue
                when (t.word) {
                    "begincodespacerange" -> while (true) {
                        val lo = lx.next()
                        if (lo !is PdfString) break
                        val hi = lx.next() as? PdfString ?: break
                        ranges.add(lo.bytes.size); ranges.add(code(lo.bytes)); ranges.add(code(hi.bytes))
                    }
                    "beginbfchar" -> while (true) {
                        val src = lx.next()
                        if (src !is PdfString) break
                        val dst = lx.next()
                        val text = when (dst) {
                            is PdfString -> utf16(dst.bytes)
                            is PdfName -> PdfGlyphs.text(dst.name)
                            else -> null
                        }
                        if (text != null && text.isNotEmpty()) map.text[code(src.bytes)] = text
                    }
                    "beginbfrange" -> while (true) {
                        val lo = lx.next()
                        if (lo !is PdfString) break
                        val hi = lx.next() as? PdfString ?: break
                        val a = code(lo.bytes)
                        val b = code(hi.bytes)
                        when (val dst = lx.next()) {
                            is PdfString -> {
                                val text = utf16(dst.bytes)
                                if (text.isEmpty() || b < a) continue
                                if (b - a < 256) {
                                    // The last character counts up; anything before it stays.
                                    val head = text.substring(0, text.length - Character.charCount(text.codePointBefore(text.length)))
                                    val start = text.codePointBefore(text.length)
                                    for (c in a..b) map.text[c] = head + String(Character.toChars(minOf(0x10FFFF, start + (c - a))))
                                } else if (text.codePointCount(0, text.length) == 1) {
                                    runs.add(a); runs.add(b); runs.add(text.codePointAt(0))
                                }
                            }
                            is List<*> -> for ((k, v) in dst.withIndex()) {
                                if (a + k > b) break
                                val text = (v as? PdfString)?.let { utf16(it.bytes) } ?: continue
                                if (text.isNotEmpty()) map.text[a + k] = text
                            }
                            else -> {}
                        }
                    }
                    "begincidchar" -> while (true) {
                        val src = lx.next()
                        if (src !is PdfString) break
                        val cid = lx.next() as? Long ?: break
                        map.cids[code(src.bytes)] = cid.toInt()
                    }
                    "begincidrange" -> while (true) {
                        val lo = lx.next()
                        if (lo !is PdfString) break
                        val hi = lx.next() as? PdfString ?: break
                        val cid = lx.next() as? Long ?: break
                        val a = code(lo.bytes)
                        val b = code(hi.bytes)
                        // A range that maps each code to itself says nothing new; a long one that does not is not kept.
                        if (cid.toInt() != a && b - a < 4096) for (c in a..b) map.cids[c] = cid.toInt() + (c - a)
                    }
                }
            }
        } catch (e: PdfBroken) {
            // what was read stays
        }
        if (runs.isNotEmpty()) map.runs = runs.toIntArray()
        if (ranges.isNotEmpty()) map.ranges = ranges.toIntArray()
        return map
    }

    private fun code(b: ByteArray): Int {
        var v = 0
        for (x in b) v = (v shl 8) or (x.toInt() and 0xFF)
        return v
    }

    private fun utf16(b: ByteArray): String {
        if (b.size == 1) return (b[0].toInt() and 0xFF).toChar().toString()
        val n = b.size / 2
        val chars = CharArray(n) { (((b[it * 2].toInt() and 0xFF) shl 8) or (b[it * 2 + 1].toInt() and 0xFF)).toChar() }
        var end = n
        while (end > 0 && chars[end - 1] == '\u0000') end--
        return String(chars, 0, end)
    }

    // ---- what a font looks like ----

    private fun flags(descriptor: PdfDict?, font: PdfFont) {
        descriptor ?: return
        val flags = f.number(descriptor["Flags"])?.toInt() ?: 0
        if (flags and 1 != 0) font.mono = true
        if (flags and 64 != 0) font.italic = true
        if (flags and (1 shl 18) != 0) font.bold = true
        if ((f.number(descriptor["ItalicAngle"]) ?: 0.0) != 0.0) font.italic = true
        if ((f.number(descriptor["FontWeight"]) ?: 0.0) >= 600.0) font.bold = true
        if (font.name.isEmpty()) font.name = (f.name(descriptor["FontName"]) ?: "").let { if (it.length > 7 && it[6] == '+') it.substring(7) else it }
    }

    /** Bold, italic, fixed width and mathematical, as the font's name says it (a subset's flags are often wrong). */
    private fun look(font: PdfFont) {
        val n = font.name
        if (n.isEmpty()) return
        val lower = n.lowercase()
        if (MATH.containsMatchIn(n)) font.math = true
        if (EXTENSION.containsMatchIn(n)) font.extension = true
        if (TEX_SYMBOLS.containsMatchIn(n)) font.texSymbols = true
        if (BOLD.containsMatchIn(n)) font.bold = true
        if (ITALIC.containsMatchIn(n)) font.italic = true
        if (MONO.containsMatchIn(lower)) font.mono = true
        // TeX's math italic is slanted, but what it sets is not emphasis.
        if (font.math) { font.italic = false; font.bold = false }
    }

    private fun standardFont(name: String): Int {
        val n = name.lowercase().replace(",", "-").replace(" ", "")
        return when {
            n == "symbol" || n == "symbolmt" -> SYMBOL
            n.startsWith("zapfdingbats") -> DINGBATS
            n.startsWith("courier") -> COURIER
            n.startsWith("helvetica") || n.startsWith("arial") -> if (n.contains("bold")) HELVETICA_BOLD else HELVETICA
            n.startsWith("times") -> when {
                n.contains("bold") -> TIMES_BOLD
                n.contains("italic") || n.contains("oblique") -> TIMES_ITALIC
                else -> TIMES
            }
            else -> 0
        }
    }

    private companion object {
        const val KEPT_FONTS = 96
        const val MAX_FONT = 16 * 1024 * 1024
        const val MAX_CLEAR = 64 * 1024
        const val MAX_GLYPH = 4 * 1024 * 1024
        const val MAX_CMAP = 8 * 1024 * 1024
        const val SYMBOL = 1
        const val DINGBATS = 2
        const val COURIER = 3
        const val HELVETICA = 4
        const val HELVETICA_BOLD = 5
        const val TIMES = 6
        const val TIMES_BOLD = 7
        const val TIMES_ITALIC = 8

        val DUP_PUT = Regex("dup\\s+(\\d+)\\s*/([^\\s/]+)\\s+put")

        /** TeX's fonts of large symbols, whose glyphs hang below where they are set. */
        /** TeX's fonts of mathematical symbols: their root sign hangs too. */
        val TEX_SYMBOLS = Regex("CMSY|CMBSY|MTSY|txsy|pxsy|LMMathSymbols", RegexOption.IGNORE_CASE)
        val EXTENSION = Regex("CMEX|MTEX|EUEX|LMMathExtension|txex|pxex|MathExt", RegexOption.IGNORE_CASE)
        val MATH = Regex(
            "CMMI|CMSY|CMEX|CMBSY|CMMIB|MSAM|MSBM|EUFM|EUSM|EUEX|EURM|RSFS|LASY|WASY|STMARY|ESINT|BBM\\d|BBOLD|DSROM|" +
                "Math|MTSY|MTEX|MTMI|MT-?Extra|Symbol|Euclid(Symbol|Extra|MathOne|MathTwo|Fraktur)|txsy|txex|txmi|pxsy|pxex|pxmi|" +
                "rtxmi|rtxsy|RMTMI|NewTX(MI|SY|EX)|NewPX(MI|SY|EX)|zptmcm|zplmr7|fourier-m|LucidaNewMath|MnSymbol|fdsymbol|" +
                "XITS ?Math|Asana|LMMath|LatinModernMath|TeXGyre\\w*Math|KaTeX|MathJax|Mathematical|Universal-?(Greek|Math)|AdvP4C4E|AdvMathSymb|AdvPSSym",
        )
        val BOLD = Regex("Bold|Black|Heavy|Semi[Bb]old|Demi|-Bd|[,-]B$|BoldMT|CMBX|CMB\\d|CMSSBX|SFBX|SFSX|-Medi$|Medi(Ital)?$|LMRoman\\d+-Bold|-Extb")
        val ITALIC = Regex("Ital|Obli|Slant|-It$|[,-]I$|-BI$|CMTI|CMSL|CMSSI|CMBXTI|CMBXSL|SFTI|SFSL|SFSI|SFBI|Kursiv|-Sl$|Inclined")
        val MONO = Regex("mono|courier|cmtt|cmsltt|sftt|consol|menlo|typewriter|inconsolata|nimbusmon|firacode|sourcecode|lucidacons|andale|lmtt|letter ?gothic|ocr[ab]|txtt|beramono|dejavusansm|liberationmono")

        /** Widths of the standard fonts no file carries, for codes 32 to 126, in thousandths of an em. */
        val STANDARD_WIDTHS: Array<IntArray?> = arrayOf(
            null, null, null,
            IntArray(95) { 600 },
            // Helvetica
            intArrayOf(278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
                1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
                333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584),
            // Helvetica-Bold
            intArrayOf(278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
                975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
                333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611, 611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584),
            // Times-Roman
            intArrayOf(250, 333, 408, 500, 500, 833, 778, 180, 333, 333, 500, 564, 250, 333, 250, 278, 500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 278, 278, 564, 564, 564, 444,
                921, 722, 667, 667, 722, 611, 556, 722, 722, 333, 389, 722, 611, 889, 722, 722, 556, 722, 667, 556, 611, 722, 722, 944, 722, 722, 611, 333, 278, 333, 469, 500,
                333, 444, 500, 444, 500, 444, 333, 500, 500, 278, 278, 500, 278, 778, 500, 500, 500, 500, 333, 389, 278, 500, 500, 722, 500, 500, 444, 480, 200, 480, 541),
            // Times-Bold
            intArrayOf(250, 333, 555, 500, 500, 1000, 833, 278, 333, 333, 500, 570, 250, 333, 250, 278, 500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 333, 333, 570, 570, 570, 500,
                930, 722, 667, 722, 722, 667, 611, 778, 778, 389, 500, 778, 667, 944, 722, 778, 611, 778, 722, 556, 667, 722, 722, 1000, 722, 722, 667, 333, 278, 333, 581, 500,
                333, 500, 556, 444, 556, 444, 333, 500, 556, 278, 333, 556, 278, 833, 556, 500, 556, 556, 444, 389, 333, 556, 500, 722, 500, 500, 444, 394, 220, 394, 520),
            // Times-Italic
            intArrayOf(250, 333, 420, 500, 500, 833, 778, 214, 333, 333, 500, 675, 250, 333, 250, 278, 500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 333, 333, 675, 675, 675, 500,
                920, 611, 611, 667, 722, 611, 611, 722, 722, 333, 444, 667, 556, 833, 667, 722, 611, 722, 611, 500, 556, 722, 611, 833, 611, 556, 556, 389, 278, 389, 422, 500,
                333, 500, 500, 444, 500, 444, 278, 500, 500, 278, 278, 444, 278, 722, 500, 500, 500, 500, 389, 389, 278, 500, 444, 667, 444, 444, 389, 400, 275, 400, 541),
        )
    }
}

/**
 * As much of a CFF font (Adobe's Technical Note 5176) as says which glyph name each code draws: the header, the four
 * indexes, the top dictionary's charset and encoding. Glyph outlines are never read.
 */
internal class Cff(private val b: ByteArray) {
    private fun u8(i: Int): Int = if (i < 0 || i >= b.size) throw PdfBroken("a CFF font cut short") else b[i].toInt() and 0xFF
    private fun u16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)

    /** An INDEX at `at`: where each of its objects starts and ends, and where the index itself ends. */
    private class Index(val offsets: IntArray, val end: Int) {
        val count: Int get() = offsets.size - 1
    }

    private fun index(at: Int): Index {
        val count = u16(at)
        if (count == 0) return Index(IntArray(1), at + 2)
        val size = u8(at + 2)
        if (size < 1 || size > 4) throw PdfBroken("a bad CFF index")
        val base = at + 3 + (count + 1) * size - 1
        val offsets = IntArray(count + 1)
        for (i in 0..count) {
            var v = 0
            for (k in 0 until size) v = (v shl 8) or u8(at + 3 + i * size + k)
            offsets[i] = base + v
        }
        return Index(offsets, offsets[count])
    }

    /** Code to text for the font's first face, or null when it is CID-keyed (no encoding) or cannot be followed. */
    fun encoding(): Array<String?>? {
        val header = u8(2)
        val names = index(header)
        val tops = index(names.end)
        val strings = index(tops.end)
        if (tops.count < 1) return null
        var charset = 0
        var encoding = 0
        var charStrings = -1
        var cid = false
        // The top dictionary: operands, then the operator they belong to.
        var p = tops.offsets[0]
        val end = tops.offsets[1]
        var last = 0
        while (p < end) {
            val v = u8(p)
            when {
                v == 12 -> { if (u8(p + 1) == 30) cid = true; p += 2 }
                v <= 21 -> {
                    when (v) { 15 -> charset = last; 16 -> encoding = last; 17 -> charStrings = last }
                    p++
                }
                v == 28 -> { last = (u16(p + 1) shl 16) shr 16; p += 3 }
                v == 29 -> { last = (u16(p + 1) shl 16) or u16(p + 3); p += 5 }
                v == 30 -> { p++; while (p < end) { val n = u8(p++); if (n and 0x0F == 0x0F || n shr 4 == 0x0F) break } }
                v in 32..246 -> { last = v - 139; p++ }
                v in 247..250 -> { last = (v - 247) * 256 + u8(p + 1) + 108; p += 2 }
                v in 251..254 -> { last = -(v - 251) * 256 - u8(p + 1) - 108; p += 2 }
                else -> p++
            }
        }
        if (cid || charStrings <= 0) return null
        val glyphs = index(charStrings).count
        if (glyphs <= 0 || glyphs > 65535) return null
        // Each glyph's name, as a string id.
        val sid = IntArray(glyphs)
        when (charset) {
            0 -> for (g in 1 until glyphs) sid[g] = g
            1, 2 -> return null
            else -> {
                var q = charset + 1
                var g = 1
                when (u8(charset)) {
                    0 -> while (g < glyphs) { sid[g++] = u16(q); q += 2 }
                    1 -> while (g < glyphs) { val first = u16(q); val left = u8(q + 2); q += 3; for (k in 0..left) if (g < glyphs) sid[g++] = first + k }
                    2 -> while (g < glyphs) { val first = u16(q); val left = u16(q + 2); q += 4; for (k in 0..left) if (g < glyphs) sid[g++] = first + k }
                    else -> return null
                }
            }
        }
        fun name(id: Int): String? {
            if (id < STRINGS.size) return STRINGS[id]
            val k = id - 391
            if (k < 0 || k >= strings.count) return null
            return String(b, strings.offsets[k], strings.offsets[k + 1] - strings.offsets[k], Charsets.ISO_8859_1)
        }
        val out = arrayOfNulls<String>(256)
        when (encoding) {
            0 -> {
                // The standard encoding, for the glyphs the font has.
                val have = HashSet<String>()
                for (g in 1 until glyphs) name(sid[g])?.let { PdfGlyphs.text(it) }?.let { have.add(it) }
                for (c in 0..255) { val ch = PdfGlyphs.STANDARD[c]; if (ch != '\u0000' && ch.toString() in have) out[c] = ch.toString() }
            }
            1 -> return null
            else -> {
                val format = u8(encoding)
                var q = encoding + 1
                var g = 1
                when (format and 0x7F) {
                    0 -> { val n = u8(q++); for (i in 0 until n) { val code = u8(q++); if (g < glyphs) out[code] = name(sid[g])?.let { PdfGlyphs.text(it) }; g++ } }
                    1 -> { val n = u8(q++); for (i in 0 until n) { val first = u8(q); val left = u8(q + 1); q += 2; for (k in 0..left) { if (g < glyphs && first + k < 256) out[first + k] = name(sid[g])?.let { PdfGlyphs.text(it) }; g++ } } }
                    else -> return null
                }
                if (format and 0x80 != 0) { val n = u8(q++); for (i in 0 until n) { val code = u8(q); val id = u16(q + 1); q += 3; out[code] = name(id)?.let { PdfGlyphs.text(it) } } }
            }
        }
        return out
    }

    private companion object {
        /** The standard strings 0 to 228 (the ones text fonts use); the expert set's names after them are not kept. */
        val STRINGS: List<String> = (
            ".notdef space exclam quotedbl numbersign dollar percent ampersand quoteright parenleft parenright asterisk plus comma " +
                "hyphen period slash zero one two three four five six seven eight nine colon semicolon less equal greater question at " +
                "A B C D E F G H I J K L M N O P Q R S T U V W X Y Z bracketleft backslash bracketright asciicircum underscore quoteleft " +
                "a b c d e f g h i j k l m n o p q r s t u v w x y z braceleft bar braceright asciitilde exclamdown cent sterling fraction " +
                "yen florin section currency quotesingle quotedblleft guillemotleft guilsinglleft guilsinglright fi fl endash dagger " +
                "daggerdbl periodcentered paragraph bullet quotesinglbase quotedblbase quotedblright guillemotright ellipsis perthousand " +
                "questiondown grave acute circumflex tilde macron breve dotaccent dieresis ring cedilla hungarumlaut ogonek caron emdash " +
                "AE ordfeminine Lslash Oslash OE ordmasculine ae dotlessi lslash oslash oe germandbls onesuperior logicalnot mu trademark " +
                "Eth onehalf plusminus Thorn onequarter divide brokenbar degree thorn threequarters twosuperior registered minus eth " +
                "multiply threesuperior copyright Aacute Acircumflex Adieresis Agrave Aring Atilde Ccedilla Eacute Ecircumflex Edieresis " +
                "Egrave Iacute Icircumflex Idieresis Igrave Ntilde Oacute Ocircumflex Odieresis Ograve Otilde Scaron Uacute Ucircumflex " +
                "Udieresis Ugrave Yacute Ydieresis Zcaron aacute acircumflex adieresis agrave aring atilde ccedilla eacute ecircumflex " +
                "edieresis egrave iacute icircumflex idieresis igrave ntilde oacute ocircumflex odieresis ograve otilde scaron uacute " +
                "ucircumflex udieresis ugrave yacute ydieresis zcaron"
            ).split(' ')
    }
}
