package libri.app.kit

import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import java.nio.ByteBuffer

/**
 * The app's typefaces, both from the Literata files books are read in, a letter they lack taken from the phone's serif;
 * one per weight and slant, made on first use. [ui] has the phone's sans-serif line heights and tabular digits
 * (InterfaceFont); [serif] is Literata as shipped, for titles set in the book's face.
 */
class Type(private val assets: AssetManager) {
    private val made = HashMap<Int, Typeface>()
    private val serifs = HashMap<Int, Typeface>()

    /** The interface's Literata at a weight (100 to 900), upright or italic. */
    fun ui(weight: Int = 400, italic: Boolean = false): Typeface = synchronized(made) {
        made.getOrPut(weight * 2 + if (italic) 1 else 0) {
            val w = weight.coerceIn(100, 900)
            val bytes = if (italic) uiItalic else uiUpright
            bytes?.let { b -> build(w, italic) { Font.Builder(b.duplicate()) } } ?: serif(w, italic)
        }
    }

    /** Null when it cannot be made. */
    private val uiUpright: ByteBuffer? by lazy { interfaceFont(false) }
    private val uiItalic: ByteBuffer? by lazy { interfaceFont(true) }

    private fun interfaceFont(italic: Boolean): ByteBuffer? {
        // The sans-serif's own heights, so no line of the interface is taller or shorter for the change of face.
        val m = Paint().apply { typeface = Typeface.SANS_SERIF; textSize = 1000f }.fontMetrics
        return try {
            val bytes = assets.open(path(italic)).use { it.readBytes() }
            InterfaceFont.make(bytes, -m.ascent / 1000f, m.descent / 1000f)?.let { ByteBuffer.allocateDirect(it.size).put(it).apply { flip() } }
        } catch (e: Exception) {
            null
        }
    }

    /** Literata at a weight (100 to 900), upright or italic. */
    fun serif(weight: Int = 400, italic: Boolean = false): Typeface = synchronized(serifs) {
        serifs.getOrPut(weight * 2 + if (italic) 1 else 0) {
            val w = weight.coerceIn(100, 900)
            build(w, italic) { Font.Builder(assets, path(italic)) } ?: Typeface.create(Typeface.SERIF, w, italic)
        }
    }

    /** The [font] at [weight], then the phone's serif; null when it could not be read. */
    private fun build(weight: Int, italic: Boolean, font: () -> Font.Builder): Typeface? {
        val slant = if (italic) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT
        val family = try {
            FontFamily.Builder(font().setFontVariationSettings("'wght' $weight").setWeight(weight).setSlant(slant).build()).build()
        } catch (_: Exception) {
            return null
        }
        return Typeface.CustomFallbackBuilder(family).setSystemFallback("serif").setStyle(FontStyle(weight, slant)).build()
    }

    private fun path(italic: Boolean) = if (italic) "fonts/Literata-Italic.ttf" else "fonts/Literata.ttf"
}
