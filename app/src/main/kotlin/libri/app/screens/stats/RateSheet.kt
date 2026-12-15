package libri.app.screens.stats

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import libri.app.kit.DayPicker
import libri.app.kit.Icon
import libri.app.kit.Key
import libri.app.kit.Label
import libri.app.kit.Menu
import libri.app.kit.SheetPanel
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.WideKey
import libri.app.kit.libri
import libri.app.kit.shapeRoom
import libri.app.kit.textPaint
import libri.app.shell.Sheet
import libri.core.model.Review
import libri.core.stats.FinishedInclude
import libri.core.stats.FinishedItem
import libri.core.stats.FinishedPeriod
import libri.core.stats.dayOf
import libri.core.stats.starsLabel
import libri.core.stats.tapStar
import libri.core.util.keepTogether
import libri.core.util.shortDate

/** The Rate sheet: [RateForm], a ⋮ menu and Save. `after` runs once the review is saved or removed, or the book is marked unfinished. */
class RateSheet(private val item: FinishedItem, private val record: Record, private val after: () -> Unit) : Sheet() {
    /** What the sheet needs of the item's record: its review, how far it is, and whether it can go back to the shelf. */
    class Record(val review: Review?, val progress: Double, val canUnfinish: Boolean)

    private lateinit var form: RateForm
    private var saving = false

    override fun create(context: Context): View {
        val frame = FrameLayout(context)
        val panel = SheetPanel(context, null, host.bottomInset())
        form = RateForm(context, CoverSubject.of(item), item.title, item.author, item.narrator, record.review, item.finishedOn)
        val top = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
        top.addView(form, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, 6f) })
        val menu = menuItems(context)
        if (menu.isNotEmpty()) {
            val more = Key(context, Icon.More, Strings.Stats.MORE)
            more.onTap {
                val m = Menu(context)
                for (item in menu) m.item(item.words, item.icon, sub = item.sub) { item.act() }
                m.show(more)
            }
            top.addView(more, FrameLayout.LayoutParams(Tokens.dp(context, Tokens.TOUCH), Tokens.dp(context, Tokens.TOUCH), Gravity.END or Gravity.TOP).apply {
                topMargin = -Tokens.dp(context, 10f)
                rightMargin = -Tokens.dp(context, 6f)
            })
        }
        panel.body.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val save = WideKey(context, Strings.Stats.SAVE, chevron = false).also { it.strong = true }
        save.onTap { saveAndClose(form.review()) }
        panel.body.addView(save,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, Tokens.S4) })
        frame.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return frame
    }

    private class MenuItem(val words: String, val icon: Icon, val sub: String?, val act: () -> Unit)

    private fun menuItems(context: Context): List<MenuItem> {
        val out = ArrayList<MenuItem>()
        val current = record.review
        if (record.canUnfinish) {
            val percent = (record.progress * 100).toInt().coerceIn(0, 99)
            out += MenuItem(Strings.Stats.UNFINISH, Icon.Undo, Strings.Stats.backAt(percent, current != null)) { saveAndUnfinish() }
        }
        out += MenuItem(Strings.Stats.SHARE_BOOK, Icon.Share, null) { saveAndShare() }
        if (current != null) out += MenuItem(Strings.Stats.REMOVE_REVIEW, Icon.Trash, null) { saveAndClose(null) }
        return out
    }

    private fun saveAndClose(review: Review?, then: (() -> Unit)? = null) {
        if (saving) return
        saving = true
        val app = host.app
        val h = host
        app.threads.load({ runCatching { FinishedParts.saveReview(app, item, review) } }) { result ->
            saving = false
            if (result.isFailure) { h.toast(Strings.Stats.NOT_SAVED); return@load }
            h.toast(if (review != null) Strings.Stats.SAVED else Strings.Stats.REMOVED)
            if (h.sheets.open === this) h.sheets.close()
            after()
            then?.invoke()
        }
    }

    private fun saveAndShare() {
        val h = host
        val open = { h.screens.push(ShareScreen(ShareStart(FinishedPeriod.YEAR, 0, FinishedInclude.BOTH, one = item.key))) }
        val review = form.review()
        if (review.stars > 0) { saveAndClose(review, open); return }
        h.sheets.close()
        open()
    }

    /** What was entered is kept (a review stays on the record), then the book goes back to the shelf. */
    private fun saveAndUnfinish() {
        if (saving) return
        val current = record.review
        val review = form.review()
        val changed = review.stars != (current?.stars ?: 0.0) || (current != null && review.finishedOn != current.finishedOn)
        val entered = review.stars > 0
        saving = true
        val app = host.app
        val h = host
        app.threads.load({
            runCatching {
                if (changed && entered) FinishedParts.saveReview(app, item, review)
                FinishedParts.setUnfinished(app, item)
            }
        }) { result ->
            saving = false
            if (result.isFailure) { h.toast(Strings.Stats.NOT_SAVED); return@load }
            if (h.sheets.open === this) h.sheets.close()
            after()
        }
    }
}

/** What the share screen opens on. */
data class ShareStart(
    /** A FinishedPeriod. */
    val period: String,
    val offset: Int,
    /** A FinishedInclude: what the screen you came from was showing. */
    val include: String,
    /** One book to share (its picture), by its key. */
    val one: String? = null,
    /** Exactly these books (picked on Reviews, or on the shelf). */
    val picked: List<FinishedItem>? = null,
    /** From Reviews: a period's books, so Year is on offer. */
    val fromReviews: Boolean = false,
    val onTakeOff: ((String) -> Unit)? = null,
    val onPutBack: ((String) -> Unit)? = null,
    /** A review or a book changed there: the screen underneath draws itself again. */
    val onChanged: (() -> Unit)? = null,
)

/** The Rate layout: cover, title, author, stars and the day finished (the review's, else `finishedOn`); unclipped for the shadows. */
class RateForm(
    context: Context,
    subject: CoverSubject,
    title: String,
    author: String,
    narrator: String,
    current: Review?,
    finishedOn: Long,
    /** Smaller and with no cover, for rating one by one (CoverFlow shows the covers there). */
    compact: Boolean = false,
) : LinearLayout(context) {
    private val stars = StarRow(context, current?.stars ?: 0.0)
    private var day: Long = dayOf(if (current != null && current.finishedOn > 0) current.finishedOn else finishedOn)
    private val datePill = WideKey(context, "", icon = Icon.Calendar, chevron = false)
    /** A review's written line: kept in the record as it is, shown nowhere. */
    private val kept = current?.line ?: ""

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false
        if (!compact) {
            val coverW = Tokens.dp(context, 112f)
            val picture = FinishedCover(context, Tokens.LIFT_CARD).apply {
                this.subject = CoverSubject(subject.key, subject.title, subject.author, subject.audio, subject.hasCover)
                framed = false
                unmarked = true
                isEnabled = false
            }
            addView(picture, LayoutParams(coverW, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Tokens.dp(context, Tokens.S3)
                bottomMargin = Tokens.dp(context, Tokens.S5)
            })
        }
        addView(Label(context, if (compact) Tokens.TITLE else Tokens.FIGURE, 600).apply {
            text = title
            gravity = Gravity.CENTER
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (author.isNotEmpty()) addView(byLine(context, author))
        if (narrator.isNotEmpty()) addView(byLine(context, Strings.Stats.readBy(narrator)))
        addView(stars, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Tokens.dp(context, 48f)).apply {
            topMargin = Tokens.dp(context, 14f)
            bottomMargin = Tokens.dp(context, 2f)
        })
        addView(Label(context, Tokens.TINY, muted = true).apply {
            text = Strings.Stats.HALF_HINT
            maxLines = 1
            gravity = Gravity.CENTER
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val dayRow = WrapRow(context, Tokens.dp(context, Tokens.S4), Tokens.dp(context, Tokens.S3))
        dayRow.addView(datePill)
        addView(dayRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, Tokens.S3) })
        datePill.text = keepTogether(Strings.Stats.finishedOn(shortDate(day)))
        datePill.onTap { pickDay() }
    }

    private fun byLine(context: Context, words: String) = Label(context, Tokens.KEY_TEXT, muted = true).apply {
        text = words
        gravity = Gravity.CENTER
        setPadding(0, Tokens.dp(context, 2f), 0, 0)
    }

    /** The day picker under the day's key, which opens and closes it. */
    private var days: DayPicker? = null

    private fun pickDay() {
        days?.let { removeView(it); days = null; return }
        val picker = DayPicker(context, day, System.currentTimeMillis()) { picked ->
            day = picked
            datePill.text = keepTogether(Strings.Stats.finishedOn(shortDate(day)))
        }
        days = picker
        addView(picker, indexOfChild(datePill.parent as View) + 1,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, Tokens.S3) })
    }

    fun review(): Review = Review(stars.value, day, kept)

    fun onStars(action: (Double) -> Unit) { stars.onChange = action }
}

/** Views in a centered row that wraps. A raised part is placed by its shape: the room round it (shapeRoom) is left out of the sums. */
class WrapRow(context: Context, private val gapX: Int, private val gapY: Int) : ViewGroup(context) {
    init {
        clipChildren = false
        clipToPadding = false
    }

    private val View.shapeW: Int get() = measuredWidth - 2 * shapeRoom
    private val View.shapeH: Int get() = measuredHeight - 2 * shapeRoom

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val most = MeasureSpec.getSize(widthMeasureSpec)
        var lineW = 0
        var lineH = 0
        var total = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(most + 2 * c.shapeRoom, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val add = if (lineW == 0) c.shapeW else lineW + gapX + c.shapeW
            if (add > most && lineW > 0) {
                total += lineH + gapY
                lineW = c.shapeW
                lineH = c.shapeH
            } else {
                lineW = add
                lineH = max(lineH, c.shapeH)
            }
        }
        setMeasuredDimension(most, total + lineH)
    }

    // Laid out when the sheet's choices change, not each frame: its lines are made then.
    @SuppressLint("DrawAllocation")
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val most = r - l
        val lines = ArrayList<MutableList<View>>()
        var lineW = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val add = if (lineW == 0) c.shapeW else lineW + gapX + c.shapeW
            if (add > most && lineW > 0 || lines.isEmpty()) { lines += mutableListOf(c); lineW = c.shapeW } else { lines.last() += c; lineW = add }
        }
        var y = 0
        for (line in lines) {
            val w = line.sumOf { it.shapeW } + gapX * (line.size - 1)
            val h = line.maxOf { it.shapeH }
            var x = (most - w) / 2
            for (c in line) {
                val room = c.shapeRoom
                val top = y + (h - c.shapeH) / 2 - room
                c.layout(x - room, top, x - room + c.measuredWidth, top + c.measuredHeight)
                x += c.shapeW + gapX
            }
            y += h + gapY
        }
    }
}

/**
 * Five stars with the number at their right: 40 dp each in a 48 dp cell, 2 dp apart, centered as if the number were not
 * there. A tap cycles a star (tapStar); newly filled stars land 85 ms apart, and the fifth throws seven small stars.
 */
class StarRow(context: Context, start: Double) : View(context) {
    var value: Double = start
        private set
    /** Told each time the stars change, by a tap or by TalkBack. */
    var onChange: ((Double) -> Unit)? = null
    private val number = textPaint(context, Tokens.FIGURE_BIG, 700).apply { fontFeatureSettings = "'tnum'" }
    private val landedAt = LongArray(5) { -1 }
    private var numberAt = -1L
    private var sparksAt = -1L
    private var pressedStar = -1
    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        addUpdateListener { invalidate() }
    }
    private val pop = OvershootInterpolator(2.2f)

    init {
        contentDescription = Strings.Stats.YOUR_STARS
    }

    private fun unit(): Float = min(1f, width / Tokens.dpf(context, 40f + 5 * 48f + 4 * 2f + 40f))

    private fun starLeft(i: Int): Float {
        val u = unit()
        val rowW = Tokens.dpf(context, 40f + 5 * 48f + 4 * 2f + 40f) * u
        val start = (width - rowW) / 2f + Tokens.dpf(context, 40f) * u
        return start + i * Tokens.dpf(context, 50f) * u
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val u = unit()
        val cell = Tokens.dpf(context, 50f) * u
        val i = ((event.x - starLeft(0)) / cell).toInt().takeIf { event.x >= starLeft(0) && it in 0..4 } ?: -1
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressedStar = i; invalidate(); return i >= 0 }
            MotionEvent.ACTION_UP -> {
                val was = pressedStar
                pressedStar = -1
                invalidate()
                if (was >= 0 && was == i) { performClick(); rate(i + 1) }
            }
            MotionEvent.ACTION_CANCEL -> { pressedStar = -1; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    // To TalkBack one settable control (as a plain view a double tap would land on the third star): an action per number
    // of stars, and a scroll for half a star more or less.
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        for (k in 1..5) info.addAction(AccessibilityNodeInfo.AccessibilityAction(STAR_ACTIONS[k - 1], starsLabel(k.toDouble())))
        if (value < 5.0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (value > 0.0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val k = STAR_ACTIONS.indexOf(action)
        when {
            k >= 0 -> rate(k + 1, (k + 1).toDouble())
            action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> rate(0, min(5.0, value + 0.5))
            action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> rate(0, maxOf(0.0, value - 0.5))
            else -> return super.performAccessibilityAction(action, arguments)
        }
        return true
    }

    private fun rank(fill: String) = when (fill) { Stars.FULL -> 2; Stars.HALF -> 1; else -> 0 }

    /** A tap on star `n` (tapStar's cycle), or `exact` stars as TalkBack sets them. */
    private fun rate(n: Int, exact: Double? = null) {
        val before = value
        val fillsBefore = Stars.fills(before)
        value = exact ?: tapStar(before, n)
        val now = SystemClock.uptimeMillis()
        var landed = 0
        val fifth = value == 5.0 && before < 5
        // With motion off the stars are simply there: landing times would leave a tapped star small and faint.
        if (!Tokens.calm) {
            Stars.fills(value).forEachIndexed { i, fill ->
                if (rank(fill) > rank(fillsBefore[i])) landedAt[i] = now + landed++ * 85L
            }
            if (value != before && value > 0) numberAt = now
            if (fifth) sparksAt = now + max(0, landed - 1) * 50L + 120L
        }
        clock.cancel()
        clock.start()
        contentDescription = if (value > 0) Strings.Speak.ofFive(starsLabel(value)) else Strings.Stats.YOUR_STARS
        invalidate()
        onChange?.invoke(value)
    }

    override fun onDraw(canvas: Canvas) {
        val p = context.libri.palette
        val u = unit()
        val size = Tokens.dpf(context, 40f) * u
        val cell = Tokens.dpf(context, 48f) * u
        val now = SystemClock.uptimeMillis()
        val fills = Stars.fills(value)
        for (i in 0 until 5) {
            val left = starLeft(i)
            var scale = 1f
            var alpha = 1f
            val at = landedAt[i]
            if (at >= 0) {
                val t = ((now - at) / 180f)
                if (t < 0) { scale = 0.55f; alpha = 0f } else if (t < 1) { scale = 0.55f + 0.45f * pop.getInterpolation(t); alpha = min(1f, t * 5) } else landedAt[i] = -1
            }
            if (pressedStar == i) scale *= 0.9f
            canvas.save()
            canvas.translate(left + cell / 2, height / 2f)
            canvas.scale(scale, scale)
            val color = (p.ink and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)
            Stars.draw(canvas, fills[i], -size / 2, -size / 2, size, color)
            canvas.restore()
        }
        if (value > 0) {
            var s = 1f
            if (numberAt >= 0) {
                val t = (now - numberAt) / 120f
                if (t < 1) s = 1.28f - 0.28f * t else numberAt = -1
            }
            number.textSize = Tokens.sp(context, 26f) * u
            number.color = p.ink
            val words = starsLabel(value)
            val cx = starLeft(4) + cell + Tokens.dpf(context, 2f) * u + Tokens.dpf(context, 20f) * u
            canvas.save()
            canvas.scale(s, s, cx, height / 2f)
            val fm = number.fontMetrics
            canvas.drawText(words, cx - number.measureText(words) / 2, height / 2f - (fm.ascent + fm.descent) / 2, number)
            canvas.restore()
        }
        if (sparksAt >= 0) {
            val t = (now - sparksAt) / 350f
            if (t >= 1) sparksAt = -1
            else if (t >= 0) {
                val cx = starLeft(4) + cell / 2
                val cy = height / 2f
                val spark = Tokens.dpf(context, 10f)
                val e = 1 - (1 - t) * (1 - t)
                SPARKS.forEachIndexed { k, (dx, dy) ->
                    val f = 0.5f + 0.5f * e
                    val x = cx + Tokens.dpf(context, dx.toFloat()) * f
                    val y = cy + Tokens.dpf(context, dy.toFloat()) * f
                    val sc = 1f - 0.4f * e
                    canvas.save()
                    canvas.translate(x, y)
                    canvas.rotate(90f * e + k)
                    canvas.scale(sc, sc)
                    val color = (p.ink and 0x00FFFFFF) or (((1 - t) * 255).toInt() shl 24)
                    Stars.draw(canvas, Stars.FULL, -spark / 2, -spark / 2, spark, color)
                    canvas.restore()
                }
            }
        }
        if (landedAt.any { it >= 0 } || numberAt >= 0 || sparksAt >= 0) postInvalidateOnAnimation()
    }

    private companion object {
        /** The ids of TalkBack's "1 star" to "5 stars" actions (any ids of the app's own). */
        val STAR_ACTIONS = intArrayOf(0x4C495201, 0x4C495202, 0x4C495203, 0x4C495204, 0x4C495205)
        /** The seven small stars' ways out of the fifth, 26 to 52 dp. */
        val SPARKS: List<Pair<Int, Int>> = listOf(-150, -115, -80, -45, -10, 25, 60).mapIndexed { i, degrees ->
            val distance = 26 + (i * 11) % 27
            val angle = Math.toRadians(degrees.toDouble())
            (cos(angle) * distance).roundToInt() to (sin(angle) * distance).roundToInt()
        }
    }
}
