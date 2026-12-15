package libri.app.kit

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.widget.LinearLayout
import kotlin.math.ceil

/**
 * A drawer's panel from the left (the reader's Contents, the player's chapters): outlined, no shadow, at most 312 dp
 * wide. A room lies past its right edge inside the view; a tap there is a tap on the dim.
 */
class DrawerPanel(context: Context, paneTitle: String) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val room = ceil(Surface.margin(Tokens.LIFT_CARD_OVER * density)).toInt()

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
        isClickable = true // a tap inside the drawer is not a tap on the dim
        clipChildren = false
        clipToPadding = false
        accessibilityPaneTitle = paneTitle
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        super.setPadding(left, top, right + room, bottom)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = minOf(Tokens.dp(context, 312f), MeasureSpec.getSize(widthMeasureSpec) - room) + room
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), heightMeasureSpec)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.x > width - room) return false
        return super.dispatchTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val r = Tokens.SHEET * density
        // The shape runs on past the left edge, so only its right corners show; no shadow, its outline alone.
        Surface.shared.draw(canvas, -r * 2, 0f, width - room + r * 2, height.toFloat(), r, 0f, 1f, context.libri.palette, density)
        val p = context.libri.palette
        Grain.draw(canvas, -r * 2, 0f, (width - room).toFloat(), height.toFloat(), r * Style.of(p.dark).corners, p)
    }
}
