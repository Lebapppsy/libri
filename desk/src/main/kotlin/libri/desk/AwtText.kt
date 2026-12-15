package libri.desk

import libri.engine.text.FaceMetrics
import libri.engine.text.Fonts
import libri.engine.text.GlyphBuffer
import libri.engine.text.Shaper
import java.awt.Font
import java.awt.font.FontRenderContext
import java.awt.font.TextAttribute
import java.awt.geom.AffineTransform
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The desk tool's fonts and shaper, on Java's own text stack. It stands in for Android's on a
 * computer, so pages can be laid out, drawn and timed with no phone. Faces are shaped at 1,000 px
 * and divided down, which gives the em units the engine wants.
 */
class AwtText(private val fallback: File) : Fonts, Shaper {
    private val faces = ArrayList<Font>()
    private val named = HashMap<String, Int>()
    private val context = FontRenderContext(AffineTransform(), true, true)

    fun font(face: Int): Font = faces[face]

    override fun load(bytes: ByteArray, weight: Int, italic: Boolean): Int = try {
        add(Font.createFont(Font.TRUETYPE_FONT, ByteArrayInputStream(bytes)))
    } catch (e: Exception) {
        -1
    }

    override fun named(family: String, weight: Int, italic: Boolean): Int {
        val key = "${family.lowercase()}|${if (weight >= 600) "b" else "r"}|$italic"
        return named.getOrPut(key) {
            val base = Font.createFont(Font.TRUETYPE_FONT, fallback)
            val style = (if (weight >= 600) Font.BOLD else 0) or (if (italic) Font.ITALIC else 0)
            add(if (style == 0) base else base.deriveFont(style))
        }
    }

    override fun metrics(face: Int, into: FaceMetrics) {
        val m = faces[face].getLineMetrics("Hxg", context)
        into.ascent = m.ascent / SIZE
        into.descent = m.descent / SIZE
        into.lineGap = m.leading / SIZE
    }

    override fun shape(face: Int, text: CharArray, start: Int, end: Int, rtl: Boolean, out: GlyphBuffer): Float {
        val vector = faces[face].layoutGlyphVector(context, text, start, end, if (rtl) Font.LAYOUT_RIGHT_TO_LEFT else Font.LAYOUT_LEFT_TO_RIGHT)
        val n = vector.numGlyphs
        val positions = vector.getGlyphPositions(0, n + 1, null)
        val chars = vector.getGlyphCharIndices(0, n, null)
        // Java says which char each glyph stands for; each char's advance is the width of the glyphs that start at it.
        val perChar = FloatArray(end - start)
        for (i in 0 until n) {
            out.add(vector.getGlyphCode(i), positions[i * 2] / SIZE, positions[i * 2 + 1] / SIZE)
            val c = chars[i].coerceIn(0, perChar.size - 1)
            perChar[c] += (positions[i * 2 + 2] - positions[i * 2]) / SIZE
        }
        for (advance in perChar) out.advance(advance)
        return positions[n * 2] / SIZE
    }

    /** Kerning and ligatures on, as Android's shaper and a browser have them; Java leaves them off unless asked. */
    private fun add(font: Font): Int {
        faces.add(font.deriveFont(SIZE).deriveFont(mapOf(TextAttribute.KERNING to TextAttribute.KERNING_ON, TextAttribute.LIGATURES to TextAttribute.LIGATURES_ON)))
        return faces.size - 1
    }

    private companion object {
        const val SIZE = 1000f
    }
}
