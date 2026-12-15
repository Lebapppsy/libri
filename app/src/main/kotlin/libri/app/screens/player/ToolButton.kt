package libri.app.screens.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import libri.app.kit.Icon
import libri.app.kit.Key
import libri.app.kit.Palette
import libri.app.kit.Tokens
import libri.app.kit.textPaint

/** A tool in the player's foot: an icon key, the speed in words ([text]), or a running sleep timer's icon and time ([label]). */
internal class ToolButton(context: Context, mark: Icon?, text: String?, said: String) : Key(context, mark ?: Icon.Speed, said, Tokens.KEY_PILL) {
    var text: String? = text
        set(value) { if (field != value) { field = value; invalidate() } }
    var label: String? = null
        set(value) {
            if (field == value) return
            // A new layout only when the width can change, not every second.
            if ((field == null) != (value == null) || field?.length != value?.length) requestLayout()
            field = value
            invalidate()
        }
    private val words = textPaint(context, Tokens.KEY_TEXT, 600).apply { fontFeatureSettings = "'tnum'" }
    private val wordsSize = words.textSize
    /** The timer's icon, cached with the icon it was made for. */
    private var rowIcon: Drawable? = null
    private var rowIconOf: Icon? = null

    /** Wide enough for a running timer's icon and time; a key's square otherwise. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val l = label ?: return
        words.textSize = wordsSize
        val want = (Tokens.dpf(context, ROW_ICON + ROW_GAP + 2 * ROW_SIDE) + words.measureText(l)).toInt() + 2 * room
        if (want > measuredWidth) setMeasuredDimension(resolveSize(want, widthMeasureSpec), measuredHeight)
    }

    override fun drawContent(canvas: Canvas, p: Palette) {
        val t = text
        val l = label
        if (t == null && l == null) { super.drawContent(canvas, p); return }
        val fg = p.ink
        if (t != null) {
            words.color = fg
            val fm = words.fontMetrics
            canvas.drawText(t, shape.centerX() - words.measureText(t) / 2, shape.centerY() - (fm.ascent + fm.descent) / 2, words)
            return
        }
        // A running timer: icon and time centered together, the time shrunk if too long for the key.
        val label = l!!
        val s = Tokens.dpf(context, ROW_ICON)
        val gap = Tokens.dpf(context, ROW_GAP)
        val d = rowIcon?.takeIf { rowIconOf == icon } ?: icon.drawable(context, fg, ROW_ICON).also { rowIcon = it; rowIconOf = icon }
        d.setTint(fg)
        words.color = fg
        words.textSize = wordsSize
        val room = shape.width() - 2 * Tokens.dpf(context, ROW_SIDE) - s - gap
        val wide = words.measureText(label)
        if (wide > room && room > 0f) words.textSize = wordsSize * room / wide
        val x = shape.centerX() - (s + gap + words.measureText(label)) / 2
        val cy = shape.centerY()
        d.setBounds(Math.round(x), Math.round(cy - s / 2), Math.round(x + s), Math.round(cy + s / 2))
        d.draw(canvas)
        val fm = words.fontMetrics
        canvas.drawText(label, x + s + gap, cy - (fm.ascent + fm.descent) / 2, words)
    }

    private companion object {
        /** A running timer's row: its icon, the room after it, and the least room at the key's sides, in dp. */
        const val ROW_ICON = 18f
        const val ROW_GAP = 6f
        const val ROW_SIDE = 6f
    }
}
