package libri.engine.reflow

/*
 * What reflow knows of a page before it looks for columns and paragraphs: its lines of text, each with its box and its
 * words, and boxes round everything else that marks the page. A PDF with text gives these from its content
 * (PdfPageText); a scanned page from the text recognizer and the page's picture (ScanPageText). Places are in points
 * from the page's top left, y downward.
 */

/** One run of words on one baseline: a line of a column, a cell of a table, a label in a figure, a piece of a formula. */
class TextLine(
    @JvmField val left: Float,
    @JvmField val top: Float,
    @JvmField val right: Float,
    @JvmField val bottom: Float,
    @JvmField val baseline: Float,
    /** The size of its type, in points. */
    @JvmField val size: Float,
    @JvmField val text: String,
    /** Each character's look ([BOLD]…), as long as [text]; null when the source does not tell (recognized text). */
    @JvmField val styles: ByteArray?,
    /**
     * Where each [OBJECT] character of [text] stands on the page (left, top, right, bottom each, in the text's order): a
     * run of glyphs the source could not name, kept as a picture of itself among the words. Null when there is none.
     */
    @JvmField val objects: FloatArray? = null,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    /** The share of its characters (spaces left out) whose look has any of `bits`. */
    fun share(bits: Int): Float {
        val s = styles ?: return 0f
        var n = 0
        var with = 0
        for (i in text.indices) {
            if (text[i] == ' ') continue
            n++
            if (s[i].toInt() and bits != 0) with++
        }
        return if (n == 0) 0f else with.toFloat() / n
    }

    companion object {
        const val BOLD = 1
        const val ITALIC = 2
        const val MONO = 4
        /** Set in a font of mathematical symbols or letters. */
        const val MATH = 8
        const val SUPER = 16
        const val SUB = 32
        /** A character the source could not name: the font gives no meaning for its code. */
        const val UNKNOWN = 64

        /** Stands in [text] for glyphs that could not be named: a small picture of them takes its place ([objects]). */
        const val OBJECT = '\uFFFC'
    }
}

/** A page as reflow reads it. */
class PageText(
    @JvmField val width: Float,
    @JvmField val height: Float,
    @JvmField val lines: List<TextLine>,
    /** Boxes round what is painted that is not upright text (left, top, right, bottom each), and what each is. */
    @JvmField val boxes: FloatArray,
    @JvmField val boxKinds: ByteArray,
    /** True for a page that is a picture of a page (a scan), its lines recognized or from a text layer under it. */
    @JvmField val scan: Boolean = false,
) {
    val boxCount: Int get() = boxKinds.size

    companion object {
        /** Box kinds: a filled shape, a stroked one, an image, and text that does not run left to right. */
        const val FILL = 0
        const val STROKE = 1
        const val IMAGE = 2
        const val TURNED = 3
    }
}
