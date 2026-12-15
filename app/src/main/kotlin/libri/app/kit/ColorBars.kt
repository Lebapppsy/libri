package libri.app.kit

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * One color bar built like a stepper: the minus key, its letter, a [Slider] whose track shows what it changes, its
 * number, the plus key. The keys step and repeat while held; the knob is for a rough place.
 */
class ColorBar(context: Context, letter: String, spoken: String) : LinearLayout(context) {
    val slider = Slider(context)
    val minus = Key(context, Icon.Minus, Strings.Speak.less(spoken), Tokens.KEY, 18f)
    val plus = Key(context, Icon.Plus, Strings.Speak.more(spoken), Tokens.KEY, 18f)
    private val number = Label(context, Tokens.KEY_TEXT, 600).apply {
        fontFeatureSettings = "'tnum'"
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        val gap = Tokens.dp(context, Tokens.S3)
        addView(minus, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(Label(context, Tokens.SMALL, 600, muted = true).apply { text = letter; gravity = Gravity.CENTER },
            LayoutParams(Tokens.dp(context, 12f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })
        addView(slider, LayoutParams(0, Tokens.dp(context, Tokens.TOUCH), 1f).apply { leftMargin = gap })
        addView(number, LayoutParams(Tokens.dp(context, 28f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })
        addView(plus, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = gap })
    }

    /** The number shown, and whether each key can step. */
    fun show(value: Int, canLess: Boolean, canMore: Boolean) {
        number.text = Strings.Common.whole(value)
        number.paint()
        minus.isEnabled = canLess
        plus.isEnabled = canMore
    }
}

/**
 * A color set by hand with hue, saturation and brightness bars. [onMove] follows the finger or the steps; [onDone] comes
 * once the finger lifts, or a moment after the last step.
 */
class ColorBars(context: Context, private var name: String, start: Int) : LinearLayout(context) {
    private val hsv = FloatArray(3)
    private var move: ((Int) -> Unit)? = null
    private var done: ((Int) -> Unit)? = null
    private val rows = ArrayList<ColorBar>(3)
    /** The steps' one [onDone], a moment after the last of them, so a held key does not keep the book busy. */
    private val settle = Runnable { done?.invoke(color) }

    fun onMove(action: (Int) -> Unit) { move = action }
    fun onDone(action: (Int) -> Unit) { done = action }

    /** The color now, opaque ARGB. */
    val color: Int get() = Color.HSVToColor(hsv)

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        Color.colorToHSV(start, hsv)
        for (i in 0..2) {
            val row = ColorBar(context, Strings.Speak.COLOR_LETTERS[i], Strings.Speak.COLOR_BARS[i])
            row.slider.onMove { v -> set(i, v); move?.invoke(color) }
            row.slider.onDone { v -> set(i, v); removeCallbacks(settle); done?.invoke(color) }
            row.minus.onRepeat { step(i, -1) }
            row.plus.onRepeat { step(i, 1) }
            rows += row
            addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = Tokens.dp(context, Tokens.S3) })
        }
        named(name)
        show()
    }

    /** One step of bar `i`: a degree of hue, a point of saturation or brightness; the page follows at once. */
    private fun step(i: Int, way: Int) {
        hsv[i] = if (i == 0) (hsv[0] + way).coerceIn(0f, 359f) else ((Math.round(hsv[i] * 100) + way) / 100f).coerceIn(0f, 1f)
        show()
        move?.invoke(color)
        removeCallbacks(settle)
        postDelayed(settle, SETTLE_MS)
    }

    /**
     * Puts the bars on another color without telling [onMove] or [onDone]. A black or a gray keeps the bars' hue (and a
     * black their saturation), or a deep red taken down to black and up again would come back gray.
     */
    fun set(color: Int, name: String = this.name) {
        if (Color.HSVToColor(hsv) != (color or 0xFF000000.toInt())) {
            val h = hsv[0]; val s = hsv[1]
            Color.colorToHSV(color, hsv)
            if (hsv[2] == 0f) { hsv[0] = h; hsv[1] = s } else if (hsv[1] == 0f) hsv[0] = h
        }
        named(name)
        show()
    }

    private fun named(name: String) {
        this.name = name
        rows.forEachIndexed { i, r ->
            r.slider.contentDescription = Strings.Speak.colorBar(name, Strings.Speak.COLOR_BARS[i])
        }
    }

    private fun set(i: Int, v: Double) {
        hsv[i] = if (i == 0) (v * 360).toFloat().coerceAtMost(359.9f) else v.toFloat()
        show()
    }

    private fun show() {
        rows[0].slider.value = hsv[0] / 360.0
        rows[1].slider.value = hsv[1].toDouble()
        rows[2].slider.value = hsv[2].toDouble()
        rows[0].show(Math.round(hsv[0]), hsv[0] > 0f, hsv[0] < 359f)
        rows[1].show(Math.round(hsv[1] * 100), hsv[1] > 0f, hsv[1] < 1f)
        rows[2].show(Math.round(hsv[2] * 100), hsv[2] > 0f, hsv[2] < 1f)
        // Each track shows the colors it runs through from the color now: every hue; gray to full; black to full.
        val h = hsv[0]; val s = hsv[1]; val b = hsv[2]
        rows[0].slider.gradient = IntArray(7) { Color.HSVToColor(floatArrayOf((it * 60f).coerceAtMost(359.9f), maxOf(s, 0.5f), maxOf(b, 0.6f))) }
        rows[1].slider.gradient = intArrayOf(Color.HSVToColor(floatArrayOf(h, 0f, b)), Color.HSVToColor(floatArrayOf(h, 1f, b)))
        rows[2].slider.gradient = intArrayOf(Color.BLACK, Color.HSVToColor(floatArrayOf(h, s, 1f)))
    }

    private companion object {
        /** How long after the last step the color is kept. */
        const val SETTLE_MS = 400L
    }
}
