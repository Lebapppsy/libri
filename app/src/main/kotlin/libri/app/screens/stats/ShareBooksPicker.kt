package libri.app.screens.stats

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import libri.app.kit.FlowRow
import libri.app.kit.Label
import libri.app.kit.SheetPanel
import libri.app.kit.Strings
import libri.app.kit.TickChip
import libri.app.kit.Tokens
import libri.app.kit.WideKey
import libri.app.kit.libri
import libri.app.screens.library.drawCornerTick
import libri.app.shell.Sheet
import libri.core.stats.FinishedItem
import libri.core.stats.FinishedKind
import kotlin.math.max

/**
 * The share screen's picker of the books on the picture: a count and Done, the All / Rated only / None chips, and the
 * covers with their ticks, those left off dimmed. The picture above (left in sight) redraws as books are ticked. For
 * One book (`one`) a tap puts that book on the picture and closes the sheet.
 */
internal class BooksPicker(private val screen: ShareScreen, private val one: Boolean) : Sheet() {
    override val clear: Boolean get() = true
    private lateinit var count: Label
    private lateinit var chips: FlowRow
    private val cells = ArrayList<PickCell>()

    override fun create(context: Context): View {
        val panel = SheetPanel(context, null, host.bottomInset())
        val head = looseRow(context)
        count = Label(context, Tokens.KEY_TEXT, muted = true)
        head.addView(count, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val done = WideKey(context, Strings.Share.DONE, chevron = false).also { it.strong = true }
        done.onTap { host.sheets.close() }
        head.addView(done, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.body.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        chips = FlowRow(context)
        if (!one) panel.body.addView(chips,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, Tokens.S4) })
        val grid = CoverGrid(context, Tokens.dpf(context, 64f), Tokens.dp(context, Tokens.S4))
        for (item in screen.books) {
            val cell = PickCell(context, item)
            cell.onTap {
                if (one) {
                    screen.showOne(item)
                    host.sheets.close()
                    return@onTap
                }
                screen.setOff(item, item.key !in screen.leftOut)
                repaint()
            }
            cells += cell
            grid.addView(cell)
        }
        panel.body.addView(grid,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, Tokens.S4) })
        paintPicker()
        return panel
    }

    private fun repaint() {
        paintPicker()
        screen.redraw()
    }

    /** A tick box that leaves on the picture only the books `keeps` says; on while that is so. */
    private fun pickChip(label: String, keeps: (FinishedItem) -> Boolean): View {
        val on = screen.books.all { keeps(it) == (it.key !in screen.leftOut) }
        return TickChip(chips.context, label).apply {
            this.on = on
            onTap {
                for (i in screen.books) screen.setOff(i, !keeps(i))
                repaint()
            }
        }
    }

    private fun paintPicker() {
        if (one) {
            count.text = Strings.Share.PICK_ONE
            for (c in cells) c.paint()
            return
        }
        // The count ("3 of 12") large, bold and in ink, wherever the sentence puts it.
        val figure = Strings.Share.onPicture(screen.onPicture.size, screen.books.size)
        val words = SpannableStringBuilder(Strings.Share.countOnPicture(screen.onPicture.size, screen.books.size))
        val at = words.indexOf(figure).coerceAtLeast(0)
        val end = (at + figure.length).coerceAtMost(words.length)
        words.setSpan(StyleSpan(Typeface.BOLD), at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        words.setSpan(RelativeSizeSpan(Tokens.FIGURE / Tokens.KEY_TEXT), at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        words.setSpan(ForegroundColorSpan(screen.app.palette.ink), at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        count.text = words
        for (c in cells) c.paint()
        chips.removeAllViews()
        chips.addView(pickChip(Strings.Share.ALL) { true })
        val rated = screen.books.count { it.stars > 0 }
        if (rated > 0 && rated < screen.books.size) chips.addView(pickChip(Strings.Share.RATED_ONLY) { it.stars > 0 })
        chips.addView(pickChip(Strings.Share.NONE) { false })
    }

    /** A cover with its tick at its top left; off the picture, dimmed. Unclipped: the cover's shadow reaches past it. */
    private inner class PickCell(context: Context, private val item: FinishedItem) : FrameLayout(context) {
        private val cover = FinishedCover(context).apply {
            subject = CoverSubject.of(item)
            small = true
            isEnabled = false
        }
        private val tick = Paint(Paint.ANTI_ALIAS_FLAG)
        private val coverBox = RectF()
        private var tap: (() -> Unit)? = null
        private var pressed = false

        init {
            setWillNotDraw(false)
            clipChildren = false
            clipToPadding = false
            addView(cover, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun onTap(action: () -> Unit) { tap = action; isClickable = true }

        /** On the picture: ticked; for One book, the one it shows. */
        private val on: Boolean get() = if (one) item.key == screen.oneShown()?.key else item.key !in screen.leftOut

        fun paint() {
            cover.alpha = if (on || one) 1f else 0.4f
            contentDescription = if (one) Strings.Share.showIt(item.title, on) else Strings.Share.pickIt(item.title, !on)
            invalidate()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { pressed = true; cover.shaded = true }
                MotionEvent.ACTION_UP -> {
                    val was = pressed
                    pressed = false
                    cover.shaded = false
                    if (was) { performClick(); tap?.invoke() }
                }
                MotionEvent.ACTION_CANCEL -> { pressed = false; cover.shaded = false }
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            val p = context.libri.palette
            // For One book only the book shown has its tick.
            if (one && !on) return
            // The cover's own box, its shadow room left out.
            val w = (cover.width - 2 * cover.room).toFloat()
            val left = (cover.left + cover.room).toFloat()
            val coverTop = cover.bottom - cover.room - (if (item.kind == FinishedKind.AUDIO) w else w * 1.5f)
            val h = cover.bottom - cover.room - coverTop
            coverBox.set(left, coverTop, left + w, coverTop + h)
            drawCornerTick(canvas, p, coverBox, on, tick, resources.displayMetrics.density)
        }
    }
}

/** Equal cells, as many across as fit at `least` px wide, `gap` px apart; unclipped for the covers' shadows. */
private class CoverGrid(context: Context, private val least: Float, private val gap: Int) : ViewGroup(context) {
    private var columns = 1
    private var cellW = 0

    init {
        clipChildren = false
        clipToPadding = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        columns = max(1, ((w + gap) / (least + gap)).toInt())
        cellW = (w - gap * (columns - 1)) / columns
        var total = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            rowH = max(rowH, c.measuredHeight)
            if (i % columns == columns - 1 || i == childCount - 1) {
                total += rowH + if (i == childCount - 1) 0 else gap
                rowH = 0
            }
        }
        setMeasuredDimension(w, total)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val col = i % columns
            val x = col * (cellW + gap)
            c.layout(x, y, x + cellW, y + c.measuredHeight)
            rowH = max(rowH, c.measuredHeight)
            if (col == columns - 1) {
                y += rowH + gap
                rowH = 0
            }
        }
    }
}
