package libri.app.kit

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.max

/**
 * A key's words that must never be cut: one line where they fit, else wrapped over as many lines as they take, the key
 * growing to hold them (largest font or display size, a narrow window).
 */
internal class KeyLines(private val paint: Paint, private val centered: Boolean = false) {
    /** The words wrapped at the last measure; null while they fit one line. */
    var wrapped: StaticLayout? = null
        private set

    /** Lays `text` out in `room` px; returns the height its lines take. */
    fun measure(text: String, room: Float): Float {
        val fm = paint.fontMetrics
        if (paint.measureText(text) <= room || room <= 0f) { wrapped = null; return fm.descent - fm.ascent }
        val l = StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(paint), max(1, room.toInt()))
            .setAlignment(if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
            .setIncludePad(false)
            .build()
        wrapped = l
        return l.height.toFloat()
    }

    /** Draws `text` from `x` (its middle there when [centered]), its lines' middle at `cy`, as measured. */
    fun draw(canvas: Canvas, text: String, x: Float, cy: Float) {
        val l = wrapped
        if (l == null) {
            val fm = paint.fontMetrics
            val left = if (centered) x - paint.measureText(text) / 2f else x
            canvas.drawText(text, left, cy - (fm.ascent + fm.descent) / 2f, paint)
            return
        }
        // The layout keeps the paint it was made with: its color and face follow the key's paint now.
        l.paint.color = paint.color
        l.paint.typeface = paint.typeface
        canvas.save()
        canvas.translate(if (centered) x - l.width / 2f else x, cy - l.height / 2f)
        l.draw(canvas)
        canvas.restore()
    }

    companion object {
        /** The room above and below a key's wrapped words, in dp. */
        const val PAD = 10f
    }
}
