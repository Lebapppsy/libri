package libri.app.kit

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Every loading bar in the app: a thin square box in the text's color, filled from the left as far as the work has come.
 * Hidden from TalkBack: the words beside it say how far along.
 */
class LoadBar(context: Context) : View(context) {
    /** How far along, 0 to 1, drawn at once. */
    var done: Float = 0f
        set(value) {
            val v = value.coerceIn(0f, 1f)
            if (field == v) return
            field = v
            invalidate()
        }
    private var moving: ValueAnimator? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** To `f`, moving there in a straight line over `ms`, so a bar told each second runs on smoothly (at once when calm). */
    fun moveTo(f: Float, ms: Long) {
        val target = f.coerceIn(0f, 1f)
        moving?.cancel()
        if (target == done) return
        moving = ValueAnimator.ofFloat(done, target).apply {
            duration = Tokens.ms(ms)
            interpolator = LinearInterpolator()
            addUpdateListener { done = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        moving?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val p = context.libri.palette
        line.strokeWidth = LINE * resources.displayMetrics.density
        line.color = p.ink
        fill.color = p.ink
        val h = line.strokeWidth / 2
        canvas.drawRect(h, h, width - h, height - h, line)
        if (done > 0f) canvas.drawRect(0f, 0f, width * done, height.toFloat(), fill)
    }

    companion object {
        /** Its height and its line's width, in dp. */
        const val HEIGHT = 10f
        const val LINE = 1.5f
    }
}
