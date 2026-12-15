package libri.app.screens.stats

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import libri.app.kit.Tokens
import libri.core.stats.FinishedItem

/**
 * The rating carousel's covers, the book being rated large in the middle. They follow the pager ([at]); a finger on them
 * moves the pages ([drive]), a tap on a side cover brings it to the middle ([onPick]). TalkBack reads the pages instead.
 */
internal class CoverFlow(
    context: Context,
    private val items: List<FinishedItem>,
    private val drive: (MotionEvent) -> Boolean,
    private val onPick: (Int) -> Unit,
) : FrameLayout(context) {
    private val coverW = Tokens.dp(context, COVER_DP)
    private val made = HashMap<Int, FinishedCover>()
    private val stars = HashMap<Int, Double>()
    /** The page in the middle plus the share of the way to the next. */
    private var position = 0f
    /** Drawing order: nearest the middle last, so it is drawn over those beside it. */
    private var order: List<View> = emptyList()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    init {
        clipChildren = false
        clipToPadding = false
        isChildrenDrawingOrderEnabled = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        place()
    }

    private fun wrap(i: Int): Int = ((i % items.size) + items.size) % items.size

    fun at(pos: Float) {
        position = pos
        place()
    }

    fun rated(i: Int, value: Double) {
        stars[i] = value
        made[i]?.subject = subjectOf(i)
    }

    private fun subjectOf(i: Int): CoverSubject {
        val s = CoverSubject.of(items[i])
        return CoverSubject(s.key, s.title, s.author, s.audio, s.hasCover, stars[i] ?: s.stars)
    }

    /** How far book `i` stands from the middle, in pages, the shorter way round: negative at the left. */
    private fun offset(i: Int): Float {
        val n = items.size
        var d = i - position
        while (d > n / 2f) d -= n
        while (d < -n / 2f) d += n
        return d
    }

    /** Only the covers near the middle are made; each is sized and faded by its offset. */
    private fun place() {
        if (items.isEmpty()) return
        val near = HashSet<Int>()
        val base = floor(position).toInt()
        for (k in -REACH..REACH + 1) near += wrap(base + k)
        for (i in made.keys.filter { it !in near }) removeView(made.remove(i))
        for (i in near) if (i !in made) {
            val cover = FinishedCover(context, Tokens.LIFT_CARD).apply {
                subject = subjectOf(i)
                unmarked = true
                isEnabled = false
            }
            made[i] = cover
            addView(cover, LayoutParams(coverW + 2 * cover.room, LayoutParams.WRAP_CONTENT))
        }
        for ((i, v) in made) {
            val d = offset(i)
            val a = abs(d)
            val near1 = min(a, 1f)
            val far = (a - 1f).coerceIn(0f, 1f)
            val scale = (1f - (1f - SIDE) * near1) * (1f - (1f - FAR) * far)
            v.scaleX = scale
            v.scaleY = scale
            v.translationX = Math.signum(d) * coverW * (STEP * near1 + STEP_FAR * far)
            // The page's color over it further off (opaque, so nothing shows through); past the next ones, gone.
            (v as FinishedCover).veiled = SIDE_VEIL * near1 + (FAR_VEIL - SIDE_VEIL) * far
            v.alpha = ((REACH + 0.5f - a) / 0.5f).coerceIn(0f, 1f)
            v.visibility = if (v.alpha <= 0.01f) INVISIBLE else VISIBLE
        }
        order = made.entries.sortedByDescending { abs(offset(it.key)) }.map { it.value }
        invalidate()
    }

    override fun getChildDrawingOrder(childCount: Int, drawingPosition: Int): Int {
        val v = order.getOrNull(drawingPosition) ?: return drawingPosition
        val at = indexOfChild(v)
        return if (at >= 0) at else drawingPosition
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        var tall = 0
        for (v in made.values) {
            v.measure(MeasureSpec.makeMeasureSpec(coverW + 2 * v.room, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            tall = maxOf(tall, v.measuredHeight)
        }
        setMeasuredDimension(w, tall)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (v in made.values) {
            val left = (w - v.measuredWidth) / 2
            v.layout(left, 0, left + v.measuredWidth, v.measuredHeight)
            // Smaller about its foot, so every cover stands on one line.
            v.pivotX = v.measuredWidth / 2f
            v.pivotY = v.measuredHeight.toFloat()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
            MotionEvent.ACTION_UP -> if (abs(event.x - downX) < slop && abs(event.y - downY) < slop) {
                val middle = width / 2f
                val side = when {
                    event.x < middle - coverW / 2f -> -1
                    event.x > middle + coverW / 2f -> 1
                    else -> 0
                }
                if (side != 0 && items.size > 1) {
                    performClick()
                    onPick(wrap(Math.round(position) + side))
                }
            }
        }
        drive(event)
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private companion object {
        const val COVER_DP = 124f
        /** The covers beside it and the next ones: scale, offset in the middle one's widths, veil. */
        const val SIDE = 0.74f
        const val STEP = 0.92f
        const val SIDE_VEIL = 0.35f
        const val FAR = 0.84f
        const val STEP_FAR = 0.62f
        const val FAR_VEIL = 0.7f
        /** Covers made to each side. */
        const val REACH = 2
    }
}
