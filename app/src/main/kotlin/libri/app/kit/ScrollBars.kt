package libri.app.kit

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.roundToInt

/** A thin scroll bar at the left edge of a list, shown while it moves: 4 dp wide, over the content, in the text's color. */
fun showScrollBar(view: View) {
    clipToOwnBounds(view)
    val d = view.resources.displayMetrics.density
    view.isVerticalScrollBarEnabled = true
    // On the left: away from the right thumb holding the phone, and from the keys at a row's end.
    view.verticalScrollbarPosition = View.SCROLLBAR_POSITION_LEFT
    // With no motion the bar does not fade: it is there while the list can scroll.
    view.isScrollbarFadingEnabled = !Tokens.calm
    view.scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
    view.scrollBarSize = (4 * d).roundToInt()
    view.verticalScrollbarThumbDrawable = InkThumb(view)
    view.verticalScrollbarTrackDrawable = null
}

/** The scroll bar's thumb, its color read when drawn so a theme change follows. */
private class InkThumb(private val view: View) : Drawable() {
    private val paint = Paint()
    private var fade = 255

    override fun draw(canvas: Canvas) {
        val palette = view.context.libri.palette
        val ink = if (palette.dark) Surface.shared.lineGray(palette) else palette.ink
        paint.color = ink
        paint.alpha = ((ink ushr 24) * fade / 255)
        canvas.drawRect(bounds, paint)
    }

    // The view fades the bar out by setting this.
    override fun setAlpha(alpha: Int) {
        fade = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
