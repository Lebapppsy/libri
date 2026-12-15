package libri.app.screens.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import libri.app.kit.Icon
import libri.app.kit.Key
import libri.app.kit.Label
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.WideKey
import libri.app.kit.uiFace
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A book's picture full screen over a dark veil, to pinch or double-tap zoom. Not zoomed, a tap or a swipe down closes
 * it. With more than one picture, a sideways swipe or a tap on a side steps through them. [load] answers on the main
 * thread.
 */
class PictureViewer(
    context: Context,
    private val count: Int,
    start: Int,
    private val load: (Int, (Bitmap?) -> Unit) -> Unit,
    private val captionOf: (Int) -> String,
    private val goTo: ((Int) -> Unit)?,
    private val onClosed: () -> Unit,
) : FrameLayout(context) {
    private var index = start.coerceIn(0, max(0, count - 1))
    private val picture = Picture(context)
    private val caption = Label(context, Tokens.SMALL, 500).apply { setTextColor(0xFFE8E8EC.toInt()); gravity = Gravity.CENTER }
    private var asked = 0

    init {
        setBackgroundColor(VEIL)
        isClickable = true
        addView(picture, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val top = Tokens.dp(context, 56f)
        if (count > 1) {
            addView(caption, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
                topMargin = top; leftMargin = Tokens.dp(context, 24f); rightMargin = Tokens.dp(context, 24f)
            })
            val foot = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
            foot.addView(WideKey(context, Strings.Reader.BACK_TO_READING, chevron = false).apply { onTap { close() } },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (goTo != null) foot.addView(WideKey(context, Strings.Reader.GO_TO_PICTURE, chevron = false).apply {
                onTap { val i = index; close(); goTo.invoke(i) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = Tokens.dp(context, 10f) })
            addView(foot, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                leftMargin = Tokens.dp(context, 16f); rightMargin = Tokens.dp(context, 16f); bottomMargin = Tokens.dp(context, 40f)
            })
        } else {
            addView(Key(context, Icon.Close, Strings.Reader.CLOSE_PICTURE).apply { onTap { close() } },
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                    topMargin = top - Tokens.dp(context, 8f); rightMargin = Tokens.dp(context, 12f)
                })
        }
        alpha = 0f
        animate().alpha(1f).setDuration(Tokens.ms(Tokens.MOVE)).start()
        show(index)
    }

    private fun show(i: Int) {
        index = i
        caption.text = Strings.Reader.pictureCount(i + 1, count, captionOf(i))
        contentDescription = captionOf(i).ifEmpty { Strings.Reader.PICTURE }
        picture.bitmap = null
        picture.failed = false
        val ticket = ++asked
        load(i) { b -> if (ticket == asked) { if (b == null) picture.failed = true else picture.bitmap = b } }
    }

    /** False at either end. */
    private fun step(way: Int): Boolean {
        val next = index + way
        if (count <= 1 || next !in 0 until count) return false
        show(next)
        return true
    }

    fun close() {
        if (!isAttachedToWindow) return
        asked++
        animate().alpha(0f).setDuration(Tokens.ms(CLOSE_MS)).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onClosed()
        }.start()
    }

    private inner class Picture(context: Context) : View(context) {
        var bitmap: Bitmap? = null
            set(value) { field = value; reset(); invalidate() }
        var failed = false
            set(value) { field = value; invalidate() }
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); textSize = Tokens.dpf(context, 14f); typeface = context.uiFace() }
        private val fit = Matrix()
        private val shown = Matrix()
        private var scale = 1f
        private var panX = 0f
        private var panY = 0f
        /** A drag while not zoomed: down to close it, sideways to step. */
        private var dragX = 0f
        private var dragY = 0f
        private var pinching = false

        private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean { pinching = true; dragX = 0f; dragY = 0f; return true }
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoomAt((scale * d.scaleFactor).coerceIn(1f, MAX_SCALE), d.focusX, d.focusY)
                return true
            }
        })

        private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (scale > 1.01f) return true
                val third = width / 4f
                when {
                    count > 1 && e.x < third -> step(-1)
                    count > 1 && e.x > width - third -> step(1)
                    else -> close()
                }
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoomAt(if (scale > 1.01f) 1f else DOUBLE_TAP_SCALE, e.x, e.y)
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (pinching) return true
                if (scale > 1.01f) {
                    panX -= dx; panY -= dy
                    clampPan()
                } else {
                    dragX -= dx; dragY -= dy
                }
                invalidate()
                return true
            }
        })

        private fun reset() {
            scale = 1f; panX = 0f; panY = 0f; dragX = 0f; dragY = 0f
            val b = bitmap ?: return
            if (width == 0 || height == 0) return
            val s = min(width.toFloat() / b.width, height.toFloat() / b.height)
            fit.setScale(s, s)
            fit.postTranslate((width - b.width * s) / 2, (height - b.height * s) / 2)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = reset()

        /** Zooms to `to` keeping the point under (fx, fy) where it is. */
        private fun zoomAt(to: Float, fx: Float, fy: Float) {
            val k = to / scale
            panX = fx - (fx - panX) * k
            panY = fy - (fy - panY) * k
            scale = to
            if (scale <= 1.001f) { scale = 1f; panX = 0f; panY = 0f }
            clampPan()
            invalidate()
        }

        /** A zoomed picture's edges never come in from the screen's, unless it is smaller than the screen that way. */
        private fun clampPan() {
            val b = bitmap ?: return
            val pts = floatArrayOf(0f, 0f, b.width.toFloat(), b.height.toFloat())
            fit.mapPoints(pts)
            val w = (pts[2] - pts[0]) * scale
            val h = (pts[3] - pts[1]) * scale
            val left = pts[0] * scale + panX
            val top = pts[1] * scale + panY
            panX += when { w <= width -> (width - w) / 2 - left; left > 0 -> -left; left + w < width -> width - (left + w); else -> 0f }
            panY += when { h <= height -> (height - h) / 2 - top; top > 0 -> -top; top + h < height -> height - (top + h); else -> 0f }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            scaler.onTouchEvent(e)
            gestures.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (!pinching && scale <= 1.01f && e.actionMasked == MotionEvent.ACTION_UP) {
                    when {
                        dragY > height * 0.16f && abs(dragY) > abs(dragX) -> { close(); return true }
                        abs(dragX) > width * 0.2f && abs(dragX) > abs(dragY) -> step(if (dragX < 0) 1 else -1)
                    }
                }
                pinching = false
                dragX = 0f; dragY = 0f
                invalidate()
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            val b = bitmap
            if (b == null) {
                val p = words
                val w = if (failed) Strings.Reader.PICTURE_FAILED else Strings.Reader.LOADING_PICTURE
                canvas.drawText(w, (width - p.measureText(w)) / 2, height / 2f, p)
                return
            }
            shown.set(fit)
            shown.postScale(scale, scale)
            shown.postTranslate(panX + dragX, panY + max(0f, dragY))
            canvas.drawBitmap(b, shown, paint)
        }
    }

    private companion object {
        const val VEIL = 0xF2101013.toInt()
        const val MAX_SCALE = 5f
        const val DOUBLE_TAP_SCALE = 2.5f
        const val CLOSE_MS = 120L
    }
}
