package libri.engine.reflow

/**
 * A paper read for what it says ("paper mode"): a scientific article's text with what its reader reads past left out.
 * The list of references goes, and the marks in the text that point into it ("[12]", "(Smith et al., 2020)"); what a
 * journal or a conference prints round the article on its first pages (permissions, copyright, DOI, dates received and
 * accepted, addresses for correspondence); what stands alone at a page's head or foot; a margin's line numbers.
 * Headings, the abstract, the text, its figures, tables, formulas and their captions stay.
 *
 * Each page is cleaned by itself, from what is on it: no page before it is read to know whether it is inside the
 * references, so a jump into a paper costs what a page costs, and a scanned paper is cleaned as its pages are
 * recognized. A page that starts with entries of a list of references is inside one.
 */
object PaperClean {
    /**
     * A page's blocks without what paper mode leaves out; the blocks kept have their citation marks taken out.
     * `pageHeight` in points; `stats`: the book's type size and the distance between its lines.
     */
    fun page(blocks: List<Block>, page: Int, pageHeight: Float, stats: ReflowStats): List<Block> {
        val out = ArrayList<Block>(blocks.size)
        var inReferences = startsInReferences(blocks)
        // Whether a list of references is on this page: under it an entry is one of the list's wherever it stands.
        var listed = inReferences
        for ((i, b) in blocks.withIndex()) {
            if (!inReferences && ((isReferences(b) && !inContents(blocks, i)) || (listed && (b.kind == Block.PARA || b.kind == Block.FOOTNOTE) && isEntry(b.text)))) {
                inReferences = true
                listed = true
                if (isReferences(b)) continue
            }
            if (inReferences) {
                // The list ends where what is to be read starts again: an appendix or the acknowledgments by their
                // heading, or a paragraph of prose (an old journal's article going on under another's references).
                val prose = b.kind == Block.PARA && b.text.length >= PROSE_LEAST && !isEntry(b.text) && !YEAR.containsMatchIn(b.text)
                if ((b.kind == Block.HEADING && resumes(b.text)) || prose) inReferences = false else continue
            }
            if (!isText(b)) { out.add(b); continue }
            if (page <= LAST_FRONT && boilerplate(b.text)) continue
            if (atEdge(b, blocks, pageHeight, stats)) continue
            withoutCitations(b)
            if (b.text.isBlank()) continue
            out.add(b)
        }
        return out
    }

    private fun isText(b: Block): Boolean = b.kind == Block.PARA || b.kind == Block.FOOTNOTE || b.kind == Block.CAPTION

    /** Whether a line or a block's whole text is the heading over a list of references. */
    fun isReferences(text: String): Boolean {
        val t = text.trim()
        if (t.length > HEADING_MOST) return false
        return REFERENCES.matches(if (SPACED.matches(t)) t.replace(" ", "") else t)
    }

    private fun isReferences(b: Block): Boolean = (b.kind == Block.HEADING || b.kind == Block.PARA) && isReferences(b.text)

    /**
     * Whether a line that says "Bibliography" is one of a table of contents, not the heading over a list: a plain line,
     * and what follows it on the page are short lines that are no entries ("Index", "About the Author").
     */
    private fun inContents(blocks: List<Block>, at: Int): Boolean {
        if (blocks[at].kind != Block.PARA) return false
        var seen = 0
        for (i in at + 1 until blocks.size) {
            val b = blocks[i]
            if (b.kind != Block.PARA && b.kind != Block.FOOTNOTE && b.kind != Block.HEADING) continue
            if (b.text.length > CONTENTS_MOST || isEntry(b.text)) return false
            if (++seen >= CONTENTS_LINES) break
        }
        return seen > 0
    }

    /** Whether a heading under a list of references starts something to read: an appendix (by name or by its letter), the thanks, the authors' notes. */
    fun resumes(heading: String): Boolean {
        val t = heading.trim()
        return RESUMES.containsMatchIn(t) || LETTERED.containsMatchIn(t)
    }

    /**
     * Whether a page starts inside a list of references: among its first paragraphs are entries of one, and none is a
     * paragraph of prose. (Pieces of entries do not count either way: the end of one begun on the page before, the halves
     * of one cut by a column read across.)
     */
    private fun startsInReferences(blocks: List<Block>): Boolean {
        var seen = 0
        var entries = 0
        for (b in blocks) {
            if (b.kind == Block.HEADING) { if (seen == 0 && !isReferences(b.text)) return false else break }
            if (b.kind != Block.PARA && b.kind != Block.FOOTNOTE) continue
            seen++
            if (isEntry(b.text)) entries++
            else if (b.text.length >= PROSE_LEAST && !YEAR.containsMatchIn(b.text)) return false
            if (seen >= FIRST_BLOCKS) break
        }
        return entries >= 2
    }

    /** Whether a paragraph reads as one entry of a list of references: how it starts, a year in it, and a mark of a source. */
    fun isEntry(text: String): Boolean {
        val t = text.trim()
        if (t.length < 20 || t.length > ENTRY_MOST) return false
        // Its number in brackets and a name after it say so alone (a page whose columns were read across has entries cut in two).
        if (NUMBERED.containsMatchIn(t)) return true
        if (!YEAR.containsMatchIn(t)) return false
        if (!ENTRY_START.containsMatchIn(t)) return false
        return SOURCE.containsMatchIn(t)
    }

    /** Whether a paragraph of a paper's first pages is the publisher's, not the paper's. */
    fun boilerplate(text: String): Boolean {
        val t = text.trim()
        if (t.length > BOILER_MOST) return false
        if (BOILER.containsMatchIn(t)) return true
        // The paper's own entry for others to cite, with its DOI; the meeting's name, place and days.
        if (t.length <= NOTE_MOST * 2 && OWN_DOI.containsMatchIn(t)) return true
        if (t.length <= EDGE_MOST && MEETING.containsMatchIn(t)) return true
        // An author's note under the title (a dagger's "Equal contribution", an address), and a line of addresses.
        if (t.length <= NOTE_MOST && NOTE.containsMatchIn(t)) return true
        return t.length <= NOTE_MOST && EMAIL.containsMatchIn(t) && t.count { it == ' ' } <= EMAIL_WORDS
    }

    /**
     * Whether a short paragraph in the body's type or smaller stands alone at the page's head or foot, apart from the
     * text by more than a line's space: a running line that its neighbors did not give away (a first page's banner, a
     * last page's note). A paragraph's last line at a page's top has the next paragraph right under it, and stays.
     */
    private fun atEdge(b: Block, blocks: List<Block>, pageHeight: Float, stats: ReflowStats): Boolean {
        if (pageHeight <= 0f || b.kind != Block.PARA || b.text.length > EDGE_MOST || b.size > stats.body * 1.05f) return false
        val head = b.bottom < pageHeight * EDGE
        val foot = b.top > pageHeight * (1f - EDGE)
        if (!head && !foot) return false
        var gap = Float.MAX_VALUE
        for (o in blocks) {
            if (o === b || o.right <= b.left || o.left >= b.right) continue
            if (head && o.top >= b.bottom - 1f) gap = minOf(gap, o.top - b.bottom)
            if (foot && o.bottom <= b.top + 1f) gap = minOf(gap, b.top - o.bottom)
        }
        return gap >= stats.pitch * APART
    }

    /**
     * Takes the marks that point into the references out of a paragraph: "[12]", "[3, 5-7]", "(Smith et al., 2020; Lee
     * 2019)". A bracket that is a word of its sentence stays ("as shown in [12]", "[12] proposes"), or the sentence
     * would lose it.
     */
    fun withoutCitations(b: Block) {
        val text = b.text
        if (text.indexOf('[') < 0 && text.indexOf('(') < 0) return
        val cuts = ArrayList<IntRange>()
        for (m in BRACKET.findAll(text)) if (m.value != "[0]" && !spoken(text, m.range.first)) cuts.add(withSpace(text, m.range))
        for (m in AUTHOR_YEAR.findAll(text)) cuts.add(withSpace(text, m.range))
        if (cuts.isEmpty()) return
        cuts.sortBy { it.first }
        val out = StringBuilder(text.length)
        val styles = java.io.ByteArrayOutputStream(b.styles.size)
        val objects = ArrayList<Float>()
        var at = 0
        var objectAt = 0
        fun keep(from: Int, to: Int) {
            for (i in from until to) {
                out.append(text[i])
                if (i < b.styles.size) styles.write(b.styles[i].toInt())
                if (text[i] == TextLine.OBJECT) { for (k in 0 until 4) b.objects.getOrNull(objectAt * 4 + k)?.let { objects.add(it) }; objectAt++ }
            }
        }
        for (cut in cuts) {
            if (cut.first < at) continue
            keep(at, cut.first)
            for (i in cut) if (text[i] == TextLine.OBJECT) objectAt++
            at = cut.last + 1
        }
        keep(at, text.length)
        b.text = out.toString()
        b.styles = styles.toByteArray()
        b.objects = objects.toFloatArray()
    }

    /** A mark with the space before it, so "found [3]." reads "found." and "found [3] that" reads "found that". */
    private fun withSpace(text: String, r: IntRange): IntRange = if (r.first > 0 && text[r.first - 1] == ' ') r.first - 1..r.last else r

    /**
     * Whether a bracketed number is said as a word of its sentence, so that taking it out would break the sentence: it
     * follows "in", "see", "by"…, or starts the sentence ("[12] proposes"); or it is no citation but a name's index.
     */
    private fun spoken(text: String, start: Int): Boolean {
        var i = start - 1
        while (i >= 0 && text[i] == ' ') i--
        if (i < 0) return true
        val c = text[i]
        if (c == '.' || c == ':' || c == ';' || c == '!' || c == '?') {
            // "et al. [3]" and "Fig. [3]" are no sentence's end.
            if (c != '.' || !text.substring(maxOf(0, i - 5), i + 1).let { it.endsWith("al.") || it.endsWith("cf.") || it.endsWith("e.g.") }) return true
        }
        var w = i
        while (w >= 0 && (text[w].isLetter() || text[w] == '.')) w--
        val word = text.substring(w + 1, i + 1).lowercase().trimEnd('.')
        if (word in SPOKEN_AFTER) return true
        // "B[0]", "a[12]": a name's index, right against it.
        return start > 0 && text[start - 1] != ' ' && i - w <= 2 && w < i
    }

    /**
     * A page's lines without a margin's line numbers (a manuscript for review numbers its lines, each or every fifth):
     * eight or more whole numbers set one under another at one edge, counting up by ones or by fives.
     */
    fun withoutLineNumbers(page: PageText): PageText {
        val numbers = page.lines.filter { it.styles != null && NUMBER.matches(it.text) }
        if (numbers.size < NUMBERS_LEAST) return page
        val gone = java.util.IdentityHashMap<TextLine, Boolean>()
        for (edge in 0..1) {
            val by = numbers.sortedBy { if (edge == 0) it.right else it.left }
            var i = 0
            while (i < by.size) {
                var j = i
                val x = if (edge == 0) by[i].right else by[i].left
                while (j + 1 < by.size && (if (edge == 0) by[j + 1].right else by[j + 1].left) - x <= ALIGNED) j++
                val column = by.subList(i, j + 1).sortedBy { it.baseline }
                if (column.size >= NUMBERS_LEAST && counts(column)) for (l in column) gone[l] = true
                i = j + 1
            }
        }
        if (gone.isEmpty()) return page
        return PageText(page.width, page.height, page.lines.filter { it !in gone }, page.boxes, page.boxKinds, page.scan)
    }

    /** Whether numbers down a page count up by ones or by fives, a few out of step forgiven. */
    private fun counts(column: List<TextLine>): Boolean {
        var ones = 0
        var fives = 0
        for (i in 1 until column.size) {
            val d = column[i].text.trim().toInt() - column[i - 1].text.trim().toInt()
            if (d == 1) ones++ else if (d == 5) fives++
        }
        val steps = column.size - 1
        return ones * 5 >= steps * 4 || fives * 5 >= steps * 4
    }

    /** The first pages a publisher's lines are looked for on: the first two. */
    private const val LAST_FRONT = 1
    private const val HEADING_MOST = 48
    private const val ENTRY_MOST = 900
    private const val FIRST_BLOCKS = 8
    /** A paragraph this long with no year in it is prose, no piece of a reference. */
    private const val PROSE_LEAST = 200
    /** A line of a table of contents is at most this long, and this many of them after "Bibliography" are looked at. */
    private const val CONTENTS_MOST = 60
    private const val CONTENTS_LINES = 3
    private const val BOILER_MOST = 1200
    private const val NOTE_MOST = 320
    private const val EMAIL_WORDS = 14
    /** A running line is no longer than this, and lies in this share of the page at its head or its foot. */
    private const val EDGE_MOST = 160
    private const val EDGE = 0.09f
    /** Lines of space between a running line and the text, at the least. */
    private const val APART = 1.8f
    private const val NUMBERS_LEAST = 8
    /** Numbers whose edges are this near, in points, stand in one column. */
    private const val ALIGNED = 2.5f

    private val I = RegexOption.IGNORE_CASE
    /** Letters set apart ("R E F E R E N C E S"). */
    private val SPACED = Regex("^(?:\\p{L} ){3,}\\p{L}$")
    private val REFERENCES = Regex(
        "^(?:(?:\\d{1,2}|[ivxlc]{1,5}|[a-z])[.)]?\\s+)?(?:references?(?: and notes| cited)?|bibliography|works cited|literature cited|notes and references|reference list|list of references)\\s*[:.]?$", I)
    private val RESUMES = Regex(
        "^(?:(?:\\d{1,2}|[ivxlc]{1,5})[.)]?\\s+)?(?:appendix|appendices|supplement|supporting information|annex|acknowledge?ments?|author(?:s'?|'s)? (?:contributions?|biograph|information|notes?)|about the authors?|funding|" +
            "conflicts? of interest|competing interests?|declarations?|data (?:and code )?availability|code availability|ethic|checklist|glossary|nomenclature|list of (?:figures|tables|abbreviations|symbols)|figure (?:legends|captions))", I)
    /** An appendix by its letter: "A Proofs", "B.1 More results", "C. Details". */
    private val LETTERED = Regex("^[A-Z](?:\\.\\d{1,2})*[.:]?\\s+\\p{Lu}\\p{L}+")
    private val YEAR = Regex("(?<!\\d)(?:1[89]|20)\\d{2}[a-z]?(?!\\d)")
    /** How an entry starts: "[12]", "12.", "[Knu84]", "Knuth, D." or "Knuth D", "D. E. Knuth", a dash for the same author again. */
    private val ENTRY_START = Regex(
        "^(?:\\[\\d{1,3}\\]|\\(\\d{1,3}\\)|\\d{1,3}\\.\\s|\\[[\\p{L}+]{1,12}\\s?\\d{2,4}[a-z]?\\]|[\u2014\u2013_-]{2,}|\\p{Lu}[\\p{L}'\u2019-]+,?\\s+(?:\\p{Lu}\\.?\\s?-?){1,4}[,.:]|\\p{Lu}[\\p{L}'\u2019-]+,\\s+\\p{Lu}[\\p{L}'\u2019-]+|(?:\\p{Lu}\\.\\s?-?){1,4}\\s?\\p{Lu}[\\p{L}'\u2019-]+)")
    /** "[12] Knuth", "[Knu84] D. Knuth", "12. Knuth, D.": an entry by its number or its label. */
    private val NUMBERED = Regex("^(?:\\[\\d{1,3}\\]|\\[[\\p{L}+]{2,12}\\s?\\d{2,4}[a-z]?\\])\\s+\\p{Lu}|^\\d{1,3}\\.\\s+\\p{Lu}[\\p{L}'\u2019-]+,\\s")
    private val SOURCE = Regex(
        "\\bpp?\\.|\\bvol\\.|\\bno\\.|\\d+\\s?\\(\\d+\\)|\\d{1,5}\\s?[\u2013\u2014-]\\s?\\d{1,5}|\\bdoi\\b|https?:|\\bet al\\b|\\bIn:?\\s|Journal|Proceedings|Proc\\.|Press|Conference|Symposium|Trans\\.|Transactions|arXiv|Technical Report|Tech\\. Rep|thesis|" +
            "University|Springer|Wiley|Elsevier|\\bACM\\b|\\bIEEE\\b|[\u201C\"].{8,}[\u201D\"]|\\beds?\\.", I)
    private val BOILER = Regex(
        "^(?:permission to (?:make|copy|reproduce)|copyright (?:\\(c\\)|\u00A9|is held|held by|\\d{4})|\u00A9|\\(c\\)\\s*\\d{4}|(?:acm )?isbn\\b|issn\\b|doi\\s*:|https?://(?:dx\\.)?doi\\.org|arxiv:\\s*\\d|" +
            "(?:manuscript |date )?(?:received|accepted|revised|published)(?: online| date)?\\b.{0,80}\\d{4}|article history|publication rights licensed|this (?:work|article|paper) is (?:licensed|distributed) under|" +
            "this is an open[- ]access article|licensed under (?:a |the )?creative commons|ccs concepts|categories and subject descriptors|general terms\\s*:|acm reference format|additional key ?words and phrases|" +
            "authors?[\u2019']?s?[\u2019']? (?:addresses|address|e-?mails?)\\b|e-?mail(?: address(?:es)?)?\\s*:|correspond(?:ing|ence)\\b|to whom correspondence|\\*?\\s*corresponding author|" +
            "preprint\\b|under review\\b|published as a conference paper|(?:in )?proceedings of the\\b.{0,200}$|usenix association|this paper is included in the proceedings|open access to the proceedings|" +
            "contents lists available at|journal homepage|available online|sciencedirect|www\\.[a-z0-9.-]+\\.(?:com|org)/locate|cite this (?:article|paper)|how to cite|recommended citation|downloaded from|" +
            "for (?:all other|personal) uses?,? contact|request permissions from|abstracting with credit is permitted|" +
            "(?:\\p{Lu}{2,8} )?reference format\\s*:|(?:\\p{Lu}{2,8} )?artifact availability\\s*:|the source code, data, and/or other artifacts)", I)
    private val OWN_DOI = Regex("\\bdoi\\s?:\\s?10\\.\\d{4}|doi\\.org/10\\.\\d{4}", I)
    /** "PPoPP '16, March 12-16, 2016, Barcelona, Spain". */
    private val MEETING = Regex("^\\p{Lu}[\\p{L}&-]{1,14}\\s?['\u2019]\\d{2}\\b.{0,130}\\b(?:19|20)\\d{2}\\b")
    /** A note under the title by its mark: a star, a dagger, a section mark. */
    private val NOTE = Regex("^[*\u2217\u2020\u2021\u00A7\u00B6]\\s?\\p{L}")
    private val EMAIL = Regex("[\\w.{}|+-]+@[\\w-]+(?:\\.[\\w-]+)+")
    private val NUMBER = Regex("^\\s*\\d{1,4}\\s*$")
    /** A bracketed number or several: "[12]", "[3, 5-7]", "[4a]". */
    private val BRACKET = Regex("\\[\\d{1,3}[a-z]?(?:\\s*[\u2013,;-]\\s*\\d{1,3}[a-z]?)*\\]")
    /** A name, and not a word a date or a pointer starts with ("(May 2020)", "(Figure 3, 2019)"). */
    private const val NOT_NAME = "(?!(?:January|February|March|April|May|June|July|August|September|October|November|December|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec|" +
        "Spring|Summer|Fall|Autumn|Winter|Figure|Fig|Table|Section|Chapter|Volume|Version|Since|In|On|Until|From|During|Before|After|Circa|Year|Around|About|As|By|The|Copyright)\\b)"
    private const val NAME = "$NOT_NAME\\p{Lu}[\\p{L}'\u2019-]+(?:\\s+$NOT_NAME\\p{Lu}[\\p{L}'\u2019-]+)?"
    private const val YEARS = "\\(?(?:1[89]|20)\\d{2}[a-z]?\\)?(?:,\\s*(?:(?:1[89]|20)\\d{2}[a-z]?|[a-z]))*"
    private const val CITED = "(?:(?:see|cf\\.|e\\.g\\.,?|i\\.e\\.,?|also|and)\\s+)*$NAME(?:,\\s*$NAME)*(?:,?\\s+(?:and|&)\\s+$NAME)?(?:,?\\s+et\\s+al\\.?)?,?\\s+$YEARS(?:,\\s*(?:pp?\\.|ch\\.|chap\\.|sec\\.|\u00A7)\\s*[\\d\u2013-]+)?"
    /** Names and years in parentheses, one work or several: "(Smith 2019)", "(see Lee and Kim, 2020a, b; Wu et al., 2018)". */
    private val AUTHOR_YEAR = Regex("\\($CITED(?:;\\s*$CITED)*\\)")
    /** After these a bracketed number is the sentence's own word. */
    private val SPOKEN_AFTER = setOf("in", "by", "see", "from", "of", "to", "and", "or", "as", "with", "on", "cf", "e.g", "i.e", "than", "like", "following", "follows", "per", "via",
        "ref", "refs", "reference", "references", "also", "e.g.", "i.e.", "at", "for", "into", "unlike", "between", "against", "upon", "after", "before", "while", "whereas", "eq", "eqs", "equation", "equations",
        "fig", "figs", "figure", "figures", "table", "tables", "section", "sections", "sec", "theorem", "lemma", "algorithm", "step", "line", "lines", "chapter", "appendix", "part", "item", "case")
}
