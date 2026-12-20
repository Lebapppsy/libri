package libri.desk

import libri.engine.render.Pen
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.geom.Point2D
import java.awt.geom.Rectangle2D

/** Draws a page's display list on a Java image: the desk tool's stand-in for Android's canvas. */
class AwtPen(
    private val g: Graphics2D, private val text: AwtText, private val scale: Float, private val ink: Color,
    /** A picture by its element, when the desk has it (a reflowed PDF's crops); else a box where it would stand. */
    private val pictures: ((Int) -> java.awt.image.BufferedImage?)? = null,
) : Pen {
    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }

    override fun glyphs(face: Int, size: Float, color: Int, ids: IntArray, positions: FloatArray, start: Int, count: Int) {
        if (count == 0) return
        val font = text.font(face).deriveFont(size * scale)
        val vector = font.createGlyphVector(FontRenderContext(null, true, true), ids.copyOfRange(start, start + count))
        val at = Point2D.Float()
        for (i in 0 until count) {
            at.setLocation((positions[(start + i) * 2] * scale).toDouble(), (positions[(start + i) * 2 + 1] * scale).toDouble())
            vector.setGlyphPosition(i, at)
        }
        g.color = if (color == 0) ink else Color(color, true)
        g.drawGlyphVector(vector, 0f, 0f)
    }

    override fun picture(node: Int, left: Float, top: Float, right: Float, bottom: Float) {
        val image = pictures?.invoke(node)?.let { inked(it) }
        if (image != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.drawImage(image, (left * scale).toInt(), (top * scale).toInt(), ((right - left) * scale).toInt(), ((bottom - top) * scale).toInt(), null)
            return
        }
        g.color = Color(0, 0, 0, 40)
        g.drawRect((left * scale).toInt(), (top * scale).toInt(), ((right - left) * scale).toInt(), ((bottom - top) * scale).toInt())
    }

    /**
     * Line art in the ink's color with its paper see-through, as the phone draws it (AndroidPen's ink filter); a picture
     * with color in it as it is.
     */
    private fun inked(image: java.awt.image.BufferedImage): java.awt.image.BufferedImage {
        val w = image.width
        val h = image.height
        val pixels = image.getRGB(0, 0, w, h, null, 0, w)
        var colorful = 0
        var i = 0
        while (i < pixels.size) { val p = pixels[i]; val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF; if (maxOf(r, g, b) - minOf(r, g, b) > 48) colorful++; i += 7 }
        if (colorful > pixels.size / 7 * 0.08) return image
        val rgb = ink.rgb and 0xFFFFFF
        for (k in pixels.indices) {
            val p = pixels[k]
            val light = (0.2126 * ((p shr 16) and 0xFF) + 0.7152 * ((p shr 8) and 0xFF) + 0.0722 * (p and 0xFF)).toInt()
            pixels[k] = ((255 - light).coerceIn(0, 255) shl 24) or rgb
        }
        val out = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        out.setRGB(0, 0, w, h, pixels, 0, w)
        return out
    }

    override fun rule(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        g.color = if (color == 0) ink else Color(color, true)
        g.fill(Rectangle2D.Float(left * scale, top * scale, (right - left) * scale, maxOf(1f, (bottom - top) * scale)))
    }
}
