package libri.app.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable

/** A key that opens a color's bars under it (Ink & Paper): a dot of the color, its name and a chevron; pressed in while open. */
class ColorKey(context: Context, private val words: String) : Part(context, Tokens.LIFT_KEY_WIDE) {
    var color: Int = 0
        set(value) { field = value; invalidate() }
    var open: Boolean = false
        set(value) { field = value; sunk = value; stateDescription = if (value) Strings.Settings.OPEN else null; invalidate() }
    private val text = textPaint(context, Tokens.KEY_TEXT, 500)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var down: Drawable? = null
    private var up: Drawable? = null

    init {
        contentDescription = words
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (Tokens.dpf(context, 14f + 18f + 8f) + text.measureText(words) + Tokens.dpf(context, 8f + 18f + 12f)).toInt()
        measureShape(w, Tokens.dp(context, Tokens.TOUCH), widthMeasureSpec, heightMeasureSpec)
    }

    override fun drawContent(canvas: Canvas, p: Palette) {
        val cy = shape.centerY()
        // When narrow, the room round the words shrinks, not the words, so they never run into the arrow.
        val fixed = Tokens.dpf(context, 18f + 18f) + text.measureText(words)
        val k = ((shape.width() - fixed) / Tokens.dpf(context, 14f + 8f + 8f + 12f)).coerceIn(0.35f, 1f)
        // The dot, ringed so a color like the card's own still shows.
        val r = Tokens.dpf(context, 9f)
        val cx = shape.left + Tokens.dpf(context, 14f) * k + r
        dot.color = color
        canvas.drawCircle(cx, cy, r, dot)
        ring.color = (p.ink and 0xFFFFFF) or (0x40 shl 24)
        ring.strokeWidth = Tokens.dpf(context, 1f)
        canvas.drawCircle(cx, cy, r, ring)
        text.color = if (open) p.ink else p.muted
        text.typeface = context.libri.type.ui(if (open) 600 else 500)
        val fm = text.fontMetrics
        canvas.drawText(words, cx + r + Tokens.dpf(context, 8f) * k, cy - (fm.ascent + fm.descent) / 2f, text)
        val d = if (open) (up ?: Icon.ChevronUp.drawable(context, p.muted, 18f).also { up = it }) else (down ?: Icon.ChevronDown.drawable(context, p.muted, 18f).also { down = it })
        d.setTint(p.muted)
        canvas.save()
        canvas.translate(shape.right - Tokens.dpf(context, 12f) * k - d.bounds.width(), cy - d.bounds.height() / 2f)
        d.draw(canvas)
        canvas.restore()
    }
}
