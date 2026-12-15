package libri.app.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout

/**
 * A row of options where one is chosen: every option a raised pill, the chosen one pressed in. An option may carry an
 * icon ([icons]) or a color dot ([dots]). With `fill` the options share the row's width equally.
 */
class Choice(context: Context, labels: List<String>, private val fill: Boolean = true) : LinearLayout(context) {
    var selected: Int = 0
        set(value) { field = value; for (i in 0 until childCount) (getChildAt(i) as Option).sunk = i == value }
    private var pick: ((Int) -> Unit)? = null
    private val options = ArrayList<Option>()

    init {
        orientation = HORIZONTAL
        clipChildren = false
        clipToPadding = false
        labels.forEachIndexed { i, label ->
            val o = Option(context, label, i)
            o.sunk = i == selected
            o.onTap {
                // Two choices are a toggle: the chosen one tapped switches to the other.
                val to = if (labels.size == 2 && i == selected) 1 - i else i
                selected = to
                pick?.invoke(to)
            }
            options += o
            val params = if (fill) LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f) else LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            if (i > 0) params.leftMargin = Tokens.dp(context, Tokens.GAP)
            addView(o, params)
        }
    }

    fun onPick(action: (Int) -> Unit) { pick = action }

    /** An icon before each option's words (null for none). */
    fun icons(icons: List<Icon?>) { options.forEachIndexed { i, o -> o.icon = icons.getOrNull(i) } }

    /** A color dot before each option's words (a paper, an ink). */
    fun dots(colors: IntArray) { options.forEachIndexed { i, o -> o.dot = colors.getOrNull(i) } }

    /** Off, the options stand level and gray. */
    fun enabled(on: Boolean) { for (o in options) o.isEnabled = on }

    private inner class Option(context: Context, val label: String, val index: Int) : Part(context, Tokens.LIFT_KEY_WIDE) {
        var icon: Icon? = null
            set(value) { field = value; drawable = null; requestLayout(); invalidate() }
        var dot: Int? = null
            set(value) { field = value; requestLayout(); invalidate() }
        private var drawable: Drawable? = null
        private val words = textPaint(context, Tokens.KEY_TEXT, 500)
        private val spot = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            contentDescription = label
        }

        override val role: String get() = ROLE_RADIO

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.isCheckable = true
            info.isChecked = index == selected
        }

        private fun lead(): Float = when {
            icon != null -> Tokens.dpf(context, 18f + 6f)
            dot != null -> Tokens.dpf(context, 12f + 6f)
            else -> 0f
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = (words.measureText(label) + lead() + Tokens.dpf(context, 14f) * 2).toInt()
            measureShape(w, Tokens.dp(context, Tokens.TOUCH), widthMeasureSpec, heightMeasureSpec)
        }

        override fun drawContent(canvas: Canvas, p: Palette) {
            val on = index == selected
            val chosen = on && isEnabled
            val fg = if (!isEnabled) p.second else if (on) Chosen.on(p) else p.muted
            words.color = fg
            words.typeface = context.libri.type.ui(if (on) Chosen.WEIGHT else 500)
            val total = lead() + words.measureText(label)
            var x = shape.centerX() - total / 2f
            icon?.let { ic ->
                val d = drawable ?: ic.drawable(context, fg, 18f).also { drawable = it }
                d.setTint(fg)
                canvas.save()
                canvas.translate(x, shape.centerY() - d.bounds.height() / 2f)
                d.draw(canvas)
                canvas.restore()
                x += lead()
            } ?: dot?.let { c ->
                val r = Tokens.dpf(context, 6f)
                spot.color = c
                spot.style = Paint.Style.FILL
                canvas.drawCircle(x + r, shape.centerY(), r, spot)
                // A ring in the ink round a chosen one's dot, so a light ink's dot on the paper still shows chosen.
                if (chosen) {
                    spot.color = Chosen.on(p)
                    spot.style = Paint.Style.STROKE
                    spot.strokeWidth = Tokens.dpf(context, 1.5f)
                    canvas.drawCircle(x + r, shape.centerY(), r, spot)
                    spot.style = Paint.Style.FILL
                }
                x += lead()
            }
            val fm = words.fontMetrics
            canvas.drawText(label, x, shape.centerY() - (fm.ascent + fm.descent) / 2f, words)
        }
    }
}
