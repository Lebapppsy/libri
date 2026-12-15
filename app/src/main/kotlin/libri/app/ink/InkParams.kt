package libri.app.ink

import android.graphics.Color
import libri.core.reader.FINE_BASE_SIZE
import libri.core.reader.FineInkParams
import libri.core.reader.LabInk
import libri.core.reader.LabPage
import libri.core.reader.ReadingTheme
import libri.core.reader.inkAmount
import libri.core.reader.inkFor
import libri.core.reader.inkOpacity
import libri.core.reader.labInkFor
import libri.core.reader.labPageOf

/**
 * What sets an ink for the shader: the ink filter's numbers at its strength on a light or dark page (core Inks), and the
 * sizes on this screen. Equal params draw the same ink.
 */
data class InkParams(
    val kind: String,
    val dark: Boolean,
    /** The ink as drawn (inkFor at its amount). */
    val fine: FineInkParams,
    val amount: Double,
    /** Device px per CSS px of the filter at its tuned size: density × font size / 16.5. */
    val unit: Float,
    /** The reading font's size in device px (the weight's shift is a share of it). */
    val fontPx: Float,
    /** How solid the letters are, 0..1. */
    val opacity: Float,
    /** Device px per CSS px (the screen's density). */
    val css: Float = 1f,
    /** A lab ink (core LabInks), drawn with its own shader (Shaders.LAB); null for the filter inks. */
    val lab: LabInk? = null,
    /** The theme's page and text colors, for the shaders' trueInk and the lab alpha curves. */
    val page: Int = 0,
    val text: Int = 0,
    /** The kind of page [lab] is drawn on: a true-black page keeps all its light inside the letters. */
    val labPage: LabPage = LabPage.LIGHT,
) {
    companion object {
        /** A reading theme's ink at a font size (CSS px) on a screen of `density`; null for Clean ink, drawn straight. */
        fun of(theme: ReadingTheme, dark: Boolean, fontSize: Double, density: Float): InkParams? {
            val amount = inkAmount(theme.inkStrength)
            fun color(s: String, or: Int) = try { Color.parseColor(if (s.startsWith("#")) s else "#$s") } catch (e: IllegalArgumentException) { or }
            val base = of(theme.ink, dark, amount, fontSize, density, inkOpacity(theme, dark).toFloat())
                ?.copy(page = color(theme.bg, if (dark) Color.BLACK else Color.WHITE), text = color(theme.fg, if (dark) Color.WHITE else Color.BLACK))
                ?: return null
            val page = labPageOf(theme.bg, dark)
            val lab = labInkFor(theme.ink, page, amount) ?: return base
            return base.copy(lab = lab, labPage = page)
        }

        fun of(ink: String, dark: Boolean, amount: Double, fontSize: Double, density: Float, opacity: Float): InkParams? {
            if (ink == "none" || amount <= 0) return null
            return InkParams(ink, dark, inkFor(ink, dark, amount), amount, (density * fontSize / FINE_BASE_SIZE).toFloat(), (density * fontSize).toFloat(), opacity, density)
        }
    }
}

