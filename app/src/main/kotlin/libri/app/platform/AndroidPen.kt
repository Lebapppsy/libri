package libri.app.platform

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import libri.core.reader.NightPicture
import libri.core.reader.PictureKind
import libri.engine.render.Pen

/**
 * Draws a page's display list on a Canvas: each run one drawGlyphs call (ids and positions as the list stores them,
 * nothing copied), each picture one drawBitmap from [Pictures]. The list is in the book's own px: the page view scales
 * its canvas before [begin]. Color 0 in a run is the page's own text color, set before each draw, so a theme change
 * repaints a page without laying it out again.
 */
class AndroidPen(private val text: AndroidText, private val pictures: Pictures) : Pen {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rulePaint = Paint()
    private val box = RectF()
    private var canvas: Canvas? = null
    private var textColor = 0
    private var chapter = 0
    /** What is drawn: everything, the text alone (an inked page), or the pictures alone (beside inked text). */
    private var part = ALL

    /**
     * Whether the page is dark, as its theme says; null: told by the text color, which misleads with Clean ink (a dimmed
     * night text, gray on black, would read as day).
     */
    var pageDark: Boolean? = null

    /** The page's paper color, 0 when not known: by day a picture's white takes it, so it is no box on a cream page. */
    var paperColor: Int = 0

    /**
     * The canvas, the text color and the page's chapter for the draw that follows: a picture is named by its node, and
     * node numbers start again in every chapter.
     */
    fun begin(canvas: Canvas, textColor: Int, chapter: Int, part: Int = ALL) {
        this.canvas = canvas
        this.textColor = textColor
        this.chapter = chapter
        this.part = part
    }

    fun end() { canvas = null }

    override fun glyphs(face: Int, size: Float, color: Int, ids: IntArray, positions: FloatArray, start: Int, count: Int) {
        if (part == PICTURES) return
        val draw = text.draw(face) ?: return
        paint.textSize = size
        paint.color = if (color == 0) textColor else color
        paint.isFakeBoldText = draw.fakeBold
        // A weight past what the font has: the glyphs drawn with a stroke round them (AndroidText.heavierOf).
        if (draw.heavier > 0f) {
            paint.style = Paint.Style.FILL_AND_STROKE
            paint.strokeWidth = size * draw.heavier
        } else paint.style = Paint.Style.FILL
        paint.textSkewX = if (draw.fakeItalic) -0.25f else 0f
        canvas?.drawGlyphs(ids, start, positions, start * 2, count, draw.font, paint)
    }

    /**
     * An underline, a line through or a rule; color 0 is the text color. A near-black rule on a dark page, or a white one
     * on a light page, takes the text color, so rules show by night as by day.
     */
    override fun rule(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        if (part == PICTURES) return
        rulePaint.color = when {
            color == 0 -> textColor
            night() && lightness(color) < 0.45 -> textColor
            !night() && lightness(color) > 0.8 -> textColor
            else -> color
        }
        canvas?.drawRect(left, top, right, bottom, rulePaint)
    }

    private fun lightness(c: Int): Double = (0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)) / 255

    override fun picture(node: Int, left: Float, top: Float, right: Float, bottom: Float) {
        if (part == TEXT) return
        val bitmap = pictures.ready(chapter, node) ?: return // still decoding: the page is drawn again when it arrives
        box.set(left, top, right, bottom)
        // Line art and two-tone pictures on a light ground in the text color, their ground see-through. Any other picture
        // by day on the paper's color; by night, a drawing on white inverted with its hues kept, a photo dimmed.
        picturePaint.colorFilter = if (!night()) {
            if (pictures.kind(chapter, node) == PictureKind.INK || pictures.nightKind(chapter, node) == NightPicture.INK) inkFilter()
            else paperFilter()
        } else when (pictures.nightKind(chapter, node)) {
            NightPicture.INK -> inkFilter()
            NightPicture.INVERT -> INVERT
            else -> DIM
        }
        canvas?.drawBitmap(bitmap, null, box, picturePaint)
    }

    /** Whether the page is dark: as its theme says, else its text color light. */
    private fun night(): Boolean = pageDark ?: (lightness(textColor) > 0.5)

    /**
     * Each pixel in the text color, as opaque as it is dark: white paper goes see-through and the lines take the text's
     * color (and its strength, an ink's opacity). Made again when the text color changes.
     */
    private fun inkFilter(): ColorFilter {
        inkMade?.let { if (inkFor == textColor) return it }
        val c = textColor
        val a = ((c ushr 24) and 0xFF) / 255f
        val m = ColorMatrix(floatArrayOf(
            0f, 0f, 0f, 0f, ((c shr 16) and 0xFF).toFloat(),
            0f, 0f, 0f, 0f, ((c shr 8) and 0xFF).toFloat(),
            0f, 0f, 0f, 0f, (c and 0xFF).toFloat(),
            // As opaque as it is dark, the lightest eighth clear: a cream or gray ground goes see-through, not a faint box.
            -0.2126f * a * INK_GAIN, -0.7152f * a * INK_GAIN, -0.0722f * a * INK_GAIN, a * (1f - INK_CLEAR) * INK_GAIN, 0f,
        ))
        return ColorMatrixColorFilter(m).also { inkMade = it; inkFor = c }
    }
    private var inkMade: ColorFilter? = null
    private var inkFor = 0

    /**
     * A picture by day on the paper: each channel times the paper's (a multiply with its color), so white becomes the
     * paper and the darks stay dark. Null on white paper or with no paper known: the picture as it is.
     */
    private fun paperFilter(): ColorFilter? {
        val c = paperColor
        if (c == 0 || (c and 0xFFFFFF) == 0xFFFFFF) return null
        paperMade?.let { if (paperFor == c) return it }
        val m = ColorMatrix().apply { setScale(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, 1f) }
        return ColorMatrixColorFilter(m).also { paperMade = it; paperFor = c }
    }
    private var paperMade: ColorFilter? = null
    private var paperFor = 0

    companion object {
        /** Line art's ink: the lightest share of a picture left clear, and the rest stretched to full strength. */
        private const val INK_CLEAR = 0.13f
        private const val INK_GAIN = 1f / (1f - INK_CLEAR)

        /** A photo on a dark page: dimmer, so it does not glare. */
        private val DIM = ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.68f, 0.68f, 0.68f, 1f) })

        /**
         * A drawing or a diagram on white, on a dark page: inverted, then its hues turned back by a half turn, a little
         * dimmed: white paper goes near black, black lines light, a blue stays blue.
         */
        private val INVERT = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )).apply {
            // The half turn of hue (feColorMatrix hueRotate 180).
            postConcat(ColorMatrix(floatArrayOf(
                -0.574f, 1.43f, 0.144f, 0f, 0f,
                0.426f, 0.43f, 0.144f, 0f, 0f,
                0.426f, 1.43f, -0.856f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )))
            postConcat(ColorMatrix().apply { setScale(0.85f, 0.85f, 0.85f, 1f) })
        })

        /** What begin() draws: all of a page, its text alone, its pictures alone. */
        const val ALL = 0
        const val TEXT = 1
        const val PICTURES = 2
    }
}
