package libri.app.screens.stats

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min
import libri.app.kit.HeadLine
import libri.app.kit.Icon
import libri.app.kit.Palette
import libri.app.kit.Part
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.libri
import libri.app.kit.shapeRoom
import libri.app.kit.textPaint
import libri.core.stats.TickState

/**
 * A card's grid of tiles: as many columns as fit some 132 dp across (three at least), each tile centered in its cell
 * at most 108 dp wide, rows as high as their highest tile. Tiles are placed by their shape (shapeRoom left out), and
 * nothing is clipped, as the covers' shadows reach past the tiles.
 */
internal class GridBox(context: Context) : ViewGroup(context) {
    private var columns = 3
    private val widest = Tokens.dp(context, 108f)
    private val roomy = Tokens.dp(context, 24f)
    private val padX = Tokens.dp(context, 14f)
    private val padTop = Tokens.dp(context, 14f)
    private val padBottom = Tokens.dp(context, 10f)
    /** Each row's height, its cell's pads in it. */
    private var rows = IntArray(0)

    init {
        clipChildren = false
        clipToPadding = false
    }

    private fun cellLeft(i: Int, w: Int) = i * w / columns

    private fun tileW(w: Int) = min(widest, w / columns - 2 * padX)

    // The rows' array is made again only when their count changes.
    @SuppressLint("DrawAllocation")
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        columns = max(3, (w + roomy) / (widest + roomy))
        val tw = max(1, tileW(w))
        val n = (childCount + columns - 1) / columns
        if (rows.size != n) rows = IntArray(n) else rows.fill(0)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val r = c.shapeRoom
            c.measure(MeasureSpec.makeMeasureSpec(tw + 2 * r, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val row = i / columns
            rows[row] = max(rows[row], padTop + c.measuredHeight - 2 * r + padBottom)
        }
        setMeasuredDimension(w, rows.sum())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        var y = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val room = c.shapeRoom
            val column = i % columns
            val x = cellLeft(column, w) + (cellLeft(column + 1, w) - cellLeft(column, w) - (c.measuredWidth - 2 * room)) / 2
            c.layout(x - room, y + padTop - room, x - room + c.measuredWidth, y + padTop - room + c.measuredHeight)
            if (column == columns - 1) y += rows[i / columns]
        }
    }
}

/**
 * A month's heading, the title row of its card: its name at the left, how many at the right. While books are picked a
 * tick stands before the name (all picked: a check; some: a dash; none: an empty box) and a tap takes or leaves the month.
 */
internal class MonthHead(context: Context, private val name: String, val keys: List<String>) : Part(context, Tokens.LIFT_KEY_WIDE, raisable = false) {
    private val bold = textPaint(context, Tokens.BODY, HeadLine.TITLE_WEIGHT)
    private val small = textPaint(context, Tokens.SMALL)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Tokens.dpf(context, 1.5f) }
    private var state: String? = null
    private var check: Drawable? = null
    private var dash: Drawable? = null

    init {
        contentDescription = name
        setLayerType(LAYER_TYPE_NONE, null)
        // Not pressable until picking starts.
        isEnabled = false
        isClickable = false
        inBox = true
        jump()
    }

    override val restUp: Float get() = 0f
    override val corner: Float get() = Tokens.dpf(context, Tokens.ROW_CORNER)
    override val paintsShape: Boolean get() = depth < -0.02f

    fun picking(state: String?) {
        if (this.state == state) return
        this.state = state
        isEnabled = state != null
        isClickable = state != null
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // As high as a card's title row: its name's line and 12 dp above and under it.
        val line = bold.fontMetrics.let { it.descent - it.ascent }
        measureShape(max(0, MeasureSpec.getSize(widthMeasureSpec) - 2 * room), (line + Tokens.dpf(context, 24f)).toInt(), widthMeasureSpec, heightMeasureSpec)
    }

    override fun drawContent(canvas: Canvas, p: Palette) {
        val pad = Tokens.dpf(context, Tokens.S5)
        val cy = shape.centerY()
        val fm = bold.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2
        small.color = p.muted
        val words = Strings.Reviews.monthCount(keys.size)
        val smallFm = small.fontMetrics
        canvas.drawText(words, shape.right - pad - small.measureText(words), cy - (smallFm.ascent + smallFm.descent) / 2, small)
        bold.color = p.ink
        val s = state
        if (s == null) {
            canvas.drawText(name, shape.left + pad, baseline, bold)
            return
        }
        val size = Tokens.dpf(context, 22f)
        val x = shape.left + pad
        val y = cy - size / 2
        canvas.drawText(name, x + size + Tokens.dpf(context, 10f), baseline, bold)
        if (s == TickState.NONE) {
            edge.color = p.ink
            val e = edge.strokeWidth / 2
            canvas.drawRect(x + e, y + e, x + size - e, y + size - e, edge)
            return
        }
        fill.color = p.ink
        canvas.drawRect(x, y, x + size, y + size, fill)
        val d = if (s == TickState.ALL) (check ?: Icon.Check.drawable(context, p.surface, 14f).also { check = it })
        else (dash ?: Icon.Minus.drawable(context, p.surface, 14f).also { dash = it })
        d.setTint(p.surface)
        val i = Tokens.dp(context, 14f)
        d.setBounds((x + (size - i) / 2).toInt(), (cy - i / 2f).toInt(), (x + (size + i) / 2).toInt(), (cy + i / 2f).toInt())
        d.draw(canvas)
    }
}
