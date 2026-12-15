package libri.app.kit

import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import libri.app.shell.Sheet

/**
 * The app's own number pad for a page to go to, so the page never shifts under a keyboard. Go does nothing until a
 * number from 1 to [most] is typed; [go] gets the number.
 */
class NumberPad(private val title: String, private val most: Int, private val go: (Int) -> Unit) : Sheet() {
    private var typed = ""

    override fun create(context: Context): View {
        val panel = SheetPanel(context, title, host.bottomInset())
        val shown = Well(context, Strings.Reader.pageRange(most)).apply { cornerDp = 12f; valueSp = Tokens.FIGURE_BIG; heightDp = FIELD_H }
        panel.titleEnd(shown, FIELD_DP)
        val keys = Keys(context) { key ->
            when (key) {
                DELETE -> typed = typed.dropLast(1)
                GO -> {
                    val n = typed.toIntOrNull()
                    if (n != null && n in 1..most) {
                        host.sheets.close()
                        go(n)
                    }
                    return@Keys
                }
                else -> if (typed.length < most.toString().length) typed = (typed + key).trimStart('0')
            }
            shown.value = typed
            shown.name = typed.toIntOrNull()?.let { if (it > most) Strings.Reader.noSuchPage(most) else null } ?: Strings.Reader.pageRange(most)
        }
        panel.body.addView(keys, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return panel
    }

    /** Twelve raised keys in four rows of three, 8 dp apart. */
    private class Keys(context: Context, private val press: (String) -> Unit) : LinearLayout(context) {
        private val labels = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", DELETE, "0", GO)

        init {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            val gap = Tokens.dp(context, 8f)
            for (r in 0 until 4) {
                val line = LinearLayout(context).apply { orientation = HORIZONTAL; clipChildren = false; clipToPadding = false }
                for (c in 0 until 3) {
                    val label = labels[r * 3 + c]
                    val key = PadKey(context, label)
                    key.onTap { press(label) }
                    line.addView(key, LayoutParams(0, Tokens.dp(context, KEY_DP), 1f).apply { if (c > 0) leftMargin = gap })
                }
                addView(line, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (r > 0) topMargin = gap })
            }
        }
    }

    /** One key of the pad: a digit large, or Delete and Go in words (Go in the accent). */
    private class PadKey(context: Context, private val label: String) : Part(context, Tokens.LIFT_KEY_WIDE) {
        private val words = textPaint(context, Tokens.FIGURE, 500)

        init {
            contentDescription = label
        }

        override val corner: Float get() = Tokens.dpf(context, 18f)

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            measureShape(Tokens.dp(context, 64f), Tokens.dp(context, KEY_DP), widthMeasureSpec, heightMeasureSpec)
        }

        override fun drawContent(canvas: Canvas, p: Palette) {
            val word = label.length > 1
            words.textSize = Tokens.sp(context, if (word) Tokens.KEY_TEXT else DIGIT_SP)
            words.typeface = context.libri.type.ui(if (label == GO) 700 else 500)
            words.color = if (label == GO) p.accent else p.ink
            val fm = words.fontMetrics
            canvas.drawText(label, shape.centerX() - words.measureText(label) / 2f, shape.centerY() - (fm.ascent + fm.descent) / 2f, words)
        }
    }

    private companion object {
        const val DELETE = Strings.Reader.DELETE
        const val GO = Strings.Reader.GO
        /** A key's height and its digit's size; the number's well's width and height, in dp. */
        const val KEY_DP = 48f
        const val DIGIT_SP = Tokens.TITLE
        const val FIELD_DP = 168f
        const val FIELD_H = 64f
    }
}
