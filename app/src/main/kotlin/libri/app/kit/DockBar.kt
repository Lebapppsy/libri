package libri.app.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import kotlin.math.ceil
import kotlin.math.max

/**
 * A bar docked at a screen's foot, over what scrolls: raised as a sheet is, its shadow cast up into a room above it that
 * takes no taps. Pressed in ([depth] -1) while a dragged book would go there.
 */
open class DockBar(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val lift = Tokens.LIFT_CARD * density
    /** The room above the bar for its shadow, in px; padding set on the bar is added under it. */
    val shadowRoom: Int = ceil(Surface.margin(lift) * 0.6f).toInt()
    /** +1 raised, -1 pressed in. */
    var depth: Float = 1f
        set(value) { if (field == value) return; field = value; invalidate() }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
        clipChildren = false
        clipToPadding = false
        isClickable = true
        super.setPadding(0, shadowRoom, 0, 0)
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        super.setPadding(left, top + shadowRoom, right, bottom)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y < shadowRoom) return false
        return super.dispatchTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val r = Tokens.CARD * density
        // The shape runs on below the bar's foot, so only its top corners show.
        Surface.shared.draw(canvas, 0f, shadowRoom.toFloat(), width.toFloat(), height - shadowRoom + r * 2, r, lift, depth, context.libri.palette, density)
    }
}

/** What can be done to those selected: a raised key, its icon over its name, in all the room it is given; gray when disabled. */
class DockAction(context: Context, private val words: String, private val icon: Icon) : Part(context, Tokens.LIFT_KEY_WIDE) {
    companion object {
        /** A dock key's height, in dp: the shelf's and Reviews' docks alike. */
        const val HEIGHT = 56f
    }

    private val text = textPaint(context, Tokens.SMALL, 600)
    private val textSize = text.textSize
    private var drawable: Drawable? = null

    init {
        contentDescription = words
    }

    override val corner: Float get() = Tokens.dpf(context, Tokens.ROW_CORNER)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        measureShape(max(0, MeasureSpec.getSize(widthMeasureSpec) - 2 * room), max(0, MeasureSpec.getSize(heightMeasureSpec) - 2 * room), widthMeasureSpec, heightMeasureSpec)
    }

    override fun drawContent(canvas: Canvas, p: Palette) {
        val fg = if (isEnabled) p.ink else p.second
        val s = Tokens.dp(context, 22f)
        val gap = Tokens.dpf(context, 4f)
        val fm = text.fontMetrics
        val th = fm.descent - fm.ascent
        val top = shape.top + (shape.height() - s - gap - th) / 2
        val d = drawable ?: icon.drawable(context, fg, 22f).also { drawable = it }
        d.setTint(fg)
        val left = (shape.centerX() - s / 2f).toInt()
        d.setBounds(left, top.toInt(), left + s, top.toInt() + s)
        d.draw(canvas)
        text.color = fg
        // A word wider than the box is set smaller to keep clear of its edges.
        text.textSize = textSize
        val room = shape.width() - 2 * Tokens.dpf(context, 6f)
        if (text.measureText(words) > room) text.textSize = textSize * room / text.measureText(words)
        canvas.drawText(words, shape.centerX() - text.measureText(words) / 2, top + s + gap - fm.ascent, text)
    }
}

