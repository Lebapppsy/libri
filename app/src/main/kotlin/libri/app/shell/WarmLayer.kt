package libri.app.shell

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.view.View

/** The night light: one warm color multiplied over the whole app, so whites warm and dark pages stay dark. */
class WarmLayer(context: Context) : View(context) {
    /** Null for none. */
    var color: Int? = null
        set(value) {
            if (field == value) return
            field = value
            visibility = if (value == null) GONE else VISIBLE
            invalidate()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        color?.let { canvas.drawColor(it, BlendMode.MULTIPLY) }
    }
}
