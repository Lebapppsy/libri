package libri.app.screens.library

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.View
import libri.app.kit.Icon
import libri.app.kit.Pills
import libri.app.kit.Surface
import libri.app.kit.Tokens
import libri.app.kit.libri
import libri.app.kit.textPaint

/**
 * The sort row over the Read and Listen shelves: the order in a pill and the count at the right, shown only while the
 * order or filter is not the usual. Kept in a layer: it moves as the shelf scrolls.
 */
class SortRow(context: Context, private val countWords: (Int) -> String) : View(context) {
    private var words: String? = null
    private var count = 0
    private val text = Pills.words(context)
    private val small = textPaint(context, Tokens.KEY_TEXT)
    private var arrow: Drawable? = null

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun set(words: String?, count: Int) {
        val wasShown = this.words != null
        this.words = words
        this.count = count
        if (wasShown != (words != null)) requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), if (words == null) 0 else Tokens.dp(context, Pills.ROW))
    }

    override fun onDraw(canvas: Canvas) {
        val w = words ?: return
        val p = context.libri.palette
        canvas.drawColor(p.surface)
        val side = Tokens.dpf(context, Tokens.SIDE)
        val boxH = Tokens.dpf(context, Pills.BOX)
        val top = (height - boxH) / 2
        val boxW = Pills.width(context, w, text)
        val density = resources.displayMetrics.density
        Surface.shared.draw(canvas, side, top, boxW, boxH, boxH / 2, Tokens.LIFT_KEY_WIDE * density, 1f, p, density)
        val d = arrow ?: Icon.ChevronDown.drawable(context, p.muted, Pills.ICON).also { arrow = it }
        Pills.drawContent(canvas, context, side, height / 2f, w, d, text, p)
        val fm = small.fontMetrics
        val baseline = height / 2f - (fm.ascent + fm.descent) / 2
        small.color = p.muted
        val n = countWords(count)
        canvas.drawText(n, width - side - small.measureText(n), baseline, small)
    }
}
