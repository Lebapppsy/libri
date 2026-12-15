package libri.app.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable

/**
 * The small pill of what differs from the usual (the shelf's sort, Reviews' sort and filter): its words and a quiet
 * icon (a chevron that opens the choices, an × that puts it back) in a small raised box. Every such pill is drawn here.
 */
object Pills {
    /** The box's height and its row's, the icon's size, and the room before the words, between them and the icon, and after it, in dp. */
    const val BOX = 34f
    const val ROW = 48f
    const val ICON = Tokens.CHEVRON_SMALL
    const val LEFT = 12f
    const val GAP = 6f
    const val RIGHT = 10f

    fun words(context: Context): Paint = textPaint(context, Tokens.KEY_TEXT)

    /** The box's width for `text`, in px. */
    fun width(context: Context, text: String, words: Paint): Float =
        Tokens.dpf(context, LEFT) + words.measureText(text) + Tokens.dpf(context, GAP + ICON + RIGHT)

    /** The words and the icon in a box whose left edge is `left` and middle `cy`, in px. */
    fun drawContent(canvas: Canvas, context: Context, left: Float, cy: Float, text: String, icon: Drawable, words: Paint, p: Palette) {
        words.color = p.ink
        val fm = words.fontMetrics
        val x = left + Tokens.dpf(context, LEFT)
        canvas.drawText(text, x, cy - (fm.ascent + fm.descent) / 2, words)
        val s = Tokens.dp(context, ICON)
        icon.setTint(p.muted)
        val ix = Math.round(x + words.measureText(text) + Tokens.dpf(context, GAP))
        val iy = Math.round(cy - s / 2f)
        icon.setBounds(ix, iy, ix + s, iy + s)
        icon.draw(canvas)
    }
}
