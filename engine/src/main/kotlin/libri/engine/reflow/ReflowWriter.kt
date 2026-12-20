package libri.engine.reflow

/**
 * Writes pages' blocks as one chapter of XHTML. Here a paragraph cut by a column's or a page's end is joined again,
 * and what stood in the way of it (a figure at the top of the next column, the footnotes under this one) is written
 * after it, where it interrupts nothing.
 *
 * Each page's first words carry the id "pg<page>", so the contents list and the way back to the page itself find them.
 */
internal class ReflowWriter(private val pictureWidth: Int) {
    private val out = StringBuilder(16 * 1024)

    // The paragraph being written: more may be added to it, so it is kept apart until it ends.
    private var para: Block? = null
    private val paraText = StringBuilder()
    private var paraStyles = ByteArray(1024)
    private var paraLength = 0
    /** Where the open paragraph's pictures of unnamed glyphs stand: four numbers and the page each, in its text's order. */
    private var paraObjects = FloatArray(0)
    private var paraObjectPages = IntArray(0)
    /** Ids to set inside the open paragraph: (place in its text, page) each. */
    private val paraAnchors = ArrayList<IntArray>()
    private var paraId = -1
    /** The page's blocks the open paragraph's last part came from, for [indents]. */
    private var paraPage: List<Block> = emptyList()

    /** Figures, tables, captions and footnotes met while a paragraph may still go on: written when it ends. */
    private val waiting = ArrayList<Block>()
    private val waitingIds = ArrayList<Int>()

    /** Pages with nothing of theirs written, whose places are still to be marked: at the next thing written. */
    private val held = ArrayList<Int>()

    /**
     * A page none of which is written (paper mode left all of it out: a page of references): only its place is marked,
     * in the open paragraph or at the next thing written, so the page's number still finds a place.
     */
    fun passed(p: Int) {
        if (para != null) paraAnchors.add(intArrayOf(paraLength, p)) else held.add(p)
    }

    /** The held pages' places, as marks inside what is being written. */
    private fun heldMarks() {
        for (h in held) out.append("<a id=\"").append(ReflowBook.anchor(h)).append("\"/>")
        held.clear()
    }

    /** One page's blocks. `skipFirst`: its first paragraph was finished by the chapter before this one. */
    fun page(p: Int, text: PageText, blocks: List<Block>, skipFirst: Boolean) {
        var anchor = p
        var skip = skipFirst
        if (blocks.isEmpty()) {
            // Nothing read on a page that is not blank: the whole page as it is.
            if (text.boxCount > 0 || text.lines.isNotEmpty()) {
                end()
                val all = Block(Block.CROP, p)
                all.right = text.width; all.bottom = text.height; all.ems = 100f
                crop(all, anchor)
            }
            return
        }
        for (b in blocks) {
            when (b.kind) {
                Block.PARA -> {
                    if (skip) { skip = false; continue }
                    val open = para
                    // Right under the open paragraph in its own column, with a line's space between them and nothing in
                    // it (no figure, no note): the page itself sets it apart.
                    // So do its lines, when the page's reading told it from the paragraph over it.
                    val apart = open != null && (b.cutFrom === open ||
                        (open.page == b.page && open.leaf == b.leaf && waiting.isEmpty() && !open.endsHyphen && b.top - open.bottom > open.size * SPACE_APART))
                    if (open != null && !apart && continues(open, paraText, b, open.page == b.page && open.leaf == b.leaf, indents(paraPage, blocks))) {
                        if (!open.endsHyphen && paraLength > 0) add(" ", ByteArray(1))
                        if (anchor >= 0) { paraAnchors.add(intArrayOf(paraLength, anchor)); anchor = -1 }
                        add(b)
                        // Whether it goes on further is told from its new end, and from where that stands.
                        para = tail(b)
                        paraPage = blocks
                    } else {
                        // What waits goes on waiting when this paragraph goes on with the sentence (after a formula: "where…").
                        if (waiting.isNotEmpty() && b.text.firstOrNull()?.isLowerCase() == true) endPara() else end()
                        para = tail(b)
                        paraSmall = b.small
                        paraCentered = b.centered
                        paraLength = 0
                        paraText.setLength(0)
                        paraAnchors.clear()
                        for (h in held) paraAnchors.add(intArrayOf(0, h))
                        held.clear()
                        paraId = anchor
                        anchor = -1
                        paraPage = blocks
                        paraObjects = FloatArray(0)
                        paraObjectPages = IntArray(0)
                        add(b)
                    }
                }
                Block.HEADING -> {
                    skip = false
                    end()
                    out.append("<h").append(b.level.coerceIn(1, 3))
                    if (anchor >= 0) { out.append(" id=\"").append(ReflowBook.anchor(anchor)).append('"'); anchor = -1 }
                    out.append('>')
                    heldMarks()
                    styled(b, TextLine.BOLD)
                    out.append("</h").append(b.level.coerceIn(1, 3)).append(">\n")
                }
                Block.CROP -> {
                    val float = b.cropKind == Block.FIGURE || b.cropKind == Block.TABLE
                    // A formula ends the paragraph before it, for the next chapter too; a figure at a page's top does not.
                    if (float && mayGoOn()) { waiting.add(b); waitingIds.add(anchor); anchor = -1 }
                    else {
                        // A formula stands right under the words that lead to it: what waited for those words waits on.
                        if (!float) { skip = false; if (para != null && mayGoOn()) endPara() else end() } else end()
                        crop(b, anchor)
                        anchor = -1
                    }
                }
                else -> {
                    // A caption (with its figure) and footnotes wait for the paragraph they stand in the way of.
                    if (mayGoOn()) { waiting.add(b); waitingIds.add(anchor); anchor = -1 } else { end(); aside(b, anchor); anchor = -1 }
                }
            }
        }
        // A page all of whose words went into an open paragraph, or waited: its id is already set there.
    }

    /** The next chapter's first page: only what finishes this chapter's last paragraph is taken from it. */
    fun finish(next: List<Block>) {
        val open = para ?: return
        val b = goesOnWith(next) ?: return
        if (!continues(open, paraText, b, false, indents(paraPage, next))) return
        if (!open.endsHyphen && paraLength > 0) add(" ", ByteArray(1))
        add(b)
    }

    fun bytes(title: String): ByteArray {
        end()
        // Places still held at the chapter's end (it ends in pages left out): marked in a block of nothing.
        if (held.isNotEmpty()) { out.append("<div class=\"z\">"); heldMarks(); out.append("</div>\n") }
        val head = StringBuilder()
        head.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>")
        escape(title, head)
        head.append("</title><style>").append(CSS).append("</style></head><body>\n")
        return (head.toString() + out.toString() + "</body></html>\n").toByteArray(Charsets.UTF_8)
    }

    private var paraSmall = false
    private var paraCentered = false

    /** The open paragraph as its last part leaves it: that part's page, column and end. */
    private fun tail(b: Block): Block = b

    private fun mayGoOn(): Boolean {
        val open = para ?: return false
        return mayGoOn(open, paraText)
    }

    private fun add(b: Block) {
        add(b.text, b.styles)
        if (b.objects.isNotEmpty()) {
            paraObjects = paraObjects + b.objects
            paraObjectPages = paraObjectPages + IntArray(b.objects.size / 4) { b.page }
        }
    }

    private fun add(text: String, styles: ByteArray) {
        if (paraLength + text.length > paraStyles.size) paraStyles = paraStyles.copyOf(maxOf(paraStyles.size * 2, paraLength + text.length))
        paraText.append(text)
        System.arraycopy(styles, 0, paraStyles, paraLength, minOf(styles.size, text.length))
        paraLength += text.length
    }

    /** Ends the open paragraph and writes it, then what waited for it. */
    private fun end() {
        endPara()
        for ((i, b) in waiting.withIndex()) if (b.kind == Block.CROP) crop(b, waitingIds[i]) else aside(b, waitingIds[i])
        waiting.clear()
        waitingIds.clear()
    }

    /** Ends the open paragraph and writes it; what waits is left waiting. */
    private fun endPara() {
        val open = para
        if (open != null) {
            val tag = if (paraCentered) "div" else "p"
            out.append('<').append(tag)
            if (paraCentered) out.append(" class=\"c\"") else if (paraSmall) out.append(" class=\"sm\"")
            if (paraId >= 0) out.append(" id=\"").append(ReflowBook.anchor(paraId)).append('"')
            out.append('>')
            var from = 0
            objectAt = 0
            objectEm = open.size
            objects = paraObjects
            objectPages = paraObjectPages
            for (a in paraAnchors) {
                styledPart(paraText, paraStyles, from, a[0], 0)
                out.append("<a id=\"").append(ReflowBook.anchor(a[1])).append("\"/>")
                from = a[0]
            }
            styledPart(paraText, paraStyles, from, paraLength, 0)
            out.append("</").append(tag).append(">\n")
            para = null
        }
    }

    private fun crop(b: Block, anchor: Int) {
        // As many px wide as it will be shown at a large type size, up to the page's width.
        val width = Math.round(minOf(pictureWidth.toFloat(), b.ems * PX_PER_EM)).coerceAtLeast(48)
        out.append("<div class=\"x\"")
        if (anchor >= 0) out.append(" id=\"").append(ReflowBook.anchor(anchor)).append('"')
        out.append('>')
        heldMarks()
        out.append("<img src=\"").append(ReflowBook.Crop.path(b.page, b.left, b.top, b.right, b.bottom, width)).append("\" alt=\"")
        out.append(when (b.cropKind) { Block.FIGURE -> "Figure"; Block.TABLE -> "Table"; Block.FORMULA -> "Formula"; else -> "Picture" }).append(", page ").append(b.page + 1)
        // Its width in ems: with the reader's type it grows and shrinks, and the layout keeps it within the page.
        out.append("\" style=\"width:").append(Math.round(b.ems * 100) / 100f).append("em\"/></div>\n")
        if (b.number.isNotEmpty()) { out.append("<div class=\"n\">"); escape(b.number, out); out.append("</div>\n") }
    }

    /** A caption or a footnote. */
    private fun aside(b: Block, anchor: Int) {
        out.append("<div class=\"").append(if (b.kind == Block.CAPTION) "cap" else "fn").append('"')
        if (anchor >= 0) out.append(" id=\"").append(ReflowBook.anchor(anchor)).append('"')
        out.append('>')
        heldMarks()
        styled(b, 0)
        out.append("</div>\n")
    }

    // The pictures of unnamed glyphs of the text being written, and how many are written so far.
    private var objects = FloatArray(0)
    private var objectPages = IntArray(0)
    private var objectAt = 0
    /** The size of the type the pictures stand in, in points on the page. */
    private var objectEm = 0f

    private fun hundredths(v: Float): String {
        val n = Math.round(v * 100f)
        val a = Math.abs(n)
        return (if (n < 0) "-" else "") + (a / 100) + "." + (a % 100 / 10) + (a % 10)
    }

    private fun styled(b: Block, without: Int) {
        objectEm = b.size
        objects = b.objects
        objectPages = IntArray(b.objects.size / 4) { b.page }
        objectAt = 0
        styledPart(b.text, b.styles, 0, b.text.length, without)
    }

    /** A picture of glyphs no font names, set in the line: as tall as the line's letters with their tails, standing on its baseline. */
    private fun glyphs() {
        val k = objectAt++
        if (k * 4 + 3 >= objects.size) return
        val l = objects[k * 4]; val t = objects[k * 4 + 1]; val r = objects[k * 4 + 2]; val b = objects[k * 4 + 3]
        if (r <= l || b <= t) return
        // How tall it stood against its line's type: a glyph is the line's height, a fraction or a root more. Its middle
        // is where the line's pictures have theirs, a little over the baseline.
        val ems = if (objectEm > 0f) ((b - t) / objectEm).coerceIn(0.5f, 6f) else GLYPH_EMS
        val tall = Math.round(pictureWidth * GLYPH_TALL * ems / GLYPH_EMS)
        val wide = maxOf(4, Math.round(tall * (r - l) / (b - t)))
        out.append("<img class=\"g\" src=\"").append(ReflowBook.Crop.path(objectPages[k], l, t, r, b, wide)).append("\" alt=\"\"")
        if (Math.abs(ems - GLYPH_EMS) > 0.08f) {
            out.append(" style=\"height:").append(hundredths(ems)).append("em;vertical-align:").append(hundredths(GLYPH_AXIS - ems / 2f)).append("em\"")
        }
        out.append("/>")
    }

    /** Text with its looks as elements; `without` are looks the element around it already has. */
    private fun styledPart(text: CharSequence, styles: ByteArray, from: Int, to: Int, without: Int) {
        val shown = (TextLine.BOLD or TextLine.ITALIC or TextLine.MONO or TextLine.SUPER or TextLine.SUB) and without.inv()
        var i = from
        while (i < to) {
            if (text[i] == TextLine.OBJECT) { glyphs(); i++; continue }
            val s = if (i < styles.size) styles[i].toInt() and shown else 0
            var j = i + 1
            // A space between two words of one look keeps that look: one element, not one a word.
            while (j < to) {
                if (text[j] == TextLine.OBJECT) break
                val t = if (j < styles.size) styles[j].toInt() and shown else 0
                if (t == s) { j++; continue }
                if (text[j] == ' ' && j + 1 < to && (styles[j + 1].toInt() and shown) == s) { j++; continue }
                break
            }
            if (s and TextLine.BOLD != 0) out.append("<b>")
            if (s and TextLine.ITALIC != 0) out.append("<i>")
            if (s and TextLine.MONO != 0) out.append("<code>")
            if (s and TextLine.SUPER != 0) out.append("<sup>") else if (s and TextLine.SUB != 0) out.append("<sub>")
            escape(text.subSequence(i, j), out)
            if (s and TextLine.SUPER != 0) out.append("</sup>") else if (s and TextLine.SUB != 0) out.append("</sub>")
            if (s and TextLine.MONO != 0) out.append("</code>")
            if (s and TextLine.ITALIC != 0) out.append("</i>")
            if (s and TextLine.BOLD != 0) out.append("</b>")
            i = j
        }
    }

    private fun escape(text: CharSequence, into: StringBuilder) {
        for (c in text) {
            when {
                c == '&' -> into.append("&amp;")
                c == '<' -> into.append("&lt;")
                c == '>' -> into.append("&gt;")
                c == '"' -> into.append("&quot;")
                // A centered block's lines end where the page's did.
                c == '\n' -> into.append("<br/>")
                // What XML does not take: control characters, and halves of a pair left alone are dropped below.
                c < ' ' && c != '\t' -> {}
                c == '\uFFFE' || c == '\uFFFF' -> {}
                else -> into.append(c)
            }
        }
    }

    companion object {
        /** Space between two blocks of text, in the upper one's size, that is a blank line's and no line's own. */
        private const val SPACE_APART = 0.8f

        /**
         * Whether paragraph `start` is `end` going on after a column's or a page's end (or, `sameLeaf`, after a figure
         * set between its lines). `indents`: whether paragraphs hereabouts start with their first line set in, so one
         * that starts at the edge under a full line is no new paragraph.
         */
        fun continues(end: Block, endText: CharSequence, start: Block, sameLeaf: Boolean, indents: Boolean = false): Boolean {
            if (end.kind != Block.PARA || start.kind != Block.PARA) return false
            if (end.small != start.small || end.centered || start.centered) return false
            if (end.endsHyphen) return true
            val unfinished = !endsSentence(endText)
            val lower = start.text.firstOrNull()?.isLowerCase() == true
            if (sameLeaf) return unfinished && end.endsFull && (start.opensFlush || lower)
            if (lower) return unfinished || end.endsFull
            return end.endsFull && start.opensFlush && (unfinished || indents)
        }

        private fun mayGoOn(end: Block, endText: CharSequence): Boolean = end.endsHyphen || end.endsFull || !endsSentence(endText)

        /**
         * The paragraph a page leaves open at its end: its last paragraph, unless something that ends a paragraph came
         * after it (a heading, a formula; a figure or a note only when the paragraph had plainly ended). The writer and
         * the book's chapter boundaries both go by this, so what one chapter finishes the next leaves out.
         */
        fun openEnd(blocks: List<Block>): Block? {
            var open: Block? = null
            for (b in blocks) {
                when (b.kind) {
                    Block.PARA -> open = b
                    Block.HEADING -> open = null
                    Block.CROP -> if (!((b.cropKind == Block.FIGURE || b.cropKind == Block.TABLE) && open != null && mayGoOn(open, open.text))) open = null
                    else -> if (!(open != null && mayGoOn(open, open.text))) open = null
                }
            }
            return open
        }

        /** The paragraph of a page that an open paragraph from the page before could go on with: its first, with nothing before it but figures, captions and notes. */
        fun goesOnWith(blocks: List<Block>): Block? {
            for (b in blocks) {
                when (b.kind) {
                    Block.PARA -> return b
                    Block.HEADING -> return null
                    Block.CROP -> if (b.cropKind != Block.FIGURE && b.cropKind != Block.TABLE) return null
                    else -> {}
                }
            }
            return null
        }

        /** Whether the paragraphs of two pages (or of one) mostly start with their first line set in. */
        fun indents(a: List<Block>, b: List<Block>): Boolean {
            var all = 0
            var setIn = 0
            for (list in if (a === b) listOf(a) else listOf(a, b)) for (k in list) if (k.kind == Block.PARA && !k.small && !k.centered && k.text.length > 80) { all++; if (!k.opensFlush) setIn++ }
            return all >= 3 && setIn >= all * 0.4f
        }

        fun endsSentence(t: CharSequence): Boolean {
            var i = t.length - 1
            while (i >= 0 && (t[i] == ' ' || t[i] == '\u201D' || t[i] == '"' || t[i] == '\u2019' || t[i] == ')' || t[i] == ']')) i--
            if (i < 0) return false
            val c = t[i]
            return c == '.' || c == '!' || c == '?' || c == ':' || c == ';'
        }

        /**
         * The chapter's own sheet, under the reader's: pictures centered with room round them, captions and footnotes
         * smaller. Paragraphs are plain `p`s, so the reader's settings (indent, spacing, justification) set them.
         */
        const val CSS = ".x{text-align:center;margin-top:1em;margin-bottom:1em}" +
            ".cap{font-size:.88em;margin-top:.4em;margin-bottom:1.3em;line-height:1.35}" +
            ".fn{font-size:.86em;margin-top:.5em;margin-bottom:.5em;line-height:1.35}" +
            ".sm{font-size:.88em}" +
            ".c{text-align:center;margin-top:.3em;margin-bottom:.3em}" +
            ".z{margin:0;font-size:0;line-height:0}" +
            // A formula's number, under it at the right.
            ".n{text-align:right;font-size:.88em;margin-top:-.8em;margin-bottom:.8em}" +
            // Glyphs kept as a picture: the box round them is 1.16 em tall, 0.3 em of it under the baseline.
            ".g{height:1.16em;vertical-align:-.3em}"

        /** A picture is drawn this many px wide for each em of its width: sharp at a large type size on a dense screen. */
        private const val PX_PER_EM = 56f
        /** How tall a picture of unnamed glyphs is drawn, against a picture as wide as the column: sharp at any type size. */
        private const val GLYPH_TALL = 0.06f
        /** A glyph's picture in ems of its line's type (the sheet's `.g`), and where its middle is over the baseline. */
        private const val GLYPH_EMS = 1.16f
        private const val GLYPH_AXIS = 0.28f
    }
}
