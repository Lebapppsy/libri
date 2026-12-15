package libri.app.screens.stats

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import libri.app.kit.libri

/** A chart key's mark, [SIZE] square, in reading's or listening's tone, rounded as [Grooves.round] says. */
internal class LegendMark(context: Context, private val tone: () -> Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        paint.color = tone()
        val r = Grooves.round(context.libri.palette, minOf(width, height).toFloat())
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
    }

    companion object {
        /** In dp. */
        const val SIZE = 10f
    }
}
